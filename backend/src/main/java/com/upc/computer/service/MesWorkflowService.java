package com.upc.computer.service;

import cn.hutool.crypto.digest.BCrypt;
import com.upc.computer.common.BusinessException;
import com.upc.computer.dto.MesActionRequest;
import com.upc.computer.entity.*;
import com.upc.computer.mapper.*;
import com.upc.computer.service.MesRuntimeStore.MesRuntimeState;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.dao.PessimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MES 工作流：执行前端 mes store 全部动作
 */
@Service
public class MesWorkflowService {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter YM_FMT = DateTimeFormatter.ofPattern("yyyyMM");
    @Autowired(required=false) private CoreReviewVersions reviewVersions;
    @Autowired(required=false) private LegacyInboundSourceResolver legacyInboundSources;

    private static final String DISPATCH_PICK_READY = "dispatchPickReady";
    private final AtomicLong operatorNoticeSeq = new AtomicLong(0);

    @Autowired
    private CustomerOrderMapper customerOrderMapper;
    @Autowired
    private CustomerOrderItemMapper customerOrderItemMapper;
    @Autowired
    private ProductionPlanMapper productionPlanMapper;
    @Autowired
    private WorkOrderMapper workOrderMapper;
    @Autowired
    private DispatchTaskMapper dispatchTaskMapper;
    @Autowired
    private WorkReportMapper workReportMapper;
    @Autowired
    private QualityInspectionMapper qualityInspectionMapper;
    @Autowired
    private InspectionRoundHistory inspectionHistory;
    @Autowired
    private NonconformingProductMapper nonconformingProductMapper;
    @Autowired
    private MaterialMapper materialMapper;
    @Autowired
    private InventoryMapper inventoryMapper;
    @Autowired
    private InventoryTransactionMapper inventoryTransactionMapper;
    @Autowired
    private PurchaseOrderMapper purchaseOrderMapper;
    @Autowired
    private PurchaseOrderItemMapper purchaseOrderItemMapper;
    @Autowired
    private DeliveryOrderMapper deliveryOrderMapper;
    @Autowired
    private EquipmentMapper equipmentMapper;
    @Autowired
    private AndonAlarmMapper andonAlarmMapper;
    @Autowired
    private AfterSalesCaseMapper afterSalesCaseMapper;
    @Autowired
    private CostSettlementMapper costSettlementMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private RoleMapper roleMapper;
    @Autowired
    private ProcessStepMapper processStepMapper;
    @Autowired
    private ProcessRouteMapper processRouteMapper;
    @Autowired
    private ProductionPlanItemMapper productionPlanItemMapper;
    @Autowired
    private BomMapper bomMapper;
    @Autowired
    private EquipmentMaintenanceRecordMapper equipmentMaintenanceRecordMapper;
    @Autowired
    private WorkProgressMapper workProgressMapper;
    @Autowired
    private MesRuntimeStore mesRuntimeStore;
    @Autowired
    private MesPlannerAgentService plannerAgentService;
    @Autowired
    private MesPlannerSchedulingService plannerSchedulingService;
    @Autowired private ProductionPortfolioPlanner portfolioPlanner;
    @Autowired
    private MesDispatchRecommendService dispatchRecommendService;
    @Autowired
    private OrderOcrService orderOcrService;
    @Autowired
    private QualityReportAiService qualityReportAiService;
    @Autowired
    private WorkOrderProgressService workOrderProgressService;
    @Autowired
    private WarehouseBarcodeService warehouseBarcodeService;
    @Autowired
    private WarehouseSlotService warehouseSlotService;
    @Autowired
    private PurchaseService purchaseService;
    @Autowired
    private MesSnapshotService mesSnapshotService;
    @Autowired
    private SystemNotificationService systemNotificationService;
    @Autowired(required=false)
    private com.upc.computer.training.events.TrainingEvents trainingEvents;
    @Autowired(required=false)
    private com.upc.computer.training.events.TrainingNotificationClient trainingNotifications;

    @Autowired(required=false)
    private PlatformTransactionManager transactionManager;
    @org.springframework.beans.factory.annotation.Value("${mes.runtime.persistence-enabled:false}")
    private boolean durableRuntimeEnabled;

    public Object execute(MesActionRequest req) {
        if (transactionManager == null) return executeOnce(req); // Explicitly constructed test fixtures own their transaction.
        var tx = new TransactionTemplate(transactionManager);
        boolean inherited = TransactionSynchronizationManager.isActualTransactionActive();
        boolean retryable = durableRuntimeEnabled && !inherited && req != null && req.getAction()!=null && Set.of(
                "acceptDispatch","startDispatch","createDispatch","confirmSmartDispatch","agentBatchDispatch",
                "submitReport","submitToInspection","confirmInbound","pickMaterial","pickAllMaterials").contains(req.getAction());
        for (int attempt=0;;attempt++) {
            try { return tx.execute(status -> executeOnce(req)); }
            catch (CoreRuntimeVersionConflict | PessimisticLockingFailureException conflict) {
                if (!retryable || attempt>=2) throw conflict;
            }
        }
    }

    protected Object executeOnce(MesActionRequest req) {
        if (req == null || req.getAction() == null || req.getAction().isBlank()) {
            throw new BusinessException("动作不能为空");
        }
        Map<String, Object> payload = req.getPayload() != null ? req.getPayload() : Map.of();
        String operator = req.getOperator() != null ? req.getOperator() : "system";
        String roleKey = req.getRoleKey() != null ? req.getRoleKey() : "system";

        boolean referencePreview=Set.of("previewPlanAgent","previewSmartPlans","previewOrderPlanning","comparePlanSchemes","validateProductionPlan","loadManualPlanWizard","listPlanSchedules","listPlanHistory","previewSmartDispatch").contains(req.getAction());
        try(var referenceScope=com.upc.computer.training.cache.ReferenceReadContext.open(referencePreview)){
        Object result = switch (req.getAction()) {
            case "createOrder" -> createOrder(payload, operator, roleKey);
            case "auditOrder" -> auditOrder(payload, operator, roleKey);
            case "recognizeOrderOcr" -> recognizeOrderAttachment(payload);
            case "submitOrder" -> submitOrder(payload, operator, roleKey);
            case "submitOrderToPlanner" -> submitOrderToPlanner(payload, operator, roleKey);
            case "createPlan" -> createPlan(payload, operator, roleKey);
            case "updatePlan" -> updatePlan(payload, operator, roleKey);
            case "previewPlanAgent" -> previewPlanAgent(payload, operator, roleKey);
            case "agentCreatePlan" -> agentCreatePlan(payload, operator, roleKey);
            case "previewSmartPlans" -> previewSmartPlans(payload, operator, roleKey);
            case "generateSmartPlans" -> generateSmartPlans(payload, operator, roleKey);
            case "previewOrderPlanning" -> plannerSchedulingService.previewOrderContext(str(payload, "orderId"));
            case "comparePlanSchemes" -> plannerSchedulingService.compareSchemes(
                    str(payload, "orderId"),
                    parseDate(str(payload, "planStart")),
                    parseDate(str(payload, "planEnd")),
                    intVal(payload.get("plannedQty")));
            case "validateProductionPlan" -> plannerSchedulingService.validatePlan(payload);
            case "saveProductionPlan" -> payload.containsKey("portfolioInputs") ? portfolioPlanner.saveReviewed(payload, operator) : plannerSchedulingService.savePlanWithSchedule(payload, operator);
            case "saveBatchProductionPlans" -> plannerSchedulingService.saveBatchPlans(payload, operator);
            case "copyProductionPlan" -> plannerSchedulingService.copyPlan(str(payload, "planId"), operator);
            case "loadManualPlanWizard" -> plannerSchedulingService.loadManualWizardContext(
                    str(payload, "orderId"), intVal(payload.get("plannedQty")));
            case "listPlanSchedules" -> plannerSchedulingService.listPlanSchedules(str(payload, "planId"));
            case "listPlanHistory" -> plannerSchedulingService.listPlanHistory(str(payload, "planId"));
            case "agentBatchDispatch" -> agentBatchDispatch(payload, operator, roleKey);
            case "previewSmartDispatch" -> previewSmartDispatch(payload, operator, roleKey);
            case "confirmSmartDispatch" -> confirmSmartDispatch(payload, operator, roleKey);
            case "publishPlan" -> publishPlan(payload, operator, roleKey);
            case "submitPlanToManager" -> submitPlanToManager(payload, operator, roleKey);
            case "createWorkOrder" -> createWorkOrder(payload, operator, roleKey);
            case "releaseWorkOrder" -> releaseWorkOrder(payload, operator, roleKey);
            case "createDispatch" -> createDispatch(payload, operator, roleKey);
            case "acceptDispatch" -> acceptDispatch(payload, operator, roleKey);
            case "startDispatch" -> startDispatch(payload, operator, roleKey);
            case "listPickTasks" -> listPickTasks(payload);
            case "pickMaterial" -> pickMaterial(payload, operator, roleKey);
            case "pickAllMaterials" -> pickAllMaterials(payload, operator, roleKey);
            case "submitReport" -> submitReport(payload, operator, roleKey);
            case "submitToInspection" -> submitToInspection(payload, operator, roleKey);
            case "confirmReport" -> confirmReport(payload, operator, roleKey);
            case "submitInspection" -> submitInspection(payload, operator, roleKey);
            case "generateQualityReport" -> generateQualityReport(payload, operator, roleKey);
            case "qualityReportDetail" -> qualityReportDetail(payload);
            case "scrapDefect" -> scrapDefect(payload, operator, roleKey);
            case "reworkDefect" -> reworkDefect(payload, operator, roleKey);
            case "confirmInbound" -> confirmInbound(payload, operator, roleKey);
            case "issueMaterial" -> issueMaterial(payload, operator, roleKey);
            case "shipDelivery" -> shipDelivery(payload, operator, roleKey);
            case "createPurchaseOrder" -> createPurchaseOrder(payload, operator, roleKey);
            case "receivePurchase" -> receivePurchase(payload, operator, roleKey);
            case "createAlarm" -> createAlarm(payload, operator, roleKey);
            case "handleAlarm" -> handleAlarm(payload, operator, roleKey);
            case "updateEquipment" -> updateEquipment(payload, operator, roleKey);
            case "createAftersale" -> createAftersale(payload, operator, roleKey);
            case "processAftersale" -> processAftersale(payload, operator, roleKey);
            case "confirmCostSettlement" -> confirmCostSettlement(payload, operator, roleKey);
            case "exportCostSettlement" -> exportCostSettlement(payload, operator, roleKey);
            case "saveUser" -> saveUser(payload, operator, roleKey);
            case "toggleUserStatus" -> toggleUserStatus(payload, operator, roleKey);
            case "resetUserPassword" -> resetUserPassword(payload, operator, roleKey);
            case "deleteOrder" -> deleteOrder(payload, operator, roleKey);
            case "deletePlan" -> deletePlanRecord(payload, operator, roleKey);
            case "deleteWorkOrder" -> deleteWorkOrderRecord(payload, operator, roleKey);
            case "deleteDispatch" -> deleteDispatchRecord(payload, operator, roleKey);
            case "deleteReport" -> deleteReportRecord(payload, operator, roleKey);
            case "deleteInspection" -> deleteInspectionRecord(payload, operator, roleKey);
            case "deleteDefect" -> deleteDefectRecord(payload, operator, roleKey);
            case "deletePurchaseOrder" -> deletePurchaseOrderRecord(payload, operator, roleKey);
            case "deleteDelivery" -> deleteDeliveryRecord(payload, operator, roleKey);
            case "deleteAlarm" -> deleteAlarmRecord(payload, operator, roleKey);
            case "deleteAftersale" -> deleteAftersaleRecord(payload, operator, roleKey);
            case "deleteCostSettlement" -> deleteCostSettlementRecord(payload, operator, roleKey);
            case "deleteInboundTask" -> deleteInboundTask(payload, operator, roleKey);
            case "deleteIssueTask" -> deleteIssueTask(payload, operator, roleKey);
            default -> throw new BusinessException("未知动作: " + req.getAction());
        };
        if(!referencePreview)mesSnapshotService.invalidateSnapshotCache();
        return result;
        }
    }

    /**
     * 质检模块判定通过后，为成品质检单生成成品入库任务并同步工单进度。
     * 抽检放行时入库数量按送检批次（submitQty）扣减抽检不合格数，而不是仅用抽检台数。
     */
    @Transactional
    public void afterInspectionPassed(QualityInspection qi, String operator, String roleKey) {
        if (qi == null || qi.getInspectionNo() == null) {
            return;
        }
        WorkOrder wo = qi.getWorkOrderId() != null
                ? workOrderMapper.getWorkOrderById(qi.getWorkOrderId()) : null;
        if (!isFinishedProductInspection(qi, wo)) {
            return;
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> inspExtra = runtime.getExtras()
                .getOrDefault("inspection:" + qi.getInspectionNo(), Map.of());
        boolean alreadyInbound = runtime.getInboundTasks().stream()
                .anyMatch(t -> qi.getInspectionNo().equals(String.valueOf(t.get("refNo")))
                        && !"已取消".equals(String.valueOf(t.get("status"))));
        if (alreadyInbound || hasPersistedProductInbound(qi)) {
            return;
        }

        int submitQty = inspectionSubmitQty(qi.getInspectionNo());
        int sampleQual = intVal(qi.getQualifiedQuantity());
        int sampleUnqual = intVal(qi.getUnqualifiedQuantity());
        int sampleQty = intVal(qi.getSampleQuantity());
        int qualQty = resolveInboundReleaseQty(submitQty, sampleQual, sampleUnqual, sampleQty);
        if (qualQty <= 0 && wo != null && wo.getPlannedQuantity() != null) {
            qualQty = Math.max(0, wo.getPlannedQuantity().intValue() - sampleUnqual);
        }
        if (qualQty <= 0) {
            qualQty = Math.max(sampleQty, 1);
        }

        ensureInspectionProductModel(runtime, qi, wo);
        addInboundTask(runtime, "质检合格", qi.getInspectionNo(), wo, qi, qualQty);
        pushWarehouseInboundNotice(runtime, qi, wo, qualQty, operator);
        notifyWarehouseInboundPersisted(qi, wo, qualQty);

        String dispatchNo = String.valueOf(inspExtra.getOrDefault("dispatchId", ""));
        DispatchTask dispatch = findDispatchByNo(dispatchNo);
        LocalDateTime now = LocalDateTime.now();
        if (dispatch != null) {
            dispatch.setStatus("COMPLETED");
            dispatch.setUpdatedAt(now);
            dispatchTaskMapper.updateDispatch(dispatch);
        }
        if (wo != null) {
            BigDecimal current = wo.getQualifiedQuantity() != null ? wo.getQualifiedQuantity() : BigDecimal.ZERO;
            wo.setQualifiedQuantity(current.add(BigDecimal.valueOf(qualQty)));
            syncWorkOrderStatus(wo);
            syncPlanProgress(wo, qualQty);
            wo.setUpdatedAt(now);
            workOrderMapper.updateWorkOrder(wo);
        }
        appendLog(runtime, "质量管理", "质检通过，生成入库任务 " + qualQty + " 台",
                qi.getInspectionNo(), operator, roleKey != null ? roleKey : "quality");
        mesRuntimeStore.save(runtime);
        // 质检通过不走 /mes/action，必须主动失效快照，否则仓储端 30s 内仍看到旧空列表
        mesSnapshotService.invalidateSnapshotCache();
    }

    /**
     * 将已通过的成品质检单补齐为 Redis 待入库任务（修复历史漏单 / Redis 丢失）。
     * @return 新创建的入库任务数
     */
    @Transactional
    public int syncInboundTasksFromPassedInspections() {
        MesRuntimeState runtime = mesRuntimeStore.load();
        int created = 0;
        LocalDateTime cutoff = LocalDateTime.now().minusDays(14);
        for (QualityInspection qi : qualityInspectionMapper.inspectionList()) {
            if (qi == null || !"PASSED".equals(qi.getInspectionStatus())) {
                continue;
            }
            if (qi.getInspectedAt() != null && qi.getInspectedAt().isBefore(cutoff)) {
                continue;
            }
            WorkOrder wo = qi.getWorkOrderId() != null
                    ? workOrderMapper.getWorkOrderById(qi.getWorkOrderId()) : null;
            if (!isFinishedProductInspection(qi, wo)) {
                continue;
            }
            if (hasPersistedProductInbound(qi)) {
                continue;
            }
            boolean exists = runtime.getInboundTasks().stream()
                    .anyMatch(t -> qi.getInspectionNo().equals(String.valueOf(t.get("refNo")))
                            && !"已取消".equals(String.valueOf(t.get("status"))));
            if (exists) {
                continue;
            }
            Map<String, Object> inspExtra = runtime.getExtras()
                    .getOrDefault("inspection:" + qi.getInspectionNo(), Map.of());
            int submitQty = inspectionSubmitQty(qi.getInspectionNo());
            int sampleQual = intVal(qi.getQualifiedQuantity());
            int sampleUnqual = intVal(qi.getUnqualifiedQuantity());
            int sampleQty = intVal(qi.getSampleQuantity());
            int qualQty = resolveInboundReleaseQty(submitQty, sampleQual, sampleUnqual, sampleQty);
            if (qualQty <= 0 && wo != null && wo.getPlannedQuantity() != null) {
                qualQty = Math.max(0, wo.getPlannedQuantity().intValue() - sampleUnqual);
            }
            if (qualQty <= 0) {
                qualQty = Math.max(sampleQty, 1);
            }
            ensureInspectionProductModel(runtime, qi, wo);
            addInboundTask(runtime, "质检合格", qi.getInspectionNo(), wo, qi, qualQty);
            // 仅对近期通过的单据补发通知，避免历史补齐刷屏
            boolean recent = qi.getInspectedAt() == null
                    || qi.getInspectedAt().isAfter(LocalDateTime.now().minusHours(12));
            if (recent) {
                pushWarehouseInboundNotice(runtime, qi, wo, qualQty, "system");
                notifyWarehouseInboundPersisted(qi, wo, qualQty);
            }
            created++;
        }
        if (created > 0) {
            mesRuntimeStore.save(runtime);
            mesSnapshotService.invalidateSnapshotCache();
        }
        return created;
    }

    /**
     * 抽检判定通过后的成品入库数量：
     * 有送检批次时按「送检数 - 抽检不合格」放行；否则回退抽检合格数 / 抽样数。
     */
    static int resolveInboundReleaseQty(int submitQty, int sampleQualified,
                                        int sampleUnqualified, int sampleQty) {
        int unqual = Math.max(0, sampleUnqualified);
        if (submitQty > 0) {
            return Math.max(0, submitQty - unqual);
        }
        if (sampleQualified > 0) {
            return sampleQualified;
        }
        if (sampleQty > 0) {
            return Math.max(0, sampleQty - unqual);
        }
        return 0;
    }

    /** 读取操作员提交质检时的数量（Redis 运行时扩展字段）。 */
    public int inspectionSubmitQty(String inspectionNo) {
        if (inspectionNo == null || inspectionNo.isBlank()) {
            return 0;
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = runtime.getExtras()
                .getOrDefault("inspection:" + inspectionNo, Map.of());
        int quantity = intVal(extra.get("submitQty"));
        if (quantity > 0) return quantity;
        return intVal(qualityInspectionMapper.openedBatchQuantity(inspectionNo));
    }

    /** List projection only: one read-only runtime snapshot, bounded SQL batches for missing evidence. */
    public Map<String,Integer> inspectionSubmitQuantities(Collection<String> inspectionNos) {
        var numbers=inspectionNos.stream().filter(Objects::nonNull).filter(s->!s.isBlank()).distinct().toList();
        if(numbers.isEmpty())return Map.of();var result=new HashMap<String,Integer>();var runtime=mesRuntimeStore.loadReadOnly();var missing=new ArrayList<String>();
        for(String number:numbers){int quantity=intVal(runtime.getExtras().getOrDefault("inspection:"+number,Map.of()).get("submitQty"));result.put(number,Math.max(quantity,0));if(quantity<=0)missing.add(number);}
        for(int offset=0;offset<missing.size();offset+=500){
            var batch=missing.subList(offset,Math.min(offset+500,missing.size()));
            for(var row:qualityInspectionMapper.openedBatchQuantities(batch)){String number=Objects.toString(row.get("inspectionNo"),"");if(result.containsKey(number))result.put(number,intVal(row.get("batchQuantity")));}
        }
        return result;
    }

    // —— 订单 ——

    private Map<String, Object> createOrder(Map<String, Object> p, String operator, String roleKey) {
        LocalDateTime now = LocalDateTime.now();
        User user = findUserByUsername(operator);
        String orderNo = nextNo("CO", customerOrderMapper.customerOrderList(), CustomerOrder::getOrderNo);

        String customerName = str(p, "customerName");
        if (customerName.isBlank()) {
            customerName = resolveCustomerName(p.get("customerId"));
        }
        if (customerName.isBlank()) {
            throw new BusinessException("请选择客户");
        }

        String productModel = str(p, "productModel");
        // New assistant supplies an explicit product ID; legacy callers keep their existing resolution.
        Material material = p.containsKey("materialId")
                ? materialMapper.getMaterialById(Long.valueOf(String.valueOf(p.get("materialId"))))
                : resolveFinishedMaterial(productModel);
        if (p.containsKey("materialId") && (material == null || !"FINISHED".equals(material.getMaterialType())
                || !Integer.valueOf(1).equals(material.getStatus()))) {
            throw new BusinessException("所选产品不存在或已停用");
        }
        if (material == null) {
            throw new BusinessException("未找到产品型号对应的成品物料：" + productModel);
        }

        BigDecimal quantity = decimal(p.get("quantity"));
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("订购数量必须大于 0");
        }
        BigDecimal unitPrice = material.getStandardCost() != null ? material.getStandardCost() : BigDecimal.ZERO;
        BigDecimal lineAmount = decimal(p.get("amount"));
        if (lineAmount.compareTo(BigDecimal.ZERO) <= 0) {
            lineAmount = unitPrice.multiply(quantity);
        }

        CustomerOrder order = new CustomerOrder();
        order.setOrderNo(orderNo);
        order.setCustomerName(customerName);
        order.setCustomerContact(str(p, "receiverName"));
        order.setCustomerPhone(str(p, "receiverPhone"));
        order.setOrderDate(LocalDate.now());
        order.setRequiredDeliveryDate(parseDate(str(p, "deliveryDate")));
        order.setOrderAmount(lineAmount);
        order.setAuditStatus("PENDING");
        order.setCreatedBy(user != null ? user.getUserId() : null);
        order.setRemark(str(p, "remark"));
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        customerOrderMapper.insertCustomerOrder(order);

        CustomerOrderItem item = new CustomerOrderItem();
        item.setOrderId(order.getOrderId());
        item.setMaterialId(material.getMaterialId());
        item.setProductName(productModel.isBlank() ? material.getMaterialName() : productModel);
        item.setSpecification(str(p, "panelType"));
        item.setQuantity(quantity);
        item.setUnit("台");
        item.setUnitPrice(unitPrice);
        item.setLineAmount(lineAmount);
        item.setDeliveryDate(order.getRequiredDeliveryDate());
        item.setItemStatus("PENDING");
        item.setCreatedAt(now);
        item.setUpdatedAt(now);
        customerOrderItemMapper.insertOrderItem(item);

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "order:" + orderNo);
        extra.put("customerId", p.get("customerId"));
        extra.put("productModel", str(p, "productModel"));
        extra.put("panelType", str(p, "panelType", "LCD"));
        extra.put("quantity", intVal(p.get("quantity")));
        appendLog(runtime, "订单管理", "创建订单", orderNo, operator, roleKey);
        mesRuntimeStore.save(runtime);

        return Map.of("id", orderNo, "status", "待审核");
    }

