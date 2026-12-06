# 订单交付只读接口：字段来源、数量口径与 Agent 覆盖

日期：2026-11-07。状态：设计稿，未编码、未执行 SQL、未访问运行数据库。依据当前 Java Entity/Mapper/Service、`sql/init/init.sql`、仓储/质检/采购相关迁移文件。`schema.tsv` 仅作为仓库内结构快照，不能证明当前运行库已应用全部迁移。

本文细化 06 的 E0—E5；若此前只使用 remainingQty/shortageNow/orderReadyQty 的简写，本稿给出字段语义与不确定性要求。不得因为格式统一而将缺失数据写成零。

## 1 总体边界与统一契约

全部路径是未来拟新增的只读业务接口；POST 用于传递复杂查询条件，不产生生产业务写入。仅 AI 运行范围、查询证据及结果引用可写入独立 AI 存储。不调用工作台重算、snapshot 补任务、工单同步、默认检验项生成等有副作用的方法。

公共请求上下文由后端固定注入：Authorization（服务身份和短时运行授权）、runId、contextRef。不要把令牌或客户联系方式放入模型提示词。权限取交集：用户角色/可见实体、运行 scope、工具白名单；模型参数不能扩大范围。

E0 以外的接口均校验 `orderPk`（数据库主键）与 `scopeRef` 绑定关系。`orderNo` 仅为业务编号，不能与主键混用。Java Long ID 在 JSON 用十进制字符串；数量用 decimal 字符串，保留数据库 decimal(18,4) 精度；运算使用 BigDecimal，单位必须明确。时间统一 ISO8601+08:00，日期字段单独保留。

公共响应：

| 字段 | 类型 | 含义 |
|---|---|---|
| schemaVersion / calculationVersion | string | 契约与计算口径版本 |
| status | enum | OK / PARTIAL / NO_DATA；HTTP 错误单独返回 |
| queryRef / scopeRef | string | 查询证据包及授权范围引用 |
| observedAt / readStartedAt / readFinishedAt | timestamp | 实际读取时点/范围，不伪装跨多次 API 的统一数据库快照 |
| sourceFingerprint | string | 纳入计算的字段、记录集合及配置哈希 |
| data | object | 下文接口字段 |
| evidence[] | array | evidenceId、源表/记录键、字段、版本/哈希、capturedAt |
| completeness | enum | COMPLETE / PARTIAL / UNKNOWN |
| missing[] | array | code、涉及实体、缺失字段、影响的计算 |
| warnings[] | array | 口径差异、冲突、估算、截断等 |

数量字段同时附 `basis=CONFIRMED/RECORDED/SCENARIO/UNKNOWN` 和 evidenceIds；null 表示不能精确计算，0 仅用于已完整核实为零。必须区分“没有记录”与“没有权限/接口失败/数据范围不完整”。

HTTP：400 参数问题；403/404 按统一策略避免泄露权限外对象；409 范围过期或关键依赖版本失效；429 预算/频率限制；5xx/timeout 为工具失败。限制订单行和记录规模，必要时分页但聚合覆盖全部所选范围；截断时 `completeness=PARTIAL`，不能将页面小计称整单数量。

单个聚合接口尽量在只读事务内取得一致的 MySQL 视图；Redis 与 MySQL 不假设同一快照，各标时间。接口之间使用 queryRef 与输入指纹；E5 校验更新、插入、删除和派生结果版本。不可只比较 MAX(updated_at)，库存流水没有 updated_at，应对相关记录键集合及关键字段取指纹。

## 2 现有表结构与关键缺口

