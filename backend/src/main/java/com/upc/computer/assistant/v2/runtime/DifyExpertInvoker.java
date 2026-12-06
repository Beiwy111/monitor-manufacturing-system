package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/** Server-side adapter. Calls only configured expert workflow apps; business scope is a registered task. */
public final class DifyExpertInvoker implements A2aAgentServer.Executor {
    private static final ObjectMapper JSON=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final URI base;private final Map<String,String> keys;private final Duration timeout;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    public DifyExpertInvoker(URI base,String qualityKey,String equipmentKey,Duration timeout){
        if(base==null||!Set.of("http","https").contains(base.getScheme())||base.getUserInfo()!=null||base.getQuery()!=null||base.getFragment()!=null||qualityKey==null||qualityKey.isBlank()||equipmentKey==null||equipmentKey.isBlank())throw new IllegalArgumentException("Invalid expert configuration");
        this.base=base;this.keys=Map.of("QUALITY",qualityKey,"EQUIPMENT",equipmentKey);this.timeout=timeout;
    }
    @Override public Map<String,Object> execute(String role,Map<String,Object> payload)throws Exception{
        if(!keys.containsKey(role)||!payload.keySet().equals(Set.of("runRef","taskRef","taskGoal")))throw new IOException("Invalid expert task");
        var request=Map.of("inputs",Map.of("run_ref",payload.get("runRef"),"task_ref",payload.get("taskRef"),"task_goal",payload.get("taskGoal")),"response_mode","blocking","user","quality-collaboration-"+payload.get("runRef"));
        var httpRequest=HttpRequest.newBuilder(URI.create(base.toString().replaceAll("/$","")+"/workflows/run")).timeout(timeout).header("Authorization","Bearer "+keys.get(role)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(request))).build();
        var response=http.send(httpRequest,HttpResponse.BodyHandlers.ofByteArray());
        if(response.statusCode()!=200||response.body().length>1_100_000)throw new IOException("Expert workflow request failed");
        try{
            JsonNode body=JSON.readTree(response.body());if(!"succeeded".equals(body.at("/data/status").asText()))throw new IOException();
            JsonNode result=JSON.readTree(body.at("/data/outputs/result").asText());
            if(result==null||!result.isObject()||!Objects.equals(payload.get("runRef"),result.path("runRef").asText())||!Objects.equals(payload.get("taskRef"),result.path("taskRef").asText())||!role.equals(result.path("agentId").asText())||result.path("resultRef").asText().isBlank())throw new IOException();
            return JSON.convertValue(result,Map.class);
        }catch(IOException|RuntimeException invalid){throw new IOException("Invalid expert workflow result");}
    }
}
