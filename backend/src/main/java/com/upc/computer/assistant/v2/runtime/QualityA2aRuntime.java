package com.upc.computer.assistant.v2.runtime;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;

/** Optional composition root; existing installations remain operable without new credentials. */
public final class QualityA2aRuntime implements AutoCloseable {
    private final A2aAgentServer server;
    private QualityA2aRuntime(A2aAgentServer server){this.server=server;}
    public boolean enabled(){return server!=null;}
    public static QualityA2aRuntime start(Map<String,String> env,NaturalLanguageRuntime natural)throws IOException{
        String enabled=env.getOrDefault("MES_QUALITY_A2A_ENABLED","false");
        if(enabled.equals("false"))return new QualityA2aRuntime(null);
        if(!enabled.equals("true"))throw new IllegalArgumentException("Invalid A2A enable flag");
        String token=required(env,"MES_QUALITY_A2A_TOKEN");
        if(!token.matches("[A-Za-z0-9_-]{32,256}"))throw new IllegalArgumentException("Invalid A2A credential");
        int port;try{port=Integer.parseInt(env.getOrDefault("MES_QUALITY_A2A_PORT","18083"));if(port<1024||port>65535)throw new NumberFormatException();}catch(NumberFormatException e){throw new IllegalArgumentException("Invalid A2A port");}
        URI dify;try{dify=URI.create(required(env,"MES_QUALITY_A2A_DIFY_URL"));}catch(RuntimeException e){throw new IllegalArgumentException("Invalid Dify endpoint");}
        var invoker=new DifyExpertInvoker(dify,required(env,"MES_QUALITY_A2A_QUALITY_KEY"),required(env,"MES_QUALITY_A2A_EQUIPMENT_KEY"),Duration.ofSeconds(105));
        if(natural==null)throw new IllegalArgumentException("Missing runtime");
        var server=new A2aAgentServer(port,token,invoker);
        try{
            var client=new A2aAgentClient(URI.create("http://127.0.0.1:"+port),token,Duration.ofSeconds(10),Duration.ofSeconds(115),Duration.ofMillis(400));
            server.start();natural.configureQualityCollaboration(client::execute);return new QualityA2aRuntime(server);
        }catch(RuntimeException e){server.close();throw e;}
    }
    private static String required(Map<String,String> env,String name){String value=env.get(name);if(value==null||value.isBlank())throw new IllegalArgumentException("Missing A2A configuration: "+name);return value;}
    @Override public void close(){if(server!=null)server.close();}
}
