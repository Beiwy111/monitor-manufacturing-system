package com.upc.computer.assistant.v2.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** One bounded equipment assistance and quality review. Initial role receipts remain immutable. */
public final class QualityFollowupService implements AutoCloseable {
    @FunctionalInterface public interface Transport {
        Map<String,Object> execute(String role,Map<String,Object> payload,BooleanSupplier cancelled) throws Exception;
    }
    public interface Host {
        void verify(String runRef);
        Map<String,Object> equipmentEvidence(String runRef);
        void event(String runRef,String role,String taskRef,String stage,String kind,String status,String detail);
    }
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final String SOURCE="LOCAL_READONLY_PREVIEW";
    private static final Set<String> ACTIVE=Set.of("EQUIPMENT_RUNNING","QUALITY_REVIEW_RUNNING");
    private final Clock clock;private final Duration budget;private final Host host;
    private final Map<String,Session> sessions=new ConcurrentHashMap<>();
    private final ExecutorService workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(16),r->{var t=new Thread(r,"quality-a2a");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    private volatile Transport transport;
    public QualityFollowupService(Clock clock,Duration budget,Host host){this.clock=clock;this.budget=budget;this.host=host;}
    public void configure(Transport transport){this.transport=Objects.requireNonNull(transport);}
    public boolean configured(){return transport!=null;}
    public boolean exists(String ref){return sessions.containsKey(ref);}
    public Map<String,Object> skip(String ref,String state,String reason){
        Session s=new Session(ref,Map.of(),reason,clock.instant());s.state=state;s.reason=reason;
        sessions.putIfAbsent(ref,s);return observe(ref);
    }
    public Map<String,Object> start(String ref,Map<String,Object> initial,String goal){
        host.verify(ref);
        if(!configured())return skip(ref,"NOT_CONFIGURED","A2A 协作服务未配置，保留质量初查结果。");
        Session s=new Session(ref,copy(initial),goal,clock.instant().plus(budget));
        if(sessions.putIfAbsent(ref,s)!=null)return observe(ref);
        try{s.future=workers.submit(()->execute(s));}
        catch(RejectedExecutionException busy){finish(s,"FAILED","协作服务繁忙，保留初查结果。");}
        return observe(ref);
    }
    private void execute(Session s){
        try {
            executeStage(s,"EQUIPMENT","EQUIPMENT_ASSIST");
            synchronized(s){ensureActive(s);s.state="QUALITY_REVIEW_RUNNING";}
            executeStage(s,"QUALITY","QUALITY_REVIEW");
            finish(s,"COMPLETED","设备协查和质量复核已完成；原因假设仍需验证。");
        } catch(Exception failure){finish(s,Thread.currentThread().isInterrupted()?"CANCELLED":"FAILED","协作未完成，已保留取得的事实与初查结果。");}
    }
    private void executeStage(Session s,String role,String stage) throws Exception {
        host.verify(s.ref);
        Work task=new Work(role,stage,UUID.randomUUID().toString());
        synchronized(s){ensureActive(s);s.tasks.put(task.ref,task);}
        host.event(s.ref,role,task.ref,stage,"AGENT_STARTED","RUNNING",stage.equals("QUALITY_REVIEW")?"质量专家接收设备证据进行复核":"通过 A2A 派发设备协查");
        Map<String,Object> result=transport.execute(role,Map.of("runRef",s.ref,"taskRef",task.ref,"taskGoal",s.goal),()->!active(s));
        host.verify(s.ref);
        synchronized(s){ensureActive(s);if(task.receipt==null||!Objects.equals(task.receipt.get("resultRef"),result.get("resultRef")))throw fail("UNREGISTERED_A2A_RESULT");}
        host.event(s.ref,role,task.ref,stage,"AGENT_COMPLETED","COMPLETED",stage.equals("QUALITY_REVIEW")?"质量复核结果已登记":"设备证据已登记并交回质量专家");
    }
    public Map<String,Object> begin(String ref,String role,String taskRef){
        host.verify(ref);Session s=session(ref);Work task;
        synchronized(s){ensureActive(s);task=task(s,role,taskRef);if(task.context!=null)return copy(task.context);if(task.reading)throw fail("TASK_READING");task.reading=true;}
        try {
            Map<String,Object> context=new LinkedHashMap<>(s.initial);
            for(String key:List.of("resultRef","analysis","modelCommentary","completedAt"))context.remove(key);
            context.putAll(Map.of("runRef",ref,"taskRef",taskRef,"taskId",taskRef,"agentId",role,"stage",task.stage,"sourceMode",SOURCE,"status","PARTIAL","queryMode","NATURAL","startedAt",clock.instant().toString()));
            context.put("initialAnalysis",s.initial.getOrDefault("analysis",Map.of()));
            if(role.equals("EQUIPMENT")) {
                var facts=host.equipmentEvidence(ref);
                var envelope=Map.<String,Object>of("queryRef",UUID.randomUUID().toString(),"kind","QUALITY_EQUIPMENT_ASSIST","data",facts,"status","PARTIAL","observedAt",clock.instant().toString(),"missing",facts.getOrDefault("missing",List.of()));
                context.put("evidence",List.of(envelope));
                for(String key:List.of("knowledgeEvidence","experienceEvidence","approvedSopEvidence","upstreamFindings"))context.remove(key);
            } else {
                synchronized(s){
                    Work equipment=find(s,"EQUIPMENT");if(equipment==null||equipment.receipt==null)throw fail("DEPENDENCY_INCOMPLETE");
                    var extra=equipment.context.get("evidence");context.put("collaborationEvidence",extra);
                    var evidence=new ArrayList<Map<String,Object>>(maps(context.get("evidence")));evidence.addAll(maps(extra));context.put("evidence",evidence);
                    context.put("upstreamResultRefs",List.of(equipment.receipt.get("resultRef")));
                    context.put("equipmentAnalysis",equipment.receipt.get("analysis"));
                }
            }
            host.verify(ref);
            synchronized(s){ensureActive(s);task.context=copy(context);task.reading=false;return copy(task.context);}
        }catch(RuntimeException failure){synchronized(s){task.reading=false;}throw failure;}
    }
    public Map<String,Object> complete(String ref,String role,String taskRef,String summary){
        host.verify(ref);Session s=session(ref);
        synchronized(s){
            ensureActive(s);Work task=task(s,role,taskRef);
            if(task.context==null||task.reading)throw fail("TASK_NOT_BEGUN");
            if(task.receipt!=null){if(!summary.equals(task.summary))throw fail("RESULT_CONFLICT");return copy(task.receipt);}
            if(summary==null||summary.isBlank()||summary.length()>6000)throw fail("INVALID_ANALYSIS");
            Set<String> business=new HashSet<>(),knowledge=new HashSet<>();
            for(var e:maps(task.context.get("evidence")))if(e.get("queryRef") instanceof String q)business.add(q);
            for(String field:List.of("knowledgeEvidence","approvedSopEvidence","experienceEvidence")){
                Object bundle=task.context.get(field);if(bundle instanceof Map<?,?> map)for(var hit:maps(map.get("hits")))if(hit.get("evidence_ref") instanceof String q)knowledge.add(q);
            }
            var analysis=GroundedAnalysis.parse(role,summary,business,knowledge);
            if(!"VALIDATED_REFERENCES".equals(analysis.get("status"))||!maps(analysis.get("collaborationRequests")).isEmpty())throw fail("INVALID_REVIEW_ANALYSIS");
            task.summary=summary;var receipt=new LinkedHashMap<>(task.context);
            receipt.putAll(Map.of("resultRef",UUID.randomUUID().toString(),"analysis",analysis,"modelCommentary",analysis.get("summary"),"commentaryTrust","UNTRUSTED_MODEL_COMMENTARY","completedAt",clock.instant().toString()));
            task.receipt=receipt;return copy(receipt);
        }
    }
    public Map<String,Object> observe(String ref){
        Session s=sessions.get(ref);if(s==null)return Map.of("runRef",ref,"sourceMode",SOURCE,"state","NOT_STARTED","terminal",true);
        synchronized(s){expire(s);return Map.of("runRef",ref,"sourceMode",SOURCE,"collaborationId",s.id,"state",s.state,"terminal",!ACTIVE.contains(s.state),"reason",s.reason,"tasks",tasksLocked(s));}
    }
    public boolean pending(String ref){Session s=sessions.get(ref);return s!=null&&active(s);}
    public Map<String,Object> stop(String ref,String state){
        if(!Set.of("CANCELLED","TIMED_OUT").contains(state))throw new IllegalArgumentException("Invalid stop state");
        Session s=sessions.get(ref);if(s!=null){finish(s,state,state.equals("TIMED_OUT")?"协作等待超时，保留已取得证据。":"协作已取消。");if(s.future!=null)s.future.cancel(true);}return observe(ref);
    }
    public List<Map<String,Object>> tasks(String ref){Session s=sessions.get(ref);if(s==null)return List.of();synchronized(s){return tasksLocked(s);}}
    private List<Map<String,Object>> tasksLocked(Session s){
        var out=new ArrayList<Map<String,Object>>();for(Work t:s.tasks.values()){
            var row=new LinkedHashMap<String,Object>(Map.of("agentId",t.role,"taskId",t.ref,"taskRef",t.ref,"stage",t.stage,"status",t.receipt!=null?"COMPLETED":ACTIVE.contains(s.state)?"RUNNING":s.state));
            if(t.receipt!=null){row.put("summary",t.receipt.get("modelCommentary"));row.put("resultRef",t.receipt.get("resultRef"));row.put("completedAt",t.receipt.get("completedAt"));}
            out.add(row);
        }return out;
    }
    public Map<String,Object> initial(String ref){Session s=sessions.get(ref);return s==null?null:copy(s.initial);}
    public Map<String,Object> review(String ref){Session s=sessions.get(ref);if(s==null)return null;synchronized(s){Work t=find(s,"QUALITY");return "COMPLETED".equals(s.state)&&t!=null&&t.receipt!=null?copy(t.receipt):null;}}
    public Map<String,Object> equipment(String ref){Session s=sessions.get(ref);if(s==null)return null;synchronized(s){Work t=find(s,"EQUIPMENT");return t==null||t.receipt==null?null:copy(t.receipt);}}
    public boolean unchanged(String ref){
        Map<String,Object> e=equipment(ref);if(e==null)return true;
        try{return Objects.equals(maps(e.get("evidence")).get(0).get("data"),copy(host.equipmentEvidence(ref)));}
        catch(QualityEquipmentEvidence.Unavailable removed){return false;}
    }
    public void retain(Set<String> runs){for(String ref:sessions.keySet())if(!runs.contains(ref)){stop(ref,"CANCELLED");sessions.remove(ref);}}
    private Session session(String ref){Session s=sessions.get(ref);if(s==null)throw fail("TASK_NOT_FOUND");return s;}
    private static Work task(Session s,String role,String ref){Work t=s.tasks.get(ref);if(t==null||!t.role.equals(role))throw fail("TASK_SCOPE_MISMATCH");return t;}
    private static Work find(Session s,String role){return s.tasks.values().stream().filter(t->t.role.equals(role)).findFirst().orElse(null);}
    private boolean active(Session s){synchronized(s){expire(s);return ACTIVE.contains(s.state);}}
    private void expire(Session s){if(ACTIVE.contains(s.state)&&!s.deadline.isAfter(clock.instant())){s.state="TIMED_OUT";s.reason="协作已超时，保留初查结果。";}}
    private void ensureActive(Session s){expire(s);if(!ACTIVE.contains(s.state))throw fail("COLLABORATION_TERMINAL");}
    private void finish(Session s,String state,String reason){synchronized(s){expire(s);if(ACTIVE.contains(s.state)){s.state=state;s.reason=reason;}}}
    @SuppressWarnings("unchecked") private static Map<String,Object> copy(Map<String,Object> value){return JSON.convertValue(value,LinkedHashMap.class);}
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> maps(Object value){return value instanceof List<?> list?(List<Map<String,Object>>)list:List.of();}
    private static ResponseStatusException fail(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
    @Override public void close(){for(String ref:sessions.keySet())stop(ref,"CANCELLED");workers.shutdownNow();}
    private static final class Session {
        final String id=UUID.randomUUID().toString(),ref,goal;final Instant deadline;final Map<String,Object> initial;
        final Map<String,Work> tasks=new LinkedHashMap<>();String state="EQUIPMENT_RUNNING",reason="设备协查执行中。";volatile Future<?> future;
        Session(String ref,Map<String,Object> initial,String goal,Instant deadline){this.ref=ref;this.initial=initial;this.goal=goal;this.deadline=deadline;}
    }
    private static final class Work {
        final String role,stage,ref;boolean reading;String summary;Map<String,Object> context,receipt;
        Work(String role,String stage,String ref){this.role=role;this.stage=stage;this.ref=ref;}
    }
}
