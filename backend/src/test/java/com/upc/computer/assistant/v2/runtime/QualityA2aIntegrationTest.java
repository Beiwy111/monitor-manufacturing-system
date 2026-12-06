package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.junit.jupiter.api.Assertions.*;

/** Real runtime HTTP -> A2A HTTP -> Dify HTTP adapter -> runtime HTTP callbacks.
 * Only the external model and business database are fixtures. */
class QualityA2aIntegrationTest {
    final ObjectMapper json=new ObjectMapper();
    final HttpClient http=HttpClient.newHttpClient();
    final Map<String,String> keys=new LinkedHashMap<>();
    QualityA2aIntegrationTest(){
        for(String role:List.of("BOOTSTRAP","SUP","ORDER","SUPPLY","PRODUCTION","QUALITY","EQUIPMENT","AFTERSALES"))
            keys.put("MES_AGENT_"+role+"_KEY",role+"_"+"x".repeat(40));
        keys.put("MES_AGENT_ALLOWED_ORDER_IDS","1");
    }
    HttpResponse<String> call(int port,String role,String path,Map<String,Object> body)throws Exception{
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(12))
            .header("Authorization","Bearer "+keys.get("MES_AGENT_"+role+"_KEY")).header("Content-Type","application/json");
        if(body==null)request.GET();else request.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        return http.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void completesBothExpertStagesThroughActualHttpAndPreservesInitialReceipt()throws Exception{
        var fixture=new QualityFollowupRuntimeTest();
        try(var natural=fixture.runtime(AssistantReadPolicy.admin());
            var runtime=new Stage5RuntimeServer(keys,Clock.systemUTC(),op->Map.of(),natural,0)){
            runtime.start();
            var roles=new CopyOnWriteArrayList<String>();var taskRefs=new CopyOnWriteArrayList<String>();
            var dify=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            dify.createContext("/v1/workflows/run",exchange->{
                try(exchange){
                    try{
                        var inputs=json.readTree(exchange.getRequestBody()).path("inputs");
                        String role=exchange.getRequestHeaders().getFirst("Authorization").equals("Bearer equipment-app")?"EQUIPMENT":"QUALITY";
                        String run=inputs.path("run_ref").asText(),task=inputs.path("task_ref").asText();
                        roles.add(role);taskRefs.add(task);
                        String prefix="/stage5/runs/"+run+"/tasks/"+role;
                        var begin=call(runtime.port(),role,prefix+"/begin",Map.of("taskRef",task));
                        assertEquals(200,begin.statusCode(),begin.body());
                        JsonNode context=json.readTree(begin.body());
                        assertEquals(role.equals("QUALITY")?"QUALITY_REVIEW":"EQUIPMENT_ASSIST",context.path("stage").asText());
                        if(role.equals("QUALITY")){
                            var research=call(runtime.port(),role,prefix+"/research",Map.of("taskRef",task));
                            assertEquals(200,research.statusCode());
                            context=json.readTree(research.body());
                            assertEquals("设备协查完成",context.at("/equipmentAnalysis/summary").asText());
                            assertFalse(context.path("collaborationEvidence").isEmpty());
                        }
                        String ref=context.path("evidence").get(context.path("evidence").size()-1).path("queryRef").asText();
                        String summary=json.writeValueAsString(Map.of("summary",role.equals("QUALITY")?"已结合设备证据复核":"设备协查完成",
                            "findings",List.of(Map.of("text","已核对关联设备，异常与因果关系仍须区分","evidenceRefs",List.of(ref))),
                            "hypotheses",List.of(),"actions",List.of(),"missing",List.of()));
                        var completed=call(runtime.port(),role,prefix+"/complete",Map.of("taskRef",task,"summary",summary));
                        assertEquals(200,completed.statusCode(),completed.body());
                        byte[] response=json.writeValueAsBytes(Map.of("data",Map.of("status","succeeded","outputs",Map.of("result",completed.body()))));
                        exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);
                    }catch(Throwable failure){
                        byte[] error=failure.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(500,error.length);exchange.getResponseBody().write(error);
                    }
                }
            });
            dify.start();
            try(var a2a=new A2aAgentServer(0,"integration-token",new DifyExpertInvoker(
                    URI.create("http://127.0.0.1:"+dify.getAddress().getPort()+"/v1"),"quality-app","equipment-app",Duration.ofSeconds(10)))){
                a2a.start();
                var client=new A2aAgentClient(URI.create("http://127.0.0.1:"+a2a.port()),"integration-token",Duration.ofSeconds(5),Duration.ofSeconds(15),Duration.ofMillis(20));
                natural.configureQualityCollaboration(client::execute);
                String run=fixture.prepare(natural,true),prefix="/stage5/runs/"+run;
                JsonNode initial=json.valueToTree(natural.observe(run)).path("tasks").get(0);
                assertEquals(403,call(runtime.port(),"QUALITY",prefix+"/quality-followup/start",Map.of()).statusCode());
                assertEquals(200,call(runtime.port(),"SUP",prefix+"/quality-followup/start",Map.of()).statusCode());
                assertEquals(200,call(runtime.port(),"SUP",prefix+"/quality-followup/start",Map.of()).statusCode());
                long deadline=System.nanoTime()+Duration.ofSeconds(20).toNanos();JsonNode state;
                do{var observed=call(runtime.port(),"SUP",prefix+"/quality-followup/observe",null);assertEquals(200,observed.statusCode());state=json.readTree(observed.body());}
                while(!state.path("terminal").asBoolean()&&System.nanoTime()<deadline);
                assertEquals("COMPLETED",state.path("state").asText(),state.toString());
                assertEquals(List.of("EQUIPMENT","QUALITY"),roles);
                assertEquals(2,new HashSet<>(taskRefs).size());
                var result=json.valueToTree(natural.finalizeRun(run));
                assertEquals("已结合设备证据复核",result.at("/analyses/0/summary").asText());
                assertEquals("初步核查",result.at("/qualityInitialAnalysis/summary").asText());
                assertEquals(3,result.path("resultRefs").size());
                assertEquals(2,result.path("queryRefs").size());
                assertEquals(initial,json.valueToTree(natural.observe(run)).path("tasks").get(0));
                assertFalse(result.at("/facts/quality_equipment_assist/equipmentRows").isEmpty());
            }finally{dify.stop(0);}
        }
    }
}
