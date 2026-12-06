# 七Agent真实业务证据补齐 Implementation Plan

> 执行方式：superpowers:executing-plans；独立新增领域查询由dispatching-parallel-agents分工，整体集成由主执行者完成。

**Goal:** 将七Agent预览中的质量、设备、售后空数据源替换为订单范围内真实只读查询，补齐可证明的成品准备和材料估算，完成Dify端到端验证。
**Architecture:** 保持Java固定查询/计算、Python RAG/GraphRAG、Dify七Agent。新增独立领域Mapper及纯计算器，共用服务端scope与指纹复核；原业务写流程、原助手入口不变。
**Tech Stack:** 现有Java/MyBatis、Python、Dify 1.19、Qdrant、Neo4j，无新增外部模型API。
**Spec:** 用户已明确“继续补齐，要完整实现”；沿用08七Agent编排、13目录设计与18阶段5计划，本文件记录针对实际数据模型的实现细节，无需重复选择架构。

## 范围与设计决定

- 完整实现当前订单只读场景的六领域数据访问、交接、解释与复核。事实读取成功但表中无记录时返回明确EMPTY_RECORDED，不再假称接口未实现。
- 新增AiBusinessReadMapper，固定SELECT、LIMIT1001、按订单关联链隔离，不注册原含写方法的Mapper，不输出客户联系方式/采购价格/操作人员身份。
- 新增Q1质量、D1设备、A1售后证据类型；从订单工单关系查询质检、检验项、不合格品、关联设备/报警/维修、售后案件/任务/处置和真实材料流。所有读取纳入指纹，变化使旧结果失效。
- 质量抽检次数/样本合格率与批次放行分开，不把检测框当产品不合格数。当前YOLO检测端点返回结果，但SQL没有可关联的模型版本/原始检测持久化表，明确标识源记录缺失；本次不臆造历史YOLO结果。
- 设备台账当前状态与工单期间报警区分；维修记录不自动证明历史无故障；无匹配关系不按名称猜测。
- 售后追溯按显式order_id/delivery_id/inspection_id及工单领料键构造可核验路径，候选批次关系标记CANDIDATE，不使用原RCA里模糊供应商名称匹配或最新发货单回退作为确认事实。
- 成品准备计算核对订单行→工单→物料/批次→质检→PRODUCT_IN→库存和全部相关流水。重复/混批/未闭环/未知预留/单位冲突禁用确定数值；能够证明的部分返回下界与记录口径数量。共享库存不当作订单已预留。
- 材料计算明确当前BOM估算、已记录领料与公共可用库存，输出情景缺口及假设。没有冻结BOM、退料或预留明细时不把情景值命名为“已确认精确缺口”。缺失来源与未实现接口区分。
- 所有六专家最终解释可见，结构化数字只来自服务端；文献保持公共知识证据，不混入质量/交付结论。Dify本地DSL同步发布。
- 现有脏工作区原位增量开发，不提交/推送、不重启MES；仅在需要时重启本次独立18082进程。保存阶段记录与本次变更基线。

## 任务

### T1 真实领域查询
- [x] 新增mapper/business/AiBusinessReadMapper.java及tools/business/BusinessEvidenceCalculator.java（可拆领域纯函数），只操作新增文件。
- [x] 接口：Mapper `read(long orderId)` 为default方法，返回Map<String,List<Map<String,Object>>>，各固定方法仅@Select；计算器 `calculate(String kind, Map<String,List<Map<String,String>>> tables, boolean complete)` 返回领域data，kind Q1/D1/A1。
- [x] 测试：按订单隔离、无PII/无写SQL、无记录与不支持区分、重复记录和抽检分母、维修/报警非因果、售后显式/候选路径、截断禁止总量；先红后绿。

### T2 交付准备与材料估算
- [x] 新增tools/delivery/DeliveryReadinessCalculator.java，独立纯函数基于归一化快照；测试已交付/部分交付、合格批次库存、混批、多重归属、质量待复检、流水不平、冻结/预留、截断、当前BOM情景和单位冲突。
- [x] 在AiDeliveryQueryService增加可选领域Mapper构造器，旧构造器保留旧行为；runtime实例启用新Mapper并纳入全量指纹，所有工具统一读同范围快照。