| 表 | 已有关键字段 | 用途与边界 |
|---|---|---|
| customer_order | order_id/order_no、required_delivery_date、audit_status | 订单头、默认交期；状态不证明足量发货 |
| customer_order_item | order_item_id/order_id/material_id、quantity/unit、delivery_date/item_status | 最小交付计算单位；无独立部分取消量或补发义务字段 |
| delivery_order | delivery_id/order_id/work_order_id/material_id/batch_no、delivery_quantity/date/status | 发货记录；没有 order_item_id，日期仅到日，未见可靠签收时间/证明字段 |
| production_plan / production_plan_item | plan_id/source_order_id、plan_item_id/order_item_id/material_id、planned_quantity/item_status | 按计划行映射订单行；不能只看计划头 |
| work_order | work_order_id/plan_item_id/plan_id/material_id/route_id、planned/completed/qualified/unqualified_quantity、计划与实际时间/status | 工单任务；没有直接工单 BOM 版本快照字段 |
| production_plan_schedule / dispatch_task / work_report / process_step | plan/step/work_order 关联、时间、数量、状态、标准工时 | 保存排程与执行事实；标准工时不自动等于可承诺产能 |
| bom | parent/child_material_id、quantity/loss_rate、version_no、effective/expire_date/status | 单位需求与损耗；多个有效版本需要明确选择 |
| inventory | inventory_id/material_id/warehouse/location/batch、quantity_on_hand/reserved/available、inventory_status | 当前库存；reserved 是汇总量，没有订单或工单归属字段 |
| inventory_transaction | transaction_id/inventory_id/material_id、type/quantity、related_work_order_id/related_purchase_order_id、batch、handled_at | 实际出入库证据；没有 delivery_id、冲销原流水键或明确退料类型 |
| purchase_order / purchase_order_item | 采购状态、expected_arrival_date；material_id、quantity/received_quantity/item_status | 预计未收货；没有订单行级锁定分配及独立供应商承诺记录 |
| purchase_requirement / source | requirement_id、purchase_order_id；customer_order_id/work_order_id、required/shortage_quantity | 采购需求来源线索；会重算，不能代替实际预留或领料 |
| quality_inspection | inspection_id/work_order_id/material_id/batch、sample/qualified/unqualified_quantity、result、迁移后的 status/category | 检验事实；抽检合格量不是整批可发量 |
| material_batch | batch_id、material_id+batch_no 唯一、source_type/source_no、quantity/status | 批次来源；quantity 不是实时库存余额 |
| inventory_barcode / inventory_scan_log | inventory_id、批次、remaining_quantity、related_work_order_id、扫描业务号 | 辅助追溯；条码和库存可能由不同操作路径维护，不能直接求和 |
| Redis mes:runtime:state | inboundTasks、issueTasks、extras 中 inspection:编号 的 submitQty | 送检批量及待办；缺记录不应由读取接口自动补齐 |

已核查的具体限制：

1. `delivery_order` 的 SHIPPED/RECEIVED 可用于“记录显示已发货”；PREPARED/CANCELLED 不算。RECEIVED 状态单独不能证明在目标时点已签收。现有 `shipDelivery` 会把订单头置为 SHIPPED，不能据头状态判断多行已履约。
2. `shipDelivery` 按物料寻找库存再扣减，并未在该路径按发货单 batch_no 精确选库存。发货声明批次与实际 SALE_OUT 流水批次可能不同，必须校验，不能写成确定的批次链。
3. `inventory` 有 NORMAL/FROZEN/INSPECTING/ISOLATED；基础表约束只检查三种数量非负，没有保证 available = on_hand - reserved。
4. 已读基础库存流水类型为 PURCHASE_IN/MATERIAL_OUT/PRODUCT_IN/SALE_OUT/ADJUST_IN/ADJUST_OUT/ISOLATE_IN/ISOLATE_OUT。没有可直接使用的 MATERIAL_RETURN。不能将所有 ADJUST_IN 当生产退料。
5. 质检放行流程可能使用 Redis submitQty 减抽检不合格数，还存在按工单数量或样本回落。只读接口显示项目计算依据，不把回落量当实物已入库。
6. 当前条码查询有以 inventoryId 或 batchNo 匹配流水的逻辑。新契约必须至少核对 materialId+batchNo，并核对库存/工单关系，避免不同物料同批次号串联。

## 3 E0：解析订单与分析范围

`POST /ai-tools/orders/resolve`

| 请求参数 | 类型/必需 | 约束 |
|---|---|---|
| orderNo / orderPk | string，至少一个 | 二者同时提供时必须指向同一订单；只做精确解析 |
| orderItemPks | string[]，可选 | 空表示授权内全部有效行；不能静默省略无权行后称整单 |
| targetKind | enum，可选 | FACTORY_SHIPMENT / CUSTOMER_RECEIPT；默认前者并提示 |
| targetDate / targetAt | date/timestamp，互斥可选 | 明确用户分析目标；不修改约定交期 |
| dateExpression | string，可选 | 相对日期结合可信 requestTime 解析，歧义需澄清 |
| requestTime / timezone | 后端固定 | 时间基准，不由模型重写 |

返回：`resolutionStatus=RESOLVED/AMBIGUOUS/NEEDS_INPUT`、orderPk/orderNo、scopeRef、scopeVersion、selectedItemPks、excludedItems（理由）、targetKind、lineTargets[{orderItemPk,contractDueDate,assessmentDueAt,deadlineExclusive,dateSource}]、historyMode、minimumOrderFingerprint。

来源：customer_order、customer_order_item 及现有用户归属规则。日期优先级：用户明确日期→行 delivery_date→订单 required_delivery_date；仍无日期则澄清。整行 CANCELLED 单独展示、不纳入当前待交付；部分取消没有结构化证据时不猜减量。重复订单候选只返回权限内必要字段。

## 4 E1：订单交付上下文

`GET /ai-tools/orders/{orderPk}/delivery-context`

请求：路径 orderPk 必填；查询 scopeRef 必填；detailLevel=SUMMARY/DETAIL（默认 SUMMARY）；明细分页 cursor/pageSize 仅影响证据明细返回，不改变总范围计算。最大页长初始建议 100。