    private boolean auditOrder(Map<String, Object> p, String operator, String roleKey) {
        String orderNo = str(p, "orderId");
        boolean passLegacy = bool(p, "pass");
        String actionRaw = str(p, "action");
        String action = !actionRaw.isBlank()
                ? actionRaw
                : (passLegacy ? "pass" : "reject");
        String reason = str(p, "reason");
        CustomerOrder order = findOrderByNo(orderNo);
        if (order == null || !"PENDING".equals(order.getAuditStatus())) {
            throw new BusinessException("订单状态不允许审核");
        }
        if (!"pass".equals(action) && reason.isBlank()) {
            throw new BusinessException("驳回、要求补充资料或暂缓审核时必须填写原因");
        }
        LocalDateTime now = LocalDateTime.now();
        User user = findUserByUsername(operator);
        switch (action) {
            case "pass" -> order.setAuditStatus("PLAN_PENDING");
            case "reject" -> order.setAuditStatus("REJECTED");
            case "supplement", "defer" -> order.setAuditStatus("PENDING");
            default -> throw new BusinessException("未知审核动作：" + action);
        }
        order.setAuditAt(now);
        order.setUpdatedAt(now);
        if (user != null) {
            order.setAuditUserId(user.getUserId());
        }
        if (!reason.isBlank()) {
            order.setAuditOpinion(reason);
        }
        customerOrderMapper.updateCustomerOrder(order);

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "order:" + orderNo);
        extra.put("auditFlag", "supplement".equals(action) ? "待补充资料"
                : ("defer".equals(action) ? "暂缓审核" : ""));
        appendOrderAuditRecord(extra, action, reason, operator, user, now);
        String logAction = switch (action) {
            case "pass" -> "审核通过，已同步计划员与采购员";
            case "reject" -> "审核驳回";
            case "supplement" -> "要求补充资料";
            case "defer" -> "暂缓审核";
            default -> "订单审核";
        };
        appendLog(runtime, "订单管理", logAction, orderNo, operator, roleKey);
        if ("pass".equals(action)) {
            try {
                purchaseService.calculateRequirements();
                appendLog(runtime, "采购管理", "订单审核触发缺料重算", orderNo, operator, "purchase");
            } catch (Exception ex) {
                appendLog(runtime, "采购管理", "缺料重算失败: " + ex.getMessage(), orderNo, operator, "purchase");
            }
        }
        mesRuntimeStore.save(runtime);
        return true;
    }

    @SuppressWarnings("unchecked")
    private void appendOrderAuditRecord(Map<String, Object> extra, String action, String reason,
                                        String operator, User user, LocalDateTime now) {
        List<Map<String, Object>> records = new ArrayList<>();
        Object existing = extra.get("auditRecords");
        if (existing instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    records.add(new LinkedHashMap<>((Map<String, Object>) map));
                }
            }
        }
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("id", "AR" + now.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        record.put("action", action);
        record.put("actionLabel", auditActionLabel(action));
        record.put("reason", reason);
        record.put("operator", operator);
        record.put("operatorName", user != null ? user.getRealName() : operator);
        record.put("createdAt", fmt(now));
        records.add(0, record);
        extra.put("auditRecords", records);
    }

    private String auditActionLabel(String action) {
        return switch (action) {
            case "pass" -> "审核通过";
            case "reject" -> "驳回作废";
            case "supplement" -> "要求补充资料";
            case "defer" -> "暂缓审核";
            default -> action;
        };
    }

    public Map<String, Object> recognizeOrderAttachment(Map<String, Object> body) {
        String fileName = str(body, "fileName");
        String orderId = str(body, "orderId");
        return orderOcrService.recognize(fileName, orderId);
    }

    private boolean submitOrder(Map<String, Object> p, String operator, String roleKey) {
        String orderNo = str(p, "orderId");
        CustomerOrder order = findOrderByNo(orderNo);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        order.setAuditStatus("PENDING");
        order.setUpdatedAt(LocalDateTime.now());
        customerOrderMapper.updateCustomerOrder(order);
        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "订单管理", "提交审核", orderNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean submitOrderToPlanner(Map<String, Object> p, String operator, String roleKey) {
        String orderNo = str(p, "orderId");
        CustomerOrder order = findOrderByNo(orderNo);
        if (order == null || !"APPROVED".equals(order.getAuditStatus())) {
            throw new BusinessException("订单状态不允许提交计划员");
        }
        order.setAuditStatus("PLAN_PENDING");
        order.setUpdatedAt(LocalDateTime.now());
        customerOrderMapper.updateCustomerOrder(order);
        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "订单管理", "提交计划员", orderNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 计划 ——

    private Map<String, Object> createPlan(Map<String, Object> p, String operator, String roleKey) {
        String orderNo = str(p, "orderId");
        if(reviewVersions!=null){reviewVersions.lockOrders(List.of(orderNo));reviewVersions.requireCurrent(str(p,"reviewVersion"));}
        CustomerOrder order = findOrderByNo(orderNo);
        if (order == null || !List.of("PLAN_PENDING", "APPROVED").contains(order.getAuditStatus())) {
            throw new BusinessException("订单状态不允许创建计划，请确认订单已审核通过并处于待计划状态");
        }
        LocalDateTime now = LocalDateTime.now();
        User planner = findUserByUsername(operator);
        String planNo = nextNo("PP", productionPlanMapper.planList(), ProductionPlan::getPlanNo);

        ProductionPlan plan = new ProductionPlan();
        plan.setPlanNo(planNo);
        plan.setPlanName("计划-" + orderNo);
        plan.setSourceOrderId(order.getOrderId());
        plan.setPlannedStartDate(parseDate(str(p, "planStart")));
        plan.setPlannedEndDate(parseDate(str(p, "planEnd")));
        plan.setPriority(str(p, "priority", "NORMAL"));
        plan.setPlanStatus("DRAFT");
        plan.setPlannerId(planner != null ? planner.getUserId() : null);
        plan.setRemark(str(p, "remark"));
        plan.setVersionNo("V1");
        plan.setSchedulingMode("MANUAL");
        plan.setCreatedAt(now);
        plan.setUpdatedAt(now);
        productionPlanMapper.insertPlan(plan);

        CustomerOrderItem orderItem = firstOrderItem(order.getOrderId());
        if (orderItem != null) {
            int plannedQty = p.containsKey("plannedQty")
                    ? intVal(p.get("plannedQty"))
                    : orderItem.getQuantity().intValue();
            ProductionPlanItem planItem = new ProductionPlanItem();
            planItem.setPlanId(plan.getPlanId());
            planItem.setOrderItemId(orderItem.getOrderItemId());
            planItem.setMaterialId(orderItem.getMaterialId());
            planItem.setPlannedQuantity(BigDecimal.valueOf(plannedQty));
            planItem.setCompletedQuantity(BigDecimal.ZERO);
            planItem.setPlannedStartDate(plan.getPlannedStartDate());
            planItem.setPlannedEndDate(plan.getPlannedEndDate());
            planItem.setItemStatus("PENDING");
            planItem.setCreatedAt(now);
            planItem.setUpdatedAt(now);
            productionPlanItemMapper.insertPlanItem(planItem);
        }

        order.setAuditStatus("PLANNED");
        order.setUpdatedAt(now);
        customerOrderMapper.updateCustomerOrder(order);

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "计划管理", "创建生产计划", planNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return Map.of("id", planNo);
    }

    private Map<String, Object> previewPlanAgent(Map<String, Object> p, String operator, String roleKey) {
        String revision=reviewVersions!=null?reviewVersions.current():null;
        String orderNo = str(p, "orderId");
        LocalDate planStart = parseDate(str(p, "planStart"));
        LocalDate planEnd = parseDate(str(p, "planEnd"));
        Map<String, Object> analysis = plannerAgentService.analyze(orderNo, planStart, planEnd);
        if(reviewVersions!=null){reviewVersions.requireCurrent(revision);analysis.put("reviewVersion",revision);}
        analysis.put("agentRole", "planner");
        analysis.put("operator", operator);
        return analysis;
    }

    private Map<String, Object> agentCreatePlan(Map<String, Object> p, String operator, String roleKey) {
        if(reviewVersions!=null){reviewVersions.lockOrders(List.of(str(p,"orderId")));reviewVersions.requireCurrent(str(p,"reviewVersion"));}
        String orderNo = str(p, "orderId");
        LocalDate planStart = parseDate(str(p, "planStart"));
        LocalDate planEnd = parseDate(str(p, "planEnd"));
        boolean autoSubmit = !"false".equalsIgnoreCase(str(p, "autoSubmit", "true"));

        Map<String, Object> analysis = plannerAgentService.analyze(orderNo, planStart, planEnd);
        int recommendedPlanQty = analysis.get("recommendedPlanQty") instanceof Number n ? n.intValue() : 0;
        if (p.containsKey("plannedQty")) {
            int overrideQty = intVal(p.get("plannedQty"));
            if (overrideQty > 0) {
                recommendedPlanQty = overrideQty;
            }
        }
        if (recommendedPlanQty <= 0) {
            throw new BusinessException(String.valueOf(analysis.getOrDefault("recommendation",
                    "库存充足，无需排产，请安排成品仓直接发货")));
        }

        Map<String, Object> createPayload = new LinkedHashMap<>(p);
        createPayload.put("orderId", orderNo);
        createPayload.put("planStart", planStart.toString());
        createPayload.put("planEnd", planEnd.toString());
        createPayload.put("plannedQty", recommendedPlanQty);
        createPayload.put("remark", truncateRemark("Agent智能排产：" + analysis.get("summary"), 500));
        if(reviewVersions!=null)createPayload.put("reviewVersion",reviewVersions.current());
        Map<String, Object> created = createPlan(createPayload, operator, roleKey);
        String planNo = String.valueOf(created.get("id"));

        publishPlan(Map.of("planId", planNo), operator, roleKey);
        if (autoSubmit) {
            submitPlanToManager(Map.of("planId", planNo), operator, roleKey);
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "plan:" + planNo);
        extra.put("agentRecommendation", analysis);
        extra.put("agentGenerated", true);
        extra.put("dispatchSuggestions", analysis.get("dispatchSuggestions"));
        if(reviewVersions!=null)extra.put("reviewVersion",reviewVersions.current());
        appendLog(runtime, "计划Agent", "智能排产并提交主管", planNo, operator, roleKey);
        mesRuntimeStore.save(runtime);

        Map<String, Object> result = new LinkedHashMap<>(created);
        result.put("agentRecommendation", analysis);
        result.put("status", autoSubmit ? "已提交" : "已发布");
        result.put("message", autoSubmit
                ? "Agent 已创建生产计划并提交生产主管，主管可直接按建议派工"
                : "Agent 已创建并发布生产计划");
        return result;
    }

    private Map<String, Object> previewSmartPlans(Map<String, Object> p, String operator, String roleKey) {
        String revision=reviewVersions!=null?reviewVersions.current():null;
        Map<String, Object> result = plannerAgentService.generateSmartPlanProposals();
        if(reviewVersions!=null){reviewVersions.requireCurrent(revision);result.put("reviewVersion",revision);}
        result.put("agentRole", "planner");
        result.put("operator", operator);
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> generateSmartPlans(Map<String, Object> p, String operator, String roleKey) {
        if(reviewVersions!=null){reviewVersions.lockPendingOrders();reviewVersions.requireCurrent(str(p,"reviewVersion"));}
        List<String> orderIds = p.get("orderIds") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
        boolean autoPublish = !"false".equalsIgnoreCase(str(p, "autoPublish", "true"));

        Map<String, Map<String, Object>> overrideByOrder = new LinkedHashMap<>();
        if (p.get("proposals") instanceof List<?> overrideList) {
            for (Object item : overrideList) {
                if (item instanceof Map<?, ?> raw) {
                    Map<String, Object> ov = (Map<String, Object>) raw;
                    String orderNo = String.valueOf(ov.get("orderId"));
                    if (!orderNo.isBlank() && !"null".equals(orderNo)) {
                        overrideByOrder.put(orderNo, ov);
                    }
                }
            }
        }

        Map<String, Object> preview = plannerAgentService.generateSmartPlanProposals();
        List<Map<String, Object>> proposals = (List<Map<String, Object>>) preview.get("proposals");

        List<Map<String, Object>> created = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        for (Map<String, Object> proposal : proposals) {
            String orderNo = String.valueOf(proposal.get("orderId"));
            if (!orderIds.isEmpty() && !orderIds.contains(orderNo)) {
                continue;
            }
            Map<String, Object> override = overrideByOrder.get(orderNo);
            if (override != null) {
                mergeProposalOverride(proposal, override);
            }
            if (!Boolean.TRUE.equals(proposal.get("feasible"))) {
                skipped.add(orderNo + "（" + proposal.get("planStatus") + "）");
                continue;
            }
            int planQty = intVal(proposal.get("planQuantity"));
            if (planQty <= 0) {
                skipped.add(orderNo + "（计划数量为0）");
                continue;
            }

            Map<String, Object> createPayload = new LinkedHashMap<>();
            createPayload.put("orderId", orderNo);
            createPayload.put("planStart", proposal.get("planStart"));
            createPayload.put("planEnd", proposal.get("planEnd"));
            createPayload.put("plannedQty", planQty);
            createPayload.put("priority", priorityToDb(String.valueOf(proposal.get("priorityLevel"))));
            createPayload.put("remark", truncateRemark("智能生成：" + proposal.get("recommendation"), 500));

            if(reviewVersions!=null)createPayload.put("reviewVersion",reviewVersions.current());
            Map<String, Object> planCreated = createPlan(createPayload, operator, roleKey);
            String planNo = String.valueOf(planCreated.get("id"));

            if (autoPublish) {
                publishPlan(Map.of("planId", planNo), operator, roleKey);
            }

            MesRuntimeState runtime = mesRuntimeStore.load();
            Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "plan:" + planNo);
            extra.put("smartPlanProposal", proposal);
            extra.put("agentGenerated", true);
            extra.put("priorityScore", proposal.get("priorityScore"));
            extra.put("riskWarnings", proposal.get("riskWarnings"));
            appendLog(runtime, "计划管理", "智能生成生产计划", planNo, operator, roleKey);
            mesRuntimeStore.save(runtime);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("planId", planNo);
            row.put("orderId", orderNo);
            row.put("productModel", proposal.get("productModel"));
            row.put("planQuantity", planQty);
            row.put("planStatus", autoPublish ? "已发布" : "草稿");
            created.add(row);
        }

        if (created.isEmpty() && skipped.isEmpty()) {
            throw new BusinessException("没有可生成的生产计划，请先执行智能预览");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("skipped", skipped);
        result.put("createdCount", created.size());
        result.put("message", String.format("已智能生成 %d 份生产计划", created.size()));
        return result;
    }

    private String priorityToDb(String level) {
        return switch (level) {
            case "高" -> "HIGH";
            case "低" -> "LOW";
            default -> "NORMAL";
        };
    }

    private void mergeProposalOverride(Map<String, Object> proposal, Map<String, Object> override) {
        if (override.containsKey("planQuantity")) {
            proposal.put("planQuantity", intVal(override.get("planQuantity")));
        }
        if (override.containsKey("planStart")) {
            proposal.put("planStart", String.valueOf(override.get("planStart")));
        }
        if (override.containsKey("planEnd")) {
            proposal.put("planEnd", String.valueOf(override.get("planEnd")));
        }
        if (override.containsKey("priorityLevel")) {
            proposal.put("priorityLevel", String.valueOf(override.get("priorityLevel")));
        }
        if (override.containsKey("remark")) {
            proposal.put("recommendation", String.valueOf(override.get("remark")));
        }
        if (override.containsKey("feasible")) {
            proposal.put("feasible", Boolean.TRUE.equals(override.get("feasible")));
            if (Boolean.TRUE.equals(override.get("feasible"))) {
                proposal.put("planStatus", "可生成");
            }
        }
    }

    private boolean updatePlan(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        ProductionPlan plan = findPlanByNo(planNo);
        if (plan == null || !List.of("DRAFT", "PUBLISHED").contains(plan.getPlanStatus())) {
            throw new BusinessException("仅草稿或已发布状态的计划可修改");
        }
        LocalDateTime now = LocalDateTime.now();
        if (p.containsKey("planStart")) {
            plan.setPlannedStartDate(parseDate(str(p, "planStart")));
        }
        if (p.containsKey("planEnd")) {
            plan.setPlannedEndDate(parseDate(str(p, "planEnd")));
        }
        if (p.containsKey("priority")) {
            plan.setPriority(str(p, "priority"));
        }
        if (p.containsKey("remark")) {
            plan.setRemark(str(p, "remark"));
        }
        plan.setUpdatedAt(now);
        productionPlanMapper.updatePlan(plan);

        if (p.containsKey("plannedQty")) {
            int qty = intVal(p.get("plannedQty"));
            if (qty > 0) {
                ProductionPlanItem item = productionPlanItemMapper.planItemList().stream()
                        .filter(i -> plan.getPlanId().equals(i.getPlanId()))
                        .findFirst().orElse(null);
                if (item != null) {
                    item.setPlannedQuantity(BigDecimal.valueOf(qty));
                    item.setPlannedStartDate(plan.getPlannedStartDate());
                    item.setPlannedEndDate(plan.getPlannedEndDate());
                    item.setUpdatedAt(now);
                    productionPlanItemMapper.updatePlanItem(item);
                }
            }
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "计划管理", "修改生产计划", planNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private Map<String, Object> agentBatchDispatch(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        if (productionPlanMapper.lockPlanForDispatch(planNo) == null) throw new BusinessException(404, "计划不存在");
        ProductionPlan plan = findPlanByNo(planNo);
        if (plan == null) {
            throw new BusinessException("计划不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = runtime.getExtras().getOrDefault("plan:" + planNo, Map.of());
        if(reviewVersions!=null)reviewVersions.requireCurrent(str(p,"reviewVersion",Objects.toString(extra.get("reviewVersion"),"")));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> suggestions = (List<Map<String, Object>>) extra.get("dispatchSuggestions");
        if (suggestions == null || suggestions.isEmpty()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> agent = (Map<String, Object>) extra.get("agentRecommendation");
            if (agent != null) {
                suggestions = (List<Map<String, Object>>) agent.get("dispatchSuggestions");
            }
        }
        if (suggestions == null || suggestions.isEmpty()) {
            throw new BusinessException("该计划没有 Agent 派工建议，请手动派工");
        }

        WorkOrder wo = workOrderMapper.workOrderList().stream()
                .filter(w -> plan.getPlanId().equals(w.getPlanId()))
                .findFirst()
                .orElse(null);
        if (wo == null) {
            Map<String, Object> woCreated = createWorkOrder(Map.of("planId", planNo), operator, roleKey);
            String woNo = String.valueOf(woCreated.get("id"));
            wo = findWorkOrderByNo(woNo);
        }
        if (wo == null) {
            throw new BusinessException("无法生成工单");
        }

        List<Map<String, Object>> prepared = new ArrayList<>();
        Set<Long> batchUsedOperatorIds = new HashSet<>();
        for (Map<String, Object> sug : suggestions) {
            ProcessStep step = findStepByName(str(sug, "processStep"));
            MesDispatchRecommendService.OperatorPick pick = step != null
                    ? dispatchRecommendService.recommendOperator(step, batchUsedOperatorIds)
                    : null;
            String opUsername = pick != null && pick.username() != null && !pick.username().isBlank()
                    ? pick.username()
                    : str(sug, "operator", str(p, "operator", ""));
            String opName = pick != null && pick.realName() != null && !pick.realName().isBlank()
                    ? pick.realName()
                    : str(sug, "operatorName", str(p, "operatorName", ""));
            Map<String, Object> dispatchPayload = new LinkedHashMap<>();
            dispatchPayload.put("workOrderId", wo.getWorkOrderNo());
            dispatchPayload.put("processStep", sug.get("processStep"));
            dispatchPayload.put("equipment", sug.get("equipment"));
            dispatchPayload.put("planQty", sug.getOrDefault("planQty", wo.getPlannedQuantity()));
            dispatchPayload.put("operator", opUsername);
            dispatchPayload.put("operatorName", opName);
            prepared.add(dispatchPayload);
            User used = findUserByUsername(opUsername);
            if (used != null) {
                batchUsedOperatorIds.add(used.getUserId());
            }
        }
        lockBatchDispatchResources(prepared);
        List<Map<String, Object>> created = new ArrayList<>();
        for (Map<String,Object> row : prepared) created.add(createDispatch(row, operator, roleKey));

        runtime = mesRuntimeStore.load(); // Child work-order/dispatch actions saved newer versions.
        appendLog(runtime, "生产Agent", "按 Agent 建议批量派工", planNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return Map.of("planId", planNo, "workOrderId", wo.getWorkOrderNo(), "dispatches", created, "count", created.size());
    }

    private Map<String, Object> previewSmartDispatch(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        Map<String, Object> result;
        if (planNo == null || planNo.isBlank()) {
            result = dispatchRecommendService.generateAllRecommendations();
        } else {
            result = dispatchRecommendService.generateRecommendations(planNo);
        }
        result.put("operator", operator);
        return result;
    }

    /** Serialize reviewed whole-plan/step dispatches against other assistant confirmations. */
    @Transactional
    public Object executeReviewedDispatch(MesActionRequest request) {
        Map<String,Object> reviewed = request.getPayload();
        String planNo = str(reviewed, "planId");
        if (productionPlanMapper.lockPlanForDispatch(planNo) == null)
            throw new BusinessException(404, "计划不存在");
        if(reviewVersions!=null)reviewVersions.requireCurrent(str(reviewed,"reviewVersion"));
        String step = str(reviewed, "processStep");
        if (step.isBlank() ? dispatchTaskMapper.hasDispatchForPlan(planNo) : dispatchTaskMapper.hasDispatchForStep(planNo, step))
            throw new BusinessException(409, "所选计划或工序已有派工，请查看已有任务");
        if (!(reviewed.get("recommendations") instanceof List<?> values) || values.isEmpty())
            throw new BusinessException(400,"缺少已核对的工序派工明细");
        @SuppressWarnings("unchecked") var checkedRows = (List<Map<String,Object>>) values;
        var checked = dispatchRecommendService.validateRecommendations(planNo,checkedRows);
        if (!Boolean.TRUE.equals(checked.get("canSubmit")))
            throw new BusinessException(409,"人员或设备状态已变化，请重新生成派工方案");
        if ("true".equals(reviewed.get("idleOnly"))) {
            var available = dispatchRecommendService.operatorAvailability();
            for(var row : checkedRows) if(available.stream().noneMatch(u -> Objects.equals(u.get("username"),row.get("recommendedOperator")) && Boolean.TRUE.equals(u.get("idle"))))
                throw new BusinessException(409,"操作员已有在手任务，请重新核对空闲限制");
        }
        if (Boolean.TRUE.equals(reviewed.get("preparePlan"))) {
            if (!"admin".equalsIgnoreCase(request.getRoleKey())) throw new BusinessException(403,"当前角色不能同时发布计划并派工");
            ProductionPlan plan = findPlanByNo(planNo);
            if (plan == null || !List.of("DRAFT","PUBLISHED").contains(plan.getPlanStatus()))
                throw new BusinessException(409,"计划状态已变化，请重新准备派工方案");
            if ("DRAFT".equals(plan.getPlanStatus())) publishPlan(Map.of("planId",planNo),request.getOperator(),request.getRoleKey());
            submitPlanToManager(Map.of("planId",planNo),request.getOperator(),request.getRoleKey());
        }
        if(reviewVersions!=null) {var refreshed=new LinkedHashMap<String,Object>(request.getPayload());refreshed.put("reviewVersion",reviewVersions.current());request.setPayload(refreshed);}
        return execute(request);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> confirmSmartDispatch(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        if (planNo == null || planNo.isBlank()) {
            throw new BusinessException("请指定计划编号");
        }
        // Match reviewed assistant confirmations: acquire before preview starts an RR read view.
        if (productionPlanMapper.lockPlanForDispatch(planNo) == null) throw new BusinessException(404, "计划不存在");

        if(reviewVersions!=null)reviewVersions.requireCurrent(str(p,"reviewVersion"));
        Map<String, Object> preview = dispatchRecommendService.generateRecommendations(planNo);
        List<Map<String, Object>> recommendations;
        if (p.get("recommendations") instanceof List<?> custom && !custom.isEmpty()) {
            recommendations = (List<Map<String, Object>>) custom;
        } else {
            recommendations = (List<Map<String, Object>>) preview.get("recommendations");
        }
        if (recommendations == null || recommendations.isEmpty()) {
            throw new BusinessException("没有可确认的派工推荐");
        }
        if ("true".equals(p.get("idleOnly"))) {
            var available = dispatchRecommendService.operatorAvailability();
            for (var row : recommendations) {
                String username = str(row,"recommendedOperator");
                if (available.stream().noneMatch(u -> username.equals(u.get("username")) && Boolean.TRUE.equals(u.get("idle"))))
                    throw new BusinessException(409,"操作员任务负载已变化或不符合仅空闲限制，请重新生成派工方案");
            }
        }
        Map<String, Object> validation = dispatchRecommendService.validateRecommendations(planNo, recommendations);
        if (Boolean.TRUE.equals(validation.get("hasDanger"))) {
            throw new BusinessException("存在严重冲突，禁止确认派工");
        }

        WorkOrder wo = workOrderMapper.workOrderList().stream()
                .filter(w -> {
                    ProductionPlan plan = findPlanByNo(planNo);
                    return plan != null && plan.getPlanId().equals(w.getPlanId());
                })
                .findFirst().orElse(null);

        String workOrderNo;
        if (wo == null) {
            Map<String, Object> woCreated = createWorkOrder(Map.of("planId", planNo), operator, roleKey);
            workOrderNo = String.valueOf(woCreated.get("id"));
            wo = findWorkOrderByNo(workOrderNo);
        } else {
            workOrderNo = wo.getWorkOrderNo();
        }
        if (wo == null) {
            throw new BusinessException("无法生成正式工单");
        }

        List<Map<String, Object>> prepared = new ArrayList<>();
        Set<Long> batchUsedOperatorIds = new HashSet<>();
        for (Map<String, Object> rec : recommendations) {
            String opUsername = str(rec, "recommendedOperator", str(rec, "operator"));
            String opName = str(rec, "recommendedOperatorName", str(rec, "operatorName"));
            if (opUsername.isBlank()) {
                ProcessStep step = findStepByName(String.valueOf(rec.get("processStep")));
                MesDispatchRecommendService.OperatorPick pick = step != null
                        ? dispatchRecommendService.recommendOperator(step, batchUsedOperatorIds)
                        : null;
                if (pick == null || pick.username() == null || pick.username().isBlank()) {
                    throw new BusinessException("工序「" + rec.get("processStep") + "」暂无可用操作员");
                }
                opUsername = pick.username();
                opName = pick.realName();
            }
            Map<String, Object> dispatchPayload = new LinkedHashMap<>();
            dispatchPayload.put("workOrderId", workOrderNo);
            dispatchPayload.put("processStep", rec.get("processStep"));
            dispatchPayload.put("equipmentCode", rec.get("equipmentCode"));
            dispatchPayload.put("equipment", rec.getOrDefault("equipmentName", rec.get("equipment")));
            dispatchPayload.put("planQty", rec.getOrDefault("planQty", wo.getPlannedQuantity()));
            dispatchPayload.put("operator", opUsername);
            dispatchPayload.put("operatorName", opName);
            prepared.add(dispatchPayload);
            User opUser = findUserByUsername(opUsername);
            if (opUser != null) {
                batchUsedOperatorIds.add(opUser.getUserId());
            }
        }
        lockBatchDispatchResources(prepared);
        List<Map<String, Object>> created = new ArrayList<>();
        for (Map<String,Object> row : prepared) created.add(createDispatch(row, operator, roleKey));

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "plan:" + planNo);
        extra.put("smartDispatchRecommendations", recommendations);
        extra.put("smartDispatchConfirmed", true);
        appendLog(runtime, "生产管理", "智能派工确认并生成工单", workOrderNo, operator, roleKey);
        mesRuntimeStore.save(runtime);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("planId", planNo);
        result.put("workOrderId", workOrderNo);
        result.put("dispatches", created);
        result.put("count", created.size());
        result.put("message", String.format("已生成工单 %s 并确认 %d 条派工", workOrderNo, created.size()));
        return result;
    }

    private boolean publishPlan(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        ProductionPlan plan = findPlanByNo(planNo);
        if (plan == null || !"DRAFT".equals(plan.getPlanStatus())) {
            throw new BusinessException("计划状态不允许发布");
        }
        plan.setPlanStatus("PUBLISHED");
        plan.setUpdatedAt(LocalDateTime.now());
        productionPlanMapper.updatePlan(plan);
        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "计划管理", "发布生产计划", planNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean submitPlanToManager(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        ProductionPlan plan = findPlanByNo(planNo);
        if (plan == null || !"PUBLISHED".equals(plan.getPlanStatus())) {
            throw new BusinessException("计划状态不允许提交主管");
        }
        LocalDateTime now = LocalDateTime.now();
        plan.setPlanStatus("SUBMITTED");
        plan.setApprovedAt(now);
        plan.setUpdatedAt(now);
        productionPlanMapper.updatePlan(plan);
        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "计划管理", "提交生产主管", planNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        if(trainingEvents!=null)trainingEvents.planSubmitted(planNo);
        return true;
    }

    // —— 工单 ——

    private Map<String, Object> createWorkOrder(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        if (productionPlanMapper.lockPlanForDispatch(planNo) == null) throw new BusinessException(404, "计划不存在");
        ProductionPlan plan = findPlanByNo(planNo);
        if (plan == null || !"SUBMITTED".equals(plan.getPlanStatus())) {
            throw new BusinessException("计划状态不允许创建工单");
        }
        LocalDateTime now = LocalDateTime.now();
        User manager = findUserByUsername(operator);
        String woNo = nextNo("WO", workOrderMapper.workOrderList(), WorkOrder::getWorkOrderNo);

        CustomerOrderItem item = firstOrderItem(plan.getSourceOrderId());
        Long materialId = item != null ? item.getMaterialId() : null;
        if (materialId == null) {
            Material material = resolveFinishedMaterial(orderProductModel(plan.getSourceOrderId()));
            if (material != null) {
                materialId = material.getMaterialId();
            }
        }
        if (materialId == null) {
            throw new BusinessException("未找到订单对应的成品物料，无法生成工单");
        }
        Long routeId = resolveRouteId(materialId);
        ProductionPlanItem planItem = findPlanItem(plan.getPlanId(), materialId);

        WorkOrder wo = new WorkOrder();
        wo.setWorkOrderNo(woNo);
        wo.setPlanId(plan.getPlanId());
        wo.setPlanItemId(planItem != null ? planItem.getPlanItemId() : null);
        wo.setMaterialId(materialId);
        wo.setRouteId(routeId);
        wo.setPlannedQuantity(planItem != null ? planItem.getPlannedQuantity()
                : (item != null ? item.getQuantity() : BigDecimal.ONE));
        wo.setCompletedQuantity(BigDecimal.ZERO);
        wo.setQualifiedQuantity(BigDecimal.ZERO);
        wo.setUnqualifiedQuantity(BigDecimal.ZERO);
        if (plan.getPlannedStartDate() != null) {
            wo.setPlannedStartTime(plan.getPlannedStartDate().atStartOfDay());
        }
        if (plan.getPlannedEndDate() != null) {
            wo.setPlannedEndTime(plan.getPlannedEndDate().atTime(23, 59, 59));
        }
        wo.setStatus("DRAFT");
        wo.setCreatedBy(manager != null ? manager.getUserId() : null);
        wo.setCreatedAt(now);
        wo.setUpdatedAt(now);
        workOrderMapper.insertWorkOrder(wo);

        plan.setPlanStatus("EXECUTING");
        plan.setUpdatedAt(now);
        productionPlanMapper.updatePlan(plan);

        CustomerOrder order = customerOrderMapper.getCustomerOrderById(plan.getSourceOrderId());
        if (order != null) {
            order.setAuditStatus("PRODUCING");
            order.setUpdatedAt(now);
            customerOrderMapper.updateCustomerOrder(order);
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        applyWorkOrderRelease(wo, manager, now, runtime, woNo);
        appendLog(runtime, "生产管理", "创建并下达生产工单", woNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return Map.of("id", woNo);
    }

    private boolean releaseWorkOrder(Map<String, Object> p, String operator, String roleKey) {
        String woNo = str(p, "woId");
        WorkOrder wo = findWorkOrderByNo(woNo);
        if (wo == null || !"DRAFT".equals(wo.getStatus())) {
            throw new BusinessException("工单状态不允许下达");
        }
        LocalDateTime now = LocalDateTime.now();
        User user = findUserByUsername(operator);

        MesRuntimeState runtime = mesRuntimeStore.load();
        applyWorkOrderRelease(wo, user, now, runtime, woNo);
        appendLog(runtime, "生产管理", "下达工单", woNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private void applyWorkOrderRelease(WorkOrder wo, User user, LocalDateTime now,
                                       MesRuntimeState runtime, String woNo) {
        wo.setStatus("RELEASED");
        wo.setReleasedBy(user != null ? user.getUserId() : null);
        wo.setReleasedAt(now);
        wo.setUpdatedAt(now);
        workOrderMapper.updateWorkOrder(wo);

        createIssueTasksFromBom(wo, runtime, woNo, now);
    }

    private void ensureWorkOrderReadyForDispatch(WorkOrder wo, String woNo, String operator, String roleKey) {
        if ("DRAFT".equals(wo.getStatus())) {
            LocalDateTime now = LocalDateTime.now();
            User user = findUserByUsername(operator);
            MesRuntimeState runtime = mesRuntimeStore.load();
            applyWorkOrderRelease(wo, user, now, runtime, woNo);
            appendLog(runtime, "生产管理", "下达工单", woNo, operator, roleKey);
            mesRuntimeStore.save(runtime);
        } else if ("RUNNING".equals(wo.getStatus())) {
            wo.setStatus("PRODUCING");
            wo.setUpdatedAt(LocalDateTime.now());
            workOrderMapper.updateWorkOrder(wo);
        }
    }

    // —— 派工 ——

    /** Lock the complete resource set before the first dispatch locks an existing work order. */
    private void lockBatchDispatchResources(List<Map<String,Object>> rows) {
        Map<Long,String> operators = new TreeMap<>();
        Set<Long> equipmentIds = new TreeSet<>();
        for (Map<String,Object> row : rows) {
            User selected = findUserByUsername(str(row,"operator"));
            if (selected == null) throw new BusinessException("请先核对每道工序的操作员");
            operators.put(selected.getUserId(),selected.getUsername());
            Equipment machine = findEquipmentByCode(str(row,"equipmentCode"));
            if (machine == null) machine = findEquipmentByName(str(row,"equipment"));
            if (machine == null) throw new BusinessException("请选择真实可用的生产设备");
            equipmentIds.add(machine.getEquipmentId());
        }
        for (Map.Entry<Long,String> entry : operators.entrySet()) {
            User locked = userMapper.lockByUsername(entry.getValue());
            if (locked == null || !Objects.equals(locked.getUserId(),entry.getKey())) {
                throw new BusinessException("人员资料已变化，请重新核对派工");
            }
            requireActiveOperator(locked);
        }
        for (Long id : equipmentIds) {
            if (MesDispatchRecommendService.isUnavailableForProduction(equipmentMapper.lockById(id))) {
                throw new BusinessException("设备状态已变化，请重新核对派工");
            }
        }
    }

    private Map<String, Object> createDispatch(Map<String, Object> p, String operator, String roleKey) {
        // Acquire FK parents in the same resource order as receipt/report paths.
        User opUser = resolveOperator(p);
        if (opUser == null) throw new BusinessException("未找到操作员：" + str(p, "operator"));
        String woNo = str(p, "workOrderId");
        WorkOrder wo = findWorkOrderByNo(woNo);
        if (wo == null) {
            throw new BusinessException("未找到生产工单：" + woNo);
        }
        Equipment eq = findEquipmentByCode(str(p, "equipmentCode"));
        if (eq == null) eq = findEquipmentByName(str(p, "equipment"));
        if (eq != null) eq = equipmentMapper.lockById(eq.getEquipmentId());
        if (MesDispatchRecommendService.isUnavailableForProduction(eq)) {
            throw new BusinessException(409, "请选择真实可用的生产设备");
        }
        wo = workOrderMapper.lockById(wo.getWorkOrderId());
        if (wo == null) throw new BusinessException("生产工单已变化，请刷新核对");
        ensureWorkOrderReadyForDispatch(wo, woNo, operator, roleKey);
        if (!List.of("RELEASED", "DISPATCHED", "PRODUCING").contains(wo.getStatus())) {
            throw new BusinessException("工单状态不允许派工（当前：" + MesStatusMapper.toWorkOrderCn(wo.getStatus()) + "）");
        }
        LocalDateTime now = LocalDateTime.now();
        ProcessStep step = findStepByName(str(p, "processStep"));
        OperatorWorkshopCatalog.ensureOperatorWorkshopMatch(opUser, step);
        Map<Long, ProcessStep> stepById = buildStepById();
        List<DispatchTask> openDispatches = dispatchRecommendService.openDispatchList();
        OperatorWorkshopCatalog.ensureDistinctOperatorOnWorkOrder(
                wo.getWorkOrderId(), opUser.getUserId(), null, openDispatches, stepById);
        OperatorWorkshopCatalog.ensureSingleActiveDispatch(
                opUser.getUserId(), null, openDispatches, stepById);
        User assigner = findUserByUsername(operator);
        DispatchTask d = new DispatchTask();
        d.setDispatchNo("TMP-" + UUID.randomUUID());
        d.setWorkOrderId(wo.getWorkOrderId());
        d.setStepId(step != null ? step.getStepId() : 1L);
        d.setOperatorId(opUser != null ? opUser.getUserId() : null);
        d.setEquipmentId(eq != null ? eq.getEquipmentId() : null);
        d.setAssignedQuantity(decimal(p.get("planQty")));
        d.setAcceptedQuantity(BigDecimal.ZERO);
        d.setCompletedQuantity(BigDecimal.ZERO);
        d.setAssignedBy(assigner != null ? assigner.getUserId() : null);
        d.setAssignedAt(now);
        d.setStatus("ASSIGNED");
        d.setCreatedAt(now);
        d.setUpdatedAt(now);
        dispatchTaskMapper.insertDispatch(d);
        // Use the database identity instead of a racing full-list MAX+1 calculation.
        String dispatchNo = "DT" + now.format(YM_FMT) + "-" + d.getDispatchId();
        d.setDispatchNo(dispatchNo);
        dispatchTaskMapper.updateDispatch(d);

        if ("RELEASED".equals(wo.getStatus())) {
            wo.setStatus("DISPATCHED");
        }
        wo.setUpdatedAt(now);
        workOrderMapper.updateWorkOrder(wo);

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "dispatch:" + dispatchNo);
        extra.put("processStep", str(p, "processStep"));
        extra.put("equipment", str(p, "equipment"));
        extra.put("operator", opUser != null ? opUser.getUsername() : str(p, "operator"));
        extra.put("operatorName", str(p, "operatorName", opUser != null ? opUser.getRealName() : ""));
        ProductionWorkshopCatalog.WorkshopDef opWs = OperatorWorkshopCatalog.workshopForOperator(
                opUser != null ? opUser.getUsername() : "");
        if (opWs != null) {
            extra.put("workshopName", opWs.workshopName());
            extra.put("stageName", ProductionWorkshopCatalog.stageByKey(opWs.parentStepKey()) != null
                    ? ProductionWorkshopCatalog.stageByKey(opWs.parentStepKey()).stepName() : "");
        }
        extra.put("planStart", str(p, "planStart", fmt(now)));
        extra.put("planEnd", str(p, "planEnd", ""));
        appendLog(runtime, "生产管理", "派工给 " + extra.get("operatorName"), dispatchNo, operator, roleKey);
        pushDispatchNotice(runtime, dispatchNo, wo.getWorkOrderNo(), step, opUser, eq,
                decimal(p.get("planQty")), assigner, operator);
        mesRuntimeStore.save(runtime);
        return Map.of("id", dispatchNo, "operatorUsername",opUser.getUsername(),
            "operatorName",Objects.toString(opUser.getRealName(),opUser.getUsername()),
            "processStep",step == null ? "" : step.getStepName(), "status","ASSIGNED",
            "notificationStatus","任务已写入本人工作台，待操作员接收");
    }

    /** 派工通知：仅投递给被派工的操作员账号。 */
    private void pushDispatchNotice(MesRuntimeState runtime, String dispatchNo, String workOrderNo,
                                    ProcessStep step, User operator, Equipment equipment,
                                    BigDecimal planQty, User assigner, String assignerUsername) {
        if (operator == null || operator.getUsername() == null || operator.getUsername().isBlank()) {
            return;
        }
        if(trainingEvents!=null){
            trainingEvents.notice("production.dispatch.created",dispatchNo,"OPERATOR",operator.getUsername(),"新派工任务 "+dispatchNo,"工单 "+workOrderNo+" 已派工，请核对工序和设备后接收。","/production/my-dispatch","dispatch",Map.of("workOrderNo",workOrderNo,"dispatchNo",dispatchNo));
            return;
        }
        String stepName = step != null && step.getStepName() != null ? step.getStepName() : "未知工序";
        String equipName = equipment != null ? equipment.getEquipmentName() : "";
        int qty = planQty != null ? planQty.intValue() : 0;
        String fromName = assigner != null && assigner.getRealName() != null && !assigner.getRealName().isBlank()
                ? assigner.getRealName()
                : (assignerUsername != null && !assignerUsername.isBlank() ? assignerUsername : "生产主管");
        Map<String, Object> notice = new LinkedHashMap<>();
        notice.put("id", "DN" + LocalDateTime.now().format(YM_FMT) + operatorNoticeSeq.incrementAndGet());
        notice.put("kind", "dispatch");
        notice.put("targetUsername", operator.getUsername());
        notice.put("title", "新派工任务 " + dispatchNo);
        notice.put("content", String.format("工单 %s · %s%s · 计划 %d 台，请前往「我的派工」接收",
                workOrderNo, stepName,
                equipName.isBlank() ? "" : " · " + equipName, qty));
        notice.put("from", fromName);
        notice.put("link", "/production/my-dispatch");
        notice.put("dispatchNo", dispatchNo);
        notice.put("workOrderNo", workOrderNo);
        notice.put("createdAt", LocalDateTime.now().format(DT_FMT));
        runtime.getOperatorNotices().add(0, notice);
        if (runtime.getOperatorNotices().size() > 200) {
            runtime.setOperatorNotices(new ArrayList<>(runtime.getOperatorNotices().subList(0, 200)));
        }
    }

    public List<Map<String, Object>> listOperatorNotices(String username) {
        if (username == null || username.isBlank()) {
            return List.of();
        }
        String target = username.trim();
        var result = new ArrayList<Map<String,Object>>(mesRuntimeStore.load().getOperatorNotices().stream()
                .filter(n -> target.equals(String.valueOf(n.getOrDefault("targetUsername", "")).trim())).toList());
        if(trainingNotifications!=null){
            result.addAll(trainingNotifications.currentInbox().stream().filter(n->target.equals(n.get("targetUsername"))).toList());
        }
        // Redis notifications are a convenience. Persisted assignments remain the source of truth
        // and must still appear for their recipient after cache loss or the global notice cap.
        User recipient = findUserByUsername(target);
        if (recipient != null) {
            Set<String> known = result.stream().map(n -> str(n,"dispatchNo")).collect(java.util.stream.Collectors.toSet());
            for (DispatchTask task : dispatchTaskMapper.dispatchList()) {
                if (!Objects.equals(recipient.getUserId(),task.getOperatorId()) || !"ASSIGNED".equals(task.getStatus())
                    || known.contains(task.getDispatchNo())) continue;
                result.add(Map.of("id","DISPATCH-" + task.getDispatchNo(),"kind","dispatch","targetUsername",target,
                    "title","待接收派工任务 " + task.getDispatchNo(),"content","已有任务分配给你，请前往我的派工核对工序和设备并接收。",
                    "link","/production/my-dispatch","dispatchNo",task.getDispatchNo(),
                    "createdAt",Objects.toString(task.getAssignedAt(),""),"source","dispatch_task"));
            }
        }
        return result;
    }

    /** A reminder uses the assignee recorded on the still-open dispatch. */
    public Map<String, Object> remindDispatch(String dispatchNo, String expectedUsername, String sender) {
        DispatchTask dispatch = findDispatchByNo(dispatchNo);
        if (dispatch == null || !List.of("ASSIGNED", "ACCEPTED", "PRODUCING", "RUNNING").contains(dispatch.getStatus()))
            throw new BusinessException(409, "该派工已结束或不存在，无法提醒");
        User assignee = dispatch.getOperatorId() == null ? null : userMapper.getUserById(dispatch.getOperatorId());
        if (assignee == null || !expectedUsername.equals(assignee.getUsername()))
            throw new BusinessException(409, "派工接收人已变更，请重新预览");
        if(trainingEvents!=null){
            String eventReference="REMIND-"+java.util.UUID.randomUUID();
            trainingEvents.notice("production.dispatch.reminded",eventReference,"OPERATOR",expectedUsername,"派工任务提醒 "+dispatchNo,"请查看派工 "+dispatchNo+"，按当前工序安排跟进。","/production/my-dispatch","dispatch",Map.of("dispatchNo",dispatchNo));
            return Map.of("dispatchId",dispatchNo,"targetUsername",expectedUsername,"notificationId",eventReference,"message","已提交派工提醒，通知服务将可靠投递");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        String id = "DN-" + java.util.UUID.randomUUID();
        Map<String, Object> notice = Map.of("id", id, "kind", "dispatch", "targetUsername", expectedUsername,
                "title", "派工任务提醒 " + dispatchNo, "content", "请查看派工 " + dispatchNo + "，按当前工序安排跟进。",
                "from", sender, "link", "/production/my-dispatch", "dispatchNo", dispatchNo,
                "createdAt", LocalDateTime.now().format(DT_FMT));
        runtime.getOperatorNotices().add(0, notice);
        if (runtime.getOperatorNotices().size() > 200)
            runtime.setOperatorNotices(new ArrayList<>(runtime.getOperatorNotices().subList(0, 200)));
        mesRuntimeStore.save(runtime);
        return Map.of("dispatchId", dispatchNo, "targetUsername", expectedUsername,
                "notificationId", id, "message", "已向 " + expectedUsername + " 发送派工任务提醒");
    }

    private boolean acceptDispatch(Map<String, Object> p, String operator, String roleKey) {
        String dispatchNo = str(p, "dispatchId");
        DispatchClaim claim = lockDispatchProgress(dispatchNo, operator, true);
        DispatchTask d = claim.dispatch();
        if (d == null || !"ASSIGNED".equals(d.getStatus())) {
            throw new BusinessException("派工状态不允许接收");
        }
        LocalDateTime now = LocalDateTime.now();
        d.setStatus("ACCEPTED");
        d.setAcceptedAt(now);
        d.setUpdatedAt(now);
        dispatchTaskMapper.updateDispatch(d);
        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "现场作业", "接收派工", dispatchNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean startDispatch(Map<String, Object> p, String operator, String roleKey) {
        String dispatchNo = str(p, "dispatchId");
        DispatchClaim claim = lockDispatchProgress(dispatchNo, operator, true);
        DispatchTask d = claim.dispatch();
        if (d == null || !"ACCEPTED".equals(d.getStatus())) {
            throw new BusinessException("派工状态不允许开始生产");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        WorkOrder wo = workOrderMapper.getWorkOrderById(d.getWorkOrderId());
        if (wo != null) {
            createIssueTasksFromBom(wo, runtime, wo.getWorkOrderNo(), LocalDateTime.now());
            ensureDispatchPickReady(runtime, dispatchNo);
        }
        LocalDateTime now = LocalDateTime.now();
        d.setStatus("PRODUCING");
        d.setUpdatedAt(now);
        dispatchTaskMapper.updateDispatch(d);

        if (wo != null) {
            wo.setStatus("PRODUCING");
            wo.setActualStartTime(now);
            wo.setUpdatedAt(now);
            workOrderMapper.updateWorkOrder(wo);
        }
        appendLog(runtime, "现场作业", "开始生产", dispatchNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    /** 生产前领料闸门：须由当前操作员在本派工上完成「一键领料」确认 */
    private void ensureDispatchPickReady(MesRuntimeState runtime, String dispatchNo) {
        if (isDispatchPickReady(runtime, dispatchNo)) {
            return;
        }
        throw new BusinessException("请先点击「一键领料」领齐全部物料后再开始生产");
    }

    /** 操作员查看某派工对应工单的领料任务（附当前库存余量） */
    private List<Map<String, Object>> listPickTasks(Map<String, Object> p) {
        String dispatchNo = str(p, "dispatchId");
        DispatchTask d = findDispatchByNo(dispatchNo);
        if (d == null) {
            throw new BusinessException("派工不存在");
        }
        WorkOrder wo = workOrderMapper.getWorkOrderById(d.getWorkOrderId());
        if (wo == null) {
            return List.of();
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        createIssueTasksFromBom(wo, runtime, wo.getWorkOrderNo(), LocalDateTime.now());
        mesRuntimeStore.save(runtime);
        return buildOperatorPickRows(runtime, wo.getWorkOrderNo(), dispatchNo);
    }

    /** 操作员生产前领料：校验派工归属后按领料任务扣减库存 */
    private boolean pickMaterial(Map<String, Object> p, String operator, String roleKey) {
        String dispatchNo = str(p, "dispatchId");
        DispatchTask d = findDispatchByNo(dispatchNo);
        if (d == null) {
            throw new BusinessException("派工不存在");
        }
        if (!List.of("ACCEPTED", "PRODUCING", "RUNNING").contains(d.getStatus())) {
            throw new BusinessException("请先接收派工后再领料");
        }
        User op = findUserByUsername(operator);
        if (op == null || !op.getUserId().equals(d.getOperatorId())) {
            throw new BusinessException("无权对该派工领料");
        }
        Map<String, Object> task = mesRuntimeStore.load().getIssueTasks().stream()
                .filter(t -> str(p, "taskId").equals(String.valueOf(t.get("id"))))
                .findFirst().orElse(null);
        if (task != null) {
            int remain = Math.max(0, intVal(task.get("requiredQty")) - intVal(task.get("issuedQty")));
            if (intVal(p.get("qty")) > remain) {
                throw new BusinessException("领取数量超出剩余需求（还需 " + remain + "）");
            }
        }
        return issueMaterial(p, operator, roleKey);
    }

    /** 一键领齐工单下全部待领物料 */
    private Map<String, Object> pickAllMaterials(Map<String, Object> p, String operator, String roleKey) {
        String dispatchNo = str(p, "dispatchId");
        DispatchTask d = findDispatchByNo(dispatchNo);
        if (d == null) {
            throw new BusinessException("派工不存在");
        }
        if (!List.of("ACCEPTED", "PRODUCING", "RUNNING").contains(d.getStatus())) {
            throw new BusinessException("请先接收派工后再领料");
        }
        User op = findUserByUsername(operator);
        if (op == null || !op.getUserId().equals(d.getOperatorId())) {
            throw new BusinessException("无权对该派工领料");
        }
        WorkOrder wo = workOrderMapper.getWorkOrderById(d.getWorkOrderId());
        if (wo == null) {
            throw new BusinessException("关联工单不存在");
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        createIssueTasksFromBom(wo, runtime, wo.getWorkOrderNo(), LocalDateTime.now());
        mesRuntimeStore.save(runtime);

        List<Map<String, Object>> pending = new ArrayList<>();
        for (Map<String, Object> t : mesRuntimeStore.load().getIssueTasks()) {
            if (!wo.getWorkOrderNo().equals(String.valueOf(t.get("workOrderId")))) {
                continue;
            }
            if ("已完成".equals(String.valueOf(t.get("status")))) {
                continue;
            }
            pending.add(t);
        }
        int picked = 0;
        List<String> failures = new ArrayList<>();
        if (!pending.isEmpty()) {
            for (Map<String, Object> task : pending) {
                int remain = Math.max(0, intVal(task.get("requiredQty")) - intVal(task.get("issuedQty")));
                if (remain <= 0) {
                    continue;
                }
                try {
                    pickMaterial(Map.of("dispatchId", dispatchNo, "taskId", task.get("id"), "qty", remain),
                            operator, roleKey);
                    picked++;
                } catch (CoreRuntimeVersionConflict | PessimisticLockingFailureException retry) {
                    throw retry;
                } catch (BusinessException ex) {
                    failures.add(String.valueOf(task.get("materialName")) + "（" + ex.getMessage() + "）");
                } catch (Exception ex) {
                    String msg = ex.getMessage() != null && ex.getMessage().contains("chk_inventory_quantity")
                            ? "库存数量约束冲突，请刷新后重试"
                            : (ex.getMessage() != null ? ex.getMessage() : "系统异常");
                    failures.add(String.valueOf(task.get("materialName")) + "（" + msg + "）");
                }
            }
        }

        runtime = mesRuntimeStore.load();
        boolean woIssued = runtime.getIssueTasks().stream()
                .filter(t -> wo.getWorkOrderNo().equals(String.valueOf(t.get("workOrderId"))))
                .allMatch(t -> "已完成".equals(String.valueOf(t.get("status"))));
        boolean allDone = woIssued && failures.isEmpty();
        if (allDone) {
            markDispatchPickReady(runtime, dispatchNo, operator);
            mesRuntimeStore.save(runtime);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pickedCount", picked);
        result.put("failures", failures);
        result.put("allDone", allDone);
        result.put("message", failures.isEmpty()
                ? (picked > 0
                ? String.format("一键领料完成，共 %d 项物料已领齐", picked)
                : "物料已领齐")
                : String.format("已领取 %d 项，%d 项失败", picked, failures.size()));
        return result;
    }

    // —— 报工 ——

    private Map<String, Object> submitReport(Map<String, Object> p, String operator, String roleKey) {
        String dispatchNo = str(p, "dispatchId");
        // Reports use the same lock order as receipt/start, including FK parent rows.
        DispatchClaim claim = lockDispatchProgress(dispatchNo, operator, false);
        DispatchTask d = claim.dispatch();
        User op = claim.operator();
        String requestId = str(p, "requestId");
        if (requestId.length() > 128) throw new BusinessException("报工请求标识过长");
        // A deterministic report number makes retry identity durable without altering existing tables.
        String retryReportNo = requestId.isBlank() ? null : "WRR" + UUID.nameUUIDFromBytes(
                (d.getDispatchId() + "\0" + op.getUserId() + "\0" + requestId)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().replace("-", "");
        if (retryReportNo != null) {
            WorkReport existing = workReportMapper.getByNo(retryReportNo);
            if (existing != null) {
                if (safe(existing.getCompletedQuantity()).compareTo(decimal(p.get("reportQty"))) != 0
                        || !Objects.equals(existing.getRemark(), str(p, "remark"))
                        || (p.containsKey("startTime") && !Objects.equals(existing.getStartTime(), parseDateTime(str(p, "startTime"), existing.getStartTime())))
                        || (p.containsKey("endTime") && !Objects.equals(existing.getEndTime(), parseDateTime(str(p, "endTime"), existing.getEndTime())))) {
                    throw new BusinessException("重复请求的报工内容不一致，请刷新后重新提交");
                }
                return Map.of("id", existing.getReportNo(), "replayed", true);
            }
        }
        if (isTerminalWorkOrder(claim.workOrder())) {
            throw new BusinessException(409, "工单已结束，不能新增报工");
        }
        if (!List.of("ACCEPTED", "PRODUCING", "RUNNING").contains(d.getStatus())) {
            throw new BusinessException("派工状态不允许报工");
        }
        LocalDateTime now = LocalDateTime.now();
        String reportNo = retryReportNo != null ? retryReportNo : nextNo("WR", workReportMapper.reportList(), WorkReport::getReportNo);

        LocalDateTime startTime = parseDateTime(str(p, "startTime"), now.minusHours(2));
        LocalDateTime endTime = parseDateTime(str(p, "endTime"), now);
        if (!endTime.isAfter(startTime)) {
            throw new BusinessException("结束时间须晚于开始时间");
        }
        BigDecimal reportQty = decimal(p.get("reportQty"));
        if (reportQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("生产数量须大于 0");
        }
        BigDecimal prevCompleted = safe(d.getCompletedQuantity());
        BigDecimal assigned = safe(d.getAssignedQuantity());
        if (assigned.signum() > 0 && reportQty.compareTo(assigned.subtract(prevCompleted)) > 0) {
            throw new BusinessException("报工数量超出剩余任务数量（剩余 " + assigned.subtract(prevCompleted).max(BigDecimal.ZERO).toPlainString() + "）");
        }
        long minutes = java.time.Duration.between(startTime, endTime).toMinutes();
        BigDecimal workHours = BigDecimal.valueOf(Math.max(1, minutes))
                .divide(BigDecimal.valueOf(60), 1, java.math.RoundingMode.HALF_UP);

        if (d.getOperatorId() == null && (op == null || op.getUserId() == null)) {
            throw new BusinessException("派工未绑定操作员，无法报工");
        }
        if (d.getWorkOrderId() == null) {
            throw new BusinessException("派工未关联工单，无法报工");
        }

        WorkReport r = new WorkReport();
        r.setReportNo(reportNo);
        r.setWorkOrderId(d.getWorkOrderId());
        r.setDispatchId(d.getDispatchId());
        r.setStepId(d.getStepId());
        r.setOperatorId(op != null ? op.getUserId() : d.getOperatorId());
        r.setEquipmentId(d.getEquipmentId());
        r.setReportDate(endTime.toLocalDate());
        r.setStartTime(startTime);
        r.setEndTime(endTime);
        r.setCompletedQuantity(reportQty);
        r.setQualifiedQuantity(reportQty);
        r.setUnqualifiedQuantity(BigDecimal.ZERO);
        r.setWorkHours(workHours);
        r.setReportStatus("SUBMITTED");
        r.setRemark(str(p, "remark"));
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        workReportMapper.insertReport(r);

        if (assigned.compareTo(BigDecimal.ZERO) <= 0) {
            assigned = reportQty;
            d.setAssignedQuantity(assigned);
        }
        BigDecimal newCompleted = prevCompleted.add(reportQty);
        d.setCompletedQuantity(newCompleted);
        if ("ACCEPTED".equals(d.getStatus()) || "RUNNING".equals(d.getStatus())) {
            d.setStatus("PRODUCING");
        }
        if (newCompleted.compareTo(assigned) >= 0
                && !isFinalProductionDispatch(d)
                && getDispatchExtra(d.getDispatchNo(), "defectId") == null) {
            d.setStatus("COMPLETED");
        }
        d.setUpdatedAt(now);
        dispatchTaskMapper.updateDispatch(d);

        workOrderProgressService.syncWorkOrderProgress(d.getWorkOrderId());

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "现场作业", "提交报工", reportNo, operator, roleKey);
        mesRuntimeStore.save(runtime);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", reportNo);
        if(trainingEvents!=null)trainingEvents.notice("production.reported",reportNo,"MANAGER","","生产报工 "+reportNo,"工单生产进度已更新，请查看实际报工。","/production/work-order","report",Map.of("dispatchNo",dispatchNo));
        d = findDispatchByNo(dispatchNo);
        if (shouldAutoSubmitFinalInspection(d)) {
            try {
                String qcNo = submitToInspection(Map.of("dispatchId", dispatchNo), operator, roleKey);
                result.put("autoSubmittedQc", true);
                result.put("inspectionNo", qcNo);
            } catch (CoreRuntimeVersionConflict | PessimisticLockingFailureException retry) {
                throw retry;
            } catch (BusinessException ex) {
                result.put("autoSubmittedQc", false);
                result.put("qcHint", ex.getMessage());
            } catch (Exception ex) {
                // 自动交检失败不回滚已成功的报工
                result.put("autoSubmittedQc", false);
                result.put("qcHint", "报工已成功，自动提交质检失败：" + ex.getMessage());
            }
        }
        return result;
    }

    /** 第 8 道工序派工报工达标后自动提交成品质检，无需操作员再点一次「提交质检」 */
    private boolean shouldAutoSubmitFinalInspection(DispatchTask dispatch) {
        if (dispatch == null) {
            return false;
        }
        if (getDispatchExtra(dispatch.getDispatchNo(), "defectId") != null) {
            return false;
        }
        BigDecimal completed = safe(dispatch.getCompletedQuantity());
        BigDecimal assigned = safe(dispatch.getAssignedQuantity());
        if (assigned.compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        return isFinalProductionDispatch(dispatch) && completed.compareTo(assigned) >= 0;
    }

    private String submitToInspection(Map<String, Object> p, String operator, String roleKey) {
        String dispatchNo = str(p, "dispatchId");
        DispatchTask d = findDispatchByNo(dispatchNo);
        if (d == null || !List.of("PRODUCING", "RUNNING").contains(d.getStatus())) {
            throw new BusinessException("派工状态不允许提交质检");
        }
        User owner = findUserByUsername(operator);
        if (owner == null || !Objects.equals(owner.getUserId(), d.getOperatorId())) {
            throw new BusinessException("无权对该派工提交质检");
        }
        if (d.getCompletedQuantity().compareTo(d.getAssignedQuantity()) < 0) {
            throw new BusinessException("报工数量未达标");
        }
        boolean isRework = "返修".equals(getDispatchExtra(d.getDispatchNo(), "processStep"))
                || getDispatchExtra(d.getDispatchNo(), "defectId") != null;
        if (!isRework && !isFinalProductionDispatch(d)) {
            d.setStatus("COMPLETED");
            d.setUpdatedAt(LocalDateTime.now());
            dispatchTaskMapper.updateDispatch(d);
            workOrderProgressService.syncWorkOrderProgress(d.getWorkOrderId());
            throw new BusinessException("当前工序已完成，请等待后续工序；只有最后一道组装工序完成后才能提交终检");
        }
        int qualifiedQty = isRework ? reportQualifiedQty(d.getDispatchId()) : finalInspectionSubmitQty(d);
        if (qualifiedQty <= 0) {
            WorkOrder wo = workOrderMapper.getWorkOrderById(d.getWorkOrderId());
            Map<Long, ProcessStep> stepById = processStepMapper.stepList().stream()
                    .collect(java.util.stream.Collectors.toMap(ProcessStep::getStepId, s -> s, (a, b) -> a));
            List<DispatchTask> workOrderDispatches = dispatchTaskMapper.dispatchList().stream()
                    .filter(x -> d.getWorkOrderId().equals(x.getWorkOrderId()))
                    .toList();
            int finished = ProductionWorkshopCatalog.finalStageCompletedQty(workOrderDispatches, stepById);
            int planned = wo != null ? intVal(wo.getPlannedQuantity()) : 0;
            int submitted = normalInspectionSubmittedQty(d.getWorkOrderId());
            if (finished <= 0 || (planned > 0 && finished < planned)) {
                throw new BusinessException(String.format(
                        "第 8 道工序报工尚未达标（末道完成 %d / 计划 %d 台），完成第 8 道工序报工后即可提交质检",
                        finished, planned));
            }
            throw new BusinessException(String.format(
                    "该工单质检提交数量已达上限（计划 %d 台，已累计提交 %d 台）", planned, submitted));
        }
        for (QualityInspection existing : qualityInspectionMapper.inspectionList()) {
            Map<String, Object> extra = mesRuntimeStore.load().getExtras()
                    .getOrDefault("inspection:" + existing.getInspectionNo(), Map.of());
            if ((dispatchNo.equals(extra.get("dispatchId"))
                    || (!isRework && existing.getWorkOrderId() != null && existing.getWorkOrderId().equals(d.getWorkOrderId())))
                    && List.of("PENDING", "RECHECK_REQUIRED").contains(existing.getInspectionStatus())) {
                throw new BusinessException("已有待检任务");
            }
        }

        LocalDateTime now = LocalDateTime.now();
        WorkOrder wo = workOrderMapper.getWorkOrderById(d.getWorkOrderId());
        String qcNo = nextNo("QI", qualityInspectionMapper.inspectionList(), QualityInspection::getInspectionNo);

        QualityInspection qi = new QualityInspection();
        qi.setInspectionNo(qcNo);
        qi.setWorkOrderId(d.getWorkOrderId());
        if (wo != null) {
            qi.setMaterialId(wo.getMaterialId());
        }
        if (qi.getMaterialId() == null) {
            throw new BusinessException("工单缺少成品物料，无法提交质检");
        }
        qi.setWorkReportId(findLatestReportId(d.getDispatchId()));
        qi.setBatchNo("BATCH-" + (wo != null ? wo.getWorkOrderNo() : "") + "-" + System.currentTimeMillis() % 10000);
        qi.setInspectionType(inspectionTypeToDb(isRework ? "复检" : "终检"));
        qi.setInspectionCategory(isRework ? "SEMI_FINISHED" : "FINISHED_PRODUCT");
        qi.setInspectionStatus("PENDING");
        qi.setSampleQuantity(BigDecimal.valueOf(qualifiedQty));
        qi.setQualifiedQuantity(BigDecimal.ZERO);
        qi.setUnqualifiedQuantity(BigDecimal.ZERO);
        qi.setInspectionResult("PENDING");
        User qcUser = findDefaultQcUser();
        if (qcUser == null) {
            throw new BusinessException("未配置质检员账号");
        }
        qi.setInspectorId(qcUser.getUserId());
        qi.setInspectedAt(now);
        qi.setCreatedAt(now);
        qi.setUpdatedAt(now);
        qualityInspectionMapper.insertInspection(qi);
        inspectionHistory.append(qi.getInspectionId(), InspectionRoundHistory.Event.OPENED, operator);

        d.setStatus("QC_PENDING");
        d.setUpdatedAt(now);
        dispatchTaskMapper.updateDispatch(d);
        if (wo != null) {
            wo.setStatus("QC_PENDING");
            wo.setUpdatedAt(now);
            workOrderMapper.updateWorkOrder(wo);
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "inspection:" + qcNo);
        extra.put("dispatchId", dispatchNo);
        extra.put("submitQty", qualifiedQty);
        extra.put("productModel", resolveWorkOrderProductModel(wo));
        extra.put("qcItems", List.of("外观检查", "点亮测试", "坏点检测"));
        extra.put("operatorName", getDispatchExtra(dispatchNo, "operatorName"));
        if (getDispatchExtra(d.getDispatchNo(), "defectId") != null) {
            extra.put("defectId", getDispatchExtra(d.getDispatchNo(), "defectId"));
        }
        appendLog(runtime, "现场作业", "提交质检 " + qualifiedQty + " 台", dispatchNo, operator, roleKey);
        pushQcNotice(runtime, qcNo, wo, qualifiedQty, d, operator);
        mesRuntimeStore.save(runtime);
        return qcNo;
    }

    /** 成品质检待检通知：投递给质检员账号 */
    private void pushQcNotice(MesRuntimeState runtime, String qcNo, WorkOrder wo, int submitQty,
                              DispatchTask dispatch, String operatorUsername) {
        if(trainingEvents!=null){
            trainingEvents.notice("quality.inspection.submitted",qcNo,"QC","","新成品待检 "+qcNo,"生产已送检 "+submitQty+" 台，请执行质检并人工判定。","/quality/fp/inspection","qc",Map.of("inspectionNo",qcNo,"quantity",submitQty));
            return;
        }
        User qcUser = findDefaultQcUser();
        if (qcUser == null || qcUser.getUsername() == null || qcUser.getUsername().isBlank()) {
            return;
        }
        User op = findUserByUsername(operatorUsername);
        String fromName = op != null && op.getRealName() != null && !op.getRealName().isBlank()
                ? op.getRealName() : operatorUsername;
        String woNo = wo != null ? wo.getWorkOrderNo() : "";
        Map<String, Object> notice = new LinkedHashMap<>();
        notice.put("id", "QN" + LocalDateTime.now().format(YM_FMT) + operatorNoticeSeq.incrementAndGet());
        notice.put("kind", "qc");
        notice.put("targetUsername", qcUser.getUsername());
        notice.put("title", "新成品质检任务 " + qcNo);
        notice.put("content", String.format("工单 %s 已提交 %d 台成品待检，请前往「成品质检」处理",
                woNo, submitQty));
        notice.put("from", fromName);
        notice.put("link", "/quality/fp/inspection");
        notice.put("inspectionNo", qcNo);
        notice.put("workOrderNo", woNo);
        notice.put("submitQty", submitQty);
        notice.put("createdAt", LocalDateTime.now().format(DT_FMT));
        runtime.getOperatorNotices().add(0, notice);
        if (runtime.getOperatorNotices().size() > 200) {
            runtime.setOperatorNotices(new ArrayList<>(runtime.getOperatorNotices().subList(0, 200)));
        }
    }

    private boolean confirmReport(Map<String, Object> p, String operator, String roleKey) {
        String reportNo = str(p, "reportId");
        WorkReport r = findReportByNo(reportNo);
        if (r == null || !"SUBMITTED".equals(r.getReportStatus())) {
            throw new BusinessException("报工状态不允许确认");
        }
        boolean pass = bool(p, "pass");
        r.setReportStatus(pass ? "CONFIRMED" : "REJECTED");
        r.setUpdatedAt(LocalDateTime.now());
        workReportMapper.updateReport(r);
        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "生产管理", pass ? "确认报工" : "驳回报工", reportNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 质检 ——

    @SuppressWarnings("unchecked")
    private boolean submitInspection(Map<String, Object> p, String operator, String roleKey) {
        String qcNo = str(p, "qcId");
        Map<String, Object> payload = (Map<String, Object>) p.getOrDefault("payload", p);
        QualityInspection qi = findInspectionByNo(qcNo);
        if (qi == null) throw new BusinessException("质检状态不允许提交");
        qi = inspectionHistory.beforeWrite(qi.getInspectionId());
        if (!List.of("PENDING", "RECHECK_REQUIRED").contains(qi.getInspectionStatus())) {
            throw new BusinessException("质检状态不允许提交");
        }
        LocalDateTime now = LocalDateTime.now();
        User inspector = findUserByUsername(operator);
        String result = str(payload, "result");
        boolean recheck = "RECHECK_REQUIRED".equals(qi.getInspectionStatus()) || "RECHECK".equals(qi.getInspectionType());
        InspectionRoundHistory.Event decision = inspectionHistory.decisionEvent(qi);
        qi.setInspectionType(inspectionTypeToDb(str(payload, "qcType", qi.getInspectionType())));
        qi.setSampleQuantity(decimal(payload.get("sampleQty")));
        qi.setQualifiedQuantity(decimal(payload.get("qualifiedQty")));
        qi.setUnqualifiedQuantity(decimal(payload.get("unqualifiedQty")));
        qi.setInspectionResult(MesStatusMapper.inspectionResultToDb(result));
        if ("合格".equals(result) || "让步接收".equals(result)) {
            qi.setInspectionStatus("PASSED");
        } else if ("不合格".equals(result)) {
            qi.setInspectionStatus("FAILED");
        }
        qi.setInspectorId(inspector != null ? inspector.getUserId() : null);
        qi.setInspectedAt(now);
        qi.setRemark(str(payload, "remark"));
        qi.setUpdatedAt(now);
        qualityInspectionMapper.updateInspection(qi);
        if ("PASSED".equals(qi.getInspectionStatus()) || "FAILED".equals(qi.getInspectionStatus())) {
            if (recheck) decision = "PASSED".equals(qi.getInspectionStatus())
                    ? InspectionRoundHistory.Event.RECHECK_PASSED : InspectionRoundHistory.Event.RECHECK_FAILED;
            inspectionHistory.append(qi.getInspectionId(), decision, operator);
        } else {
            inspectionHistory.append(qi.getInspectionId(), InspectionRoundHistory.Event.HEADER_UPDATED, operator);
        }

        WorkOrder wo = workOrderMapper.getWorkOrderById(qi.getWorkOrderId());
        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> inspExtra = runtime.getExtras().getOrDefault("inspection:" + qcNo, Map.of());
        String dispatchNo = String.valueOf(inspExtra.getOrDefault("dispatchId", ""));
        DispatchTask dispatch = findDispatchByNo(dispatchNo);
        int submitQty = intVal(inspExtra.get("submitQty"));
        int inspectedQty = intVal(payload.get("qualifiedQty")) + intVal(payload.get("unqualifiedQty"));
        if (submitQty > 0 && inspectedQty > submitQty) {
            throw new BusinessException("质检数量不能超过本次提交数量：" + submitQty);
        }

        if ("合格".equals(result) || "让步接收".equals(result)) {
            int qualQty = intVal(payload.get("qualifiedQty"));
            addInboundTask(runtime, result, qcNo, wo, qi, qualQty);
            if (dispatch != null) {
                dispatch.setStatus("COMPLETED");
                dispatch.setUpdatedAt(now);
                dispatchTaskMapper.updateDispatch(dispatch);
            }
            if (wo != null) {
                wo.setQualifiedQuantity(wo.getQualifiedQuantity().add(decimal(payload.get("qualifiedQty"))));
                syncWorkOrderStatus(wo);
                syncPlanProgress(wo, qualQty);
                workOrderMapper.updateWorkOrder(wo);
            }
            String defectId = String.valueOf(inspExtra.getOrDefault("defectId", ""));
            if (!defectId.isBlank()) {
                NonconformingProduct defect = findDefectByNo(defectId);
                if (defect != null) {
                    defect.setHandleStatus("REWORKED");
                    defect.setHandleMethod("已返修");
                    defect.setUpdatedAt(now);
                    nonconformingProductMapper.updateNonconforming(defect);
                }
            }
        } else if ("不合格".equals(result)) {
            int qualQty = intVal(payload.get("qualifiedQty"));
            if (qualQty > 0) {
                addInboundTask(runtime, "质检合格", qcNo, wo, qi, qualQty);
                if (wo != null) {
                    wo.setQualifiedQuantity(wo.getQualifiedQuantity().add(BigDecimal.valueOf(qualQty)));
                    syncPlanProgress(wo, qualQty);
                }
            }
            int defectQty = intVal(payload.get("unqualifiedQty"));
            if (defectQty > 0) {
                createDefectRecord(runtime, qi, dispatch, wo, payload, defectQty, operator, now);
            }
            if (dispatch != null) {
                dispatch.setStatus("COMPLETED");
                dispatch.setUpdatedAt(now);
                dispatchTaskMapper.updateDispatch(dispatch);
            }
            if (wo != null) {
                syncWorkOrderStatus(wo);
                workOrderMapper.updateWorkOrder(wo);
            }
        }

        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "inspection:" + qcNo);
        extra.put("qcItems", payload.get("qcItems"));
        extra.put("inspectorName", str(payload, "inspectorName"));
        Map<String, Object> report = createQualityReport(qcNo, runtime, operator, payload);
        extra.put("qualityReportId", report.get("id"));
        appendLog(runtime, "质量管理", "质检" + result, qcNo, operator, roleKey);
        appendLog(runtime, "质量报告", "自动生成质量报告", String.valueOf(report.get("id")), operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private Map<String, Object> generateQualityReport(Map<String, Object> p, String operator, String roleKey) {
        String qcKey = str(p, "qcId");
        MesRuntimeState runtime = mesRuntimeStore.load();
        QualityInspection qi = findInspectionForReport(qcKey);
        assertInspectionReadyForReport(qi);
        Map<String, Object> report = createQualityReport(qi.getInspectionNo(), runtime, operator, p);
        report.put("updatedAt", fmt(LocalDateTime.now()));
        appendLog(runtime, "质量报告", "重新生成质量报告", String.valueOf(report.get("id")), operator, roleKey);
        mesRuntimeStore.save(runtime);
        return report;
    }

    /** 生成/刷新质检报告前：已判定完成，或五步检测已同步抽检数量 */
    private void assertInspectionReadyForReport(QualityInspection qi) {
        if (qi == null) {
            throw new BusinessException("质检单不存在或尚未完成");
        }
        if (!"PENDING".equals(qi.getInspectionResult())) {
            return;
        }
        int sample = intVal(qi.getSampleQuantity());
        int qual = intVal(qi.getQualifiedQuantity());
        int unqual = intVal(qi.getUnqualifiedQuantity());
        if (sample > 0 && qual + unqual > 0) {
            return;
        }
        throw new BusinessException("质检单尚未完成，请先完成五步检测并进入报告页，或点击「质检通过」后再生成报告");
    }

    private QualityInspection findInspectionForReport(String qcKey) {
        if (qcKey == null || qcKey.isBlank()) {
            return null;
        }
        QualityInspection byNo = findInspectionByNo(qcKey);
        if (byNo != null) {
            return byNo;
        }
        try {
            return qualityInspectionMapper.getInspectionById(Long.parseLong(qcKey));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Map<String, Object> qualityReportDetail(Map<String, Object> p) {
        String reportId = str(p, "reportId");
        String qcNo = str(p, "qcId");
        MesRuntimeState runtime = mesRuntimeStore.load();
        return runtime.getExtras().entrySet().stream()
                .filter(e -> e.getKey().startsWith("qualityReport:"))
                .map(Map.Entry::getValue)
                .filter(r -> reportId.isBlank() || reportId.equals(String.valueOf(r.get("id"))))
                .filter(r -> qcNo.isBlank() || qcNo.equals(String.valueOf(r.get("qcId"))))
                .findFirst()
                .orElseThrow(() -> new BusinessException("质量报告不存在"));
    }

    private Map<String, Object> createQualityReport(String qcNo, MesRuntimeState runtime,
                                                    String operator, Map<String, Object> payload) {
        QualityInspection qi = findInspectionByNo(qcNo);
        if (qi == null) {
            throw new BusinessException("质检单不存在");
        }
        WorkOrder wo = workOrderMapper.getWorkOrderById(qi.getWorkOrderId());
        ProductionPlan plan = wo != null ? productionPlanMapper.getPlanById(wo.getPlanId()) : null;
        CustomerOrder order = plan != null ? customerOrderMapper.getCustomerOrderById(plan.getSourceOrderId()) : null;
        CustomerOrderItem item = order != null ? firstOrderItem(order.getOrderId()) : null;
        User inspector = qi.getInspectorId() != null ? userMapper.getUserById(qi.getInspectorId()) : findUserByUsername(operator);
        Map<String, Object> inspExtra = mesRuntimeStore.getExtra(runtime, "inspection:" + qcNo);

        List<NonconformingProduct> relatedDefects = nonconformingProductMapper.nonconformingList().stream()
                .filter(d -> qi.getInspectionId().equals(d.getInspectionId()))
                .toList();
        Map<String, Integer> defectDistribution = new LinkedHashMap<>();
        int defectQty = 0;
        int reworkQty = 0;
        int scrapQty = 0;
        for (NonconformingProduct defect : relatedDefects) {
            int qty = intVal(defect.getQuantity());
            defectQty += qty;
            String type = defect.getDefectType() != null && !defect.getDefectType().isBlank()
                    ? defect.getDefectType() : "未分类";
            defectDistribution.merge(type, qty, Integer::sum);
            if (List.of("REWORKING", "REWORKED").contains(defect.getHandleStatus())) {
                reworkQty += qty;
            }
            if ("SCRAPPED".equals(defect.getHandleStatus())) {
                scrapQty += qty;
            }
        }

        int sampleQty = intVal(qi.getSampleQuantity());
        int qualifiedQty = intVal(qi.getQualifiedQuantity());
        int unqualifiedQty = intVal(qi.getUnqualifiedQuantity());
        double yieldRate = sampleQty > 0 ? qualifiedQty * 100.0 / sampleQty : 100.0;
        String result = MesStatusMapper.inspectionResultToCn(qi.getInspectionResult());
        String topDefect = defectDistribution.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("无明显不良");

        List<String> suggestions = new ArrayList<>();
        if (unqualifiedQty <= 0) {
            suggestions.add("本批次质量稳定，可按标准流程入库。");
        } else {
            suggestions.add("重点复核" + topDefect + "相关工序，抽查操作记录与设备点检记录。");
            suggestions.add("对同批次未检产品提高抽检比例，必要时追加老化测试。");
        }
        if (yieldRate < 95) {
            suggestions.add("合格率低于 95%，建议生产主管组织工艺、设备、质量联合复盘。");
        }

        String reportId = String.valueOf(inspExtra.getOrDefault("qualityReportId", ""));
        if (reportId.isBlank()) {
            reportId = nextRuntimeId("QR", qualityReports(runtime));
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("id", reportId);
        report.put("qcId", qcNo);
        report.put("orderId", order != null ? order.getOrderNo() : "");
        report.put("workOrderId", wo != null ? wo.getWorkOrderNo() : "");
        report.put("productModel", item != null ? item.getProductName() : getInspectionProductModel(qi));
        report.put("batchNo", qi.getBatchNo());
        report.put("qcType", qi.getInspectionType());
        report.put("result", result);
        report.put("sampleQty", sampleQty);
        report.put("qualifiedQty", qualifiedQty);
        report.put("unqualifiedQty", unqualifiedQty);
        report.put("yieldRate", BigDecimal.valueOf(yieldRate).setScale(1, java.math.RoundingMode.HALF_UP).doubleValue());
        report.put("defectQty", defectQty > 0 ? defectQty : unqualifiedQty);
        report.put("defectDistribution", defectDistribution);
        report.put("topDefect", topDefect);
        report.put("reworkQty", reworkQty);
        report.put("scrapQty", scrapQty);
        report.put("concessionQty", "让步接收".equals(result) ? qualifiedQty : 0);
        report.put("operatorName", inspExtra.getOrDefault("operatorName", ""));
        report.put("inspectorName", inspExtra.getOrDefault("inspectorName",
                inspector != null ? inspector.getRealName() : operator));
        report.put("conclusion", buildQualityConclusion(result, yieldRate, topDefect, unqualifiedQty));
        report.put("suggestions", suggestions);

        Map<String, Object> batchStats = new LinkedHashMap<>();
        batchStats.put("qcId", qcNo);
        batchStats.put("workOrderId", wo != null ? wo.getWorkOrderNo() : "");
        batchStats.put("productModel", item != null ? item.getProductName() : getInspectionProductModel(qi));
        batchStats.put("batchNo", qi.getBatchNo());
        batchStats.put("result", result);
        batchStats.put("sampleQty", sampleQty);
        batchStats.put("qualifiedQty", qualifiedQty);
        batchStats.put("unqualifiedQty", unqualifiedQty);
        batchStats.put("yieldRate", BigDecimal.valueOf(yieldRate).setScale(1, java.math.RoundingMode.HALF_UP).doubleValue());
        batchStats.put("topDefect", topDefect);
        batchStats.put("defectDistribution", defectDistribution);

        LocalDate statDate = qi.getInspectedAt() != null
                ? qi.getInspectedAt().toLocalDate() : LocalDate.now();
        Map<String, Object> dailyStats = qualityReportAiService.buildDailyStats(statDate);
        report.put("dailyStats", dailyStats);
        report.put("dailyInspectionCount", dailyStats.get("inspectionCount"));
        report.put("dailyTotalSample", dailyStats.get("totalSample"));
        report.put("dailyTotalQualified", dailyStats.get("totalQualified"));
        report.put("dailyTotalUnqualified", dailyStats.get("totalUnqualified"));
        report.put("dailyYieldRate", dailyStats.get("yieldRate"));
        report.put("dailyTopDefect", dailyStats.get("topDefect"));
        report.put("relatedWorkOrders", dailyStats.get("relatedWorkOrders"));

        QualityReportAiService.AiReportResult aiResult =
                qualityReportAiService.generateAnalysis(batchStats, dailyStats);
        report.put("aiAnalysis", aiResult.fullText());
        report.put("analysisSections", aiResult.sections());
        report.put("reportSource", aiResult.source());
        report.put("aiGenerated", aiResult.aiGenerated());

        report.put("createdAt", fmt(LocalDateTime.now()));
        report.put("updatedAt", fmt(LocalDateTime.now()));

        runtime.getExtras().put("qualityReport:" + reportId, report);
        inspExtra.put("qualityReportId", reportId);
        return report;
    }

    private String buildQualityConclusion(String result, double yieldRate, String topDefect, int unqualifiedQty) {
        if (unqualifiedQty <= 0) {
            return String.format("本批次质检结果为%s，抽检合格率 %.1f%%，未发现明显质量风险。", result, yieldRate);
        }
        return String.format("本批次质检结果为%s，抽检合格率 %.1f%%，不良主要集中在%s，建议优先排查对应工序与设备状态。",
                result, yieldRate, topDefect);
    }

    private List<Map<String, Object>> qualityReports(MesRuntimeState runtime) {
        return runtime.getExtras().entrySet().stream()
                .filter(e -> e.getKey().startsWith("qualityReport:"))
                .map(Map.Entry::getValue)
                .sorted((a, b) -> String.valueOf(b.getOrDefault("createdAt", ""))
                        .compareTo(String.valueOf(a.getOrDefault("createdAt", ""))))
                .toList();
    }

    private boolean scrapDefect(Map<String, Object> p, String operator, String roleKey) {
        String defectNo = str(p, "defectId");
        NonconformingProduct defect = findDefectByNo(defectNo);
        if (defect == null || !"PENDING".equals(defect.getHandleStatus())) {
            throw new BusinessException("不合格品状态不允许报废");
        }
        LocalDateTime now = LocalDateTime.now();
        User handler = findUserByUsername(operator);
        defect.setHandleStatus("SCRAPPED");
        defect.setHandleMethod("已报废");
        defect.setHandledBy(handler != null ? handler.getUserId() : null);
        defect.setHandledAt(now);
        defect.setRemark(str(p, "remark", defect.getDefectDescription()));
        defect.setUpdatedAt(now);
        nonconformingProductMapper.updateNonconforming(defect);

        WorkOrder wo = workOrderMapper.getWorkOrderById(defect.getWorkOrderId());
        if (wo != null) {
            syncWorkOrderStatus(wo);
            workOrderMapper.updateWorkOrder(wo);
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "质量管理", "报废不合格品 " + intVal(defect.getQuantity()) + " 台", defectNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private String reworkDefect(Map<String, Object> p, String operator, String roleKey) {
        String defectNo = str(p, "defectId");
        NonconformingProduct defect = findDefectByNo(defectNo);
        if (defect == null || !"PENDING".equals(defect.getHandleStatus())) {
            throw new BusinessException("不合格品状态不允许返修");
        }
        LocalDateTime now = LocalDateTime.now();
        User handler = findUserByUsername(operator);
        WorkOrder wo = workOrderMapper.getWorkOrderById(defect.getWorkOrderId());

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> defectExtra = runtime.getExtras().getOrDefault("defect:" + defectNo, Map.of());
        String opUsername = String.valueOf(defectExtra.getOrDefault("operator", "operator"));
        User opUser = findUserByUsername(opUsername);
        String dispatchNo = nextNo("DT", dispatchTaskMapper.dispatchList(), DispatchTask::getDispatchNo);

        DispatchTask d = new DispatchTask();
        d.setDispatchNo(dispatchNo);
        d.setWorkOrderId(defect.getWorkOrderId());
        d.setStepId(1L);
        d.setOperatorId(opUser != null ? opUser.getUserId() : null);
        d.setAssignedQuantity(defect.getQuantity());
        d.setAcceptedQuantity(BigDecimal.ZERO);
        d.setCompletedQuantity(BigDecimal.ZERO);
        d.setAssignedAt(now);
        d.setStatus("ASSIGNED");
        d.setCreatedAt(now);
        d.setUpdatedAt(now);
        dispatchTaskMapper.insertDispatch(d);

        Map<String, Object> dispExtra = mesRuntimeStore.getExtra(runtime, "dispatch:" + dispatchNo);
        dispExtra.put("processStep", "返修");
        dispExtra.put("equipment", "返修工位");
        dispExtra.put("operator", opUsername);
        dispExtra.put("operatorName", defectExtra.getOrDefault("operatorName", "王操作"));
        dispExtra.put("defectId", defectNo);
        dispExtra.put("planStart", fmt(now));
        dispExtra.put("planEnd", fmt(now));

        defect.setHandleStatus("REWORKING");
        defect.setHandleMethod("返修");
        defect.setHandledBy(handler != null ? handler.getUserId() : null);
        defect.setHandledAt(now);
        defect.setUpdatedAt(now);
        nonconformingProductMapper.updateNonconforming(defect);

        if (wo != null) {
            wo.setStatus("PRODUCING");
            wo.setUpdatedAt(now);
            workOrderMapper.updateWorkOrder(wo);
        }
        appendLog(runtime, "质量管理", "派返修 " + intVal(defect.getQuantity()) + " 台", defectNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return dispatchNo;
    }

    // —— 仓储 ——

    private Map<String, Object> confirmInbound(Map<String, Object> p, String operator, String roleKey) {
        String taskId = str(p, "taskId");
        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> task = findRuntimeTask(runtime.getInboundTasks(), taskId);
        if (task == null || !"待入库".equals(task.get("status"))) {
            throw new BusinessException("入库任务状态不允许确认");
        }
        QualityInspection inspection = qualityInspectionMapper.lockByNo(String.valueOf(task.get("refNo")));
        boolean qualifiedPart = inspection != null && "FAILED".equals(inspection.getInspectionStatus())
                && safe(inspection.getQualifiedQuantity()).signum() > 0
                && intVal(task.get("quantity")) == intVal(inspection.getQualifiedQuantity());
        if (inspection == null || (!"PASSED".equals(inspection.getInspectionStatus()) && !qualifiedPart)) {
            throw new BusinessException("质检单当前未放行，不能确认入库");
        }
        if (task.get("inspectionId") != null && longVal(task.get("inspectionId")) != inspection.getInspectionId()) {
            throw new BusinessException("入库任务的源质检单已变化，请刷新核对");
        }
        if (inventoryTransactionMapper.lockInspectionInboundReceipt(inspection.getInspectionId()) != null) {
            throw new BusinessException("该质检批次已入库，请刷新库存和待办");
        }
        if (hasUnattributedProductInbound(inspection)) {
            throw new BusinessException("该批次有缺少源质检标识的历史入库流水，请先核对，避免重复入库");
        }
        int releasedQuantity = qualifiedPart ? intVal(inspection.getQualifiedQuantity())
                : resolveInboundReleaseQty(inspectionSubmitQty(inspection.getInspectionNo()),
                    intVal(inspection.getQualifiedQuantity()), intVal(inspection.getUnqualifiedQuantity()),
                    intVal(inspection.getSampleQuantity()));
        if (intVal(task.get("quantity")) <= 0 || intVal(task.get("quantity")) > releasedQuantity) {
            throw new BusinessException("入库任务超出当前质检放行数量，请刷新核对");
        }
        LocalDateTime now = LocalDateTime.now();
        User handler = findUserByUsername(operator);
        task.put("status", "已入库");

        int qty = intVal(task.get("quantity"));
        String woNo = String.valueOf(task.getOrDefault("workOrderId", ""));
        WorkOrder wo = findWorkOrderByNo(woNo);
        Material mat = resolveFinishedMaterialForTask(task, wo);
        if(mat==null || !"FINISHED".equalsIgnoreCase(mat.getMaterialType()))throw new BusinessException("未匹配到有效成品，不能确认入库");
        if (wo == null || !Objects.equals(inspection.getWorkOrderId(), wo.getWorkOrderId())
                || !Objects.equals(Objects.toString(task.get("batchNo"), ""), Objects.toString(inspection.getBatchNo(), ""))
                || (inspection.getMaterialId() != null && !Objects.equals(inspection.getMaterialId(), mat.getMaterialId()))) {
            throw new BusinessException("入库任务的工单、批次或物料与源质检单不一致，请刷新核对");
        }
        if(warehouseSlotService.listAvailableSlots("FINISHED",null).stream().noneMatch(s->Objects.equals(str(p,"slotCode"),s.get("slotCode"))))throw new BusinessException("成品库位不可用，请重新选择");
        InventoryBarcode barcode = null;
        Inventory inv = null;
        if (mat != null) {
            String slotCode = str(p, "slotCode");
            if (slotCode.isBlank()) {
                throw new BusinessException("请选择成品入库库位");
            }
            String batchNo = String.valueOf(task.getOrDefault("batchNo",
                    "BATCH-" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd"))));
            inv = warehouseSlotService.inboundToSlot(
                    slotCode,
                    mat.getMaterialId(),
                    BigDecimal.valueOf(qty),
                    batchNo,
                    "PRODUCT_IN",
                    "成品入库 " + inspection.getInspectionNo(),
                    handler != null ? handler.getUserId() : null,
                    null,
                    wo != null ? wo.getWorkOrderId() : null,
                    "ITQI" + inspection.getInspectionId()
            );
            try {
                barcode = warehouseBarcodeService.generateForInbound(mat, inv, BigDecimal.valueOf(qty),
                        "PRODUCT_IN", taskId, wo != null ? wo.getWorkOrderId() : null, null, now);
                task.put("batchNo", batchNo);
                task.put("barcodeNo", barcode.getBarcodeNo());
                task.put("slotCode", slotCode);
            } catch (Exception e) {
                if (!warehouseBarcodeService.isBarcodeSchemaAvailable()) {
                    task.put("batchNo", batchNo);
                    task.put("slotCode", slotCode);
                } else {
                    throw e;
                }
            }
        }

        String productModel = mat != null ? mat.getMaterialName()
                : String.valueOf(task.getOrDefault("productModel", ""));
        String materialCode = mat != null ? mat.getMaterialCode() : productModel;

        Map<String, Object> flow = new LinkedHashMap<>();
        flow.put("id", nextRuntimeId("SF", runtime.getStockFlows()));
        flow.put("flowType", "成品入库");
        flow.put("materialName", productModel);
        flow.put("materialCode", materialCode);
        flow.put("quantity", qty);
        flow.put("direction", "入");
        flow.put("refNo", taskId);
        flow.put("operator", operator);
        if (barcode != null) {
            flow.put("barcodeNo", barcode.getBarcodeNo());
            flow.put("batchNo", barcode.getBatchNo());
        }
        if (inv != null && inv.getLocationCode() != null) {
            flow.put("locationCode", inv.getLocationCode());
        }
        flow.put("createdAt", fmt(now));
        runtime.getStockFlows().add(0, flow);

        String orderNo = String.valueOf(task.getOrDefault("orderId", ""));
        if (!orderNo.isBlank()) {
            boolean hasPending = runtime.getInboundTasks().stream()
                    .noneMatch(t -> orderNo.equals(t.get("orderId")) && "待入库".equals(t.get("status")));
            boolean deliveryExists = deliveryOrderMapper.deliveryList().stream()
                    .anyMatch(d -> {
                        CustomerOrder o = findOrderByNo(orderNo);
                        return o != null && o.getOrderId().equals(d.getOrderId()) && !"SHIPPED".equals(d.getDeliveryStatus());
                    });
            if (hasPending && !deliveryExists) {
                CustomerOrder order = findOrderByNo(orderNo);
                if (order != null) {
                    DeliveryOrder dlv = new DeliveryOrder();
                    dlv.setDeliveryNo(nextNo("DO", deliveryOrderMapper.deliveryList(), DeliveryOrder::getDeliveryNo));
                    dlv.setOrderId(order.getOrderId());
                    dlv.setWorkOrderId(wo != null ? wo.getWorkOrderId() : null);
                    dlv.setCustomerName(order.getCustomerName());
                    dlv.setMaterialId(resolveDeliveryMaterialId(mat, wo, order.getOrderId()));
                    dlv.setBatchNo(String.valueOf(task.getOrDefault("batchNo", "")));
                    dlv.setDeliveryQuantity(BigDecimal.valueOf(qty));
                    dlv.setDeliveryDate(LocalDate.now().plusDays(3));
                    dlv.setDeliveryStatus("PREPARED");
                    dlv.setCreatedAt(now);
                    dlv.setUpdatedAt(now);
                    deliveryOrderMapper.insertDelivery(dlv);
                }
            }
        }

        appendLog(runtime, "仓储管理", "成品入库", taskId, operator, roleKey);
        mesRuntimeStore.save(runtime);
        if(trainingEvents!=null)trainingEvents.notice("warehouse.inbound.confirmed",String.valueOf(task.get("refNo")),"MANAGER","","成品已入库 "+taskId,"仓储已人工确认入库 "+qty+" 台，库存与流水已更新。","/production/work-order","inventory",Map.of("taskId",taskId,"quantity",qty));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("taskId",taskId);result.put("slotCode",str(p,"slotCode"));
        result.put("slotLabel",warehouseSlotService.formatSlotLabel(str(p,"slotCode")));
        result.put("quantity",qty);result.put("message","成品入库成功，库位已占用");
        if (barcode != null) {
            result.put("barcodeNo", barcode.getBarcodeNo());
            result.put("batchNo", barcode.getBatchNo());
            result.put("quantity", barcode.getQuantity());
        }
        return result;
    }

    private boolean issueMaterial(Map<String, Object> p, String operator, String roleKey) {
        String taskId = str(p, "taskId");
        int qty = intVal(p.get("qty"));
        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> task = findRuntimeTask(runtime.getIssueTasks(), taskId);
        if (task == null) {
            throw new BusinessException("领料任务不存在");
        }
        String materialCode = normalizeIssueMaterialCode(String.valueOf(task.get("materialCode")));
        task.put("materialCode", materialCode);
        Material mat = findMaterialByCode(materialCode);
        Inventory inv = mat != null ? findInventoryByMaterial(mat.getMaterialId()) : null;
        if (inv == null) {
            throw new BusinessException("库存不足");
        }
        LocalDateTime now = LocalDateTime.now();
        User handler = findUserByUsername(operator);
        String barcodeNo = str(p, "barcodeNo");
        if (!barcodeNo.isBlank()) {
            InventoryBarcode issueBarcode = warehouseBarcodeService.scanIssue(
                    barcodeNo, BigDecimal.valueOf(qty), String.valueOf(task.get("workOrderId")), operator);
            if (issueBarcode != null && !mat.getMaterialId().equals(issueBarcode.getMaterialId())) {
                throw new BusinessException("扫码条码与领料物料不一致");
            }
        }
        applyInventoryIssue(inv, BigDecimal.valueOf(qty));
        inv.setLastTransactionAt(now);
        inv.setUpdatedAt(now);
        inventoryMapper.updateInventory(inv);
        warehouseSlotService.releaseIfEmpty(inv);

        WorkOrder wo = findWorkOrderByNo(String.valueOf(task.get("workOrderId")));
        recordInventoryTransaction(inv, mat, "MATERIAL_OUT", BigDecimal.valueOf(qty),
                wo != null ? wo.getWorkOrderId() : null, handler, now,
                "工单" + task.get("workOrderId") + "领料");

        int issued = intVal(task.get("issuedQty")) + qty;
        int required = intVal(task.get("requiredQty"));
        task.put("issuedQty", issued);
        task.put("status", issued >= required ? "已完成" : "部分领料");

        Map<String, Object> flow = new LinkedHashMap<>();
        flow.put("id", nextRuntimeId("SF", runtime.getStockFlows()));
        flow.put("flowType", "生产领料");
        flow.put("materialCode", materialCode);
        flow.put("materialName", task.get("materialName"));
        flow.put("quantity", qty);
        flow.put("direction", "出");
        flow.put("refNo", task.get("workOrderId"));
        flow.put("operator", operator);
        if (!barcodeNo.isBlank()) {
            flow.put("barcodeNo", barcodeNo);
        }
        flow.put("createdAt", fmt(now));
        runtime.getStockFlows().add(0, flow);

        appendLog(runtime, "仓储管理", "生产领料", taskId, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean shipDelivery(Map<String, Object> p, String operator, String roleKey) {
        String dlvNo = str(p, "dlvId");
        DeliveryOrder d = findDeliveryByNo(dlvNo);
        if (d == null || !List.of("PENDING", "PREPARED").contains(d.getDeliveryStatus())) {
            throw new BusinessException("发货单状态不允许出库");
        }
        LocalDateTime now = LocalDateTime.now();
        User handler = findUserByUsername(operator);
        d.setDeliveryStatus("SHIPPED");
        d.setDeliveryDate(LocalDate.now());
        d.setLogisticsNo("SF" + System.currentTimeMillis());
        d.setUpdatedAt(now);
        deliveryOrderMapper.updateDelivery(d);

        Material mat = materialMapper.materialList().stream()
                .filter(m -> d.getMaterialId().equals(m.getMaterialId())).findFirst().orElse(null);
        Inventory inv = d.getMaterialId() != null ? findInventoryByMaterial(d.getMaterialId()) : null;
        if (inv != null && mat != null) {
            int shipQty = intVal(d.getDeliveryQuantity());
            if (safe(inv.getQuantityOnHand()).compareTo(BigDecimal.valueOf(shipQty)) < 0) {
                throw new BusinessException("成品库存不足，无法发货");
            }
            applyInventoryIssue(inv, BigDecimal.valueOf(shipQty));
            inv.setUpdatedAt(now);
            inventoryMapper.updateInventory(inv);
            warehouseSlotService.releaseIfEmpty(inv);
            recordInventoryTransaction(inv, mat, "SALE_OUT", BigDecimal.valueOf(shipQty),
                    d.getWorkOrderId(), handler, now, "发货单" + dlvNo + "出库");
        }

        CustomerOrder order = customerOrderMapper.getCustomerOrderById(d.getOrderId());
        if (order != null) {
            order.setAuditStatus("SHIPPED");
            order.setUpdatedAt(now);
            customerOrderMapper.updateCustomerOrder(order);
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> flow = new LinkedHashMap<>();
        flow.put("id", nextRuntimeId("SF", runtime.getStockFlows()));
        flow.put("flowType", "发货出库");
        flow.put("materialName", mat != null ? mat.getMaterialName() : "");
        flow.put("materialCode", mat != null ? mat.getMaterialCode() : "");
        flow.put("quantity", intVal(d.getDeliveryQuantity()));
        flow.put("direction", "出");
        flow.put("refNo", dlvNo);
        flow.put("operator", operator);
        flow.put("createdAt", fmt(now));
        runtime.getStockFlows().add(0, flow);

        appendLog(runtime, "仓储管理", "发货出库", dlvNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 采购 ——

    private Map<String, Object> createPurchaseOrder(Map<String, Object> p, String operator, String roleKey) {
        LocalDateTime now = LocalDateTime.now();
        User buyer = findUserByUsername(operator);
        String poNo = nextNo("PO", purchaseOrderMapper.purchaseOrderList(), PurchaseOrder::getPurchaseOrderNo);
        Material mat = findMaterialByCode(str(p, "materialCode"));
        BigDecimal qty = decimal(p.get("quantity"));
        BigDecimal unitPrice = decimal(p.get("unitPrice"));

        if (mat == null) {
            throw new BusinessException("未找到物料：" + str(p, "materialCode"));
        }
        if (qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("采购数量须大于 0");
        }
        if (unitPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("采购单价不能为负");
        }
        String supplier = str(p, "supplier");
        if (supplier.isBlank()) {
            supplier = "默认供应商";
        }

        PurchaseOrder po = new PurchaseOrder();
        po.setPurchaseOrderNo(poNo);
        po.setSupplierName(supplier);
        po.setPurchaseDate(LocalDate.now());
        po.setExpectedArrivalDate(parseDate(str(p, "expectedDate")));
        po.setTotalAmount(qty.multiply(unitPrice));
        // DB chk_purchase_order_status: DRAFT/SUBMITTED/APPROVED/PART_RECEIVED/RECEIVED/CANCELLED
        po.setStatus("APPROVED");
        po.setPurchaserId(buyer != null ? buyer.getUserId() : null);
        po.setCreatedAt(now);
        po.setUpdatedAt(now);
        purchaseOrderMapper.insertPurchaseOrder(po);

        PurchaseOrderItem item = new PurchaseOrderItem();
        item.setPurchaseOrderId(po.getPurchaseOrderId());
        item.setMaterialId(mat.getMaterialId());
        item.setQuantity(qty);
        item.setReceivedQuantity(BigDecimal.ZERO);
        item.setUnit(mat.getUnit() != null && !mat.getUnit().isBlank() ? mat.getUnit() : "件");
        item.setUnitPrice(unitPrice);
        item.setLineAmount(po.getTotalAmount());
        // DB chk_purchase_item_status: PENDING/PART_RECEIVED/RECEIVED/CANCELLED
        item.setItemStatus("PENDING");
        item.setCreatedAt(now);
        item.setUpdatedAt(now);
        purchaseOrderItemMapper.insertPurchaseOrderItem(item);

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "purchase:" + poNo);
        extra.put("materialCode", str(p, "materialCode"));
        extra.put("materialName", str(p, "materialName"));
        appendLog(runtime, "采购管理", "创建采购订单", poNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return Map.of("id", poNo);
    }

    private boolean receivePurchase(Map<String, Object> p, String operator, String roleKey) {
        String poNo = str(p, "poId");
        int qty = intVal(p.get("qty"));
        PurchaseOrder po = findPurchaseOrderByNo(poNo);
        if (po == null) {
            throw new BusinessException("采购订单不存在");
        }
        PurchaseOrderItem item = findPurchaseItem(po.getPurchaseOrderId());
        LocalDateTime now = LocalDateTime.now();
        BigDecimal arrived = (item != null ? item.getReceivedQuantity() : BigDecimal.ZERO).add(BigDecimal.valueOf(qty));
        if (item != null) {
            item.setReceivedQuantity(arrived);
            boolean fullyReceived = arrived.compareTo(safe(item.getQuantity())) >= 0;
            item.setItemStatus(fullyReceived ? "RECEIVED" : "PART_RECEIVED");
            item.setUpdatedAt(now);
            purchaseOrderItemMapper.updatePurchaseOrderItem(item);
            Inventory inv = findInventoryByMaterial(item.getMaterialId());
            if (inv != null) {
                BigDecimal onHand = safe(inv.getQuantityOnHand()).add(BigDecimal.valueOf(qty));
                BigDecimal reserved = safe(inv.getQuantityReserved()).min(onHand);
                inv.setQuantityOnHand(onHand);
                inv.setQuantityReserved(reserved);
                inv.setQuantityAvailable(onHand.subtract(reserved).max(BigDecimal.ZERO));
                inv.setUpdatedAt(now);
                inventoryMapper.updateInventory(inv);
            }
        }
        // DB chk_purchase_order_status 使用 RECEIVED / PART_RECEIVED（非 ARRIVED）
        boolean fullyReceived = arrived.compareTo(item != null ? safe(item.getQuantity()) : BigDecimal.valueOf(qty)) >= 0;
        po.setStatus(fullyReceived ? "RECEIVED" : "PART_RECEIVED");
        po.setUpdatedAt(now);
        purchaseOrderMapper.updatePurchaseOrder(po);

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> flow = new LinkedHashMap<>();
        flow.put("id", nextRuntimeId("SF", runtime.getStockFlows()));
        flow.put("flowType", "采购入库");
        Material mat = item != null ? materialMapper.getMaterialById(item.getMaterialId()) : null;
        flow.put("materialCode", mat != null ? mat.getMaterialCode() : "");
        flow.put("materialName", mat != null ? mat.getMaterialName() : "");
        flow.put("quantity", qty);
        flow.put("direction", "入");
        flow.put("refNo", poNo);
        flow.put("operator", operator);
        flow.put("createdAt", fmt(now));
        runtime.getStockFlows().add(0, flow);

        appendLog(runtime, "采购管理", "采购到货", poNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 安灯 ——

    private Map<String, Object> createAlarm(Map<String, Object> p, String operator, String roleKey) {
        LocalDateTime now = LocalDateTime.now();
        User reporter = findUserByUsername(operator);
        String alarmNo = nextAlarmNo();
        WorkOrder wo = findWorkOrderByNo(str(p, "workOrderId"));
        DispatchTask dispatch = findDispatchByNo(str(p, "dispatchNo"));
        if (dispatch == null && wo != null) {
            dispatch = dispatchTaskMapper.dispatchList().stream()
                    .filter(d -> wo.getWorkOrderId().equals(d.getWorkOrderId()))
                    .filter(d -> !"COMPLETED".equalsIgnoreCase(d.getStatus()))
                    .findFirst().orElse(null);
        }

        Long equipmentId = null;
        Object rawEqId = p.get("equipmentId");
        if (rawEqId != null) {
            long parsed = longVal(rawEqId);
            if (parsed > 0) {
                equipmentId = parsed;
            }
        }
        if (equipmentId == null && dispatch != null) {
            equipmentId = dispatch.getEquipmentId();
        }

        AndonAlarm alarm = new AndonAlarm();
        alarm.setAlarmNo(alarmNo);
        alarm.setWorkOrderId(wo != null ? wo.getWorkOrderId() : (dispatch != null ? dispatch.getWorkOrderId() : null));
        alarm.setDispatchId(dispatch != null ? dispatch.getDispatchId() : null);
        alarm.setEquipmentId(equipmentId);
        alarm.setAlarmType(normalizeAlarmType(str(p, "type")));
        alarm.setAlarmLevel(alarmLevelDb(str(p, "level", "较重")));
        alarm.setAlarmDescription(str(p, "description"));
        alarm.setAlarmStatus("OPEN");
        alarm.setReportedBy(reporter != null ? reporter.getUserId() : null);
        alarm.setReportedAt(now);
        alarm.setCreatedAt(now);
        alarm.setUpdatedAt(now);
        andonAlarmMapper.insertAlarm(alarm);

        if (equipmentId != null) {
            Equipment eq = equipmentMapper.getEquipmentById(equipmentId);
            if (eq != null && !"MAINTAINING".equalsIgnoreCase(eq.getStatus()) && !"SCRAPPED".equalsIgnoreCase(eq.getStatus())) {
                eq.setStatus("FAULT");
                eq.setUpdatedAt(now);
                equipmentMapper.updateEquipment(eq);
            }
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "alarm:" + alarmNo);
        extra.put("source", str(p, "source"));
        extra.put("workshop", str(p, "workshop"));
        extra.put("equipmentName", str(p, "equipmentName"));
        extra.put("reporterName", str(p, "reporterName", reporter != null ? reporter.getRealName() : ""));
        appendLog(runtime, "安灯报警", "触发安灯", alarmNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return Map.of("id", alarmNo, "alarmNo", alarmNo);
    }

    private boolean handleAlarm(Map<String, Object> p, String operator, String roleKey) {
        String alarmNo = str(p, "alarmId");
        String action = str(p, "action");
        AndonAlarm alarm = findAlarmByNo(alarmNo);
        if (alarm == null) {
            throw new BusinessException("报警不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        User user = findUserByUsername(operator);
        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "alarm:" + alarmNo);

        switch (action) {
            case "confirm", "receive" -> {
                alarm.setAlarmStatus("RECEIVED");
                alarm.setReceivedBy(user != null ? user.getUserId() : null);
                alarm.setReceivedAt(now);
            }
            case "assign" -> {
                String assigneeUsername = str(p, "assignee");
                User assignee = assigneeUsername.isBlank() ? user : findUserByUsername(assigneeUsername);
                alarm.setAlarmStatus("RECEIVED");
                alarm.setReceivedBy(assignee != null ? assignee.getUserId() : null);
                alarm.setReceivedAt(now);
                extra.put("assigneeName", str(p, "assigneeName", assignee != null ? assignee.getRealName() : ""));
                extra.put("handlerName", extra.get("assigneeName"));
            }
            case "processing" -> alarm.setAlarmStatus("PROCESSING");
            case "close" -> {
                alarm.setAlarmStatus("CLOSED");
                alarm.setClosedBy(user != null ? user.getUserId() : null);
                alarm.setClosedAt(now);
                extra.put("handleResult", str(p, "handleResult"));
            }
            default -> throw new BusinessException("未知报警处理动作");
        }
        alarm.setUpdatedAt(now);
        andonAlarmMapper.updateAlarm(alarm);
        appendLog(runtime, "安灯报警", "close".equals(action) ? "关闭报警" : "处理报警", alarmNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 设备 ——

    private boolean updateEquipment(Map<String, Object> p, String operator, String roleKey) {
        String eqId = str(p, "eqId");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) p.getOrDefault("payload", p);
        Equipment eq = findEquipmentByCode(eqId);
        if (eq == null) {
            throw new BusinessException("设备不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        if (payload.containsKey("status")) {
            eq.setStatus(MesStatusMapper.toEquipmentDb(String.valueOf(payload.get("status"))));
        }
        eq.setUpdatedAt(now);
        equipmentMapper.updateEquipment(eq);

        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "equipment:" + eqId);
        if (payload.containsKey("downtimeHours")) {
            extra.put("downtimeHours", payload.get("downtimeHours"));
        }
        if (payload.containsKey("repairNote")) {
            EquipmentMaintenanceRecord mr = new EquipmentMaintenanceRecord();
            mr.setMaintenanceNo(nextNo("MR", equipmentMaintenanceRecordMapper.maintenanceList(), EquipmentMaintenanceRecord::getMaintenanceNo));
            mr.setEquipmentId(eq.getEquipmentId());
            mr.setMaintenanceContent(String.valueOf(payload.get("repairNote")));
            mr.setDowntimeMinutes((int) (dbl(payload.get("downtimeHours")) * 60));
            User op = findUserByUsername(operator);
            mr.setMaintainerId(op != null ? op.getUserId() : null);
            mr.setCreatedAt(now);
            mr.setUpdatedAt(now);
            equipmentMaintenanceRecordMapper.insertMaintenance(mr);
        }
        appendLog(runtime, "设备管理", "更新设备", eqId, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 售后 ——

    private Map<String, Object> createAftersale(Map<String, Object> p, String operator, String roleKey) {
        LocalDateTime now = LocalDateTime.now();
        String caseNo = nextNo("AS", afterSalesCaseMapper.afterSalesCaseList(), AfterSalesCase::getCaseNo);
        CustomerOrder order = findOrderByNo(str(p, "orderId"));

        AfterSalesCase c = new AfterSalesCase();
        c.setCaseNo(caseNo);
        c.setOrderId(order != null ? order.getOrderId() : null);
        c.setBatchNo(str(p, "batchNo"));
        c.setCustomerName(str(p, "customerName"));
        c.setProblemDescription(str(p, "feedback"));
        c.setCaseStatus("CREATED");
        c.setOpenedAt(now);
        c.setCreatedAt(now);
        c.setUpdatedAt(now);
        afterSalesCaseMapper.insertAfterSalesCase(c);

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "售后管理", "登记售后", caseNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return Map.of("id", caseNo);
    }

    private boolean processAftersale(Map<String, Object> p, String operator, String roleKey) {
        String caseNo = str(p, "caseId");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) p.getOrDefault("payload", p);
        AfterSalesCase c = afterSalesCaseMapper.getAfterSalesCaseById(caseNo);
        if (c == null) {
            throw new BusinessException("售后案例不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        User handler = findUserByUsername(operator);
        c.setCaseStatus(MesStatusMapper.toAftersaleDb(str(payload, "status", "处理中")));
        c.setServiceUserId(handler != null ? handler.getUserId() : null);
        c.setHandleResult(str(payload, "result"));
        c.setUpdatedAt(now);
        afterSalesCaseMapper.updateAfterSalesCase(c);

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "售后管理", "处理售后", caseNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 成本 ——

    private boolean confirmCostSettlement(Map<String, Object> p, String operator, String roleKey) {
        String csNo = str(p, "csId");
        CostSettlement cs = findSettlementByNo(csNo);
        if (cs == null || !"DRAFT".equals(cs.getSettlementStatus())) {
            throw new BusinessException("成本结算状态不允许确认");
        }
        LocalDateTime now = LocalDateTime.now();
        User user = findUserByUsername(operator);
        cs.setSettlementStatus("CONFIRMED");
        cs.setConfirmedBy(user != null ? user.getUserId() : null);
        cs.setConfirmedAt(now);
        cs.setUpdatedAt(now);
        costSettlementMapper.updateSettlement(cs);

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "成本管理", "确认结算", csNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean exportCostSettlement(Map<String, Object> p, String operator, String roleKey) {
        String csNo = str(p, "csId");
        CostSettlement cs = findSettlementByNo(csNo);
        if (cs == null || !"CONFIRMED".equals(cs.getSettlementStatus())) {
            throw new BusinessException("成本结算状态不允许导出");
        }
        LocalDateTime now = LocalDateTime.now();
        cs.setSettlementStatus("EXPORTED");
        cs.setExportedAt(now);
        cs.setUpdatedAt(now);
        costSettlementMapper.updateSettlement(cs);

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "成本管理", "导出结算", csNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— 用户 ——

    private boolean saveUser(Map<String, Object> p, String operator, String roleKey) {
        @SuppressWarnings("unchecked")
        Map<String, Object> user = (Map<String, Object>) p.getOrDefault("user", p);
        LocalDateTime now = LocalDateTime.now();
        Long userId = longVal(user.get("id"));
        User entity;
        if (userId != null && userId > 0) {
            entity = userMapper.getUserById(userId);
            if (entity == null) {
                throw new BusinessException("用户不存在");
            }
        } else {
            entity = new User();
            entity.setCreatedAt(now);
            String pwd = str(user, "password");
            if (pwd == null || pwd.isBlank()) {
                throw new BusinessException("请设置用户密码");
            }
            entity.setPasswordHash(BCrypt.hashpw(pwd));
        }
        entity.setUsername(str(user, "username"));
        entity.setRealName(str(user, "realName"));
        entity.setPhone(str(user, "phone"));
        entity.setDepartment(str(user, "department"));
        entity.setEmail(str(user, "email"));
        entity.setStatus("启用".equals(str(user, "status", "启用")) ? 1 : 0);
        entity.setUpdatedAt(now);

        String newPassword = str(user, "password");
        if (userId != null && userId > 0 && newPassword != null && !newPassword.isBlank()) {
            entity.setPasswordHash(BCrypt.hashpw(newPassword));
        }

        String roleKeyVal = str(user, "roleKey");
        Role role = findRoleByKey(roleKeyVal);
        if (role != null) {
            entity.setRoleId(role.getRoleId());
        }

        if (userId != null && userId > 0) {
            userMapper.updateUser(entity);
        } else {
            userMapper.insertUser(entity);
        }

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "系统管理", userId != null ? "编辑用户" : "新增用户",
                str(user, "username"), operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean toggleUserStatus(Map<String, Object> p, String operator, String roleKey) {
        Long userId = longVal(p.get("userId"));
        User u = userMapper.getUserById(userId);
        if (u == null) {
            throw new BusinessException("用户不存在");
        }
        u.setStatus(u.getStatus() != null && u.getStatus() == 1 ? 0 : 1);
        u.setUpdatedAt(LocalDateTime.now());
        userMapper.updateUser(u);

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "系统管理", u.getStatus() == 1 ? "启用用户" : "禁用用户",
                u.getUsername(), operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean resetUserPassword(Map<String, Object> p, String operator, String roleKey) {
        Long userId = longVal(p.get("userId"));
        String pwd = str(p, "password");
        if (pwd == null || pwd.isBlank()) {
            throw new BusinessException("请设置新密码");
        }
        User u = userMapper.getUserById(userId);
        if (u == null) {
            throw new BusinessException("用户不存在");
        }
        u.setPasswordHash(BCrypt.hashpw(pwd));
        u.setUpdatedAt(LocalDateTime.now());
        userMapper.updateUser(u);

        MesRuntimeState runtime = mesRuntimeStore.load();
        appendLog(runtime, "系统管理", "重置密码", u.getUsername(), operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    // —— helpers ——

    private record DispatchClaim(DispatchTask dispatch, User operator, WorkOrder workOrder) {}

    private boolean isTerminalWorkOrder(WorkOrder order) {
        return Set.of("COMPLETED", "CANCELLED", "CLOSED").contains(Objects.toString(order.getStatus(), ""));
    }

    /**
     * These actions enter here before any consistent database read: lock the
     * operator, task, equipment and work order first, then inspect committed resource load.
     * Keep queueable ASSIGNED tasks; only accepted/running work reserves resources.
     */
    private DispatchClaim lockDispatchProgress(String dispatchNo, String operator, boolean checkOccupancy) {
        User owner = userMapper.lockByUsername(operator);
        if (owner == null) throw new BusinessException(403, "无权操作该派工");
        if(checkOccupancy)requireActiveOperator(owner);
        DispatchTask dispatch = dispatchTaskMapper.lockByNo(dispatchNo);
        if (dispatch == null) throw new BusinessException("派工不存在");
        if (!Objects.equals(owner.getUserId(), dispatch.getOperatorId())) {
            throw new BusinessException(403, "无权操作该派工");
        }
        Equipment equipment = dispatch.getEquipmentId() == null ? null
                : equipmentMapper.lockById(dispatch.getEquipmentId());
        WorkOrder parent = dispatch.getWorkOrderId() == null ? null : workOrderMapper.lockById(dispatch.getWorkOrderId());
        if (parent == null) throw new BusinessException(409, "派工没有有效的生产工单，请联系主管核对");
        if (checkOccupancy) {
            if (isTerminalWorkOrder(parent)) throw new BusinessException(409, "工单已结束，不能接单或开工");
            if (dispatch.getEquipmentId() != null && MesDispatchRecommendService.isUnavailableForProduction(equipment)) {
                throw new BusinessException(409, "设备不可用，请联系主管核对");
            }
            List<DispatchTask> open = dispatchRecommendService.openDispatchList();
            OperatorWorkshopCatalog.ensureSingleActiveDispatch(owner.getUserId(), dispatch.getDispatchId(),
                    open, buildStepById());
            if (equipment != null && open.stream().anyMatch(task ->
                    !Objects.equals(task.getDispatchId(), dispatch.getDispatchId())
                    && Objects.equals(task.getEquipmentId(), equipment.getEquipmentId())
                    && OperatorWorkshopCatalog.IN_PROGRESS_DISPATCH_STATUS.contains(task.getStatus()))) {
                throw new BusinessException(409, "设备已有已接收或生产中的派工，请等待占用释放");
            }
        }
        return new DispatchClaim(dispatch, owner, parent);
    }

    private boolean hasPersistedProductInbound(QualityInspection inspection) {
        return inspection.getInspectionId() != null
                && (inventoryTransactionMapper.hasInspectionInbound(inspection.getInspectionId())
                    || legacyInboundSources != null && legacyInboundSources.hasVerifiedReceipt(inspection));
    }

    private boolean hasUnattributedProductInbound(QualityInspection inspection) {
        return inspection.getWorkOrderId() != null && inspection.getMaterialId() != null
                && inspection.getBatchNo() != null && !inspection.getBatchNo().isBlank()
                && inventoryTransactionMapper.hasUnattributedProductInbound(inspection.getWorkOrderId(),
                    inspection.getMaterialId(), inspection.getBatchNo(), inspection.getCreatedAt());
    }

    private void addInboundTask(MesRuntimeState runtime, String sourceType, String refNo,
                                WorkOrder wo, QualityInspection qi, int qty) {
        Map<String, Object> task = new LinkedHashMap<>();
        task.put("id", nextRuntimeId("IN", runtime.getInboundTasks()));
        task.put("sourceType", "让步接收".equals(sourceType) ? "让步接收" : "质检合格");
        task.put("refNo", refNo);
        task.put("inspectionId", qi.getInspectionId());
        if (hasUnattributedProductInbound(qi)) {
            task.put("verificationRequired", true);
            task.put("verificationHint", "同批次有未关联源质检单的历史入库流水，请先核对，避免重复入库");
        }
        String productModel = getInspectionProductModel(qi);
        if (productModel.isBlank()) {
            productModel = resolveWorkOrderProductModel(wo);
        }
        task.put("productModel", productModel);
        task.put("quantity", qty);
        task.put("status", "待入库");
        task.put("batchNo", qi.getBatchNo());
        task.put("workOrderId", wo != null ? wo.getWorkOrderNo() : "");
        if (wo != null) {
            ProductionPlan plan = productionPlanMapper.getPlanById(wo.getPlanId());
            if (plan != null) {
                CustomerOrder order = customerOrderMapper.getCustomerOrderById(plan.getSourceOrderId());
                if (order != null) {
                    task.put("orderId", order.getOrderNo());
                }
            }
        }
        task.put("createdAt", fmt(LocalDateTime.now()));
        runtime.getInboundTasks().add(0, task);
    }

    private boolean isFinishedProductInspection(QualityInspection qi, WorkOrder wo) {
        if ("FINISHED_PRODUCT".equals(qi.getInspectionCategory())
                || "FINAL".equalsIgnoreCase(qi.getInspectionType())
                || "FINAL_INSPECTION".equalsIgnoreCase(qi.getInspectionType())) {
            return true;
        }
        // 类别未落库时：有关联工单且非来料/半成品，仍按成品质检放行入库
        if (wo == null) {
            return false;
        }
        if ("RAW_MATERIAL".equals(qi.getInspectionCategory())
                || "SEMI_FINISHED".equals(qi.getInspectionCategory())
                || "INCOMING".equalsIgnoreCase(qi.getInspectionType())
                || "PROCESS".equalsIgnoreCase(qi.getInspectionType())) {
            return false;
        }
        String category = qi.getInspectionCategory();
        return category == null || category.isBlank();
    }

    private void ensureInspectionProductModel(MesRuntimeState runtime, QualityInspection qi, WorkOrder wo) {
        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "inspection:" + qi.getInspectionNo());
        Object existing = extra.get("productModel");
        if (existing != null && !String.valueOf(existing).isBlank() && !"null".equals(String.valueOf(existing))) {
            return;
        }
        String model = resolveWorkOrderProductModel(wo);
        if (!model.isBlank()) {
            extra.put("productModel", model);
        }
    }

    private String resolveWorkOrderProductModel(WorkOrder wo) {
        if (wo == null || wo.getMaterialId() == null) {
            return "";
        }
        Material mat = materialMapper.materialList().stream()
                .filter(m -> wo.getMaterialId().equals(m.getMaterialId()))
                .findFirst().orElse(null);
        if (mat == null) {
            return "";
        }
        if (mat.getMaterialCode() != null && !mat.getMaterialCode().isBlank()) {
            return mat.getMaterialCode();
        }
        return mat.getMaterialName() != null ? mat.getMaterialName() : "";
    }

    /** 质检合格生成入库任务后，按账号投递实时通知（消息铃铛轮询 /mes/notifications/inbox） */
    private void pushWarehouseInboundNotice(MesRuntimeState runtime, QualityInspection qi,
                                            WorkOrder wo, int qty, String operatorUsername) {
        if(trainingEvents!=null){
            trainingEvents.notice("quality.inspection.passed",qi.getInspectionNo(),"WAREHOUSE","","新成品待入库 "+qi.getInspectionNo(),"质检合格 "+qty+" 台，请选库位后人工确认入库。","/warehouse/inbound-hub?tab=finished","inbound",Map.of("inspectionNo",qi.getInspectionNo(),"quantity",qty));
            return;
        }
        List<User> warehouseUsers = findWarehouseUsers();
        if (warehouseUsers.isEmpty()) {
            return;
        }
        User op = findUserByUsername(operatorUsername);
        String fromName = op != null && op.getRealName() != null && !op.getRealName().isBlank()
                ? op.getRealName() : (operatorUsername != null ? operatorUsername : "质检员");
        String woNo = wo != null ? wo.getWorkOrderNo() : "";
        String model = getInspectionProductModel(qi);
        if (model.isBlank()) {
            model = resolveWorkOrderProductModel(wo);
        }
        String content = String.format("质检合格 %d 台%s，请前往「入库 → 成品入库」确认入库",
                qty, model.isBlank() ? (woNo.isBlank() ? "" : "（工单 " + woNo + "）")
                        : "（" + model + (woNo.isBlank() ? "" : " · " + woNo) + "）");
        for (User wh : warehouseUsers) {
            if (wh.getUsername() == null || wh.getUsername().isBlank()) {
                continue;
            }
            Map<String, Object> notice = new LinkedHashMap<>();
            notice.put("id", "WN" + LocalDateTime.now().format(YM_FMT) + operatorNoticeSeq.incrementAndGet());
            notice.put("kind", "inbound");
            notice.put("targetUsername", wh.getUsername().trim());
            notice.put("title", "新成品待入库 " + qi.getInspectionNo());
            notice.put("content", content);
            notice.put("from", fromName);
            notice.put("link", "/warehouse/inbound-hub?tab=finished");
            notice.put("inspectionNo", qi.getInspectionNo());
            notice.put("workOrderNo", woNo);
            notice.put("quantity", qty);
            notice.put("createdAt", LocalDateTime.now().format(DT_FMT));
            runtime.getOperatorNotices().add(0, notice);
        }
        if (runtime.getOperatorNotices().size() > 200) {
            runtime.setOperatorNotices(new ArrayList<>(runtime.getOperatorNotices().subList(0, 200)));
        }
    }

    /** 持久化到 sys_notification，仓储角色消息中心一定能看到（不依赖 Redis 账号匹配） */
    private void notifyWarehouseInboundPersisted(QualityInspection qi, WorkOrder wo, int qty) {
        if(trainingEvents!=null)return; // The transactional outbox is the sole new writer in training mode.
        if (qi == null || systemNotificationService == null) {
            return;
        }
        String woNo = wo != null ? wo.getWorkOrderNo() : "";
        String model = getInspectionProductModel(qi);
        if (model.isBlank()) {
            model = resolveWorkOrderProductModel(wo);
        }
        String title = "新成品待入库 " + qi.getInspectionNo();
        String content = String.format("质检已通过，%d 台成品待入库%s。请打开「入库 → 成品入库」确认入库。",
                qty, model.isBlank() ? (woNo.isBlank() ? "" : "，工单 " + woNo)
                        : "，型号 " + model + (woNo.isBlank() ? "" : "，工单 " + woNo));
        try {
            systemNotificationService.notifyRole(
                    "WAREHOUSE",
                    title,
                    content,
                    "QC_INBOUND",
                    qi.getInspectionNo(),
                    "/warehouse/inbound-hub?tab=finished");
        } catch (Exception ignored) {
            // 入库任务已生成，消息失败不阻断主流程
        }
    }

    private List<User> findWarehouseUsers() {
        List<User> users = userMapper.userList().stream()
                .filter(u -> u.getStatus() != null && u.getStatus() == 1)
                .filter(u -> {
                    Role role = roleMapper.getRoleById(u.getRoleId());
                    if (role == null || role.getRoleCode() == null) {
                        return false;
                    }
                    String code = role.getRoleCode().trim();
                    return "WAREHOUSE".equalsIgnoreCase(code)
                            || "仓库管理员".equals(role.getRoleName())
                            || "仓管员".equals(role.getRoleName());
                })
                .toList();
        if (!users.isEmpty()) {
            return users;
        }
        // 兜底：演示账号命名
        return userMapper.userList().stream()
                .filter(u -> u.getStatus() != null && u.getStatus() == 1)
                .filter(u -> u.getUsername() != null
                        && (u.getUsername().toLowerCase().contains("warehouse")
                        || "zhou_warehouse".equalsIgnoreCase(u.getUsername())))
                .toList();
    }

    private void createDefectRecord(MesRuntimeState runtime, QualityInspection qi, DispatchTask dispatch,
                                    WorkOrder wo, Map<String, Object> payload, int defectQty,
                                    String operator, LocalDateTime now) {
        String defectNo = nextNo("NC", nonconformingProductMapper.nonconformingList(), NonconformingProduct::getNonconformingNo);
        NonconformingProduct defect = new NonconformingProduct();
        defect.setNonconformingNo(defectNo);
        defect.setInspectionId(qi.getInspectionId());
        defect.setWorkOrderId(qi.getWorkOrderId());
        defect.setBatchNo(qi.getBatchNo());
        defect.setDefectType(str(payload, "defectLocation"));
        defect.setDefectDescription(str(payload, "description", str(payload, "remark", "质检不合格")));
        defect.setQuantity(BigDecimal.valueOf(defectQty));
        defect.setSeverity(str(payload, "severity", "轻微"));
        defect.setHandleMethod("严重".equals(str(payload, "severity")) ? "建议报废" : "建议返修");
        defect.setHandleStatus("PENDING");
        defect.setRegisteredAt(now);
        defect.setCreatedAt(now);
        defect.setUpdatedAt(now);
        nonconformingProductMapper.insertNonconforming(defect);

        Map<String, Object> extra = mesRuntimeStore.getExtra(runtime, "defect:" + defectNo);
        extra.put("dispatchId", dispatch != null ? dispatch.getDispatchNo() : "");
        extra.put("productModel", getInspectionProductModel(qi));
        extra.put("defectLocation", str(payload, "defectLocation"));
        extra.put("failedItems", payload.get("failedItems"));
        if (dispatch != null) {
            extra.put("operator", getDispatchExtra(dispatch.getDispatchNo(), "operator"));
            extra.put("operatorName", getDispatchExtra(dispatch.getDispatchNo(), "operatorName"));
        }
    }

    private void syncWorkOrderStatus(WorkOrder wo) {
        List<DispatchTask> related = dispatchTaskMapper.dispatchList().stream()
                .filter(d -> wo.getWorkOrderId().equals(d.getWorkOrderId()))
                .toList();
        if (related.isEmpty()) {
            return;
        }
        boolean allDone = related.stream().allMatch(d -> "COMPLETED".equals(d.getStatus()));
        boolean anyPendingQc = related.stream().anyMatch(d -> "QC_PENDING".equals(d.getStatus()));
        boolean anyActive = related.stream().anyMatch(d -> List.of("ASSIGNED", "ACCEPTED", "PRODUCING").contains(d.getStatus()));
        if (allDone) {
            wo.setStatus("COMPLETED");
        } else if (anyPendingQc) {
            wo.setStatus("QC_PENDING");
        } else if (anyActive) {
            wo.setStatus("PRODUCING");
        }
        wo.setUpdatedAt(LocalDateTime.now());
    }

    private int reportQualifiedQty(Long dispatchId) {
        return workReportMapper.reportList().stream()
                .filter(r -> dispatchId.equals(r.getDispatchId()) && !"REJECTED".equals(r.getReportStatus()))
                .mapToInt(r -> intVal(r.getQualifiedQuantity()))
                .sum();
    }

    private void appendLog(MesRuntimeState runtime, String module, String action, String target,
                         String operator, String roleKey) {
        Map<String, Object> log = new LinkedHashMap<>();
        long seq = runtime.getLogSeq() + 1;
        runtime.setLogSeq(seq);
        log.put("id", seq);
        log.put("module", module);
        log.put("action", action);
        log.put("target", target);
        log.put("operator", operator);
        log.put("roleKey", roleKey);
        log.put("createdAt", fmt(LocalDateTime.now()));
        runtime.getOperationLogs().add(0, log);
        if (runtime.getOperationLogs().size() > 200) {
            runtime.setOperationLogs(new ArrayList<>(runtime.getOperationLogs().subList(0, 200)));
        }
    }

    private String nextAlarmNo() {
        String fp = "AL" + LocalDate.now().format(YM_FMT);
        int max = 0;
        try {
            max = andonAlarmMapper.maxAlarmSeqByPrefix(fp);
        } catch (Exception ignored) {
            max = andonAlarmMapper.alarmList().stream()
                    .map(AndonAlarm::getAlarmNo).filter(Objects::nonNull).filter(n -> n.startsWith(fp))
                    .mapToInt(n -> {
                        try { return Integer.parseInt(n.substring(fp.length())); }
                        catch (Exception e) { return 0; }
                    }).max().orElse(0);
        }
        return fp + String.format("%03d", max + 1);
    }

    private <T> String nextNo(String prefix, List<T> list, java.util.function.Function<T, String> getter) {
        String ym = LocalDate.now().format(YM_FMT);
        String fullPrefix = prefix + ym;
        int max = list.stream()
                .map(getter)
                .filter(Objects::nonNull)
                .filter(no -> no.startsWith(fullPrefix))
                .mapToInt(no -> {
                    try {
                        return Integer.parseInt(no.substring(fullPrefix.length()));
                    } catch (Exception e) {
                        return 0;
                    }
                }).max().orElse(0);
        return fullPrefix + String.format("%03d", max + 1);
    }

    private String nextRuntimeId(String prefix, List<Map<String, Object>> list) {
        int max = list.stream()
                .map(m -> String.valueOf(m.get("id")))
                .filter(id -> id.startsWith(prefix))
                .mapToInt(id -> {
                    try {
                        return Integer.parseInt(id.replaceAll("\\D+", ""));
                    } catch (Exception e) {
                        return 0;
                    }
                }).max().orElse(0);
        return prefix + String.format("%03d", max + 1);
    }

    // —— 删除归档（级联清理关联记录）——

    private boolean deleteOrder(Map<String, Object> p, String operator, String roleKey) {
        String orderNo = str(p, "orderId");
        CustomerOrder order = findOrderByNo(orderNo);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        Long orderId = order.getOrderId();
        MesRuntimeState runtime = mesRuntimeStore.load();

        new ArrayList<>(productionPlanMapper.planList()).stream()
                .filter(pl -> orderId.equals(pl.getSourceOrderId()))
                .forEach(pl -> removePlanTree(pl.getPlanId(), pl.getPlanNo(), runtime));

        removeAfterSalesByOrderId(orderId);

        new ArrayList<>(deliveryOrderMapper.deliveryList()).stream()
                .filter(d -> orderId.equals(d.getOrderId()))
                .forEach(d -> removeDeliveryTree(d.getDeliveryId()));

        new ArrayList<>(costSettlementMapper.settlementList()).stream()
                .filter(c -> orderId.equals(c.getOrderId()))
                .forEach(c -> costSettlementMapper.deleteSettlement(c.getSettlementId()));

        new ArrayList<>(customerOrderItemMapper.orderItemList()).stream()
                .filter(i -> orderId.equals(i.getOrderId()))
                .forEach(i -> customerOrderItemMapper.deleteOrderItem(i.getOrderItemId()));

        runtime.getInboundTasks().removeIf(t -> orderNo.equals(String.valueOf(t.get("orderId"))));
        customerOrderMapper.deleteCustomerOrder(orderId);
        appendLog(runtime, "订单管理", "删除订单", orderNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deletePlanRecord(Map<String, Object> p, String operator, String roleKey) {
        String planNo = str(p, "planId");
        ProductionPlan plan = findPlanByNo(planNo);
        if (plan == null) {
            throw new BusinessException("计划不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        removePlanTree(plan.getPlanId(), planNo, runtime);
        appendLog(runtime, "计划管理", "删除生产计划", planNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteWorkOrderRecord(Map<String, Object> p, String operator, String roleKey) {
        String woNo = str(p, "workOrderId");
        WorkOrder wo = findWorkOrderByNo(woNo);
        if (wo == null) {
            throw new BusinessException("工单不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        removeWorkOrderTree(wo.getWorkOrderId(), woNo, runtime);
        appendLog(runtime, "生产管理", "删除生产工单", woNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteDispatchRecord(Map<String, Object> p, String operator, String roleKey) {
        String dispatchNo = str(p, "dispatchId");
        DispatchTask d = findDispatchByNo(dispatchNo);
        if (d == null) {
            throw new BusinessException("派工记录不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        removeDispatchTree(d.getDispatchId(), dispatchNo, runtime);
        appendLog(runtime, "生产管理", "删除派工记录", dispatchNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteReportRecord(Map<String, Object> p, String operator, String roleKey) {
        String reportNo = str(p, "reportId");
        WorkReport report = findReportByNo(reportNo);
        if (report == null) {
            throw new BusinessException("报工记录不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        removeReportTree(report.getReportId(), reportNo, runtime);
        appendLog(runtime, "现场作业", "删除报工记录", reportNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteInspectionRecord(Map<String, Object> p, String operator, String roleKey) {
        String qcNo = str(p, "qcId");
        QualityInspection insp = findInspectionByNo(qcNo);
        if (insp == null) {
            throw new BusinessException("质检记录不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        removeInspectionTree(insp.getInspectionId(), qcNo, runtime);
        appendLog(runtime, "质量管理", "删除质检记录", qcNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteDefectRecord(Map<String, Object> p, String operator, String roleKey) {
        String defectNo = str(p, "defectId");
        NonconformingProduct defect = findDefectByNo(defectNo);
        if (defect == null) {
            throw new BusinessException("不合格品记录不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        nonconformingProductMapper.deleteNonconforming(defect.getNonconformingId());
        appendLog(runtime, "质量管理", "删除不合格品记录", defectNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deletePurchaseOrderRecord(Map<String, Object> p, String operator, String roleKey) {
        String poNo = str(p, "purchaseOrderId");
        PurchaseOrder po = findPurchaseOrderByNo(poNo);
        if (po == null) {
            throw new BusinessException("采购订单不存在");
        }
        Long poId = po.getPurchaseOrderId();
        MesRuntimeState runtime = mesRuntimeStore.load();
        new ArrayList<>(purchaseOrderItemMapper.purchaseOrderItemList()).stream()
                .filter(i -> poId.equals(i.getPurchaseOrderId()))
                .forEach(i -> purchaseOrderItemMapper.deletePurchaseOrderItem(i.getPurchaseOrderItemId()));
        new ArrayList<>(inventoryTransactionMapper.transactionList()).stream()
                .filter(t -> poId.equals(t.getRelatedPurchaseOrderId()))
                .forEach(t -> inventoryTransactionMapper.deleteTransaction(t.getTransactionId()));
        purchaseOrderMapper.deletePurchaseOrder(poId);
        appendLog(runtime, "采购管理", "删除采购订单", poNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteDeliveryRecord(Map<String, Object> p, String operator, String roleKey) {
        String dlvNo = str(p, "dlvId");
        DeliveryOrder d = findDeliveryByNo(dlvNo);
        if (d == null) {
            throw new BusinessException("发货单不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        removeDeliveryTree(d.getDeliveryId());
        appendLog(runtime, "发货管理", "删除发货单", dlvNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteAlarmRecord(Map<String, Object> p, String operator, String roleKey) {
        String alarmNo = str(p, "alarmId");
        AndonAlarm alarm = findAlarmByNo(alarmNo);
        if (alarm == null) {
            throw new BusinessException("报警记录不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        removeAlarmTree(alarm.getAlarmId(), alarmNo, runtime);
        appendLog(runtime, "安灯报警", "删除报警记录", alarmNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteAftersaleRecord(Map<String, Object> p, String operator, String roleKey) {
        String caseNo = str(p, "caseId");
        AfterSalesCase c = afterSalesCaseMapper.getAfterSalesCaseById(caseNo);
        if (c == null) {
            throw new BusinessException("售后案例不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        afterSalesCaseMapper.deleteAfterSalesCase(caseNo);
        appendLog(runtime, "售后管理", "删除售后案例", caseNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteCostSettlementRecord(Map<String, Object> p, String operator, String roleKey) {
        String csNo = str(p, "settlementId");
        CostSettlement cs = findSettlementByNo(csNo);
        if (cs == null) {
            throw new BusinessException("成本结算不存在");
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        costSettlementMapper.deleteSettlement(cs.getSettlementId());
        appendLog(runtime, "成本管理", "删除成本结算", csNo, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteInboundTask(Map<String, Object> p, String operator, String roleKey) {
        String taskId = str(p, "taskId");
        MesRuntimeState runtime = mesRuntimeStore.load();
        boolean removed = runtime.getInboundTasks().removeIf(t -> taskId.equals(String.valueOf(t.get("id"))));
        if (!removed) {
            throw new BusinessException("入库任务不存在");
        }
        appendLog(runtime, "仓储管理", "删除入库任务", taskId, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private boolean deleteIssueTask(Map<String, Object> p, String operator, String roleKey) {
        String taskId = str(p, "taskId");
        MesRuntimeState runtime = mesRuntimeStore.load();
        boolean removed = runtime.getIssueTasks().removeIf(t -> taskId.equals(String.valueOf(t.get("id"))));
        if (!removed) {
            throw new BusinessException("领料任务不存在");
        }
        appendLog(runtime, "仓储管理", "删除领料任务", taskId, operator, roleKey);
        mesRuntimeStore.save(runtime);
        return true;
    }

    private void removePlanTree(Long planId, String planNo, MesRuntimeState runtime) {
        new ArrayList<>(workOrderMapper.workOrderList()).stream()
                .filter(w -> planId.equals(w.getPlanId()))
                .forEach(w -> removeWorkOrderTree(w.getWorkOrderId(), w.getWorkOrderNo(), runtime));
        new ArrayList<>(productionPlanItemMapper.planItemList()).stream()
                .filter(i -> planId.equals(i.getPlanId()))
                .forEach(i -> productionPlanItemMapper.deletePlanItem(i.getPlanItemId()));
        runtime.getExtras().remove("plan:" + planNo);
        productionPlanMapper.deletePlan(planId);
    }

    private void removeWorkOrderTree(Long woId, String woNo, MesRuntimeState runtime) {
        new ArrayList<>(dispatchTaskMapper.dispatchList()).stream()
                .filter(d -> woId.equals(d.getWorkOrderId()))
                .forEach(d -> removeDispatchTree(d.getDispatchId(), d.getDispatchNo(), runtime));
        removeOrphanReportsByWorkOrder(woId, runtime);
        removeOrphanInspectionsByWorkOrder(woId, runtime);
        removeOrphanDefectsByWorkOrder(woId);
        new ArrayList<>(andonAlarmMapper.alarmList()).stream()
                .filter(a -> woId.equals(a.getWorkOrderId()))
                .forEach(a -> removeAlarmTree(a.getAlarmId(), a.getAlarmNo(), runtime));
        new ArrayList<>(deliveryOrderMapper.deliveryList()).stream()
                .filter(d -> woId.equals(d.getWorkOrderId()))
                .forEach(d -> removeDeliveryTree(d.getDeliveryId()));
        new ArrayList<>(costSettlementMapper.settlementList()).stream()
                .filter(c -> woId.equals(c.getWorkOrderId()))
                .forEach(c -> costSettlementMapper.deleteSettlement(c.getSettlementId()));
        new ArrayList<>(inventoryTransactionMapper.transactionList()).stream()
                .filter(t -> woId.equals(t.getRelatedWorkOrderId()))
                .forEach(t -> inventoryTransactionMapper.deleteTransaction(t.getTransactionId()));
        runtime.getIssueTasks().removeIf(t -> woNo.equals(String.valueOf(t.get("workOrderId"))));
        runtime.getInboundTasks().removeIf(t -> woNo.equals(String.valueOf(t.get("workOrderId"))));
        removeWorkProgressByWorkOrderId(woId);
        workOrderMapper.deleteWorkOrder(woId);
    }

    private void removeDispatchTree(Long dispatchId, String dispatchNo, MesRuntimeState runtime) {
        removeWorkProgressByDispatchId(dispatchId);
        new ArrayList<>(andonAlarmMapper.alarmList()).stream()
                .filter(a -> dispatchId.equals(a.getDispatchId()))
                .forEach(a -> removeAlarmTree(a.getAlarmId(), a.getAlarmNo(), runtime));
        new ArrayList<>(workReportMapper.reportList()).stream()
                .filter(r -> dispatchId.equals(r.getDispatchId()))
                .forEach(r -> removeReportTree(r.getReportId(), r.getReportNo(), runtime));
        dispatchTaskMapper.deleteDispatch(dispatchId);
    }

    private void removeReportTree(Long reportId, String reportNo, MesRuntimeState runtime) {
        new ArrayList<>(qualityInspectionMapper.inspectionList()).stream()
                .filter(i -> reportId.equals(i.getWorkReportId()))
                .forEach(i -> removeInspectionTree(i.getInspectionId(), i.getInspectionNo(), runtime));
        new ArrayList<>(nonconformingProductMapper.nonconformingList()).stream()
                .filter(d -> reportId.equals(d.getWorkReportId()))
                .forEach(d -> nonconformingProductMapper.deleteNonconforming(d.getNonconformingId()));
        workReportMapper.deleteReport(reportId);
    }

    private void removeInspectionTree(Long inspectionId, String inspectionNo, MesRuntimeState runtime) {
        new ArrayList<>(nonconformingProductMapper.nonconformingList()).stream()
                .filter(d -> inspectionId.equals(d.getInspectionId()))
                .forEach(d -> nonconformingProductMapper.deleteNonconforming(d.getNonconformingId()));
        Map<String, Object> inspExtra = runtime.getExtras().get("inspection:" + inspectionNo);
        if (inspExtra != null) {
            String reportId = String.valueOf(inspExtra.getOrDefault("qualityReportId", ""));
            if (!reportId.isBlank() && !"null".equals(reportId)) {
                runtime.getExtras().remove("qualityReport:" + reportId);
            }
        }
        runtime.getExtras().remove("inspection:" + inspectionNo);
        qualityInspectionMapper.deleteInspection(inspectionId);
    }

    private void removeOrphanReportsByWorkOrder(Long woId, MesRuntimeState runtime) {
        new ArrayList<>(workReportMapper.reportList()).stream()
                .filter(r -> woId.equals(r.getWorkOrderId()))
                .forEach(r -> removeReportTree(r.getReportId(), r.getReportNo(), runtime));
    }

    private void removeOrphanInspectionsByWorkOrder(Long woId, MesRuntimeState runtime) {
        new ArrayList<>(qualityInspectionMapper.inspectionList()).stream()
                .filter(i -> woId.equals(i.getWorkOrderId()))
                .forEach(i -> removeInspectionTree(i.getInspectionId(), i.getInspectionNo(), runtime));
    }

    private void removeOrphanDefectsByWorkOrder(Long woId) {
        new ArrayList<>(nonconformingProductMapper.nonconformingList()).stream()
                .filter(d -> woId.equals(d.getWorkOrderId()))
                .forEach(d -> nonconformingProductMapper.deleteNonconforming(d.getNonconformingId()));
    }

    private void removeAlarmTree(Long alarmId, String alarmNo, MesRuntimeState runtime) {
        new ArrayList<>(equipmentMaintenanceRecordMapper.maintenanceList()).stream()
                .filter(m -> alarmId.equals(m.getAlarmId()))
                .forEach(m -> equipmentMaintenanceRecordMapper.deleteMaintenance(m.getMaintenanceId()));
        andonAlarmMapper.deleteAlarm(alarmId);
    }

    private void removeAfterSalesByOrderId(Long orderId) {
        new ArrayList<>(afterSalesCaseMapper.afterSalesCaseList()).stream()
                .filter(c -> orderId.equals(c.getOrderId()))
                .forEach(c -> afterSalesCaseMapper.deleteAfterSalesCase(c.getCaseNo()));
    }

    private void removeAfterSalesByDeliveryId(Long deliveryId) {
        if (deliveryId == null) {
            return;
        }
        new ArrayList<>(afterSalesCaseMapper.afterSalesCaseList()).stream()
                .filter(c -> deliveryId.equals(c.getDeliveryId()))
                .forEach(c -> afterSalesCaseMapper.deleteAfterSalesCase(c.getCaseNo()));
    }

    private void removeDeliveryTree(Long deliveryId) {
        if (deliveryId == null) {
            return;
        }
        removeAfterSalesByDeliveryId(deliveryId);
        deliveryOrderMapper.deleteDelivery(deliveryId);
    }

    private void removeWorkProgressByDispatchId(Long dispatchId) {
        if (dispatchId == null) {
            return;
        }
        new ArrayList<>(workProgressMapper.progressList()).stream()
                .filter(p -> dispatchId.equals(p.getDispatchId()))
                .forEach(p -> workProgressMapper.deleteProgress(p.getProgressId()));
    }

    private void removeWorkProgressByWorkOrderId(Long workOrderId) {
        new ArrayList<>(workProgressMapper.progressList()).stream()
                .filter(p -> workOrderId.equals(p.getWorkOrderId()))
                .forEach(p -> workProgressMapper.deleteProgress(p.getProgressId()));
    }

    private boolean isFinalProductionDispatch(DispatchTask dispatch) {
        if (dispatch == null || dispatch.getStepId() == null) {
            return false;
        }
        ProcessStep step = processStepMapper.getStepById(dispatch.getStepId());
        return ProductionWorkshopCatalog.isFinalProductionStep(step);
    }

    private int finalInspectionSubmitQty(DispatchTask dispatch) {
        WorkOrder wo = workOrderMapper.getWorkOrderById(dispatch.getWorkOrderId());
        if (wo == null) {
            return 0;
        }
        Map<Long, ProcessStep> stepById = processStepMapper.stepList().stream()
                .collect(java.util.stream.Collectors.toMap(ProcessStep::getStepId, s -> s, (a, b) -> a));
        List<DispatchTask> workOrderDispatches = dispatchTaskMapper.dispatchList().stream()
                .filter(d -> dispatch.getWorkOrderId().equals(d.getWorkOrderId()))
                .toList();
        // 演示：仅按第 8 道工序完成量判定可提交质检数量，不要求前 7 道齐套
        int finished = ProductionWorkshopCatalog.finalStageCompletedQty(workOrderDispatches, stepById);
        int planned = intVal(wo.getPlannedQuantity());
        if (planned > 0 && finished < planned) {
            return 0;
        }
        int submitted = normalInspectionSubmittedQty(wo.getWorkOrderId());
        int cap = planned > 0 ? Math.min(finished, planned) : finished;
        return Math.max(0, cap - submitted);
    }

    private int normalInspectionSubmittedQty(Long workOrderId) {
        if (workOrderId == null) {
            return 0;
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        int total = 0;
        for (QualityInspection inspection : qualityInspectionMapper.inspectionList()) {
            if (!workOrderId.equals(inspection.getWorkOrderId())) {
                continue;
            }
            Map<String, Object> extra = runtime.getExtras()
                    .getOrDefault("inspection:" + inspection.getInspectionNo(), Map.of());
            if (extra.get("defectId") != null) {
                continue;
            }
            String status = inspection.getInspectionStatus();
            if ("FAILED".equals(status) || "CLOSED".equals(status)) {
                continue;
            }
            int submitQty;
            if ("PASSED".equals(status) || "RECHECK_REQUIRED".equals(status)) {
                // 以数据库实际判定数量为准，避免 Redis 中夸大的 submitQty 占满配额
                submitQty = intVal(inspection.getQualifiedQuantity()) + intVal(inspection.getUnqualifiedQuantity());
            } else if ("PENDING".equals(status)) {
                String dispatchNo = String.valueOf(extra.getOrDefault("dispatchId", ""));
                if (!dispatchNo.isBlank()) {
                    DispatchTask linked = findDispatchByNo(dispatchNo);
                    if (linked != null && !isFinalProductionDispatch(linked)) {
                        continue;
                    }
                }
                submitQty = intVal(extra.get("submitQty"));
                if (submitQty <= 0) {
                    submitQty = intVal(inspection.getSampleQuantity());
                }
            } else {
                continue;
            }
            total += submitQty;
        }
        return total;
    }

    private CustomerOrder findOrderByNo(String orderNo) {
        return customerOrderMapper.customerOrderList().stream()
                .filter(o -> orderNo.equals(o.getOrderNo())).findFirst().orElse(null);
    }

    private ProductionPlan findPlanByNo(String planNo) {
        return productionPlanMapper.planList().stream()
                .filter(p -> planNo.equals(p.getPlanNo())).findFirst().orElse(null);
    }

    private WorkOrder findWorkOrderByNo(String woNo) {
        return workOrderMapper.workOrderList().stream()
                .filter(w -> woNo.equals(w.getWorkOrderNo())).findFirst().orElse(null);
    }

    private DispatchTask findDispatchByNo(String dispatchNo) {
        return dispatchTaskMapper.dispatchList().stream()
                .filter(d -> dispatchNo.equals(d.getDispatchNo())).findFirst().orElse(null);
    }

    private WorkReport findReportByNo(String reportNo) {
        return workReportMapper.reportList().stream()
                .filter(r -> reportNo.equals(r.getReportNo())).findFirst().orElse(null);
    }

    private QualityInspection findInspectionByNo(String inspectionNo) {
        return qualityInspectionMapper.inspectionList().stream()
                .filter(i -> inspectionNo.equals(i.getInspectionNo())).findFirst().orElse(null);
    }

    private NonconformingProduct findDefectByNo(String defectNo) {
        return nonconformingProductMapper.nonconformingList().stream()
                .filter(d -> defectNo.equals(d.getNonconformingNo())).findFirst().orElse(null);
    }

    private PurchaseOrder findPurchaseOrderByNo(String poNo) {
        return purchaseOrderMapper.purchaseOrderList().stream()
                .filter(p -> poNo.equals(p.getPurchaseOrderNo())).findFirst().orElse(null);
    }

    private DeliveryOrder findDeliveryByNo(String dlvNo) {
        return deliveryOrderMapper.deliveryList().stream()
                .filter(d -> dlvNo.equals(d.getDeliveryNo())).findFirst().orElse(null);
    }

    private AndonAlarm findAlarmByNo(String alarmNo) {
        return andonAlarmMapper.alarmList().stream()
                .filter(a -> alarmNo.equals(a.getAlarmNo())).findFirst().orElse(null);
    }

    private CostSettlement findSettlementByNo(String csNo) {
        return costSettlementMapper.settlementList().stream()
                .filter(c -> csNo.equals(c.getSettlementNo())).findFirst().orElse(null);
    }

    private Equipment findEquipmentByCode(String code) {
        return equipmentMapper.equipmentList().stream()
                .filter(e -> code.equals(e.getEquipmentCode())).findFirst().orElse(null);
    }

    private Equipment findEquipmentByName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        return equipmentMapper.equipmentList().stream()
                .filter(e -> name.equals(e.getEquipmentName()) || e.getEquipmentName().contains(name))
                .findFirst().orElse(null);
    }

    private ProcessStep findStepByName(String name) {
        if (name == null || name.isBlank()) {
            return processStepMapper.stepList().isEmpty() ? null : processStepMapper.stepList().get(0);
        }
        return processStepMapper.stepList().stream()
                .filter(s -> name.equals(s.getStepName())).findFirst()
                .orElse(processStepMapper.stepList().isEmpty() ? null : processStepMapper.stepList().get(0));
    }

    private Map<Long, ProcessStep> buildStepById() {
        return processStepMapper.stepList().stream()
                .collect(java.util.stream.Collectors.toMap(ProcessStep::getStepId, s -> s, (a, b) -> a));
    }

    private Material findMaterialByCode(String code) {
        return materialMapper.materialList().stream()
                .filter(m -> code.equals(m.getMaterialCode())).findFirst().orElse(null);
    }

    private String normalizeIssueMaterialCode(String code) {
        if ("BL-MODULE".equals(code)) {
            return "MAT-002";
        }
        return code;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> dispatchPickReadyMap(MesRuntimeState runtime) {
        Map<String, Object> bucket = mesRuntimeStore.getExtra(runtime, DISPATCH_PICK_READY);
        Object raw = bucket.get("items");
        if (raw instanceof Map<?, ?> map) {
            return (Map<String, String>) map;
        }
        Map<String, String> items = new LinkedHashMap<>();
        bucket.put("items", items);
        return items;
    }

    private boolean isDispatchPickReady(MesRuntimeState runtime, String dispatchNo) {
        return dispatchPickReadyMap(runtime).containsKey(dispatchNo);
    }

    private void markDispatchPickReady(MesRuntimeState runtime, String dispatchNo, String operator) {
        dispatchPickReadyMap(runtime).put(dispatchNo, operator + "@" + fmt(LocalDateTime.now()));
    }

    /** 操作员视图：未确认前始终显示待领料，避免工单级已领状态掩盖一键领料入口 */
    private List<Map<String, Object>> buildOperatorPickRows(MesRuntimeState runtime, String woNo, String dispatchNo) {
        boolean ready = isDispatchPickReady(runtime, dispatchNo);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> t : runtime.getIssueTasks()) {
            if (!woNo.equals(String.valueOf(t.get("workOrderId")))) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>(t);
            int required = intVal(t.get("requiredQty"));
            if (ready) {
                row.put("issuedQty", intVal(t.get("issuedQty")));
                row.put("status", String.valueOf(t.get("status")));
            } else {
                row.put("issuedQty", 0);
                row.put("status", "待领料");
            }
            Material mat = findMaterialByCode(normalizeIssueMaterialCode(String.valueOf(t.get("materialCode"))));
            Inventory inv = mat != null ? findInventoryByMaterial(mat.getMaterialId()) : null;
            row.put("stockQty", inv != null ? inv.getQuantityOnHand() : BigDecimal.ZERO);
            row.put("requiredQty", required);
            result.add(row);
        }
        return result;
    }

    private void createIssueTasksFromBom(WorkOrder wo, MesRuntimeState runtime, String woNo, LocalDateTime now) {
        boolean exists = runtime.getIssueTasks().stream().anyMatch(t -> woNo.equals(t.get("workOrderId")));
        if (exists) {
            return;
        }
        int planQty = intVal(wo.getPlannedQuantity());
        Long materialId = wo.getMaterialId();
        List<Bom> bomLines = bomMapper.bomList().stream()
                .filter(b -> materialId != null && materialId.equals(b.getParentMaterialId())
                        && b.getStatus() != null && b.getStatus() == 1)
                .toList();
        if (bomLines.isEmpty()) {
            addIssueTask(runtime, woNo, "MAT-002", "背光模组", planQty, now);
            return;
        }
        for (Bom bom : bomLines) {
            Material child = materialMapper.materialList().stream()
                    .filter(m -> bom.getChildMaterialId().equals(m.getMaterialId()))
                    .findFirst().orElse(null);
            if (child == null) {
                continue;
            }
            int required = (int) Math.ceil(planQty * bomQtyWithLoss(bom));
            addIssueTask(runtime, woNo, child.getMaterialCode(), child.getMaterialName(), required, now);
        }
    }

    private void addIssueTask(MesRuntimeState runtime, String woNo, String code, String name,
                              int required, LocalDateTime now) {
        Map<String, Object> task = new LinkedHashMap<>();
        task.put("id", nextRuntimeId("IS", runtime.getIssueTasks()));
        task.put("workOrderId", woNo);
        task.put("materialCode", code);
        task.put("materialName", name);
        task.put("requiredQty", required);
        task.put("issuedQty", 0);
        task.put("status", "待领料");
        task.put("createdAt", fmt(now));
        runtime.getIssueTasks().add(0, task);
    }

    private double bomQtyWithLoss(Bom bom) {
        double qty = bom.getQuantity() != null ? bom.getQuantity().doubleValue() : 1.0;
        double loss = bom.getLossRate() != null ? bom.getLossRate().doubleValue() : 0.0;
        return qty * (1.0 + loss);
    }

    private void recordInventoryTransaction(Inventory inv, Material mat, String type, BigDecimal qty,
                                            Long workOrderId, User user, LocalDateTime now, String remark) {
        InventoryTransaction tx = new InventoryTransaction();
        tx.setTransactionNo(nextNo("IT", inventoryTransactionMapper.transactionList(),
                InventoryTransaction::getTransactionNo));
        tx.setInventoryId(inv.getInventoryId());
        tx.setMaterialId(mat.getMaterialId());
        tx.setTransactionType(type);
        tx.setQuantity(qty);
        tx.setWarehouseCode(inv.getWarehouseCode());
        tx.setLocationCode(inv.getLocationCode());
        tx.setBatchNo(inv.getBatchNo());
        tx.setRelatedWorkOrderId(workOrderId);
        tx.setHandledBy(user != null ? user.getUserId() : null);
        tx.setHandledAt(now);
        tx.setRemark(remark);
        tx.setCreatedAt(now);
        inventoryTransactionMapper.insertTransaction(tx);
    }

    private Material resolveFinishedMaterialForTask(Map<String, Object> task, WorkOrder wo) {
        if (wo != null && wo.getMaterialId() != null) {
            Material mat = materialMapper.materialList().stream()
                    .filter(m -> wo.getMaterialId().equals(m.getMaterialId()))
                    .findFirst().orElse(null);
            if (mat != null) {
                return mat;
            }
        }
        String productModel = String.valueOf(task.getOrDefault("productModel", ""));
        Material byName = materialMapper.materialList().stream()
                .filter(m -> productModel.equals(m.getMaterialName()) || productModel.equals(m.getMaterialCode()))
                .findFirst().orElse(null);
        if (byName != null) {
            return byName;
        }
        return findMaterialContaining("成品");
    }

    private Long resolveDeliveryMaterialId(Material mat, WorkOrder wo, Long orderId) {
        if (mat != null) {
            return mat.getMaterialId();
        }
        if (wo != null && wo.getMaterialId() != null) {
            return wo.getMaterialId();
        }
        CustomerOrderItem item = firstOrderItem(orderId);
        if (item != null && item.getMaterialId() != null) {
            return item.getMaterialId();
        }
        return 7L;
    }

    private void syncPlanProgress(WorkOrder wo, int qualifiedQty) {
        if (wo == null || wo.getPlanItemId() == null || qualifiedQty <= 0) {
            return;
        }
        ProductionPlanItem item = productionPlanItemMapper.getPlanItemById(wo.getPlanItemId());
        if (item == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        item.setCompletedQuantity(item.getCompletedQuantity().add(BigDecimal.valueOf(qualifiedQty)));
        item.setUpdatedAt(now);
        if (item.getCompletedQuantity().compareTo(item.getPlannedQuantity()) >= 0) {
            item.setItemStatus("COMPLETED");
        } else if (!"COMPLETED".equals(item.getItemStatus())) {
            item.setItemStatus("RUNNING");
        }
        productionPlanItemMapper.updatePlanItem(item);

        ProductionPlan plan = productionPlanMapper.getPlanById(wo.getPlanId());
        if (plan == null) {
            return;
        }
        boolean allDone = productionPlanItemMapper.planItemList().stream()
                .filter(i -> plan.getPlanId().equals(i.getPlanId()))
                .allMatch(i -> "COMPLETED".equals(i.getItemStatus()));
        if (allDone) {
            plan.setPlanStatus("COMPLETED");
            plan.setUpdatedAt(now);
            productionPlanMapper.updatePlan(plan);
        }
    }

    private Material resolveFinishedMaterial(String productModel) {
        if (productModel == null || productModel.isBlank()) {
            return materialMapper.materialList().stream()
                    .filter(m -> "FINISHED".equals(m.getMaterialType()))
                    .findFirst().orElse(null);
        }
        Map<String, String> modelToCode = Map.ofEntries(
                Map.entry("DM-27-LCD-FHD", "PRD-001"),
                Map.entry("DM-24-LCD-FHD", "PRD-001"),
                Map.entry("DM-32-OLED-4K", "PRD-002"),
                Map.entry("DM-34-OLED-UWQHD", "PRD-002"),
                Map.entry("DM-21-OFFICE", "PRD-004"),
                Map.entry("DM-24-CURVE", "PRD-005"),
                Map.entry("DM-32-GAMING", "PRD-006"),
                Map.entry("DM-27-OLED", "PRD-007"),
                Map.entry("DM-34-UW", "PRD-008")
        );
        String code = modelToCode.get(productModel);
        if (code != null) {
            Material mapped = findMaterialByCode(code);
            if (mapped != null) {
                return mapped;
            }
        }
        String upper = productModel.toUpperCase();
        return materialMapper.materialList().stream()
                .filter(m -> "FINISHED".equals(m.getMaterialType()))
                .filter(m -> {
                    String name = m.getMaterialName() != null ? m.getMaterialName() : "";
                    String spec = m.getSpecification() != null ? m.getSpecification() : "";
                    if (upper.contains("OLED")) {
                        return name.contains("OLED") || name.contains("电竞") || spec.contains("OLED");
                    }
                    if (upper.contains("4K")) {
                        return name.contains("4K") || spec.contains("4K");
                    }
                    return name.contains("商用") || name.contains("LCD") || spec.contains("1080");
                })
                .findFirst()
                .orElse(materialMapper.materialList().stream()
                        .filter(m -> "FINISHED".equals(m.getMaterialType()))
                        .findFirst().orElse(null));
    }

    private String resolveCustomerName(Object customerIdObj) {
        if (customerIdObj == null) {
            return "";
        }
        int customerId = intVal(customerIdObj);
        return CustomerCatalog.resolveName(
                customerId,
                customerOrderMapper.customerOrderList(),
                deliveryOrderMapper.deliveryList(),
                afterSalesCaseMapper.afterSalesCaseList());
    }

    private Material findMaterialContaining(String keyword) {
        return materialMapper.materialList().stream()
                .filter(m -> m.getMaterialName() != null && m.getMaterialName().contains(keyword))
                .findFirst().orElse(null);
    }

    private Inventory findInventoryByMaterial(Long materialId) {
        return inventoryMapper.inventoryList().stream()
                .filter(i -> materialId.equals(i.getMaterialId())).findFirst().orElse(null);
    }

    private PurchaseOrderItem findPurchaseItem(Long poId) {
        return purchaseOrderItemMapper.purchaseOrderItemList().stream()
                .filter(i -> poId.equals(i.getPurchaseOrderId())).findFirst().orElse(null);
    }

    private CustomerOrderItem firstOrderItem(Long orderId) {
        return customerOrderItemMapper.orderItemList().stream()
                .filter(i -> orderId.equals(i.getOrderId())).findFirst().orElse(null);
    }

    private String orderProductModel(Long orderId) {
        CustomerOrder order = customerOrderMapper.getCustomerOrderById(orderId);
        if (order == null) {
            return "";
        }
        MesRuntimeState runtime = mesRuntimeStore.load();
        Map<String, Object> extra = runtime.getExtras().getOrDefault("order:" + order.getOrderNo(), Map.of());
        Object model = extra.get("productModel");
        if (model != null && !String.valueOf(model).isBlank()) {
            return String.valueOf(model);
        }
        CustomerOrderItem item = firstOrderItem(orderId);
        return item != null && item.getProductName() != null ? item.getProductName() : "";
    }

    private Long resolveRouteId(Long materialId) {
        if (materialId == null) {
            return processRouteMapper.routeList().stream()
                    .map(ProcessRoute::getRouteId).findFirst().orElse(1L);
        }
        return processRouteMapper.routeList().stream()
                .filter(r -> materialId.equals(r.getMaterialId()))
                .map(ProcessRoute::getRouteId)
                .findFirst()
                .orElse(processRouteMapper.routeList().stream()
                        .map(ProcessRoute::getRouteId).findFirst().orElse(1L));
    }

    private ProductionPlanItem findPlanItem(Long planId, Long materialId) {
        return productionPlanItemMapper.planItemList().stream()
                .filter(i -> planId.equals(i.getPlanId()))
                .filter(i -> materialId == null || materialId.equals(i.getMaterialId()))
                .findFirst()
                .orElse(null);
    }

    private Long findLatestReportId(Long dispatchId) {
        return workReportMapper.reportList().stream()
                .filter(r -> dispatchId.equals(r.getDispatchId()))
                .filter(r -> !"REJECTED".equals(r.getReportStatus()))
                .max(Comparator.comparing(WorkReport::getReportId, Comparator.nullsLast(Long::compareTo)))
                .map(WorkReport::getReportId)
                .orElse(null);
    }

    private User findUserByUsername(String username) {
        if (username == null) {
            return null;
        }
        return userMapper.getUserByUsername(username);
    }

    private String inspectionTypeToDb(String type) {
        if (type == null || type.isBlank()) {
            return "FINAL";
        }
        return switch (type) {
            case "终检", "FINAL" -> "FINAL";
            case "复检", "RECHECK" -> "RECHECK";
            case "来料检", "INCOMING" -> "INCOMING";
            case "过程检", "PROCESS" -> "PROCESS";
            default -> type;
        };
    }

    private User findDefaultQcUser() {
        return userMapper.userList().stream()
                .filter(u -> u.getStatus() != null && u.getStatus() == 1)
                .filter(u -> {
                    Role role = roleMapper.getRoleById(u.getRoleId());
                    return role != null && "QC".equalsIgnoreCase(role.getRoleCode());
                })
                .findFirst()
                .orElse(null);
    }

    private void requireActiveOperator(User user) {
        if(user==null||!Integer.valueOf(1).equals(user.getStatus()))throw new BusinessException(409,"操作员已停用或不可用，请重新预览");
        if(user.getRoleId()!=null) {
            Role role=roleMapper.lockForAssignment(user.getRoleId());
            if(role==null||!"OPERATOR".equalsIgnoreCase(role.getRoleCode())||!Integer.valueOf(1).equals(role.getStatus()))throw new BusinessException(409,"操作员角色已变化，请重新预览");
        }
    }

    private User resolveOperator(Map<String, Object> p) {
        String op = str(p, "operator");
        if (!op.isBlank()) {
            User locked=userMapper.lockByUsername(op);
            requireActiveOperator(locked);
            return locked;
        }
        return userMapper.userList().stream()
                .filter(u -> u.getStatus() != null && u.getStatus() == 1)
                .filter(u -> {
                    Role role = roleMapper.getRoleById(u.getRoleId());
                    return role != null && "OPERATOR".equalsIgnoreCase(role.getRoleCode());
                })
                .findFirst()
                .map(u -> {User locked=userMapper.lockByUsername(u.getUsername());requireActiveOperator(locked);return locked;})
                .orElse(null);
    }

    private Role findRoleByKey(String roleKey) {
        return roleMapper.roleList().stream()
                .filter(r -> roleKey.equals(MesStatusMapper.toRoleKey(r.getRoleCode())))
                .findFirst().orElse(null);
    }

    private Map<String, Object> findRuntimeTask(List<Map<String, Object>> tasks, String id) {
        return tasks.stream().filter(t -> id.equals(t.get("id"))).findFirst().orElse(null);
    }

    private Object getDispatchExtra(String dispatchNo, String key) {
        return mesRuntimeStore.load().getExtras()
                .getOrDefault("dispatch:" + dispatchNo, Map.of()).get(key);
    }

    private String getInspectionProductModel(QualityInspection qi) {
        if (qi == null || qi.getInspectionNo() == null) {
            return "";
        }
        Map<String, Object> extra = mesRuntimeStore.load().getExtras()
                .getOrDefault("inspection:" + qi.getInspectionNo(), Map.of());
        Object model = extra.get("productModel");
        if (model != null) {
            String text = String.valueOf(model).trim();
            if (!text.isBlank() && !"null".equalsIgnoreCase(text)) {
                return text;
            }
        }
        if (qi.getWorkOrderId() != null) {
            return resolveWorkOrderProductModel(workOrderMapper.getWorkOrderById(qi.getWorkOrderId()));
        }
        return "";
    }

    private String alarmLevelDb(String cn) {
        if (cn == null) return "IMPORTANT";
        return switch (cn) {
            case "严重", "高", "URGENT" -> "URGENT";
            case "一般", "低", "GENERAL" -> "GENERAL";
            case "较重", "中", "IMPORTANT" -> "IMPORTANT";
            default -> List.of("URGENT", "GENERAL", "IMPORTANT").contains(cn) ? cn : "IMPORTANT";
        };
    }

    private String normalizeAlarmType(String type) {
        if (type == null || type.isBlank()) return "EQUIPMENT";
        if (type.contains("设备")) return "EQUIPMENT";
        if (type.contains("物料")) return "MATERIAL";
        if (type.contains("质量")) return "QUALITY";
        if (type.contains("进度") || type.contains("延期")) return "PROCESS";
        if (type.contains("人员")) return "SAFETY";
        String u = type.toUpperCase();
        if (List.of("EQUIPMENT", "MATERIAL", "QUALITY", "PROCESS", "SAFETY").contains(u)) return u;
        return "EQUIPMENT";
    }

    private String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v != null ? String.valueOf(v) : "";
    }

    private String str(Map<String, Object> m, String key, String def) {
        Object v = m.get(key);
        return v != null && !String.valueOf(v).isBlank() ? String.valueOf(v) : def;
    }

    private boolean bool(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof Boolean b) {
            return b;
        }
        return "true".equalsIgnoreCase(String.valueOf(v));
    }

    private int intVal(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v));
        } catch (Exception e) {
            return 0;
        }
    }

    private long longVal(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (Exception e) {
            return 0;
        }
    }

    private double dbl(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (Exception e) {
            return 0;
        }
    }

    private BigDecimal decimal(Object v) {
        if (v == null) {
            return BigDecimal.ZERO;
        }
        if (v instanceof BigDecimal bd) {
            return bd;
        }
        if (v instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(v));
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    /**
     * 领料/出库扣减：按现有库存校验，并重算可用库存，避免 available 单独扣成负数触发 chk_inventory_quantity。
     * 规则：onHand -= qty；reserved = min(reserved, newOnHand)；available = newOnHand - reserved。
     */
    static void applyInventoryIssue(Inventory inv, BigDecimal qty) {
        if (inv == null) {
            throw new BusinessException("库存不足");
        }
        BigDecimal issueQty = qty != null ? qty : BigDecimal.ZERO;
        if (issueQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("领料数量必须大于 0");
        }
        BigDecimal onHand = inv.getQuantityOnHand() != null ? inv.getQuantityOnHand() : BigDecimal.ZERO;
        BigDecimal reserved = inv.getQuantityReserved() != null ? inv.getQuantityReserved() : BigDecimal.ZERO;
        if (reserved.compareTo(BigDecimal.ZERO) < 0) {
            reserved = BigDecimal.ZERO;
        }
        if (onHand.compareTo(issueQty) < 0) {
            throw new BusinessException("库存不足（现有 " + onHand.stripTrailingZeros().toPlainString()
                    + "，需要 " + issueQty.stripTrailingZeros().toPlainString() + "）");
        }
        BigDecimal newOnHand = onHand.subtract(issueQty);
        BigDecimal newReserved = reserved.min(newOnHand);
        if (newReserved.compareTo(BigDecimal.ZERO) < 0) {
            newReserved = BigDecimal.ZERO;
        }
        BigDecimal newAvailable = newOnHand.subtract(newReserved);
        if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
            newAvailable = BigDecimal.ZERO;
        }
        inv.setQuantityOnHand(newOnHand);
        inv.setQuantityReserved(newReserved);
        inv.setQuantityAvailable(newAvailable);
    }

    private LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (Exception e) {
            return LocalDate.now();
        }
    }

    private LocalDateTime parseDateTime(String s, LocalDateTime fallback) {
        if (s == null || s.isBlank()) {
            return fallback != null ? fallback : LocalDateTime.now();
        }
        try {
            String norm = s.trim().replace('T', ' ');
            if (norm.length() == 16) {
                norm += ":00";
            }
            return LocalDateTime.parse(norm, DT_FMT);
        } catch (Exception e) {
            try {
                return LocalDateTime.parse(s.trim().replace('T', ' '));
            } catch (Exception ignored) {
                return fallback != null ? fallback : LocalDateTime.now();
            }
        }
    }

    private String fmt(LocalDateTime dt) {
        return dt.format(DT_FMT);
    }

    private String truncateRemark(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen - 3) + "...";
    }
}