### T3 runtime和Dify交接
- [x] Q/D/A的begin返回真实证据及queryRef，complete登记真实结果；finalize复核所有证据，展示领域数据和六专家解释。旧原助手入口关闭状态不变。
- [x] Python节点加入角色字段白名单、真实领域状态和中文结果呈现；更新七提示词、DSL、manifest、catalog及契约。无任意SQL/跨角色工具。
- [x] 真实业务关系路径在A1输出供专家使用；公开知识仍通过当前共享RAG/GraphRAG工具检索。

### T4 验证和交付
- [x] 新增领域Mapper在本机只读事务逐个执行；选择已有数据订单，Dify六专家链+公开GraphRAG联调；原有无记录订单验证空结果语义。
- [x] 后端quality、Python/编排回归、原助手前端回归；完整分支一次独立审阅，修复重要问题后验证。
- [x] 更新指南/验收与数据来源、公式、缺失来源清单；说明真正可用内容，不用“全完成”掩盖业务库没有记录的事实。

## Review Focus

错误外键/同名批次导致跨订单串数；样本合格数冒充全批放行；库存/预留重复分配；新领域变化未触发旧引用失效；模型解释或论文覆盖确定性事实。

## 执行记录

已只读核对本机information_schema。quality_inspection、quality_inspection_item、nonconforming_product、equipment、andon_alarm、equipment_maintenance_record、after_sales_case及任务/处置表存在；库存没有订单预留明细表。YOLO HTTP检测端点未写可关联原始检测表。以上事实限制将显示在接口中，不通过更改旧业务来掩盖。

设计补充：为避免独立质量/设备/售后查询强制跑交付三专家，创建运行时新增workflowProfile；DELIVERY默认不变，另含ORDER/SUPPLY/PRODUCTION/QUALITY/EQUIPMENT/AFTERSALES/FULL_ASSESSMENT。场景由私有启动器固定，单领域完成状态EVIDENCE_READY不表示交付成功。已测试profile不能绕过授权和必需任务。

T1：新增14条固定查询，8个真实/空范围均只读执行成功并回滚。领域纯计算器无售后案件也返回生产追溯，订单100共17条路径、101共1条，客户/操作人员PII未输出。

T2：候选合格库存和当前BOM材料情景已实现；自检发现已关闭工单领料错误抵扣开放需求，增加测试先复现120变0，再改为仅开放工单范围。

T3：Q1/D1/A1已进入角色begin、回执、全源指纹和最终facts；八场景及六专家解释完成。Python节点角色投影/空记录/情景/变化后旧解释隐藏测试先红后绿。七个实际Dify应用已发布，原MES入口不切换。

Final: fixed 开放工单超领错抵另一工单 — excessIssueOnOneOpenWorkCannotSatisfyAnotherOpenWork RED→GREEN；改为逐工单逐物料max之后合并。
Final: fixed 不合格记录可经inspection/report键关联 — nonconformingLinkedByInspectionStillBlocksLotWhenWorkOrderKeyIsNull RED→GREEN。
Final: fixed 物料过滤隐藏错误库存键流水 — inventoryKeyLineageCannotBeHiddenByMaterialFilter RED→GREEN，并保留双投影相同事务去重测试。
Final: fixed DATA_CHANGED兼容字段旧解释泄漏 — domainChangesInvalidateDeliveryAndHideStaleDomainFacts新增两个解释数组清空断言 RED→GREEN。

四项独立审阅重要问题一次修复，完整quality 218/218通过；没有未处理minor，没有第二轮审阅。当前Python/RAG/编排53项、原助手前端5项通过；Dify真实八场景复验进行中，结果逐项保存在verification/stage6-live-profiles.json。

最终验收：八场景均真实运行成功，综合场景六份回执、质量1条、设备8台、售后案件0条及17条业务追溯路径。两个纯服务层测试原命名IntegrationTest会被quality规则排除，重命名BusinessQueryEvidenceTest纳入回归；最新完整quality220/220通过。私有配置忽略、579个旧后端Java/前端源文件不变。没有新API配置请求；旧MES入口保持原状。