| 返回字段 | 来源 | 口径 |
|---|---|---|
| order.orderPk/orderNo/status/originalDueDate | customer_order | 原值+规范状态映射，不透传价格/电话 |
| lines[].orderItemPk/materialId/productName/unit | customer_order_item | 保留行主键，产品名只展示不作关联键 |
| lines[].orderedQty/contractDueDate/itemStatus | customer_order_item | 当前有效数量；不是历史订单版本 |
| lines[].planRefs[] | production_plan_item→production_plan | 按 order_item_id，区分草稿、有效、取消和版本 |
| lines[].workOrderRefs[] | work_order.plan_item_id | 覆盖全部明确关联工单，间接匹配给等级 |
| lines[].plannedCoverageQty / remainingPlannedCoverageQty / unplannedQty | 有效计划行、剩余数量证据 | 前者为有效计划总量，后两者针对当前未履约部分；排除取消/替代版本，不能把计划行与其工单重复计量 |
| mappingIssues[] / requiredFollowups[] | 关联核验 | 缺 plan_item_id、多候选、数量冲突等 |

E1 不独立计算另一套 shipped/remaining。若需要附剩余交付量，读取与 E4 相同的纯计算组件并携带 fulfillmentQueryRef；也可仅返回引用，由 O Agent 随后调 E4。E2 一律验证 E4 引用，不用模型传来的剩余数字。

引用命名固定：orderContextRef 就是 E1 成功登记的 queryRef；fulfillmentQueryRef 就是 E4 的 queryRef。resultRef 是专家工作流结果引用，内部列出其使用的 queryRefs，不能直接当作某个业务 queryRef；接入层按已登记清单解析并校验 run/scope/版本，不让模型拼接引用。

计划覆盖是计划范围，不能声称已有产出或物料齐套。一个工单属于整个计划但缺明细键且计划多行时，不按比例分配给行。

plannedCoverageQty 为本行已明确关联且未被替代的有效计划行 planned_quantity 合计，不与工单量再次相加。remainingPlannedCoverageQty 只有在计划量、已发货及当前剩余任务能不重叠对应时才能返回；`unplannedQty=max(remainingDeliveryQty-remainingPlannedCoverageQty,0)`。不能直接用剩余交付量减包含已履约部分的计划总量。缺少历史计划产出归属时后两项为 null，另显示已知计划列表。

## 5 E4：履约、可发货与交接证据（核心数量入口）

`GET /ai-tools/orders/{orderPk}/fulfillment-evidence`

请求：orderPk、scopeRef 必填；includeDetails boolean 默认 false；cursor/pageSize 为证据分页。目标日期来自 scopeRef。禁止客户端自报剩余数量、已预留量、放行量作为事实。

| 返回字段 | 来源与计算 |
|---|---|
| lines[].orderedQty | customer_order_item.quantity |
| lines[].recordedShippedQty | 可唯一映射至本行的有效发货单，按 delivery_id 去重求和 |
| lines[].remainingDeliveryQty | 第 5.1 节规则；有歧义则 null |
| lines[].overDeliveredQty | 超发部分单列，不隐藏为正常零余额 |
| lines[].shipmentEvidenceStatus | RECORDED/RECONCILED/CONFLICT/UNKNOWN；订单记录与实际出库的对应程度 |
| lines[].orderReadyQty | 本订单已有可靠分配且当前通过库存/质量核验的数量，按第 5.2 节 |
| lines[].verifiedReadyLowerBoundQty | 仅已验证部分，不能冒充完整 orderReadyQty |
| lines[].candidateReadyQty | 共享合格可用库存按明确情景分配后的候选覆盖，不含已确认部分 |
| lines[].readyGapQty / scenarioReadyGapQty | 剩余量减确认量；情景量另算，未知传 null |
| lines[].awaitingInspectionQty / awaitingInboundQty | 可明确映射且去重后的待检/已放行未入库数量；缺 submitQty/批次关系则 null |
| lines[].mappingStatus / allocationStatus / quantityBasis | 关联是否唯一、分配是否确认、计算等级 |
| deliveries[] | 发货单 ID/数量/状态/日期/工单/批次/关联方法；敏感收货信息省略 |
| stockEvidence[] | inventoryId/物料/仓库/库位/批次、在库/预留/可用、状态、放行依据 |
| handoffs[] | 检验→放行依据→实际入库/待办→发货的证据链 |
| receiptEvidence / metDeadline | 签收及历史目标判断；目前不足则 UNKNOWN，不用物流单号补签收事实 |
| allocationScenarioId / allocationScenarioVersion / allocationPolicy | E4 服务端生成的本次公共库存候选分配情景；仅 AI 分析记录，不写库存预留 |
| allocationManifestRef | 可信分配清单引用，含 orderItemPk/inventoryId/materialId/候选数量/来源指纹；按权限返回明细 |

### 5.1 剩余交付数量

计算粒度：order_item_id，不是整张订单，也不是产品名称。

先建立发货单到订单行的唯一映射：

