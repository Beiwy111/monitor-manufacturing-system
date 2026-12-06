package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** A2A 1.0 HTTP+JSON adapter for the two private MES experts. No credentials enter task artifacts. */
public final class A2aAgentServer implements AutoCloseable {
    @FunctionalInterface public interface Executor{Map<String,Object> execute(String role,Map<String,Object> payload)throws Exception;}
    private static final ObjectMapper JSON=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final HttpServer server;private final String token;private final Executor executor;
    private final ExecutorService http=Executors.newFixedThreadPool(6),workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(16));
    private final Map<String,Task> tasks=new LinkedHashMap<>(),messages=new HashMap<>();
    public A2aAgentServer(int port,String token,Executor executor)throws IOException{
        if(token==null||token.isBlank())throw new IllegalArgumentException("Missing A2A credential");this.token=token;this.executor=executor;
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),16);server.setExecutor(http);server.createContext("/agents/",this::handle);
    }
    public void start(){server.start();}public int port(){return server.getAddress().getPort();}
    private void handle(HttpExchange x)throws IOException{
        try(x){int status=200;Object output;
            try{output=route(x);}catch(Failure f){status=f.status;output=Map.of("error",Map.of("code",status,"status",f.code,"message","A2A request rejected","details",List.of(Map.of("reason",f.code,"domain","mes.a2a"))));}
            catch(Exception e){status=400;output=Map.of("error",Map.of("code",400,"status","INVALID_ARGUMENT","message","Invalid A2A request"));}
            byte[] bytes=JSON.writeValueAsBytes(output);x.getResponseHeaders().set("Content-Type","application/a2a+json");x.getResponseHeaders().set("Cache-Control","no-store");x.sendResponseHeaders(status,bytes.length);x.getResponseBody().write(bytes);
        }
    }
    private Object route(HttpExchange x)throws Exception{
        String path=x.getRequestURI().getRawPath();String[] parts=path.split("/",4);
        if(parts.length!=4||!Set.of("quality","equipment").contains(parts[2])||path.contains("%"))throw new Failure(404,"NOT_FOUND");
        String role=parts[2].toUpperCase(Locale.ROOT),suffix=parts[3];
        if(suffix.equals(".well-known/agent-card.json")){method(x,"GET");return card(role);}
        String auth=x.getRequestHeaders().getFirst("Authorization");if(auth==null||!MessageDigest.isEqual(("Bearer "+token).getBytes(StandardCharsets.UTF_8),auth.getBytes(StandardCharsets.UTF_8)))throw new Failure(401,"UNAUTHENTICATED");
        if(!"1.0".equals(x.getRequestHeaders().getFirst("A2A-Version")))throw new Failure(400,"VERSION_NOT_SUPPORTED");
        if(suffix.equals("message:send")){
            method(x,"POST");JsonNode body=body(x),message=body.path("message");
            if(!message.isObject()||!"ROLE_USER".equals(message.path("role").asText())||message.has("taskId"))throw new Failure(400,"INVALID_ARGUMENT");
            String id=text(message,"messageId",200);JsonNode content=message.path("parts");
            if(!content.isArray()||content.size()!=1||content.get(0).size()!=1||!content.get(0).path("data").isObject())throw new Failure(400,"INVALID_ARGUMENT");
            JsonNode data=content.get(0).get("data");Set<String> fields=new HashSet<>();data.fieldNames().forEachRemaining(fields::add);
            if(!fields.equals(Set.of("runRef","taskRef","taskGoal")))throw new Failure(400,"INVALID_ARGUMENT");
            for(String f:fields)text(data,f,f.equals("taskGoal")?2000:100);
            Task task;boolean created=false;
            synchronized(this){
                prune();task=messages.get(role+":"+id);
                if(task!=null&&!task.request.equals(body))throw new Failure(400,"INVALID_ARGUMENT");
                if(task==null){if(tasks.size()>=256)throw new Failure(429,"RESOURCE_EXHAUSTED");
                    String context=message.has("contextId")?text(message,"contextId",200):UUID.randomUUID().toString();
                    task=new Task(role,id,context,body.deepCopy());tasks.put(task.id,task);messages.put(role+":"+id,task);created=true;}
            }
            final Task target=task;
            if(created){try{task.future=workers.submit(()->run(target,JSON.convertValue(data,Map.class)));}catch(RejectedExecutionException e){synchronized(task){task.state="TASK_STATE_FAILED";}}}
            if(!body.path("configuration").path("returnImmediately").asBoolean(false)&&task.future!=null){try{task.future.get(20,TimeUnit.SECONDS);}catch(TimeoutException ignored){}catch(ExecutionException|CancellationException ignored){}}
            return Map.of("task",snapshot(task,true));
        }
        if(suffix.equals("tasks")){
            method(x,"GET");var q=query(x.getRequestURI().getRawQuery());int size=integer(q.getOrDefault("pageSize","50"),1,100),offset=integer(q.getOrDefault("pageToken","0"),0,256);
            List<Task> selected;synchronized(this){selected=new ArrayList<>(tasks.values());}Collections.reverse(selected);
            selected=selected.stream().filter(t->t.role.equals(role)&&(!q.containsKey("status")||snapshot(t,false).get("status") instanceof Map<?,?> s&&q.get("status").equals(s.get("state")))&&(!q.containsKey("contextId")||q.get("contextId").equals(t.context))).toList();
            int end=Math.min(selected.size(),offset+size);if(offset>selected.size())throw new Failure(400,"INVALID_ARGUMENT");
            return Map.of("tasks",selected.subList(offset,end).stream().map(t->snapshot(t,Boolean.parseBoolean(q.getOrDefault("includeArtifacts","false")))).toList(),"totalSize",selected.size(),"nextPageToken",end<selected.size()?String.valueOf(end):"");
        }
        if(suffix.startsWith("tasks/")){
            boolean cancel=suffix.endsWith(":cancel");String id=suffix.substring(6,cancel?suffix.length()-7:suffix.length());
            Task task;synchronized(this){task=tasks.get(id);}if(task==null||!task.role.equals(role))throw new Failure(404,"TASK_NOT_FOUND");
            if(cancel){method(x,"POST");body(x);synchronized(task){if(!terminal(task.state)){task.state="TASK_STATE_CANCELED";if(task.future!=null)task.future.cancel(true);}}}
            else method(x,"GET");return snapshot(task,true);
        }
        throw new Failure(404,"NOT_FOUND");
    }
    private void run(Task task,Map<String,Object> data){
        try{synchronized(task){if(terminal(task.state))return;task.state="TASK_STATE_WORKING";}
            Map<String,Object> result=executor.execute(task.role,data);
            byte[] bytes=JSON.writeValueAsBytes(result);if(bytes.length>1_000_000)throw new IOException("Oversized artifact");
            synchronized(task){if(!terminal(task.state)){task.result=JSON.convertValue(result,Map.class);task.state="TASK_STATE_COMPLETED";}}
        }catch(Exception failure){synchronized(task){if(!terminal(task.state))task.state="TASK_STATE_FAILED";}}
    }
    private static Map<String,Object> snapshot(Task t,boolean artifacts){synchronized(t){
        var result=new LinkedHashMap<String,Object>(Map.of("id",t.id,"contextId",t.context,"status",Map.of("state",t.state)));
        if(artifacts&&t.result!=null)result.put("artifacts",List.of(Map.of("artifactId",t.artifact,"name","registered-expert-result","parts",List.of(Map.of("data",t.result)))));return result;
    }}
    private Map<String,Object> card(String role){return Map.of("name",role,"description","MES scoped quality collaboration expert","version","1.0.0",
        "supportedInterfaces",List.of(Map.of("url","http://127.0.0.1:"+port()+"/agents/"+role.toLowerCase(Locale.ROOT),"protocolBinding","HTTP+JSON","protocolVersion","1.0")),
        "capabilities",Map.of("streaming",false,"pushNotifications",false),"defaultInputModes",List.of("application/json"),"defaultOutputModes",List.of("application/json"),
        "securitySchemes",Map.of("bearer",Map.of("httpAuthSecurityScheme",Map.of("scheme","Bearer"))),"security",List.of(Map.of("bearer",List.of())),
        "skills",List.of(Map.of("id",role.equals("QUALITY")?"quality-review":"equipment-assist","name",role,"description","Analyze server-authorized inspection evidence","tags",List.of("MES","READ_ONLY"))));}
    private static JsonNode body(HttpExchange x)throws IOException{byte[] bytes=x.getRequestBody().readNBytes(16001);if(bytes.length>16000)throw new Failure(413,"INVALID_ARGUMENT");try{JsonNode n=JSON.readTree(bytes);if(n==null||!n.isObject())throw new IOException();return n;}catch(IOException e){throw new Failure(400,"INVALID_ARGUMENT");}}
    private static String text(JsonNode n,String field,int max){JsonNode v=n.get(field);if(v==null||!v.isTextual()||v.asText().isBlank()||v.asText().length()>max)throw new Failure(400,"INVALID_ARGUMENT");return v.asText();}
    private static void method(HttpExchange x,String expected){if(!expected.equals(x.getRequestMethod()))throw new Failure(405,"METHOD_NOT_ALLOWED");}
    private static boolean terminal(String state){return Set.of("TASK_STATE_COMPLETED","TASK_STATE_CANCELED","TASK_STATE_FAILED","TASK_STATE_REJECTED").contains(state);}
    private static int integer(String value,int min,int max){try{int n=Integer.parseInt(value);if(n<min||n>max)throw new NumberFormatException();return n;}catch(NumberFormatException e){throw new Failure(400,"INVALID_ARGUMENT");}}
    private static Map<String,String> query(String query){var out=new HashMap<String,String>();if(query!=null)for(String p:query.split("&")){var pair=p.split("=",2);if(pair.length!=2||out.put(URLDecoder.decode(pair[0],StandardCharsets.UTF_8),URLDecoder.decode(pair[1],StandardCharsets.UTF_8))!=null)throw new Failure(400,"INVALID_ARGUMENT");}return out;}
    private void prune(){for(Task t:new ArrayList<>(tasks.values()))if(t.created.isBefore(Instant.now().minusSeconds(900))&&terminal((String)((Map<?,?>)snapshot(t,false).get("status")).get("state"))){tasks.remove(t.id);messages.remove(t.role+":"+t.messageId);}}
    @Override public void close(){server.stop(0);http.shutdownNow();workers.shutdownNow();}
    private static final class Failure extends RuntimeException{final int status;final String code;Failure(int status,String code){this.status=status;this.code=code;}}
    private static final class Task{
        final String id=UUID.randomUUID().toString(),artifact=UUID.randomUUID().toString(),role,messageId,context;final JsonNode request;final Instant created=Instant.now();
        String state="TASK_STATE_SUBMITTED";Map<String,Object> result;volatile Future<?> future;
        Task(String role,String messageId,String context,JsonNode request){this.role=role;this.messageId=messageId;this.context=context;this.request=request;}
    }
}
