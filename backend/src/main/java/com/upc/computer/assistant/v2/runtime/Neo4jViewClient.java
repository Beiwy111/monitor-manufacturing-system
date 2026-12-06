package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Fixed loopback, read-only graph view. Never forwards user Cypher or owner claims. */
public final class Neo4jViewClient {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER).proxy(new ProxySelector(){
            public List<Proxy> select(URI uri){return List.of(Proxy.NO_PROXY);}
            public void connectFailed(URI uri,SocketAddress address,IOException failure){}
        }).build();
    private final String publicKey,privateKey;
    public Neo4jViewClient(String publicKey,String privateKey){this.publicKey=publicKey;this.privateKey=privateKey;}
    public static void validateRequest(String scope,String documentId){
        if(!Set.of("public","uploads").contains(scope) || (documentId!=null &&
            !("uploads".equals(scope)?documentId.matches("[a-f0-9]{32}"):documentId.matches("[A-Za-z0-9_-]{1,200}"))))
            throw new IllegalArgumentException("Invalid graph selection");
    }
    public static final class Changed extends IOException {}
    public static final class Missing extends IOException {}
    public static final class Busy extends IOException {}
    public Map<String,Object> get(String scope,String documentId,long owner)throws IOException,InterruptedException{
        validateRequest(scope,documentId);
        String key="public".equals(scope)?publicKey:privateKey;
        if(key==null||key.length()<24||owner<1||("uploads".equals(scope)&&key.equals(publicKey)))throw new IOException("Graph credentials unavailable");
        URI url=URI.create("http://127.0.0.1:18081/internal/knowledge/neo4j?scope="+scope+(documentId==null?"":"&document_id="+documentId));
        var request=HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(25)).header("Authorization","Bearer "+key)
            .header("X-Knowledge-Owner",Long.toString(owner)).GET().build();
        var pending=HTTP.sendAsync(request,info->new LimitedBody());
        try{
            var response=pending.get(25,TimeUnit.SECONDS);
            switch(response.statusCode()){
                case 404:throw new Missing();case 409:throw new Changed();case 429:throw new Busy();
                case 200:break;default:throw new IOException("Neo4j view unavailable");
            }
            Map<String,Object> body=JSON.readValue(response.body(),new TypeReference<>(){});
            if(body==null||body.toString().contains(key))throw new IOException("Invalid graph response");
            return validateResponse(body,scope);
        }catch(ExecutionException|TimeoutException failure){throw new IOException("Graph response unavailable",failure);}
        finally{if(!pending.isDone())pending.cancel(true);}
    }
    static Map<String,Object> validateResponse(Map<String,Object> body,String scope)throws IOException{
        try{
            if(!body.keySet().equals(Set.of("source","scope","status","revision","documents","nodes","edges","counts","truncated","limits"))
                ||!"neo4j".equals(body.get("source"))||!scope.equals(body.get("scope"))
                ||!Set.of("READY","EMPTY").contains(body.get("status"))||!(body.get("truncated") instanceof Boolean)
                ||!((String)body.get("revision")).matches("[a-f0-9]{64}"))throw new IllegalArgumentException();
            List<?> nodes=(List<?>)body.get("nodes"),edges=(List<?>)body.get("edges"),docs=(List<?>)body.get("documents");
            if(nodes.size()>2000||edges.size()>5000||docs.size()>2000)throw new IllegalArgumentException();
            Set<String> ids=new HashSet<>(),edgeIds=new HashSet<>();
            for(Object value:nodes){
                Map<?,?> n=(Map<?,?>)value;
                if(!n.keySet().equals(Set.of("id","labels","properties"))||!ids.add(text(n.get("id"),200)))throw new IllegalArgumentException();
                List<?> labels=(List<?>)n.get("labels");if(labels.size()>10)throw new IllegalArgumentException();
                for(Object label:labels)text(label,100);properties(n.get("properties"));
            }
            for(Object value:edges){
                Map<?,?> r=(Map<?,?>)value;
                if(!r.keySet().equals(Set.of("id","source","target","type","properties"))||!edgeIds.add(text(r.get("id"),200))
                    ||!ids.contains(r.get("source"))||!ids.contains(r.get("target")))throw new IllegalArgumentException();
                text(r.get("type"),100);properties(r.get("properties"));
            }
            for(Object value:docs){Map<?,?> d=(Map<?,?>)value;if(!d.keySet().equals(Set.of("id","title")))throw new IllegalArgumentException();text(d.get("id"),200);text(d.get("title"),2000);}
            Map<?,?> counts=(Map<?,?>)body.get("counts");
            if(!counts.keySet().equals(Set.of("nodes","edges","documents")))throw new IllegalArgumentException();
            for(Object v:counts.values())if(!(v instanceof Number n)||n.longValue()<0||n.doubleValue()!=n.longValue())throw new IllegalArgumentException();
            long total=((Number)counts.get("nodes")).longValue(),totalEdges=((Number)counts.get("edges")).longValue();
            if(total<nodes.size()||totalEdges<edges.size()||!body.get("truncated").equals(total>nodes.size()||totalEdges>edges.size())
                ||!body.get("status").equals(nodes.isEmpty()?"EMPTY":"READY"))throw new IllegalArgumentException();
            if(!Map.of("nodes",2000,"edges",5000).equals(body.get("limits")))throw new IllegalArgumentException();
            return body;
        }catch(RuntimeException invalid){throw new IOException("Invalid Neo4j graph response",invalid);}
    }
    private static String text(Object value,int cap){if(!(value instanceof String s)||s.isEmpty()||s.length()>cap)throw new IllegalArgumentException();return s;}
    private static final Set<String> PROPS=Set.of(("id key name title text quote statement relation kind page location metadata jobId chunkId chunk_id document_id document_version graph_release vector_release reviewStatus review_status extractionMethod canonicalId canonical_id entityKind alignmentStatus alignment_status aliases source_url authority_type scope").split(" "));
    private static void properties(Object value){
        Map<?,?> props=(Map<?,?>)value;if(props.size()>70)throw new IllegalArgumentException();
        for(var entry:props.entrySet()){
            String key=(String)entry.getKey();Object v=entry.getValue();
            if(key.endsWith("Truncated")&&PROPS.contains(key.substring(0,key.length()-9))&&v instanceof Boolean)continue;
            if(!PROPS.contains(key))throw new IllegalArgumentException();
            if(v instanceof String s){if(s.length()>3000)throw new IllegalArgumentException();}
            else if(v instanceof List<?> list){if(list.size()>30)throw new IllegalArgumentException();for(Object item:list)text(item,400);}
            else if(!(v instanceof Boolean)&&!(v instanceof Number n&&Double.isFinite(n.doubleValue())))throw new IllegalArgumentException();
        }
    }
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]>{
        final CompletableFuture<byte[]> done=new CompletableFuture<>();final ByteArrayOutputStream bytes=new ByteArrayOutputStream();Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody(){return done;}
        public void onSubscribe(Flow.Subscription s){subscription=s;s.request(1);}
        public void onNext(List<ByteBuffer> buffers){
            for(var buffer:buffers){if(bytes.size()+buffer.remaining()>16*1024*1024){subscription.cancel();done.completeExceptionally(new IOException("Graph response too large"));return;}
                byte[] part=new byte[buffer.remaining()];buffer.get(part);bytes.writeBytes(part);}
            subscription.request(1);
        }
        public void onError(Throwable error){done.completeExceptionally(error);}
        public void onComplete(){done.complete(bytes.toByteArray());}
    }
}