1. 优先 `delivery.work_order_id → work_order.plan_item_id → production_plan_item.order_item_id`，并验证 order_id、material_id 一致。
2. 无上述键时，只有同订单该物料在包括取消/历史冲突范围内能唯一明确归属，且单位数量与来源一致，才按 `order_id+material_id` 回落，记录 mappingMethod。不得因为其中一行取消就擅自把历史发货分给另一行。
3. 同一物料多行且无唯一映射：允许给物料级已发货小计，逐行 remainingDeliveryQty=null；不平均、不按创建顺序硬分摊。

设本行有效订购数量为 Q，可唯一映射的已发货记录合计为 S：

`rawRemaining = Q - S`

`remainingDeliveryQty = max(rawRemaining, 0)`

`overDeliveredQty = max(S - Q, 0)`

S 只统计已经发生的 SHIPPED 或 RECEIVED 发货单，不含 PREPARED/PENDING/CANCELLED；状态映射由服务白名单控制。每张 delivery_id 只算一次，不把同笔 SALE_OUT 再加进发货量。记录存在冲突时仍可显示“系统记录发货量”，但 basis=RECORDED/CONFLICT，不据此承诺实际履约。

退货不会自动重新增加原订单待交数量；补发/换货由售后流程是否形成新的履约义务决定。当前结构不足以识别时提示缺口，不通过解析备注猜测。部分取消也不能自行从 Q 扣除。当前 quantity 已被修改且缺版本历史时只能分析当前订单；历史截止重建可能 UNKNOWN。

发货日期只有 LocalDate，指定日结束的核查可按日比较；询问当天具体时刻前是否发出时缺精确发货事件时间则 UNKNOWN，不能以 updated_at 当发货时刻。SALE_OUT 的 handled_at 只有在与本发货单唯一核实关联后才能作补证。

### 5.2 可发货数量

分三个量，避免将库存来源当作订单锁定：

- `qualifiedAvailablePoolQty`：所选物料/允许仓库中，当前质量与库存状态允许使用的公共量。
- `orderReadyQty`：当前明确归属本订单、尚未发出且满足放行/入库/库存条件的确认量。
- `candidateReadyQty`：未分配公共库存在本次只读假设下可覆盖本订单的候选量，绝不是预留。

首先按 inventory_id 逐行核实：

1. 物料身份和单位正确，库存属于允许范围。
2. inventory_status=NORMAL；FROZEN/INSPECTING/ISOLATED 不计入可用池。
3. 质量依据和真实 PRODUCT_IN 等入库证据可追溯；仅工单 completed_quantity 或质检 PASSED 不够。
4. 检查 on_hand、reserved、available 非负，且与维护口径一致。可预期 `available=on_hand-reserved`，但当前数据库未强制该等式；不一致则隔离该行并报警，不能读接口修正库存或挑更大值。
5. `quantity_available` 已排除预留，不能再减一次 reserved。
6. batch 唯一性至少使用 materialId+batchNo；库存行还包含仓库库位。共享批次/混合来源不能据某一工单入库直接判整行归属该订单。

只有在已明确本订单保留数量 P(i,j)，且验证其包含在该行 reserved 中、未重复分给别的订单、在库和质量覆盖足够时，才能把该部分计入确认供给。来源工单关联、PREPARED 发货单或 quantity_reserved 汇总本身都不是这份分配证明。

当所有范围与分配可核实时：

`orderReadyQty(i) = min(remainingDeliveryQty(i), Σ verifiedOwnedUsableQty(i,j))`

`readyGapQty(i) = max(remainingDeliveryQty(i) - orderReadyQty(i), 0)`

对公共库存建立本次只读情景分配 C(i,j)：同一库存不能被不同明细重复占用，满足 `Σ_i C(i,j) ≤ usablePublicAvailable(j)`；不得包含已确认保留部分。按目标交期、orderItemId 固定顺序分配只是分析假设，返回 allocationPolicy，不写预留。

`candidateReadyQty(i) = min(max(remaining(i)-verifiedReadyLowerBoundQty(i),0), Σ C(i,j))`

`scenarioReadyGapQty(i) = max(remaining(i)-verifiedReadyLowerBoundQty(i)-candidateReadyQty(i),0)`

若确认分配覆盖范围不完整，orderReadyQty 和 readyGapQty 返回 null；可返回已验证下界及候选情景，并标明完整量未知。当前未见通用订单预留明细表，因此第一版很可能以 candidateReadyQty 为主，不应为显示数字而把它冒充 orderReadyQty。未取得任何有效可用证明时，下界 0 仅表示“已验证部分为零”，不是证明实际零库存。

当前库存余额已反映历史出库，不再减同一笔历史已发货量；历史累计入库也不能加到当前余额。条码 remaining_quantity、material_batch.quantity、inventory.quantity_on_hand 是不同视角，不能三者相加。现有发货路径未同步证明条码余额逐笔减少，条码只能辅助核对，不能单独代替库存余额。

### 5.3 质量与入库量

