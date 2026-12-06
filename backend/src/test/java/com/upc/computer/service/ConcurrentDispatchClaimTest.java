package com.upc.computer.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.MesActionRequest;
import com.upc.computer.entity.*;
import com.upc.computer.mapper.*;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Separate JDBC transactions exercise claims without using development data or scheduled simulation. */
class ConcurrentDispatchClaimTest {
    SqlSessionFactory factory;
    JdbcTemplate db;
    AtomicReference<MesRuntimeStore.MesRuntimeState> runtime;

    @BeforeEach void setup() {
        var ds = new JdbcDataSource(); ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=8000");
        db = new JdbcTemplate(ds);
        for (var entity : List.of(User.class, Equipment.class, WorkOrder.class, DispatchTask.class, ProcessStep.class, WorkReport.class, ProductionPlan.class)) {
            var columns = new ArrayList<String>();
            for (var field : entity.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                var type = field.getType();
                String sqlType = type == Long.class ? "BIGINT" : type == Integer.class ? "INT" : type == BigDecimal.class ? "DECIMAL(18,4)" : type == LocalDateTime.class ? "TIMESTAMP" : type == LocalDate.class ? "DATE" : "VARCHAR(2000)";
                columns.add(snake(field.getName()) + " " + sqlType + ((entity == WorkReport.class && field.getName().equals("reportId"))
                    || (entity == DispatchTask.class && field.getName().equals("dispatchId")) ? " AUTO_INCREMENT" : ""));
            }
            String id = entity == User.class ? "user_id" : entity == Equipment.class ? "equipment_id" : entity == WorkOrder.class ? "work_order_id" : entity == DispatchTask.class ? "dispatch_id" : entity == WorkReport.class ? "report_id" : entity == ProductionPlan.class ? "plan_id" : "step_id";
            db.execute("CREATE TABLE `" + snake(entity.getSimpleName()) + "` (" + String.join(",", columns) + ",PRIMARY KEY(" + id + "))");
        }
        db.execute("CREATE INDEX dispatch_operator ON dispatch_task(operator_id)");
        db.execute("CREATE INDEX dispatch_equipment ON dispatch_task(equipment_id)");
        db.execute("CREATE UNIQUE INDEX dispatch_number ON dispatch_task(dispatch_no)");
        db.update("INSERT INTO `user`(user_id,username,real_name,status) VALUES(1,'li_operator','李师傅',1),(2,'wu_operator','吴师傅',1)");
        db.update("INSERT INTO equipment(equipment_id,equipment_code,equipment_name,status) VALUES(1,'EQ1','主板一线','IDLE'),(2,'EQ2','主板二线','IDLE')");
        db.update("INSERT INTO production_plan(plan_id,plan_no,plan_status) VALUES(1,'PP1','EXECUTING'),(2,'PP2','EXECUTING')");
        db.update("INSERT INTO work_order(work_order_id,work_order_no,plan_id,status,planned_quantity) VALUES(1,'WO1',1,'RELEASED',10),(2,'WO2',2,'RELEASED',10)");
        db.update("INSERT INTO process_step(step_id,step_name) VALUES(1,'主板装配')");
        var config = new Configuration(new Environment("claim-tests",new JdbcTransactionFactory(),ds));
        config.setMapUnderscoreToCamelCase(true);
        for (var mapper : List.of(UserMapper.class, EquipmentMapper.class, WorkOrderMapper.class, DispatchTaskMapper.class, ProcessStepMapper.class, WorkReportMapper.class, ProductionPlanMapper.class)) config.addMapper(mapper);
        factory = new SqlSessionFactoryBuilder().build(config);
        var initial = new MesRuntimeStore.MesRuntimeState();
        initial.getExtras().put("dispatchPickReady", new HashMap<>(Map.of("items",new HashMap<>(Map.of("D1","fixture", "D2","fixture")))));
        initial.getIssueTasks().add(new HashMap<>(Map.of("workOrderId","WO1","status","已完成")));
        initial.getIssueTasks().add(new HashMap<>(Map.of("workOrderId","WO2","status","已完成")));
        runtime = new AtomicReference<>(initial);
        // Initialize mock/codec classes before timed concurrency scheduling begins.
        try(var warmup=factory.openSession(false)) {workflow(warmup,null);}
    }

