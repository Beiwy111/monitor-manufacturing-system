package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Bounded A2A 1.0 HTTP+JSON client. Submits once; never retries uncertain task creation. */
public final class A2aAgentClient {
    private static final ObjectMapper JSON=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final URI base;private final String token;private final Duration requestTimeout,overall,poll;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    public A2aAgentClient(URI base,String token,Duration requestTimeout,Duration overall,Duration poll){
        if(!Set.of("http","https").contains(base.getScheme())||base.getUserInfo()!=null||base.getQuery()!=null||base.getFragment()!=null||token==null||token.isBlank()||requestTimeout.isNegative()||requestTimeout.isZero()||overall.isNegative()||overall.isZero()||poll.isNegative())throw new IllegalArgumentException("Invalid A2A configuration");
        this.base=base;this.token=token;this.requestTimeout=requestTimeout;this.overall=overall;this.poll=poll;
    }
    public Map<String,Object> execute(String role,Map<String,Object> payload,BooleanSupplier cancelled)throws Exception{
        if(!Set.of("QUALITY","EQUIPMENT").contains(role))throw new IOException("Unsupported expert");
        String root=base.toString().replaceAll("/$","")+"/agents/"+role.toLowerCase(Locale.ROOT),id=null;long deadline=System.nanoTime()+overall.toNanos();boolean done=false;
        try {
            check(cancelled,deadline);
            JsonNode response=call(root+"/message:send",Map.of("message",Map.of("messageId",UUID.randomUUID().toString(),"role","ROLE_USER","parts",List.of(Map.of("data",payload))),"configuration",Map.of("returnImmediately",true)),remaining(deadline));
            JsonNode task=response.path("task");id=task.path("id").asText();if(!id.matches("[A-Za-z0-9_-]{1,200}"))throw new IOException("Invalid A2A task response");
            String context=task.path("contextId").asText();
            while(true){
                check(cancelled,deadline);
                if(!id.equals(task.path("id").asText())||!context.equals(task.path("contextId").asText()))throw new IOException("A2A task identity mismatch");
                String state=task.path("status").path("state").asText();
                if(state.equals("TASK_STATE_COMPLETED")){
                    JsonNode data=task.at("/artifacts/0/parts/0/data");if(!data.isObject())throw new IOException("Missing A2A artifact");done=true;return JSON.convertValue(data,Map.class);
                }
                if(!Set.of("TASK_STATE_SUBMITTED","TASK_STATE_WORKING").contains(state))throw new IOException("A2A task did not complete");
                Thread.sleep(Math.min(Math.max(1,poll.toMillis()),Math.max(1,remaining(deadline).toMillis())));
                task=call(root+"/tasks/"+id,null,remaining(deadline));
            }
        }finally{
            if(id!=null&&!done){boolean interrupted=Thread.interrupted();try{call(root+"/tasks/"+id+":cancel",Map.of(),Duration.ofSeconds(2));}catch(Exception ignored){}finally{if(interrupted)Thread.currentThread().interrupt();}}
        }
    }
    private void check(BooleanSupplier cancelled,long deadline)throws HttpTimeoutException{if(cancelled.getAsBoolean())throw new CancellationException("A2A task canceled");if(System.nanoTime()>=deadline)throw new HttpTimeoutException("A2A task deadline exceeded");}
    private Duration remaining(long deadline)throws HttpTimeoutException{long n=deadline-System.nanoTime();if(n<=0)throw new HttpTimeoutException("A2A task deadline exceeded");return Duration.ofNanos(Math.min(n,requestTimeout.toNanos()));}
    private JsonNode call(String uri,Object body,Duration timeout)throws Exception{
        var builder=HttpRequest.newBuilder(URI.create(uri)).timeout(timeout).header("Authorization","Bearer "+token).header("A2A-Version","1.0").header("Content-Type","application/a2a+json");
        if(body==null)builder.GET();else builder.POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body)));
        var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofByteArray());
        if(response.statusCode()!=200)throw new IOException("A2A HTTP "+response.statusCode());
        if(response.body().length>1_100_000)throw new IOException("A2A response too large");
        try{JsonNode data=JSON.readTree(response.body());if(data==null||!data.isObject()||data.has("error"))throw new IOException();return data;}
        catch(IOException e){throw new IOException("Invalid A2A response");}
    }
}