`sample_quantity/qualified_quantity` 是检验数据，不能直接当整批可售数量。项目使用 submitQty 减抽检不合格数形成入库建议的地方，必须标记 PROJECT_RELEASE_RULE，并记录 submitQty 来源。Redis 缺失时不使用工单计划量自动补成“确认放行量”。

确认已入库量来自有效 PRODUCT_IN 事务及当前库存；待入库量只有在放行批次量、实际入库归属和复检替代关系都明确时才能计算。旧检验被复检取代时去重。不能把两张同批次检验单的合格数量直接求和。

## 6 E2：物料需求与缺口（复用 E1/E4 的可信范围）

`GET /ai-tools/orders/{orderPk}/material-readiness`

请求：orderPk、scopeRef、orderContextRef、fulfillmentQueryRef 必填；mode=CONFIRMED_AND_SCENARIO（默认）；includeDetails 可选。E2 从 E4 的可信引用读取 allocationScenarioId/version/manifest，若 E4 没有生成情景则相关情景量 UNKNOWN，不自行编造 ID。ref 均由服务登记，不接受客户端提供的 remainingQty/已领料量。依赖字段版本改变则 409 或显式失效，不能把旧订单范围配新库存静默计算。

| 返回字段 | 来源/计算 |
|---|---|
| demandBuckets[] | 区分已有工单未领需求、尚未覆盖新任务、返工待核实需求，避免重叠 |
| demandBuckets[].workOrderPk/productionQty/bomVersion/bomBasis | 工单、BOM；工单 BOM 快照未确认时 CURRENT_BOM_ESTIMATE |
| materials[].materialId/unit | material，单位不一致则拒绝合计 |
| grossRequirementQty | BOM 单位需求×任务总生产量，按下节处理损耗 |
| recordedIssuedQty / confirmedReturnedQty / netIssuedQty | 实际 MATERIAL_OUT 及可独立核实的退料；退料语义缺失不默认为事实零 |
| requiredUnissuedQty | 未完成工单的全任务需求减净领料，加明确不重叠的新任务需求 |
| ownedReservedUsableQty / publicAvailablePoolQty | 可证实工单归属的预留、NORMAL 且校验一致的公共库存 |
| scenarioAllocatedQty / shortageNow | 本次只读情景分配及情景缺口；quantityBasis=SCENARIO |
| confirmedShortageNow | 分配及需求都确证时的精确缺口；否则 null |
| bestCaseGapQty | 即便动用可核实全部可候选公共库存后的缺口下界，需完整可靠库存范围 |
| draftPurchaseQty / inTransitCandidateQty / assignedInboundQty | 草稿与有效采购未收货分开；本订单在途分配有证据才赋值 |
| expectedArrivals[] | purchase_order.expected_arrival_date，标 PLANNED_DATE，不称承诺 |
| scenarioPurchaseGapQty | 情景 shortageNow 再扣本次唯一分配的有效未收货采购量；非当前齐套量 |
| readiness / basis / missing[] | READY/WAITING/UNKNOWN/NOT_NEEDED 与证据等级 |

### 6.1 需求不能按“剩余交付 × BOM − 全部已领料”计算

需要分开两个问题：完成现有工单还缺多少料，以及满足订单尚需增加多少生产任务。不能既计计划行数量，又计该计划下工单数量；同一产出不能同时计在制和入库。

对未完成且明确需要继续的工单 w、物料 m：

`G(w,m) = 工单完整目标量 × BOM单位耗用（含损耗）`

`I_net(w,m) = 有效累计领料 − 有效累计退料`

`U(w,m) = max(G(w,m) − I_net(w,m), 0)`

本式用整个工单目标配累计领料。不能先把生产目标减已完成量，再扣整个工单历史已领料，否则重复扣掉已完成产品所耗用的材料。已完成/取消工单不再把理论未领差额转为采购需求，但保留数据差异提示。返工、报废补产或目标变更没有明确任务时单列，不隐式增加订单数量。

尚未建工单的任务：先将剩余交付相关的现有产出/任务分为互斥桶：已入库未发出、已放行未入库、完工待检/待处置、仍在制的剩余任务。已发出部分不再进入这些桶；计划和它生成的工单也不能各占一次。只有这些范围均可可靠归属且不重叠时，才分析 `uncoveredNewProductionQty`；否则 null，不先假设全部剩余都要新造。待检产品不算确认可发货，但仍属于现有任务范围，不能因此新造一批；质量结论或数量不足时新增量 UNKNOWN，只有明确报废、短缺且有补产依据时才形成相应新需求。计划草稿只作情景，避免与已发布工单重复。

E2 同时返回 `productionCoverageBuckets[]`（桶类型、数量、工单/批次、证据、质量状态、是否仅候选）、`uncoveredNewProductionQty` 及其 basis。情景使用公共成品候选覆盖时，明确与 E4 allocationScenarioId 绑定；它是计划覆盖假设，不是良品产出保证。若原工单全部完工待检，U=0 只说明该工单暂无已确认继续领料任务，不表示已满足订单交付。

