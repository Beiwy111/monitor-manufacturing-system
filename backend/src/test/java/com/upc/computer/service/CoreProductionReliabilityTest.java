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
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real dispatch/report/quality/stock ledger SQL; no connection to development data. */
class CoreProductionReliabilityTest {
    SqlSession sql;
    JdbcTemplate db;
    MesWorkflowService workflow;
    DispatchTaskMapper dispatches;
    WorkReportMapper reports;
    MesRuntimeStore.MesRuntimeState state;

    @BeforeEach void fixture() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        db = new JdbcTemplate(ds);
        db.execute("CREATE TABLE quality_inspection_round(round_id BIGINT AUTO_INCREMENT PRIMARY KEY, inspection_id BIGINT, inspection_no VARCHAR(60), event_type VARCHAR(60), sample_quantity DECIMAL(18,4))");
        for (var entity : List.of(DispatchTask.class, WorkReport.class, QualityInspection.class, InventoryTransaction.class, WorkOrder.class, Inventory.class)) {
            var columns = new ArrayList<String>();
            for (var field : entity.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                var t = field.getType();
                var type = t == Long.class ? "BIGINT" : t == Integer.class ? "INT" : t == BigDecimal.class ? "DECIMAL(18,4)" : t == LocalDate.class ? "DATE" : t == LocalDateTime.class ? "TIMESTAMP" : "VARCHAR(1000)";
                columns.add(snake(field.getName()) + " " + type + (field.getName().equals(id(entity)) ? " AUTO_INCREMENT PRIMARY KEY" : ""));
            }
            db.execute("CREATE TABLE " + snake(entity.getSimpleName()) + " (" + String.join(",", columns) + ")");
        }
        db.update("INSERT INTO work_order(work_order_id,work_order_no,material_id,planned_quantity,status) VALUES(3,'WO-CORE',7,10,'PRODUCING')");
        var config = new Configuration(new Environment("core-reliability", new JdbcTransactionFactory(), ds));
        config.setMapUnderscoreToCamelCase(true);
        for (var mapper : List.of(DispatchTaskMapper.class, WorkReportMapper.class, QualityInspectionMapper.class, InventoryTransactionMapper.class, WorkOrderMapper.class, InventoryMapper.class)) config.addMapper(mapper);
        sql = new SqlSessionFactoryBuilder().build(config).openSession(true);
        dispatches = sql.getMapper(DispatchTaskMapper.class);
        reports = sql.getMapper(WorkReportMapper.class);
        workflow = new MesWorkflowService();
        bind("dispatchTaskMapper", dispatches); bind("workReportMapper", reports);
        bind("qualityInspectionMapper", sql.getMapper(QualityInspectionMapper.class));
        bind("inventoryTransactionMapper", sql.getMapper(InventoryTransactionMapper.class));
        bind("workOrderMapper", sql.getMapper(WorkOrderMapper.class));
        bind("workOrderProgressService", mock(WorkOrderProgressService.class));
        bind("mesSnapshotService", mock(MesSnapshotService.class));
        bind("productionPlanMapper", mock(ProductionPlanMapper.class));
        bind("systemNotificationService", mock(SystemNotificationService.class));
        var material = new Material(); material.setMaterialId(7L); material.setMaterialCode("PRD-001");
        material.setMaterialName("显示器"); material.setMaterialType("FINISHED");
        var materials = mock(MaterialMapper.class);
        when(materials.materialList()).thenReturn(new ArrayList<>(List.of(material)));
        when(materials.getMaterialById(7L)).thenReturn(material);
        bind("materialMapper", materials);
        var locations = mock(WarehouseLocationMapper.class);
        Map<String,Object> slot = Map.of("slotCode", "FG-CORE", "occupied", 0, "warehouseCode", "FG-WH", "zoneName", "成品仓", "locationName", "测试库位", "rowNo", 1, "colNo", 1);
        when(locations.getSlotDetailByCode("FG-CORE")).thenReturn(slot);
        when(locations.listAvailableSlotDetails("FG-WH")).thenReturn(List.of(slot));
        when(locations.occupySlot(eq("FG-CORE"), any(), any(), any())).thenReturn(1);
        var slots = new WarehouseSlotService();
        ReflectionTestUtils.setField(slots, "warehouseLocationMapper", locations);
        ReflectionTestUtils.setField(slots, "inventoryMapper", sql.getMapper(InventoryMapper.class));
        ReflectionTestUtils.setField(slots, "inventoryTransactionMapper", sql.getMapper(InventoryTransactionMapper.class));
        ReflectionTestUtils.setField(slots, "materialMapper", materials);
        bind("warehouseSlotService", slots);
        var barcodeService = mock(WarehouseBarcodeService.class);
        var barcode = new InventoryBarcode(); barcode.setBarcodeNo("TEST-BARCODE"); barcode.setBatchNo("BATCH-PARTIAL"); barcode.setQuantity(BigDecimal.valueOf(8));
        when(barcodeService.generateForInbound(any(), any(), any(), anyString(), anyString(), any(), any(), any())).thenReturn(barcode);
        bind("warehouseBarcodeService", barcodeService);
        var users = mock(UserMapper.class);
        var owner = new User(); owner.setUserId(4L); owner.setUsername("li_operator");
        var other = new User(); other.setUserId(5L); other.setUsername("wu_operator");
        when(users.userList()).thenReturn(new ArrayList<>(List.of(owner, other)));
        when(users.getUserByUsername("li_operator")).thenReturn(owner);
        when(users.lockByUsername("li_operator")).thenReturn(owner);
        when(users.getUserByUsername("wu_operator")).thenReturn(other);
        when(users.lockByUsername("wu_operator")).thenReturn(other);
        bind("userMapper", users);
        var step = new ProcessStep(); step.setStepId(1L); step.setStepName("主板装配");
        var steps = mock(ProcessStepMapper.class);
        when(steps.getStepById(1L)).thenReturn(step);
        when(steps.stepList()).thenReturn(new ArrayList<>(List.of(step)));
        bind("processStepMapper", steps);
        state = new MesRuntimeStore.MesRuntimeState();
        var runtime = mock(MesRuntimeStore.class);
        var json = new ObjectMapper();
        when(runtime.load()).thenAnswer(call -> json.convertValue(state, MesRuntimeStore.MesRuntimeState.class));
        doAnswer(call -> {state = json.convertValue(call.getArgument(0), MesRuntimeStore.MesRuntimeState.class); return null;}).when(runtime).save(any());
        when(runtime.getExtra(any(), anyString())).thenAnswer(call -> ((MesRuntimeStore.MesRuntimeState) call.getArgument(0)).getExtras().computeIfAbsent(call.getArgument(1), key -> new HashMap<>()));
        bind("mesRuntimeStore", runtime);
        var task = new DispatchTask(); task.setDispatchNo("DT-CORE"); task.setWorkOrderId(3L);
        task.setStepId(1L); task.setOperatorId(4L); task.setStatus("PRODUCING");
        task.setAssignedQuantity(BigDecimal.TEN); task.setCompletedQuantity(BigDecimal.ZERO);
        dispatches.insertDispatch(task);
    }

    @AfterEach void close() {sql.close();}

    @Test void concurrentReportsCannotTogetherExceedTheAssignedQuantity() throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var futures = new ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int index = 0; index < 2; index++) {
                String key = "concurrent-" + index;
                futures.add(pool.submit(() -> {
                    try (var session = new SqlSessionFactoryBuilder().build(sql.getConfiguration()).openSession(false)) {
                        var worker = new MesWorkflowService();
                        for (var field : MesWorkflowService.class.getDeclaredFields()) {
                            if (field.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class))
                                ReflectionTestUtils.setField(worker, field.getName(), ReflectionTestUtils.getField(workflow, field.getName()));
                        }
                        ReflectionTestUtils.setField(worker, "dispatchTaskMapper", session.getMapper(DispatchTaskMapper.class));
                        ReflectionTestUtils.setField(worker, "workReportMapper", session.getMapper(WorkReportMapper.class));
                        var request = new MesActionRequest(); request.setAction("submitReport"); request.setOperator("li_operator"); request.setRoleKey("operator");
                        request.setPayload(Map.of("dispatchId", "DT-CORE", "reportQty", 6, "requestId", key));
                        start.await();
                        try {worker.execute(request); session.commit(); return true;}
                        catch (BusinessException conflict) {session.rollback(); assertThat(conflict.getMessage()).contains("剩余"); return false;}
                    }
                }));
            }
            start.countDown();
            int successes = 0;
            for (var future : futures) if (future.get(15, java.util.concurrent.TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
            sql.clearCache();
            assertThat(reports.reportList()).singleElement().satisfies(r -> assertThat(r.getCompletedQuantity()).isEqualByComparingTo("6"));
            assertThat(dispatches.dispatchList().get(0).getCompletedQuantity()).isEqualByComparingTo("6");
        } finally {pool.shutdownNow();}
    }

    @Test void rejectReportAboveRemainingQuantityBeforeWritingAnyRows() {
        db.update("UPDATE dispatch_task SET completed_quantity=8 WHERE dispatch_no='DT-CORE'");
        assertThatThrownBy(() -> report(3, "overrun")).isInstanceOf(BusinessException.class).hasMessageContaining("剩余");
        assertThat(reports.reportList()).isEmpty();
        assertThat(dispatches.dispatchList().get(0).getCompletedQuantity()).isEqualByComparingTo("8");
    }

    @Test void retryOfPartialReportDoesNotDoubleCountProduction() {
        var first = (Map<?, ?>) report(3, "retry-partial");
        var retry = (Map<?, ?>) report(3, "retry-partial");
        assertThat(retry.get("id")).isEqualTo(first.get("id"));
        assertThat(reports.reportList()).hasSize(1);
        assertThat(dispatches.dispatchList().get(0).getCompletedQuantity()).isEqualByComparingTo("3");
    }

    @Test void retryAfterDispatchCompletesReturnsTheExistingReport() {
        var first = (Map<?, ?>) report(10, "retry-completed");
        var retry = (Map<?, ?>) report(10, "retry-completed");
        assertThat(retry.get("id")).isEqualTo(first.get("id"));
        assertThat(reports.reportList()).hasSize(1);
    }

    @Test void requestIdCannotBeReusedForDifferentQuantities() {
        report(3, "same-key");
        assertThatThrownBy(() -> report(4, "same-key")).isInstanceOf(BusinessException.class).hasMessageContaining("重复请求");
        assertThat(reports.reportList()).hasSize(1);
    }

    @Test void onlyAssignedOperatorCanSubmitInspection() {
        db.update("UPDATE dispatch_task SET completed_quantity=10 WHERE dispatch_no='DT-CORE'");
        assertThatThrownBy(() -> execute("submitToInspection", "wu_operator", Map.of("dispatchId", "DT-CORE")))
            .isInstanceOf(BusinessException.class).hasMessageContaining("无权");
        assertThat(sql.getMapper(QualityInspectionMapper.class).inspectionList()).isEmpty();
        assertThat(dispatches.dispatchList().get(0).getStatus()).isEqualTo("PRODUCING");
    }

    @Test void cacheLossMustNotRecreateAlreadyStockedInspection() {
        db.update("INSERT INTO quality_inspection(inspection_no,work_order_id,material_id,batch_no,inspection_status,inspection_category,sample_quantity,qualified_quantity,unqualified_quantity,inspected_at) VALUES('QI-CORE',3,7,'BATCH-CORE','PASSED','FINISHED_PRODUCT',10,10,0,?)", LocalDateTime.now().minusHours(13));
        var qi = sql.getMapper(QualityInspectionMapper.class).inspectionList().get(0);
        db.update("INSERT INTO inventory_transaction(transaction_no,transaction_type,material_id,batch_no,related_work_order_id,quantity) VALUES(?,'PRODUCT_IN',7,'BATCH-CORE',3,10)", "ITQI" + qi.getInspectionId());
        state.getExtras().put("inspection:QI-CORE", new HashMap<>(Map.of("submitQty", 10, "productModel", "PRD-001")));
        assertThat(workflow.syncInboundTasksFromPassedInspections()).isZero();
        assertThat(state.getInboundTasks()).isEmpty();
        assertThat(sql.getMapper(InventoryTransactionMapper.class).transactionList()).hasSize(1);
    }

    @Test void cacheLossRecoversTheSubmittedBatchInsteadOfOnlyTheSample() {
        db.update("UPDATE work_order SET planned_quantity=100 WHERE work_order_id=3");
        db.update("INSERT INTO quality_inspection(inspection_no,work_order_id,material_id,batch_no,inspection_status,inspection_category,sample_quantity,qualified_quantity,unqualified_quantity,inspected_at) VALUES('QI-SAMPLE',3,7,'BATCH-SAMPLE','PASSED','FINISHED_PRODUCT',5,5,0,?)", LocalDateTime.now().minusHours(13));
        var qi = sql.getMapper(QualityInspectionMapper.class).inspectionList().get(0);
        db.update("INSERT INTO quality_inspection_round(inspection_id,inspection_no,event_type,sample_quantity) VALUES(?,'QI-SAMPLE','OPENED',100)", qi.getInspectionId());
        state.getExtras().put("inspection:QI-SAMPLE", new HashMap<>(Map.of("productModel", "PRD-001")));
        assertThat(workflow.syncInboundTasksFromPassedInspections()).isEqualTo(1);
        assertThat(state.getInboundTasks()).singleElement().satisfies(task -> assertThat(task.get("quantity")).isEqualTo(100));
    }

    @Test void openedQuantityCannotComeFromADeletedInspectionWithTheSameNumber() {
        db.update("INSERT INTO quality_inspection(inspection_no) VALUES('QI-REUSED')");
        var qi = sql.getMapper(QualityInspectionMapper.class).inspectionList().get(0);
        db.update("INSERT INTO quality_inspection_round(inspection_id,inspection_no,event_type,sample_quantity) VALUES(999,'QI-REUSED','OPENED',100)");
        db.update("INSERT INTO quality_inspection_round(inspection_id,inspection_no,event_type,sample_quantity) VALUES(?,'QI-REUSED','OPENED',10)", qi.getInspectionId());
        assertThat(workflow.inspectionSubmitQty("QI-REUSED")).isEqualTo(10);
    }

    @Test void anotherInspectionReceiptForTheSameBatchDoesNotHideTheNewRelease() {
        partialReleaseFixture(8);
        db.update("UPDATE quality_inspection SET inspection_status='PASSED'");
        state.getInboundTasks().clear();
        state.getExtras().put("inspection:QI-PARTIAL", new HashMap<>(Map.of("submitQty", 10, "productModel", "PRD-001")));
        db.update("INSERT INTO inventory_transaction(transaction_no,transaction_type,material_id,batch_no,related_work_order_id,quantity) VALUES('ITQI999','PRODUCT_IN',7,'BATCH-PARTIAL',3,55)");
        assertThat(workflow.syncInboundTasksFromPassedInspections()).isEqualTo(1);
        assertThat(state.getInboundTasks()).singleElement().satisfies(task -> assertThat(task.get("quantity")).isEqualTo(8));
    }

    @Test void failedInspectionStillAllowsItsSeparatelyReleasedQualifiedUnits() {
        partialReleaseFixture(8);
        var result = (Map<?,?>) execute("confirmInbound", "li_operator", Map.of("taskId", "IN-PARTIAL", "slotCode", "FG-CORE"));
        assertThat((BigDecimal) result.get("quantity")).isEqualByComparingTo("8");
        assertThat(sql.getMapper(InventoryMapper.class).inventoryList()).singleElement()
                .satisfies(inv -> assertThat(inv.getQuantityOnHand()).isEqualByComparingTo("8"));
        assertThat(sql.getMapper(InventoryTransactionMapper.class).transactionList()).singleElement()
                .satisfies(tx -> assertThat(tx.getQuantity()).isEqualByComparingTo("8"));
    }

    @Test void staleTaskCannotStockTheRejectedPartOfAFailedInspection() {
        partialReleaseFixture(10);
        assertThatThrownBy(() -> execute("confirmInbound", "li_operator", Map.of("taskId", "IN-PARTIAL", "slotCode", "FG-CORE")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("放行");
        assertThat(sql.getMapper(InventoryMapper.class).inventoryList()).isEmpty();
        assertThat(sql.getMapper(InventoryTransactionMapper.class).transactionList()).isEmpty();
    }

    @Test void aPassedInspectionCannotStockMoreThanItsReleasedQuantity() {
        partialReleaseFixture(10);
        db.update("UPDATE quality_inspection SET inspection_status='PASSED'");
        assertThatThrownBy(() -> execute("confirmInbound", "li_operator", Map.of("taskId", "IN-PARTIAL", "slotCode", "FG-CORE")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("放行数量");
        assertThat(sql.getMapper(InventoryMapper.class).inventoryList()).isEmpty();
    }

    @Test void legacyRowsWithoutInspectionIdentityRequireReviewInsteadOfPretendingStockIsComplete() {
        partialReleaseFixture(8);
        db.update("UPDATE quality_inspection SET inspection_status='PASSED'");
        state.getInboundTasks().clear();
        state.getExtras().put("inspection:QI-PARTIAL", new HashMap<>(Map.of("submitQty", 10, "productModel", "PRD-001")));
        db.update("INSERT INTO inventory_transaction(transaction_no,transaction_type,material_id,batch_no,related_work_order_id,quantity) VALUES('OLD-TX','PRODUCT_IN',7,'BATCH-PARTIAL',3,55)");
        assertThat(workflow.syncInboundTasksFromPassedInspections()).isEqualTo(1);
        assertThat(state.getInboundTasks()).singleElement().satisfies(task -> assertThat(task).containsEntry("verificationRequired", true));
        var task = state.getInboundTasks().get(0);
        assertThatThrownBy(() -> execute("confirmInbound", "li_operator", Map.of("taskId", task.get("id"), "slotCode", "FG-CORE")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("历史入库流水");
        assertThat(sql.getMapper(InventoryMapper.class).inventoryList()).isEmpty();
    }

    @Test void ledgerFailureRollsBackInventoryAndDoesNotMarkTheRuntimeTaskCompleted() {
        partialReleaseFixture(8);
        db.execute("ALTER TABLE inventory_transaction ADD CONSTRAINT reject_product_in CHECK(transaction_type <> 'PRODUCT_IN')");
        var slots = (WarehouseSlotService) ReflectionTestUtils.getField(workflow, "warehouseSlotService");
        try (var transaction = new SqlSessionFactoryBuilder().build(sql.getConfiguration()).openSession(false)) {
            bind("qualityInspectionMapper", transaction.getMapper(QualityInspectionMapper.class));
            bind("workOrderMapper", transaction.getMapper(WorkOrderMapper.class));
            bind("inventoryTransactionMapper", transaction.getMapper(InventoryTransactionMapper.class));
            ReflectionTestUtils.setField(slots, "inventoryMapper", transaction.getMapper(InventoryMapper.class));
            ReflectionTestUtils.setField(slots, "inventoryTransactionMapper", transaction.getMapper(InventoryTransactionMapper.class));
            assertThatThrownBy(() -> execute("confirmInbound", "li_operator", Map.of("taskId", "IN-PARTIAL", "slotCode", "FG-CORE")))
                    .isInstanceOf(RuntimeException.class);
            transaction.rollback();
        }
        assertThat(sql.getMapper(InventoryMapper.class).inventoryList()).isEmpty();
        assertThat(sql.getMapper(InventoryTransactionMapper.class).transactionList()).isEmpty();
        assertThat(state.getInboundTasks().get(0).get("status")).isEqualTo("待入库");
    }

    @Test void legacyTaskBatchMustMatchTheCurrentInspectionBeforeItCanBeReceipted() {
        partialReleaseFixture(8);
        db.update("UPDATE quality_inspection SET batch_no='NEW-BATCH'");
        assertSourceMismatch();
    }

    @Test void legacyTaskWorkOrderMustMatchTheCurrentInspectionBeforeItCanBeReceipted() {
        partialReleaseFixture(8);
        db.update("UPDATE quality_inspection SET work_order_id=99");
        assertSourceMismatch();
    }

    @Test void actualStockMaterialMustMatchTheCurrentInspectionBeforeItCanBeReceipted() {
        partialReleaseFixture(8);
        db.update("UPDATE quality_inspection SET material_id=99");
        assertSourceMismatch();
    }

    void assertSourceMismatch() {
        assertThatThrownBy(() -> execute("confirmInbound", "li_operator", Map.of("taskId", "IN-PARTIAL", "slotCode", "FG-CORE")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("源质检单");
        assertThat(sql.getMapper(InventoryMapper.class).inventoryList()).isEmpty();
        assertThat(sql.getMapper(InventoryTransactionMapper.class).transactionList()).isEmpty();
    }

    void partialReleaseFixture(int taskQuantity) {
        db.update("INSERT INTO quality_inspection(inspection_no,work_order_id,material_id,batch_no,inspection_status,inspection_category,sample_quantity,qualified_quantity,unqualified_quantity) VALUES('QI-PARTIAL',3,7,'BATCH-PARTIAL','FAILED','FINISHED_PRODUCT',10,8,2)");
        state.getInboundTasks().add(new HashMap<>(Map.of("id", "IN-PARTIAL", "status", "待入库", "refNo", "QI-PARTIAL", "quantity", taskQuantity,
                "batchNo", "BATCH-PARTIAL", "workOrderId", "WO-CORE", "productModel", "PRD-001")));
    }

    Object report(int qty, String key) {
        return execute("submitReport", "li_operator", Map.of("dispatchId", "DT-CORE", "reportQty", qty,
            "startTime", "2026-12-01 08:00:00", "endTime", "2026-12-01 09:00:00", "requestId", key));
    }
    Object execute(String action, String operator, Map<String,Object> payload) {
        var request = new MesActionRequest(); request.setAction(action); request.setOperator(operator);
        request.setRoleKey("operator"); request.setPayload(payload); return workflow.execute(request);
    }
    void bind(String name, Object value) {ReflectionTestUtils.setField(workflow, name, value);}
    static String snake(String name) {return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);}
    static String id(Class<?> type) {return type == DispatchTask.class ? "dispatchId" : type == WorkReport.class ? "reportId" : type == QualityInspection.class ? "inspectionId" : type == WorkOrder.class ? "workOrderId" : type == Inventory.class ? "inventoryId" : "transactionId";}
}
