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

/** Fixed read-only loopback transport. Only bounded projection metadata reaches MES. */
public final class KnowledgeSpaceClient {
    private static final URI ENDPOINT=URI.create("http://127.0.0.1:18081/internal/knowledge/space");
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Set<String> ROOT=Set.of("status","revision","method","dimensions","cacheHit","total","points","clusters","landscape","limitations","explainedVariance");
    private static final Set<String> CLUSTER=Set.of("id","label","count","centroid");
    private static final Set<String> TOPIC=Set.of("id","label","count","centroid","keywords","summary","summaryKind","summaryChunkId","documentCount","documents","representatives","representativeChunkIds");
    private static final Set<String> TERRAIN=Set.of("size","bounds","heights","clusterIds");
    private static final Set<String> DENSITY=Set.of("size","bounds","heights","clusterIds","method","normalization","bandwidth","bandwidthFactor","peakCount","sampleCount","contourLevels");
    private static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER).proxy(new ProxySelector(){
            public List<Proxy> select(URI uri){return List.of(Proxy.NO_PROXY);}
            public void connectFailed(URI uri,SocketAddress address,IOException failure){}
        }).build();
    private final URI endpoint;
    private final String publicKey,privateKey;

    public KnowledgeSpaceClient(String publicKey,String privateKey){this(ENDPOINT,publicKey,privateKey,false);}
    KnowledgeSpaceClient(URI endpoint,String publicKey,String privateKey,boolean localTest){
        if(!"http".equals(endpoint.getScheme())||!"127.0.0.1".equals(endpoint.getHost())||endpoint.getPort()<1
            ||(!localTest&&endpoint.getPort()!=18081)||endpoint.getRawQuery()!=null||endpoint.getRawFragment()!=null
            ||endpoint.getUserInfo()!=null||!ENDPOINT.getPath().equals(endpoint.getPath()))
            throw new IllegalArgumentException("Fixed local semantic endpoint required");
        this.endpoint=endpoint;this.publicKey=publicKey==null?"":publicKey;this.privateKey=privateKey==null?"":privateKey;
    }

    public static void validateRequest(String scope,String releaseId,String jobId){
        if(scope==null||!Set.of("public","uploads","all").contains(scope)
            ||(releaseId!=null&&!releaseId.matches("[a-f0-9]{32}"))||(jobId!=null&&!jobId.matches("[a-f0-9]{32}"))
            ||("public".equals(scope)&&jobId!=null)||("uploads".equals(scope)&&releaseId!=null))
            throw new IllegalArgumentException("Invalid semantic scope");
    }

    public static final class Changed extends IOException {}
    public static final class Missing extends IOException {}
    public static final class Busy extends IOException {}

    public Map<String,Object> space(String scope,String releaseId,String jobId)throws IOException,InterruptedException{
        return space(scope,releaseId,jobId,null);
    }
    public Map<String,Object> space(String scope,String releaseId,String jobId,Long owner)throws IOException,InterruptedException{
        validateRequest(scope,releaseId,jobId);
        String key="public".equals(scope)?publicKey:privateKey;
        if(key.length()<24||(!"public".equals(scope)&&key.equals(publicKey)))throw new IOException("Semantic credential unavailable");
        URI uri=URI.create(endpoint+"?scope="+scope+(releaseId==null?"":"&release_id="+releaseId)+(jobId==null?"":"&job_id="+jobId));
        var builder=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+key);
        if(!"public".equals(scope)){
            if(owner==null||owner<1)throw new IOException("Authenticated owner required");
            builder.header("X-Knowledge-Owner",Long.toString(owner));
        }
        HttpRequest request=builder.GET().build();
        var pending=HTTP.sendAsync(request,info->new LimitedBody());
        try{
            var response=pending.get(30,TimeUnit.SECONDS);
            if(response.statusCode()==409)throw new Changed();
            if(response.statusCode()==404)throw new Missing();
            if(response.statusCode()==429)throw new Busy();
            if(response.statusCode()!=200)throw new IOException("Semantic service unavailable");
            Map<String,Object> body=JSON.readValue(response.body(),new TypeReference<>(){});
            if(body==null||body.toString().contains(key))throw new IOException("Invalid semantic response");
            return validateResponse(body,scope,releaseId,jobId);
        }catch(ExecutionException|TimeoutException failure){throw new IOException("Semantic service unavailable",failure);}
        finally{if(!pending.isDone())pending.cancel(true);}
    }

    static Map<String,Object> validateResponse(Map<String,Object> body,String scope,String releaseId,String jobId)throws IOException{
        exact(body,ROOT);
        String status=text(body.get("status"),30),revision=text(body.get("revision"),64);
        if(!Set.of("READY","EMPTY","MODEL_MISMATCH").contains(status)||!revision.matches("[a-f0-9]{64}")
            ||!"PCA".equals(body.get("method"))||integer(body.get("dimensions"),3)!=3||!(body.get("cacheHit")instanceof Boolean))bad();
        int total=integer(body.get("total"),5000);
        List<?> points=list(body.get("points"),5000),clusters=list(body.get("clusters"),8);
        if(points.size()!=total||("READY".equals(status)?total==0:total!=0))bad();
        Set<String> ids=new HashSet<>(),clusterIds=new HashSet<>(),releases=new HashSet<>();
        Map<String,Integer> counts=new HashMap<>();
        for(Object raw:clusters){
            Map<?,?> cluster=map(raw);exact(cluster,cluster.containsKey("keywords")?TOPIC:CLUSTER);
            String id=text(cluster.get("id"),30);
            if(!id.matches("cluster-[1-8]")||!clusterIds.add(id))bad();
            text(cluster.get("label"),100);coordinates(cluster.get("centroid"),3);
            counts.put(id,integer(cluster.get("count"),5000));
        }
        Map<String,Integer> actual=new HashMap<>();Map<String,String> membership=new HashMap<>();
        for(Object raw:points){
            Map<?,?> point=map(raw);exact(point,Set.of("id","position","clusterId"));
            String id=text(point.get("id"),600),cluster=text(point.get("clusterId"),30);
            if(!ids.add(id)||!clusterIds.contains(cluster))bad();
            coordinates(point.get("position"),3);actual.merge(cluster,1,Integer::sum);
            membership.put(id,cluster);
            if(id.startsWith("chunk:")){
                String[] parts=id.split(":",-1);
                if(scope.equals("uploads")||parts.length!=4||!parts[1].matches("[a-f0-9]{32}")
                    ||!parts[2].matches("[A-Za-z0-9_-]{1,200}")||!parts[3].matches("[A-Za-z0-9_-]{1,200}")
                    ||releaseId!=null&&!releaseId.equals(parts[1]))bad();
                releases.add(parts[1]);
            }else{
                if(scope.equals("public"))bad();
                List<?> parts=list(JSON.readValue(id,Object.class),3);
                if(parts.size()!=3||!"chunk".equals(parts.get(0))||!(parts.get(1)instanceof String job)
                    ||!job.matches("[a-f0-9]{32}")||!(parts.get(2)instanceof String chunk)
                    ||!chunk.matches("[A-Za-z0-9_-]{1,200}")||jobId!=null&&!jobId.equals(job)
                    ||!JSON.writeValueAsString(parts).equals(id))bad();
            }
        }
        if(releases.size()>1||!actual.equals(counts))bad();
        for(Object raw:clusters){Map<?,?> cluster=map(raw);if(cluster.containsKey("keywords"))validateTopic(cluster,membership,scope);}
        double[] variance=coordinates(body.get("explainedVariance"),3);
        if(Arrays.stream(variance).anyMatch(v->v<0||v>1)||Arrays.stream(variance).sum()>1.000001)bad();
        Map<?,?> landscape=map(body.get("landscape"));exact(landscape,landscape.containsKey("bandwidth")?DENSITY:TERRAIN);
        int size=integer(landscape.get("size"),64);
        if(total==0?size!=0:size<2)bad();
        double[] bounds=coordinates(landscape.get("bounds"),total==0?0:4);
        if(total>0&&(!(bounds[1]>bounds[0])||!(bounds[3]>bounds[2])))bad();
        List<?> heights=list(landscape.get("heights"),4096),terrainClusters=list(landscape.get("clusterIds"),4096);
        if(heights.size()!=size*size||terrainClusters.size()!=size*size)bad();
        for(Object value:heights){double height=finite(value);if(height<0||height>1.000001)bad();}
        for(Object value:terrainClusters)if(!clusterIds.contains(value))bad();
        if(landscape.containsKey("bandwidth")){
            if(!"GAUSSIAN_KDE_CV".equals(landscape.get("method"))||!"LINEAR_RELATIVE_MAX".equals(landscape.get("normalization")))bad();
            for(double width:coordinates(landscape.get("bandwidth"),2))if(width<=0)bad();
            if(!Set.of(.6,.8,1.,1.25).contains(finite(landscape.get("bandwidthFactor")))||integer(landscape.get("sampleCount"),5000)!=total)bad();
            integer(landscape.get("peakCount"),4096);double previous=0;
            for(Object value:list(landscape.get("contourLevels"),16)){double level=finite(value);if(level<=previous||level>=1)bad();previous=level;}
        }
        for(Object value:list(body.get("limitations"),20))text(value,500);
        return body;
    }
    private static void validateTopic(Map<?,?> topic,Map<String,String> membership,String scope)throws IOException{
        String cluster=text(topic.get("id"),30);
        for(Object keyword:list(topic.get("keywords"),6))text(keyword,200);
        if(!"EXTRACTIVE".equals(topic.get("summaryKind")))bad();
        String summary=optionalText(topic.get("summary"),240),summaryId=text(topic.get("summaryChunkId"),600);
        List<?> documents=list(topic.get("documents"),5000);
        if(integer(topic.get("documentCount"),5000)!=documents.size())bad();
        Set<String> documentIds=new HashSet<>(),documentChunks=new HashSet<>();Map<String,String> owners=new HashMap<>();
        for(Object raw:documents){
            Map<?,?> document=map(raw);exact(document,Set.of("id","label","count","chunkIds"));
            String id=text(document.get("id"),600);text(document.get("label"),1000);
            if(!documentIds.add(id))bad();
            List<?> chunks=list(document.get("chunkIds"),5000);
            if(chunks.isEmpty()||integer(document.get("count"),5000)!=chunks.size())bad();
            for(Object rawId:chunks){String chunk=text(rawId,600);
                if(!cluster.equals(membership.get(chunk))||!documentChunks.add(chunk)||!documentMatchesChunk(id,chunk,scope))bad();
                owners.put(chunk,id);
            }
        }
        if(documentChunks.size()!=integer(topic.get("count"),5000))bad();
        List<?> representatives=list(topic.get("representatives"),3);Set<String> representativeIds=new HashSet<>();boolean summaryVerified=summary.isEmpty();
        for(Object raw:representatives){
            Map<?,?> item=map(raw);exact(item,Set.of("id","documentId","label","location","excerpt"));
            String id=text(item.get("id"),600),documentId=text(item.get("documentId"),600),excerpt=optionalText(item.get("excerpt"),280);
            text(item.get("label"),1000);optionalText(item.get("location"),300);
            if(!representativeIds.add(id)||!documentId.equals(owners.get(id)))bad();
            if(id.equals(summaryId)&&excerpt.contains(summary))summaryVerified=true;
        }
        Set<String> declared=new HashSet<>();
        for(Object value:list(topic.get("representativeChunkIds"),3))if(!declared.add(text(value,600)))bad();
        if(!declared.equals(representativeIds)||!representativeIds.contains(summaryId)||!summaryVerified)bad();
    }
    private static boolean documentMatchesChunk(String document,String chunk,String scope)throws IOException{
        if(chunk.startsWith("chunk:")){
            String[] parts=document.split(":",-1);
            return !scope.equals("uploads")&&parts.length==3&&parts[0].equals("doc")&&parts[1].equals(chunk.split(":",-1)[2])&&parts[2].matches("[a-f0-9]{64}");
        }
        if(scope.equals("public"))return false;
        List<?> parts=list(JSON.readValue(document,Object.class),2),chunkParts=list(JSON.readValue(chunk,Object.class),3);
        return parts.size()==2&&"doc".equals(parts.get(0))&&parts.get(1).equals(chunkParts.get(1))&&JSON.writeValueAsString(parts).equals(document);
    }
    private static String optionalText(Object value,int maximum)throws IOException{if(value instanceof String result&&result.length()<=maximum)return result;bad();return "";}
    private static void bad()throws IOException{throw new IOException("Invalid semantic projection response");}
    private static void exact(Map<?,?> value,Set<String> keys)throws IOException{if(!value.keySet().equals(keys))bad();}
    private static Map<?,?> map(Object value)throws IOException{if(value instanceof Map<?,?> result)return result;bad();return Map.of();}
    private static List<?> list(Object value,int maximum)throws IOException{if(value instanceof List<?> result&&result.size()<=maximum)return result;bad();return List.of();}
    private static String text(Object value,int maximum)throws IOException{if(value instanceof String result&&!result.isBlank()&&result.length()<=maximum)return result;bad();return "";}
    private static double finite(Object value)throws IOException{if(value instanceof Number number&&Double.isFinite(number.doubleValue())&&Math.abs(number.doubleValue())<1e9)return number.doubleValue();bad();return 0;}
    private static int integer(Object value,int maximum)throws IOException{double number=finite(value);if(number<0||number>maximum||number!=Math.rint(number))bad();return(int)number;}
    private static double[] coordinates(Object value,int size)throws IOException{List<?> values=list(value,size);if(values.size()!=size)bad();double[] result=new double[size];for(int i=0;i<size;i++)result[i]=finite(values.get(i));return result;}

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]>{
        private final CompletableFuture<byte[]> body=new CompletableFuture<>();
        private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();private Flow.Subscription subscription;
        public CompletionStage<byte[]> getBody(){return body;}
        public void onSubscribe(Flow.Subscription value){subscription=value;subscription.request(1);}
        public void onNext(List<ByteBuffer> buffers){for(ByteBuffer buffer:buffers){
            if(buffer.remaining()>4*1024*1024-bytes.size()){subscription.cancel();body.completeExceptionally(new IOException("Semantic response budget"));return;}
            byte[] chunk=new byte[buffer.remaining()];buffer.get(chunk);bytes.writeBytes(chunk);
        }subscription.request(1);}
        public void onError(Throwable error){body.completeExceptionally(error);}
        public void onComplete(){body.complete(bytes.toByteArray());}
    }
}