E2 的原料候选分配沿用 E4 情景的库存占用清单并生成其派生版本：同一 inventoryId 若已作为成品/半成品候选供给，不得再次完整当作原料可用量；各角色用途的情景占用总和仍不得超过同一公共可用池。返回 parentAllocationScenarioId 与本次 allocationScenarioId/version，指纹变化使整条情景链失效。不会因此在 MySQL 建立或修改预留。

总未领需求：`U(m)=Σ未完成工单 U(w,m)+Σ不重叠新任务 BOM需求(m)`。中间存在未知依赖时完整总量 null，可以单列已计算部分及 completeness。

### 6.2 BOM、损耗、半成品和退料

当前采购代码的口径为：`需求 × bom.quantity × (1 + bom.loss_rate)`。loss_rate 为比例，0.02 表示 2%，不再次除以 100；不替换为另一种损耗模型。多级 BOM 逐层相乘、同叶物料汇总；必须检测环、缺组件与多个有效版本。选版本依据明确时间和版本，不用字符串最大值；版本重叠无法选定时 UNKNOWN。

半成品要按明确 make/buy 策略处理：已覆盖的半成品不能再次展开其子料采购，既领半成品又把其全部子料算需求会重复；当前缺少可核验策略时单列人工核对，不把所有叶节点自动当采购原料。

基础库无 MATERIAL_RETURN，第一版返回 `returnCoverage=UNVERIFIED`；若本演示数据集明确约定没有退料，可按该场景设置 assumedReturnedQty=0 并标 SCENARIO。没有约定时 confirmed netIssuedQty=null，同时保留 recordedIssuedQty；不能把没有退料类型证明为实际没有退料。ADJUST_IN/ISOLATE_IN 不自动抵扣领料。

保留精度，按物料计量/采购单位确定取整：台/片等整数单位需经物料策略确认后向上取整；米/公斤等不能一律 ceil。取整边界与损耗层级写入 calculationVersion。

### 6.3 当前缺料与未来采购缺口分开

在需求 U、订单/工单归属预留 P、公共库存情景分配 C 均明确时：

`shortageNow(m) = max(U(m) − P(m) − C(m), 0)`

P 是仍在库存中的本任务预留；已领出仓的 I_net 已在 U 中扣除，不得再放入 P。quantity_available 本身不包含预留，P 与 C 不重叠。缺少预留归属时 P 不可从全厂 reserved 直接拿来抵扣。

完整且可靠的公共池为 A，若不知分配但需求已确认，可返回本订单的乐观下界：`bestCaseGap=max(U−P−A,0)`。下界大于零表示即使用尽候选库存仍不足；下界为零不证明当前已经齐套。若库存只读了部分仓库/权限子集，不能据此断言全厂缺料。

有效采购未收货量：`T(poItem)=max(quantity−received_quantity,0)`。仅把明确 APPROVED/PART_RECEIVED 等经项目状态映射确认的有效采购纳入，DRAFT/SUBMITTED/CANCELLED 不作为可依赖在途；已收齐但数值冲突报警。查实际运行状态枚举后冻结映射，不以“非取消”概括。

同一采购明细只能在情景中分配一次，Q_po 为分给本任务的未收货量：`scenarioPurchaseGap=max(shortageNow−Q_po,0)`。purchase_requirement_source 能说明需求来源，但不是采购数量已独占分配的证明。预计晚于用料时间的采购单独列 lateSupplyQty；没有可靠用料时间则说明不能判断到货是否及时。

即使 scenarioPurchaseGap=0，shortageNow 仍可能大于零，readiness 不能变为 READY。在途到货还可能需要来料检验/入库，不能直接当现货。

readiness=READY 要求所选范围需求已完整核验，且净领料/专属可用供给足够；仅公共情景可覆盖时返回 UNKNOWN，并另给 scenarioReadiness=READY。需求已确认且有可靠正缺口时可 WAITING；缺需求或退料证据时 UNKNOWN。NOT_NEEDED 只用于可靠确认该范围已无剩余材料任务。不能仅用 shortageNow=0 自动产生 READY。

## 7 E3：生产执行与后续交接

`GET /ai-tools/orders/{orderPk}/production-execution`

请求：orderPk/scopeRef/orderContextRef 必填；materialResultRef 或可信失败 taskStateRef；includeDetails、cursor/pageSize 可选。工具失败引用只表示材料未知，不能携带模型编造数值。