    @Test void concurrentReceiptsForOneOperatorAllowOnlyOneActiveTask() throws Exception {
        tasks("ASSIGNED",1,1,1,2);
        var outcomes = race("acceptDispatch", "li_operator", "li_operator");
        assertThat(outcomes.stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
        assertThat(count("ACCEPTED")).isEqualTo(1);
        assertThat(count("ASSIGNED")).isEqualTo(1);
    }

    @Test void concurrentReceiptsForSharedEquipmentAllowOnlyOneOperatorToClaimIt() throws Exception {
        tasks("ASSIGNED",1,2,1,1);
        var outcomes = race("acceptDispatch", "li_operator", "wu_operator");
        assertThat(outcomes.stream().filter(Boolean::booleanValue).count()).isEqualTo(1);
        assertThat(count("ACCEPTED")).isEqualTo(1);
    }

    @Test void concurrentStartsRespectSharedEquipmentEvenForLegacyAcceptedRows() throws Exception {
        tasks("ACCEPTED",1,2,1,1);
        var outcomes = race("startDispatch", "li_operator", "wu_operator");
        // The invalid legacy overlap must be resolved, never turn both accepted rows into running production.
        assertThat(count("PRODUCING")).isLessThanOrEqualTo(1);
        assertThat(outcomes).doesNotContainSequence(true,true);
    }

    @Test void independentResourcesCanBothBeAccepted() throws Exception {
        tasks("ASSIGNED",1,2,1,2);
        assertThat(race("acceptDispatch","li_operator","wu_operator")).containsOnly(true).hasSize(2);
        assertThat(count("ACCEPTED")).isEqualTo(2);
    }

    @Test void agentBatchPreservesChildStateInsteadOfSavingItsInitialRuntimeAgain() throws Exception {
        db.execute("CREATE TABLE mes_core_runtime_state(state_key VARCHAR(40) PRIMARY KEY,state_version BIGINT,state_json LONGTEXT,updated_at TIMESTAMP)");
        var json=new ObjectMapper();
        var initial=runtime.get();
        initial.getExtras().put("plan:PP1",new HashMap<>(Map.of("dispatchSuggestions",List.of(
                Map.of("processStep","主板装配","equipment","主板一线","operator","li_operator","planQty",10)))));
        db.update("INSERT INTO mes_core_runtime_state VALUES('core',0,?,CURRENT_TIMESTAMP)",json.writeValueAsString(initial));
        try(var sql=factory.openSession(true)) {
            var service=workflow(sql,null);var store=new MesRuntimeStore();
            ReflectionTestUtils.setField(store,"durableRepository",new MesDurableRuntimeRepository(db,json));
            ReflectionTestUtils.setField(service,"mesRuntimeStore",store);
            var request=new MesActionRequest();request.setAction("agentBatchDispatch");request.setOperator("manager");request.setRoleKey("manager");request.setPayload(Map.of("planId","PP1"));
            assertThatCode(() -> service.execute(request)).doesNotThrowAnyException();
            assertThat(store.load().getExtras().keySet()).anyMatch(k -> k.startsWith("dispatch:"));
            assertThat(count("ASSIGNED")).isEqualTo(1);
        }
    }

    @Test void queuedAssignmentsStayQueuedUntilTheCurrentTaskFinishes() {
        tasks("ASSIGNED",1,1,1,2);
        try (var sql = factory.openSession(false)) {
            var workflow = workflow(sql,null);
            workflow.execute(request("acceptDispatch","D1","li_operator")); sql.commit();
            assertThatThrownBy(() -> workflow.execute(request("acceptDispatch","D2","li_operator"))).isInstanceOf(BusinessException.class);
            sql.rollback();
            db.update("UPDATE dispatch_task SET status='COMPLETED' WHERE dispatch_no='D1'");
            workflow.execute(request("acceptDispatch","D2","li_operator")); sql.commit();
        }
        assertThat(count("ACCEPTED")).isEqualTo(1);
        assertThat(count("COMPLETED")).isEqualTo(1);
    }

    @Test void aClosedWorkOrdersStaleDispatchDoesNotOccupyTheOperator() {
        tasks("ASSIGNED",1,1,1,2);
        db.update("UPDATE dispatch_task SET status='PRODUCING' WHERE dispatch_no='D1'");
        db.update("UPDATE work_order SET status='CLOSED' WHERE work_order_id=1");
        try (var sql = factory.openSession(false)) {workflow(sql,null).execute(request("acceptDispatch","D2","li_operator"));sql.commit();}
        assertThat(count("ACCEPTED")).isEqualTo(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"MAINTENANCE","MAINTAINING","FAULT","SCRAPPED"})
    void unavailableEquipmentCannotBeClaimed(String status) {
        tasks("ASSIGNED",1,2,1,2); db.update("UPDATE equipment SET status=? WHERE equipment_id=1",status);
        try (var sql = factory.openSession(false)) {
            assertThatThrownBy(() -> workflow(sql,null).execute(request("acceptDispatch","D1","li_operator")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("设备");sql.rollback();
        }
        assertThat(count("ASSIGNED")).isEqualTo(2);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"MAINTENANCE","MAINTAINING","FAULT","SCRAPPED"})
    void unavailableEquipmentCannotStartProduction(String status) {
        tasks("ACCEPTED",1,2,1,2);db.update("UPDATE equipment SET status=? WHERE equipment_id=1",status);
        try(var sql=factory.openSession(false)) {
            assertThatThrownBy(() -> workflow(sql,null).execute(request("startDispatch","D1","li_operator")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("设备");sql.rollback();
        }
        assertThat(count("PRODUCING")).isZero();
    }

    @Test void cannotAcceptAStaleAssignmentWhoseWorkOrderIsClosed() { assertClosedParentRejected("ASSIGNED","acceptDispatch"); }
    @Test void cannotStartAStaleAcceptedAssignmentAndReopenItsClosedWorkOrder() { assertClosedParentRejected("ACCEPTED","startDispatch"); }
    @Test void cannotInsertANewReportIntoAClosedWorkOrder() { assertClosedParentRejected("PRODUCING","submitReport"); }

    void assertClosedParentRejected(String status,String action) {
        tasks(status,1,2,1,2);db.update("UPDATE work_order SET status='CLOSED' WHERE work_order_id=1");
        try(var sql=factory.openSession(false)) {
            assertThatThrownBy(() -> workflow(sql,null).execute(request(action,"D1","li_operator")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("工单");sql.rollback();
        }
        assertThat(db.queryForObject("SELECT status FROM work_order WHERE work_order_id=1",String.class)).isEqualTo("CLOSED");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM work_report",Integer.class)).isZero();
    }

    @Test void existingReportRetryStillReturnsTheReceiptAfterTheWorkOrderEnds() {
        tasks("PRODUCING",1,2,1,2);
        var req=request("submitReport","D1","li_operator");req.setPayload(Map.of("dispatchId","D1","reportQty",1,"requestId","same-request"));
        try(var sql=factory.openSession(false)) {
            var workflow=workflow(sql,null);var first=(Map<?,?>)workflow.execute(req);sql.commit();
            db.update("UPDATE work_order SET status='CANCELLED' WHERE work_order_id=1");
            var retry=(Map<?,?>)workflow.execute(req);sql.commit();
            assertThat(retry.get("id")).isEqualTo(first.get("id"));
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM work_report",Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT status FROM work_order WHERE work_order_id=1",String.class)).isEqualTo("CANCELLED");
    }

    @Test void equipmentFaultDoesNotPreventRecordingQuantityThatWasAlreadyProduced() {
        tasks("PRODUCING",1,2,1,2);db.update("UPDATE equipment SET status='FAULT' WHERE equipment_id=1");
        try(var sql=factory.openSession(false)) {workflow(sql,null).execute(request("submitReport","D1","li_operator"));sql.commit();}
        assertThat(db.queryForObject("SELECT completed_quantity FROM work_report",BigDecimal.class)).isEqualByComparingTo("1");
    }

    @Test void independentConcurrentCreationGetsDistinctPersistedDispatchNumbers() throws Exception {
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);var checked=new CyclicBarrier(2);
        try {
            var jobs=new ArrayList<Future<Boolean>>();
            for(int index=0;index<2;index++) {
                int number=index+1;String operator=index==0?"li_operator":"wu_operator";
                jobs.add(pool.submit(() -> {
                    try(var sql=factory.openSession(false)) {
                        var req=new MesActionRequest();req.setAction("createDispatch");req.setOperator("manager");req.setRoleKey("manager");
                        req.setPayload(Map.of("workOrderId","WO"+number,"processStep","主板装配","operator",operator,"equipmentCode","EQ"+number,"planQty",10));
                        var service=workflow(sql,checked);start.await();
                        try {service.execute(req);sql.commit();return true;} catch(RuntimeException failed) {sql.rollback();return false;}
                    }
                }));
            }
            start.countDown();
            for(var job:jobs)assertThat(job.get(15,TimeUnit.SECONDS)).isTrue();
            assertThat(db.queryForObject("SELECT COUNT(DISTINCT dispatch_no) FROM dispatch_task",Integer.class)).isEqualTo(2);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM dispatch_task WHERE dispatch_no LIKE 'TMP%'",Integer.class)).isZero();
        } finally {pool.shutdownNow();}
    }

    @Test void newAssignmentsRequireARealEquipmentBinding() {
        try(var sql=factory.openSession(false)) {
            var req=new MesActionRequest();req.setAction("createDispatch");req.setOperator("manager");req.setRoleKey("manager");
            req.setPayload(Map.of("workOrderId","WO1","processStep","主板装配","operator","li_operator","equipmentCode","MISSING","planQty",10));
            assertThatThrownBy(() -> workflow(sql,null).execute(req)).isInstanceOf(BusinessException.class).hasMessageContaining("设备");
            sql.rollback();
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM dispatch_task",Integer.class)).isZero();
    }

    @Test void aCurrentlyDisabledOperatorCannotReceiveANewAssignment() {
        db.update("UPDATE `user` SET status=0 WHERE user_id=1");
        try(var sql=factory.openSession(false)) {
            var req=new MesActionRequest();req.setAction("createDispatch");req.setOperator("manager");req.setRoleKey("manager");
            req.setPayload(Map.of("workOrderId","WO1","processStep","主板装配","operator","li_operator","equipmentCode","EQ1","planQty",10));
            assertThatThrownBy(()->workflow(sql,null).execute(req)).isInstanceOf(BusinessException.class).hasMessageContaining("停用");sql.rollback();
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM dispatch_task",Integer.class)).isZero();
    }

    @Test void batchConflictAndExistingReceiptDoNotDeadlockOnWorkOrderAndOperator() throws Exception {
        db.update("UPDATE work_order SET plan_id=work_order_id");
        db.update("INSERT INTO dispatch_task(dispatch_id,dispatch_no,work_order_id,step_id,operator_id,equipment_id,status,assigned_quantity,completed_quantity) VALUES(2,'D2',1,1,2,2,'ASSIGNED',10,0)");
        var firstInsert=new CountDownLatch(1);var receiverOwnsOperator=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var batch=pool.submit(() -> {
                try(var sql=factory.openSession(false)) {
                    var service=workflow(sql,null);
                    var actual=sql.getMapper(DispatchTaskMapper.class);
                    var instrumented=(DispatchTaskMapper)java.lang.reflect.Proxy.newProxyInstance(DispatchTaskMapper.class.getClassLoader(),new Class<?>[]{DispatchTaskMapper.class},(proxy,method,args) -> {
                        Object value;
                        try {value=method.invoke(actual,args);}catch(java.lang.reflect.InvocationTargetException failure){throw failure.getCause();}
                        if(method.getName().equals("insertDispatch")) {firstInsert.countDown();receiverOwnsOperator.await(1,TimeUnit.SECONDS);}
                        return value;
                    });
                    ReflectionTestUtils.setField(service,"dispatchTaskMapper",instrumented);
                    var recommendation=(MesDispatchRecommendService)ReflectionTestUtils.getField(service,"dispatchRecommendService");
                    var rows=List.of(Map.<String,Object>of("processStep","主板装配","recommendedOperator","li_operator","equipmentCode","EQ1","planQty",5),
                        Map.<String,Object>of("processStep","主板装配","recommendedOperator","wu_operator","equipmentCode","EQ2","planQty",5));
                    when(recommendation.generateRecommendations("PP1")).thenReturn(Map.of("recommendations",rows));
                    when(recommendation.validateRecommendations("PP1",rows)).thenReturn(Map.of("hasDanger",false,"canSubmit",true));
                    var req=new MesActionRequest();req.setAction("confirmSmartDispatch");req.setOperator("manager");req.setRoleKey("manager");req.setPayload(Map.of("planId","PP1","recommendations",rows));
                    try {service.execute(req);sql.commit();return "unexpected success";}
                    catch(BusinessException conflict){sql.rollback();return "business conflict: "+conflict.getMessage();}
                    catch(RuntimeException failure){sql.rollback();return "database error: "+failure.getClass().getSimpleName();}
                }
            });
            var receiver=pool.submit(() -> {
                assertThat(firstInsert.await(20,TimeUnit.SECONDS)).isTrue();
                try(var sql=factory.openSession(false)) {
                    var service=workflow(sql,null);var actual=sql.getMapper(UserMapper.class);
                    var instrumented=(UserMapper)java.lang.reflect.Proxy.newProxyInstance(UserMapper.class.getClassLoader(),new Class<?>[]{UserMapper.class},(proxy,method,args) -> {
                        try {Object value=method.invoke(actual,args);if(method.getName().equals("lockByUsername"))receiverOwnsOperator.countDown();return value;}
                        catch(java.lang.reflect.InvocationTargetException failure){throw failure.getCause();}
                    });
                    ReflectionTestUtils.setField(service,"userMapper",instrumented);
                    try {service.execute(request("acceptDispatch","D2","wu_operator"));sql.commit();return true;}
                    catch(RuntimeException failure){sql.rollback();return false;}
                }
            });
            assertThat(batch.get(30,TimeUnit.SECONDS)).contains("工单已有该操作员");
            assertThat(receiver.get(30,TimeUnit.SECONDS)).isTrue();
            assertThat(count("ACCEPTED")).isEqualTo(1);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM dispatch_task",Integer.class)).isEqualTo(1);
        } finally {pool.shutdownNow();}
    }

    @Test void simultaneousConfirmationOfTheSamePlanCannotCreateTheBatchTwice() throws Exception {
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);var previewed=new CyclicBarrier(2);
        try {
            var jobs=new ArrayList<Future<Boolean>>();
            for(int index=0;index<2;index++)jobs.add(pool.submit(() -> {
                try(var sql=factory.openSession(false)) {
                    var service=workflow(sql,null);var recommendation=(MesDispatchRecommendService)ReflectionTestUtils.getField(service,"dispatchRecommendService");
                    var rows=List.of(Map.<String,Object>of("processStep","主板装配","recommendedOperator","li_operator","equipmentCode","EQ1","planQty",10));
                    when(recommendation.generateRecommendations("PP1")).thenAnswer(call -> {
                        sql.getMapper(DispatchTaskMapper.class).dispatchList();
                        try {previewed.await(1,TimeUnit.SECONDS);}catch(TimeoutException | BrokenBarrierException serialized) { /* serialized before preview */ }
                        return Map.of("recommendations",rows);
                    });
                    when(recommendation.validateRecommendations("PP1",rows)).thenReturn(Map.of("hasDanger",false,"canSubmit",true));
                    var req=new MesActionRequest();req.setAction("confirmSmartDispatch");req.setOperator("manager");req.setRoleKey("manager");req.setPayload(Map.of("planId","PP1","recommendations",rows));start.await();
                    try {service.execute(req);sql.commit();return true;}catch(BusinessException conflict){sql.rollback();return false;}
                }
            }));
            start.countDown();int successes=0;for(var job:jobs)if(job.get(20,TimeUnit.SECONDS))successes++;
            assertThat(successes).isEqualTo(1);
            assertThat(count("ASSIGNED")).isEqualTo(1);
        } finally {pool.shutdownNow();}
    }

    List<Boolean> race(String action,String first,String second) throws Exception {
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);var checked=new CyclicBarrier(2);
        try {
            var futures=new ArrayList<Future<Boolean>>();
            for(int index=0;index<2;index++) {
                int task=index+1;String operator=index==0?first:second;
                futures.add(pool.submit(() -> {
                    try(var sql=factory.openSession(false)) {
                        var service=workflow(sql,checked);start.await();
                        try {service.execute(request(action,"D"+task,operator));sql.commit();return true;}
                        catch(BusinessException rejected) {sql.rollback();return false;}
                    }
                }));
            }
            start.countDown();var outcomes=new ArrayList<Boolean>();
            for(var future:futures)outcomes.add(future.get(15,TimeUnit.SECONDS));return outcomes;
        } finally {pool.shutdownNow();}
    }

    MesWorkflowService workflow(SqlSession sql,CyclicBarrier checked) {
        var workflow=new MesWorkflowService();
        Map.of("userMapper",sql.getMapper(UserMapper.class),"equipmentMapper",sql.getMapper(EquipmentMapper.class),
                "dispatchTaskMapper",sql.getMapper(DispatchTaskMapper.class),"workOrderMapper",sql.getMapper(WorkOrderMapper.class),
                "processStepMapper",sql.getMapper(ProcessStepMapper.class),"mesSnapshotService",mock(MesSnapshotService.class),
                "bomMapper",mock(BomMapper.class),"materialMapper",mock(MaterialMapper.class)).forEach((k,v)->ReflectionTestUtils.setField(workflow,k,v));
        ReflectionTestUtils.setField(workflow,"workReportMapper",sql.getMapper(WorkReportMapper.class));
        ReflectionTestUtils.setField(workflow,"productionPlanMapper",sql.getMapper(ProductionPlanMapper.class));
        ReflectionTestUtils.setField(workflow,"workOrderProgressService",mock(WorkOrderProgressService.class));
        var recommendations=mock(MesDispatchRecommendService.class);
        when(recommendations.openDispatchList()).thenAnswer(call -> {
            var active=sql.getMapper(DispatchTaskMapper.class).dispatchList().stream()
                .filter(d -> !"CLOSED".equals(sql.getMapper(WorkOrderMapper.class).getWorkOrderById(d.getWorkOrderId()).getStatus())).toList();
            // Slow the resource read so unprotected transactions overlap. A protected
            // transaction may legitimately keep its peer blocked before this read.
            if(checked!=null)try {checked.await(1,TimeUnit.SECONDS);} catch(TimeoutException | BrokenBarrierException serialized) { /* one transaction owns the resource */ }
            return active;
        });
        ReflectionTestUtils.setField(workflow,"dispatchRecommendService",recommendations);
        var store=mock(MesRuntimeStore.class);var json=new ObjectMapper();
        when(store.load()).thenAnswer(call -> json.convertValue(runtime.get(),MesRuntimeStore.MesRuntimeState.class));
        when(store.getExtra(any(),anyString())).thenAnswer(call -> ((MesRuntimeStore.MesRuntimeState)call.getArgument(0)).getExtras().computeIfAbsent(call.getArgument(1),key -> new HashMap<>()));
        doAnswer(call -> {runtime.set(json.convertValue(call.getArgument(0),MesRuntimeStore.MesRuntimeState.class));return null;}).when(store).save(any());
        ReflectionTestUtils.setField(workflow,"mesRuntimeStore",store);
        return workflow;
    }
    void tasks(String status,int firstOperator,int secondOperator,int firstEquipment,int secondEquipment) {
        db.update("INSERT INTO dispatch_task(dispatch_id,dispatch_no,work_order_id,step_id,operator_id,equipment_id,status,assigned_quantity,completed_quantity) VALUES(1,'D1',1,1,?,?,?,10,0),(2,'D2',2,1,?,?,?,10,0)", firstOperator,firstEquipment,status,secondOperator,secondEquipment,status);
    }
    int count(String status) {return db.queryForObject("SELECT COUNT(*) FROM dispatch_task WHERE status=?",Integer.class,status);}
    static MesActionRequest request(String action,String dispatch,String operator) {
        var req=new MesActionRequest();req.setAction(action);req.setOperator(operator);req.setRoleKey("operator");req.setPayload(Map.of("dispatchId",dispatch,"reportQty",1));return req;
    }
    static String snake(String value) {return value.replaceAll("([a-z0-9])([A-Z])","$1_$2").toLowerCase(Locale.ROOT);}
}
