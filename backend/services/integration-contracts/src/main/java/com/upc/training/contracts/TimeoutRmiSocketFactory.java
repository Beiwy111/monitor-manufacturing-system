package com.upc.training.contracts;
import java.io.*;
import java.net.*;
import java.rmi.server.RMIClientSocketFactory;
public final class TimeoutRmiSocketFactory implements RMIClientSocketFactory,Serializable {
    private static final long serialVersionUID=1L;
    @Override public Socket createSocket(String host,int port)throws IOException{var socket=new Socket();try{socket.connect(new InetSocketAddress(host,port),1000);socket.setSoTimeout(1500);return socket;}catch(IOException e){socket.close();throw e;}}
    @Override public boolean equals(Object other){return other instanceof TimeoutRmiSocketFactory;}
    @Override public int hashCode(){return TimeoutRmiSocketFactory.class.getName().hashCode();}
}