| 返回字段 | 来源与口径 |
|---|---|
| workOrders[].id/no/status/planItemPk/routeId | work_order，经订单行关系限定 |
| plannedQty/completedQtyRecorded | 工单字段，注明记录值 |
| stages[].stepId/name/order、dispatchIds/reportIds、completedQty | process_step、dispatch_task、work_report；先选一个数量主口径，另一来源用于对账，不能相加 |
| bottleneckCompletedQty | 八生产工序各自有效完成量的最小值；异常路线和重复派工另报 |
| finalStageCompletedQty | 第八工序完成量，单独展示送检口径 |
| plannedStart/plannedEnd/scheduleSource | 保存的 production_plan_schedule/工单计划，不生成新排程 |
| actualStart/actualEnd | 真实已记录时间；缺失不以计划补齐 |
| waitingQuality/inboundEvidenceRef | 引用 E4 或其相同计算组件，不生成第二套放行量 |
| resourceConflicts / calendarCoverage | 既有有效资源占用与时间范围；缺能力则 UNKNOWN，不新增完整 APS |
| estimatedShipmentAt | 仅有可核验完整安排时返回；通常可为 null |
| issues[] / recordCompleteness | 工序断链、工时假设、材料未知等 |

同工序多个独立车间可以汇总，同工序重复派工/返工不能重复计件；缺去重证据时只显示原始分项。当前静态八工序模型与具体工单路线不一致时不默默套用。

## 8 E5：复核事实与依赖版本

`POST /ai-tools/orders/{orderPk}/delivery-revalidate`

请求体：`scopeRef, queryRefs[], resultRefs[], expectedScopeVersion, expectedCalculationVersion`。指纹从服务端登记的 refs 取得，客户端传的 hash 不能替代可信记录。拒绝任意表名或字段名。

返回：`revalidationStatus=UNCHANGED/CHANGED/PARTIAL`、checkedAt、changedFacts[{sourceKey,field,old,new,evidenceId}]、inserted/deletedRecordRefs、invalidatedQueryRefs、invalidatedResultRefs、replacementEvidence、missing[]。

复核订单数量/取消状态/日期、有效发货、库存状态与占用、采购收货、工单/报工、检验/入库及规则版本；新行插入/删除也纳入。依赖 O 版本变化导致 I/W 派生结果失效，即使数据库没再变化也要处理。预算内不能完整重算则输出部分结果/资料不足，不以混合新旧字段给正向承诺。

复核通过不锁库存、不构成交付保证；最终业务执行仍走已有人工页面的事务校验。

## 9 两个完整算例（全部为假设数据）

### 算例 A：剩余交付与可发货

订单行订购 100 台，唯一映射的有效发货记录为 20 台，另有 PREPARED 15 台：S=20，剩余=80，不能把 PREPARED 加到已发货。

NORMAL 且有合格/入库依据的库存 60 台，其中 reserved=10、available=50，字段一致。由于没有预留归属证据，不能说这 10 台属于本订单。若没有其他确认分配，则 orderReadyQty=null、verifiedReadyLowerBoundQty=0；本次假设把公共 50 台分给该行，candidateReadyQty=50、scenarioReadyGapQty=30。

因此可以回答“记录还需发货 80 台；目前公共合格可用库存可候选覆盖 50 台，分配尚未确认”，不能回答“本订单已锁定 50 台”。即便未来确认 10 台预留归属本行，也只有该 10 台是已确认部分，另外 50 台仍为候选。

### 算例 B：物料缺口，避免重复扣领料

独立工单目标 80 台，已经完成 20 台，某材料每台 2 件、损耗 0；累计领料 60 件。演示明确无退料，仅在这个假设下净领料=60。

完整工单需求 G=80×2=160 件；未领需求 U=160−60=100 件。错误做法是 (80−20)×2−60=60 件，会少算 40 件。

本次情景分到公共可用材料 60 件，无已确认本任务预留：当前情景缺口=100−60=40 件。另有有效未收货采购 25 件且本次情景唯一分给该工单：未来采购缺口=40−25=15 件。

回答必须同时保留“当前仍缺 40 件”和“若该 25 件按期到货并可用，剩余采购缺口为 15 件”。不能因为考虑在途就说当前只缺 15 件。现实数据若退料覆盖不明，本例只能标情景计算，不能输出 confirmedShortageNow=40。

## 10 哪些需要补充，哪些已有基础可复用

| 能力 | 当前基础 | 第一版安排 |
|---|---|---|
| 订单、明细、计划、工单、库存和采购查询 | 已有 Mapper/Service；InventoryMapper 还有 listByMaterialId | 复用查询，增加按订单与用户范围限制，避免全库列表给模型 |
| 六个聚合契约、统一证据/指纹 | 未有这些接口 | 新增薄业务读取与确定性计算层，不接管 Dify 调度 |
| 精确发货到订单行关联 | 可通过工单明细间接关联，部分记录可能断链 | 先做可核验映射；多候选返回缺口，暂不改表 |
| 订单/工单预留明细 | 已见汇总 reserved，未见通用归属明细 | V1 使用确认/候选双口径；后续可独立设计 reservation 明细，不本轮建表 |
| 工单 BOM 快照 | 有 BOM 版本字段，工单未直接绑定 BOM 版本 | 当前估算明确标记；后续快照/版本绑定独立迭代 |
| 生产退料/冲销及部分取消、补发义务 | 现有结构不足以统一识别 | 保留 UNKNOWN/SCENARIO；后续业务迭代补记录，不解析备注造事实 |
| 供应商确认到货、物流签收 | 有预计日期、物流号，非确认凭证 | 第一版不承诺到货/签收；无需为问答先重建采购物流系统 |
| 精确批次出库及条码对账 | 已有批次和条码，但部分写路径未强绑定 | 新接口标冲突，不自动修复或代改旧业务 |

