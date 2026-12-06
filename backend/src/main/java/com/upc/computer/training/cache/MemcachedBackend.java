package com.upc.computer.training.cache;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Bounded Memcached text protocol, JSON bytes only; no Java deserialization. */
public class MemcachedBackend implements ReferenceCacheBackend {
    private final InetSocketAddress address;
    public MemcachedBackend(String host,int port){address=new InetSocketAddress(host,port);}
    @FunctionalInterface private interface Operation<T>{T run(InputStream in,OutputStream out)throws IOException;}
    private <T>T command(String key,Operation<T> operation)throws IOException{
        if(!key.matches("[A-Za-z0-9:_.-]{1,200}"))throw new IOException("Invalid cache key");
        try(var socket=new Socket()){socket.connect(address,150);socket.setSoTimeout(150);return operation.run(new BufferedInputStream(socket.getInputStream()),socket.getOutputStream());}
    }
    private static String line(InputStream input)throws IOException{
        var bytes=new ByteArrayOutputStream();for(int i=0;i<2048;i++){int next=input.read();if(next<0)throw new EOFException();if(next=='\n')return bytes.toString(StandardCharsets.US_ASCII).replace("\r","");bytes.write(next);}throw new IOException("Cache response header too large");
    }
    public byte[] get(String key)throws IOException{return command(key,(in,out)->{
        out.write(("get "+key+"\r\n").getBytes(StandardCharsets.US_ASCII));out.flush();String header=line(in);if(header.equals("END"))return null;
        String[] parts=header.split(" ");if(parts.length!=4||!parts[0].equals("VALUE"))throw new IOException("Invalid cache response");
        int length;try{length=Integer.parseInt(parts[3]);}catch(NumberFormatException e){throw new IOException("Invalid cache length");}
        if(length<0||length>2_000_000)throw new IOException("Cache value exceeds bound");byte[] body=in.readNBytes(length);
        if(body.length!=length||!line(in).isEmpty()||!line(in).equals("END"))throw new IOException("Incomplete cache response");return body;
    });}
    public void set(String key,byte[] value,int ttl)throws IOException{command(key,(in,out)->{
        if(value.length>2_000_000||ttl<1||ttl>600)throw new IOException("Cache value/TTL exceeds bound");
        out.write(("set "+key+" 0 "+ttl+" "+value.length+"\r\n").getBytes(StandardCharsets.US_ASCII));out.write(value);out.write("\r\n".getBytes(StandardCharsets.US_ASCII));out.flush();if(!line(in).equals("STORED"))throw new IOException("Cache store unavailable");return null;
    });}
    public void delete(String key)throws IOException{command(key,(in,out)->{out.write(("delete "+key+"\r\n").getBytes(StandardCharsets.US_ASCII));out.flush();String result=line(in);if(!result.equals("DELETED")&&!result.equals("NOT_FOUND"))throw new IOException("Cache invalidation unavailable");return null;});}
}
