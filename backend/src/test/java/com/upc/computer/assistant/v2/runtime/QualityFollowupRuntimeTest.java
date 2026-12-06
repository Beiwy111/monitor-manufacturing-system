package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QualityFollowupRuntimeTest {
    final ObjectMapper json=new ObjectMapper();
    final NaturalBusinessReadMapper mapper=mock(NaturalBusinessReadMapper.class);
    final Clock clock=Clock.systemUTC();
    NaturalLanguageRuntime runtime(AssistantReadPolicy policy) {
        return runtime(policy,null);
    }
    NaturalLanguageRuntime runtime(AssistantReadPolicy policy,NaturalLanguageRuntime.Research research) {
        when(mapper.traceInspection("QI202611001")).thenReturn(Map.of("inspection_id",71,"inspection_no","QI202611001","sample_quantity",10,"qualified_quantity",9,"unqualified_quantity",1,"inspection_result","UNQUALIFIED","inspection_status","FAILED"));
        when(mapper.traceEquipment(71)).thenReturn(List.of(Map.of("equipment_id",3,"equipment_code","EQ3","link_basis","检验单直接报工设备")));
        NaturalLanguageRuntime.Access access=(owner,op)->op.apply(new NaturalLanguageRuntime.Data(mapper,null,policy));
        return research==null?new NaturalLanguageRuntime(clock,access):new NaturalLanguageRuntime(clock,access,research);
    }
    String prepare(NaturalLanguageRuntime runtime,boolean request) throws Exception {
        return prepare(runtime,request,false);
    }
    String prepare(NaturalLanguageRuntime runtime,boolean request,boolean research) throws Exception {
        String run=(String)runtime.create(json.valueToTree(Map.of("query","分析检验单 QI202611001 的质量异常原因","ownerUserId","42"))).get("runRef");
        runtime.plan(run,json.readTree("{\"action\":\"QUERY\",\"intents\":[\"INSPECTION_TRACE\"],\"orderPk\":null,\"orderNo\":null,\"keyword\":\"QI202611001\",\"period\":\"CURRENT\",\"question\":\"\"}"));
        var context=runtime.begin(run,"QUALITY");
        if(research)context=runtime.research(run,"QUALITY");
        String ref=json.valueToTree(context).at("/evidence/0/queryRef").asText();
        var analysis=new LinkedHashMap<String,Object>(Map.of("summary","初步核查","findings",List.of(Map.of("text","检验存在不合格记录","evidenceRefs",List.of(ref))),"hypotheses",List.of(),"actions",List.of(),"missing",List.of("需要设备专家核对关联记录")));
        if(request){analysis.put("schemaVersion","2");analysis.put("collaborationRequests",List.of(Map.of("targetRole","EQUIPMENT","purpose","CHECK_RELATED_EQUIPMENT","reason","核对设备异常线索","evidenceRefs",List.of(ref))));}
        runtime.complete(run,"QUALITY",json.valueToTree(Map.of("summary",json.writeValueAsString(analysis))));
        return run;
    }
    @Test void legacyAnalysisSkipsAndUnconfiguredRequestRetainsOriginalEvidence() throws Exception {
        try(var runtime=runtime(AssistantReadPolicy.admin())) {
            String legacy=prepare(runtime,false);
            assertEquals("SKIPPED",runtime.qualityFollowupStart(legacy).get("state"));
            assertEquals("EVIDENCE_READY",runtime.finalizeRun(legacy).get("verdict"));
            String requested=prepare(runtime,true);
            assertEquals("NOT_CONFIGURED",runtime.qualityFollowupStart(requested).get("state"));
            var result=json.valueToTree(runtime.finalizeRun(requested));
            assertEquals("INSUFFICIENT_EVIDENCE",result.path("verdict").asText());
            assertFalse(result.at("/facts/inspection_trace").isMissingNode());
            assertEquals("NOT_CONFIGURED",result.at("/qualityCollaboration/state").asText());
        }
    }
    @Test void activeFollowupBlocksFinalizeAndPreservesFirstQualityReceipt() throws Exception {
        try(var runtime=runtime(AssistantReadPolicy.admin())) {
            var gate=new CountDownLatch(1);var entered=new CountDownLatch(1);
            runtime.configureQualityCollaboration((role,payload,cancelled)->{
                String run=(String)payload.get("runRef"),task=(String)payload.get("taskRef");
                var packet=runtime.begin(run,role,task);entered.countDown();gate.await(5,TimeUnit.SECONDS);
                String ref=json.valueToTree(packet).at("/evidence/0/queryRef").asText();
                String analysis=json.writeValueAsString(Map.of("summary","复核分析","findings",List.of(Map.of("text","已核对证据","evidenceRefs",List.of(ref))),"hypotheses",List.of(),"actions",List.of(),"missing",List.of()));
                return runtime.complete(run,role,task,json.valueToTree(Map.of("summary",analysis)));
            });
            String run=prepare(runtime,true);
            var first=json.valueToTree(runtime.observe(run)).at("/tasks/0/summary").asText();
            runtime.qualityFollowupStart(run);assertTrue(entered.await(5,TimeUnit.SECONDS));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,()->runtime.finalizeRun(run));
            gate.countDown();
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(!Boolean.TRUE.equals(runtime.qualityFollowupObserve(run).get("terminal"))&&System.nanoTime()<end)Thread.sleep(10);
            assertEquals("COMPLETED",runtime.qualityFollowupObserve(run).get("state"));
            var result=json.valueToTree(runtime.finalizeRun(run));
            assertEquals("COMPLETED",result.at("/qualityCollaboration/state").asText());
            assertEquals(first,json.valueToTree(runtime.observe(run)).at("/tasks/0/summary").asText());
            assertEquals("复核分析",result.at("/analyses/0/summary").asText());
            verify(mapper,never()).rows(eq("EQUIPMENT"),any(),any(),any(),any());
        }
    }
    @Test void missingEquipmentPermissionBlocksCollaborationWithoutReadingDevices() throws Exception {
        try(var runtime=runtime(AssistantReadPolicy.of(42,"QC",null,List.of("quality:records")))) {
            String run=prepare(runtime,true);
            assertEquals("BLOCKED",runtime.qualityFollowupStart(run).get("state"));
            verify(mapper,never()).traceEquipment(anyLong());
        }
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void changedEquipmentInvalidatesBothInitialAndReviewConclusions(boolean removed) throws Exception {
        try(var runtime=runtime(AssistantReadPolicy.admin())) {
            runtime.configureQualityCollaboration((role,payload,cancelled)->{
                String run=(String)payload.get("runRef"),task=(String)payload.get("taskRef");
                var context=runtime.begin(run,role,task);
                String ref=json.valueToTree(context).at("/evidence/0/queryRef").asText();
                String analysis=json.writeValueAsString(Map.of("summary","协查完成","findings",List.of(Map.of("text","核查结果","evidenceRefs",List.of(ref))),"hypotheses",List.of(),"actions",List.of(),"missing",List.of()));
                return runtime.complete(run,role,task,json.valueToTree(Map.of("summary",analysis)));
            });
            String run=prepare(runtime,true);runtime.qualityFollowupStart(run);
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(!Boolean.TRUE.equals(runtime.qualityFollowupObserve(run).get("terminal"))&&System.nanoTime()<end)Thread.sleep(10);
            assertEquals("COMPLETED",runtime.qualityFollowupObserve(run).get("state"));
            when(mapper.traceEquipment(71)).thenReturn(removed?List.of():List.of(Map.of("equipment_id",4,"equipment_code","EQ4","link_basis","检验单直接报工设备")));
            var result=json.valueToTree(runtime.finalizeRun(run));
            assertEquals("DATA_CHANGED",result.path("verdict").asText());
            assertTrue(result.path("facts").isEmpty());assertTrue(result.path("analyses").isEmpty());
            assertTrue(result.path("queryRefs").isEmpty());assertTrue(result.path("resultRefs").isEmpty());
            var observed=json.valueToTree(runtime.observe(run));
            assertEquals("DATA_CHANGED",observed.at("/qualityCollaboration/state").asText());
            assertEquals(1,observed.path("tasks").size());
            assertTrue(observed.path("tasks").get(0).path("summary").asText().isEmpty());
            assertFalse(observed.path("qualityCollaboration").has("tasks"));
        }
    }
    @Test void failedReviewPreservesRegisteredEquipmentEvidenceAndInitialAnalysis() throws Exception {
        try(var runtime=runtime(AssistantReadPolicy.admin())) {
            runtime.configureQualityCollaboration((role,payload,cancelled)->{
                if(role.equals("QUALITY"))throw new java.io.IOException("fixture workflow failure");
                String run=(String)payload.get("runRef"),task=(String)payload.get("taskRef");
                var context=runtime.begin(run,role,task);
                String ref=json.valueToTree(context).at("/evidence/0/queryRef").asText();
                String analysis=json.writeValueAsString(Map.of("summary","设备协查完成","findings",List.of(Map.of("text","核查结果","evidenceRefs",List.of(ref))),"hypotheses",List.of(),"actions",List.of(),"missing",List.of()));
                return runtime.complete(run,role,task,json.valueToTree(Map.of("summary",analysis)));
            });
            String run=prepare(runtime,true);runtime.qualityFollowupStart(run);
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(!Boolean.TRUE.equals(runtime.qualityFollowupObserve(run).get("terminal"))&&System.nanoTime()<end)Thread.sleep(10);
            assertEquals("FAILED",runtime.qualityFollowupObserve(run).get("state"));
            var result=json.valueToTree(runtime.finalizeRun(run));
            assertEquals("INSUFFICIENT_EVIDENCE",result.path("verdict").asText());
            assertEquals("初步核查",result.at("/analyses/0/summary").asText());
            assertFalse(result.at("/facts/quality_equipment_assist/equipmentRows").isEmpty());
            assertEquals(2,result.path("resultRefs").size());
        }
    }
    @Test void invalidatedUploadScrubsInitialAndFollowupAnalysisFromSubsequentReads() throws Exception {
        var current=new java.util.concurrent.atomic.AtomicBoolean(true);
        var research=new NaturalLanguageRuntime.Research(){
            public Map<String,Object> retrieve(String role,List<Map<String,Object>> evidence){return Map.of("status","NO_MATCHES","hits",List.of());}
            public Map<String,Object> retrieveAuthorized(String query,boolean graph,AssistantReadPolicy policy){return Map.of("status","NO_MATCHES","hits",List.of());}
            public boolean validateUploads(Map<String,Object> bundle,AssistantReadPolicy policy){return current.get();}
        };
        try(var runtime=runtime(AssistantReadPolicy.admin(),research)){
            runtime.configureQualityCollaboration((role,payload,cancelled)->{
                String run=(String)payload.get("runRef"),task=(String)payload.get("taskRef");
                var context=runtime.begin(run,role,task);
                String ref=json.valueToTree(context).at("/evidence/0/queryRef").asText();
                String analysis=json.writeValueAsString(Map.of("summary","复核分析","findings",List.of(Map.of("text","已核对证据","evidenceRefs",List.of(ref))),"hypotheses",List.of(),"actions",List.of(),"missing",List.of()));
                return runtime.complete(run,role,task,json.valueToTree(Map.of("summary",analysis)));
            });
            String run=prepare(runtime,true,true);runtime.qualityFollowupStart(run);
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(!Boolean.TRUE.equals(runtime.qualityFollowupObserve(run).get("terminal"))&&System.nanoTime()<end)Thread.sleep(10);
            assertEquals("COMPLETED",runtime.qualityFollowupObserve(run).get("state"));
            assertTrue(runtime.finalizeRun(run).containsKey("qualityInitialAnalysis"));
            current.set(false);
            var result=json.valueToTree(runtime.finalizeRun(run));
            assertEquals("DATA_CHANGED",result.path("verdict").asText());
            assertFalse(result.has("qualityInitialAnalysis"));
            assertEquals("DATA_CHANGED",result.at("/qualityCollaboration/state").asText());
            assertFalse(result.path("qualityCollaboration").has("tasks"));
            assertEquals(1,json.valueToTree(runtime.observe(run)).path("tasks").size());
            assertEquals("DATA_CHANGED",runtime.qualityFollowupObserve(run).get("state"));
            assertEquals("DATA_CHANGED",runtime.qualityFollowupStart(run).get("state"));
        }
    }
}
