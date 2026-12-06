package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class QualityFollowupServiceTest {
    final ObjectMapper json=new ObjectMapper();
    final String run=UUID.randomUUID().toString();
    Map<String,Object> initial() {
        return new LinkedHashMap<>(Map.of("runRef",run,"agentId","QUALITY","taskId","initial-task","resultRef","initial-result",
            "sourceMode","LOCAL_READONLY_PREVIEW","queryMode","NATURAL","analysis",Map.of("summary","initial"),
            "evidence",List.of(Map.of("queryRef","q-initial","data",Map.of("inspection",List.of(Map.of("inspection_id",7)))))));
    }
    QualityFollowupService.Host host(List<String> events) {
        return new QualityFollowupService.Host() {
            public void verify(String ref){if(!run.equals(ref))throw new IllegalArgumentException("Foreign run");}
            public Map<String,Object> equipmentEvidence(String ref){return Map.of("inspection",List.of(Map.of("inspection_id",7)),"equipmentRows",List.of(Map.of("equipment_id",3)));}
            public void event(String ref,String role,String taskRef,String stage,String kind,String status,String detail){events.add(role+":"+kind);}
        };
    }
    String analysis(String ref) throws Exception {
        return json.writeValueAsString(Map.of("summary","updated analysis","findings",List.of(Map.of("text","record found","evidenceRefs",List.of(ref))),
            "hypotheses",List.of(),"actions",List.of(),"missing",List.of()));
    }
    @Test void runsEquipmentThenReviewPreservingInitialReceiptAndIssuedReferences() throws Exception {
        var events=new CopyOnWriteArrayList<String>();var calls=new CopyOnWriteArrayList<String>();
        try(var service=new QualityFollowupService(Clock.systemUTC(),Duration.ofSeconds(10),host(events))) {
            service.configure((role,payload,cancelled)->{
                calls.add(role);String task=(String)payload.get("taskRef");
                var context=service.begin(run,role,task);
                String q=json.valueToTree(context).at("/evidence/0/queryRef").asText();
                if(role.equals("QUALITY")) {
                    assertEquals("initial",json.valueToTree(context).at("/initialAnalysis/summary").asText());
                    q=json.valueToTree(context).at("/collaborationEvidence/0/queryRef").asText();
                    assertFalse(q.isBlank());
                    var recursive=new LinkedHashMap<String,Object>(json.readValue(analysis(q),Map.class));
                    recursive.put("schemaVersion","2");recursive.put("collaborationRequests",List.of(Map.of("targetRole","EQUIPMENT","purpose","CHECK_RELATED_EQUIPMENT","reason","again","evidenceRefs",List.of(q))));
                    assertThrows(RuntimeException.class,()->service.complete(run,role,task,json.writeValueAsString(recursive)));
                }
                return service.complete(run,role,task,analysis(q));
            });
            service.start(run,initial(),"check equipment");
            awaitTerminal(service);
            assertEquals("COMPLETED",service.observe(run).get("state"));
            assertEquals(List.of("EQUIPMENT","QUALITY"),calls);
            assertEquals("initial-result",service.initial(run).get("resultRef"));
            assertNotEquals("initial-result",service.review(run).get("resultRef"));
            assertEquals(2,service.tasks(run).size());
            service.start(run,initial(),"check equipment");assertEquals(2,calls.size());
            assertTrue(service.unchanged(run));
        }
    }
    @Test void cancellationRejectsLateCompletionAndDoesNotLaunchReview() throws Exception {
        var begun=new CountDownLatch(1);var release=new CountDownLatch(1);var taskRef=new AtomicReference<String>();
        try(var service=new QualityFollowupService(Clock.systemUTC(),Duration.ofSeconds(10),host(new CopyOnWriteArrayList<>()))) {
            service.configure((role,payload,cancelled)->{taskRef.set((String)payload.get("taskRef"));service.begin(run,role,taskRef.get());begun.countDown();release.await();return Map.of();});
            service.start(run,initial(),"check");assertTrue(begun.await(3,TimeUnit.SECONDS));
            service.stop(run,"CANCELLED");release.countDown();
            assertEquals("CANCELLED",service.observe(run).get("state"));
            assertThrows(RuntimeException.class,()->service.complete(run,"EQUIPMENT",taskRef.get(),analysis("q-initial")));
            assertNull(service.review(run));
        } finally {release.countDown();}
    }
    @Test void transportOutputCannotForgeARegisteredReceipt() throws Exception {
        try(var service=new QualityFollowupService(Clock.systemUTC(),Duration.ofSeconds(10),host(new CopyOnWriteArrayList<>()))) {
            service.configure((role,payload,cancelled)->Map.of("resultRef","forged"));
            service.start(run,initial(),"check");awaitTerminal(service);
            assertEquals("FAILED",service.observe(run).get("state"));assertNull(service.review(run));
        }
    }
    @Test void wrongRoleAndForeignRunCannotReadTaskAndPrematureReviewIsImpossible() throws Exception {
        var begun=new CountDownLatch(1);var release=new CountDownLatch(1);var taskRef=new AtomicReference<String>();
        try(var service=new QualityFollowupService(Clock.systemUTC(),Duration.ofSeconds(10),host(new CopyOnWriteArrayList<>()))) {
            service.configure((role,payload,cancelled)->{taskRef.set((String)payload.get("taskRef"));begun.countDown();release.await();return Map.of();});
            service.start(run,initial(),"check");assertTrue(begun.await(3,TimeUnit.SECONDS));
            assertThrows(RuntimeException.class,()->service.begin(run,"QUALITY",taskRef.get()));
            assertThrows(RuntimeException.class,()->service.begin(UUID.randomUUID().toString(),"EQUIPMENT",taskRef.get()));
            assertThrows(RuntimeException.class,()->service.complete(run,"EQUIPMENT",taskRef.get(),analysis("q-initial")));
        } finally {release.countDown();}
    }
    @Test void deadlineTerminatesSessionAndRejectsLateReceipt() throws Exception {
        var now=new AtomicReference<>(Instant.parse("2026-11-28T00:00:00Z"));
        Clock clock=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}public Instant instant(){return now.get();}};
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var taskRef=new AtomicReference<String>();
        var cancelled=new AtomicReference<java.util.function.BooleanSupplier>();
        try(var service=new QualityFollowupService(clock,Duration.ofSeconds(10),host(new CopyOnWriteArrayList<>()))) {
            service.configure((role,payload,stop)->{taskRef.set((String)payload.get("taskRef"));cancelled.set(stop);service.begin(run,role,taskRef.get());entered.countDown();release.await();return Map.of();});
            service.start(run,initial(),"check");assertTrue(entered.await(3,TimeUnit.SECONDS));
            now.set(now.get().plusSeconds(11));
            assertEquals("TIMED_OUT",service.observe(run).get("state"));assertTrue(cancelled.get().getAsBoolean());
            assertThrows(RuntimeException.class,()->service.complete(run,"EQUIPMENT",taskRef.get(),analysis("q-initial")));
            release.countDown();assertNull(service.review(run));
            assertEquals("TIMED_OUT",service.stop(run,"CANCELLED").get("state"));
        } finally {release.countDown();}
    }
    void awaitTerminal(QualityFollowupService service) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!Boolean.TRUE.equals(service.observe(run).get("terminal"))&&System.nanoTime()<end)Thread.sleep(10);
        assertTrue(Boolean.TRUE.equals(service.observe(run).get("terminal")));
    }
}