## 11 三个 Agent 与整个系统的覆盖关系

三个是“订单交付判断”的参与专家，不是把完整 MES 压缩为三个 Agent。总体系仍为总协调+六类业务专家；专家是稳定职责，工作流是任务组合，一个专家可参加多条工作流。

| 业务工作流 | 主责专家 | 协作专家 | 第一版分析输出 / 人工业务动作 |
|---|---|---|---|
| 采购缺料与采购进度 | 采购库存 | 订单计划、生产调度 | 缺料、在途和时间风险 / 采购员下单 |
| 到货与采购入库 | 采购库存 | 质量检测 | 来料检验、待入库和库存差异 / 到货及入库确认 |
| 客户下单后的订单进度 | 订单计划 | 采购库存、生产调度 | 订单状态和交期依据 / 原客户下单流程 |
| 订单审核辅助 | 订单计划 | 采购库存 | 信息缺口与材料条件 / 审核员批准或驳回 |
| 生产计划可行性 | 订单计划 | 采购库存、生产调度 | 齐套与计划覆盖、约束 / 计划员发布 |
| 主管排产与派工分析 | 生产调度 | 采购库存、设备保障 | 资源冲突、缺料与设备状态 / 主管确认排产派工 |
| 操作员通知、任务与八工序进度 | 生产调度 | 设备保障、质量检测（按需） | 我的任务、前置条件和阻塞 / 操作员接单报工 |
| YOLO 与质检分析 | 质量检测 | 生产调度、设备保障（按需） | 缺陷结果、规则解释与异常线索 / QC 复核放行 |
| 成品入库及发货准备 | 采购库存 | 质量检测、订单计划 | 放行/入库/订单归属核对 / 仓库确认入库发货 |
| 订单交付判断 | 订单计划 | 采购库存、生产调度 | 本稿 E0—E5，其他领域仅读状态摘要 |
| 设备报警与维护协查 | 设备保障 | 生产调度、质量检测 | 设备影响和关联工单 / 设备人员维护处理 |
| 售后批次追溯 | 售后追溯 | 质量检测、设备保障或采购库存（按线索选） | 事实图谱、候选原因、影响范围 / 人工售后处理结案 |
| 生产/质量周报 | 总协调 | 生产调度、质量检测、采购库存（按需） | 统计与建议，不另设长期报告专家 |

采购库存专家内部可分材料采购、仓储入库、成品发运三个子工作流；订单计划专家内部可分审核辅助、计划覆盖、交期分析；生产调度专家内部可分资源排程分析、操作员待办、工序进度。不是每增加一个功能就增加一个平级 Agent。

场景预算现以 [08 统一七 Agent 编排](08-seven-agent-dify-orchestration.md) 为准：订单交付首版最多三类，质量/售后协查可至四类，明确范围的全流程报告可至六类。已知具体跨领域问题由总协调选择相应流程；例如交付分析后追问根因，可进入质量追溯流程。预算、时间与验收按场景配置，不能在子专家内偷偷递归绕过限制。

质量专家负责诊断/规则解释；订单交付流程中的生产专家只读取已有质检状态，不替质量专家判定。设备同理。业务流程操作仍由原 MES 角色和状态机执行，Agent 覆盖的是问答、分析、建议与辅助审查。

六类覆盖用户描述的采购到售后主流程，不宣称覆盖所有菜单。成本结算、财务、人事考勤、系统管理另设工具/流程或后续独立专家；不为了凑数量将它们硬塞进交付流程。

## 12 验收重点与实施前核验

- 先只读核验当前库字段、状态字典及迁移版本，确认表结构与本稿一致。
- 检查同物料重复订单行、部分发货、取消行、超发、退货未形成补发义务。
- 检查合并计划、重复工单、同任务新旧版本，不重复计算需求或未来产出。
- 检查已完成量与累计领料的重复扣减陷阱、损耗比例、半成品展开与单位取整。
- 检查公共库存跨行只分一次、无归属预留不冒充本单、冻结库存不参与可用池。
- 检查在途不抵消当前缺料、草稿采购不计有效在途。
- 检查质检抽样与批量、重复复检、未入库不计可发、条码余额不与库存叠加。
- 检查发货批次与实际出库不一致、不同物料相同 batch_no 不串联。
- 检查 unknown 与 0、完整合计与已核验下界、确认量与情景量都有明显区别。
- 检查 E5 能发现插入/删除、关键字段变化和上游分析版本变化。
- 这些是待实施验收项目，本轮不跑业务测试、不修改旧数据来让例子成立。

相关设计：[06 节点级工作流](06-order-delivery-dify-spec.md)、[01 总体规划](01-master-plan.md)。
