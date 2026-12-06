# 第一版知识库与 GraphRAG 数据设计

本文区分三种依据：公开研究知识、项目当前实现规则、实际业务记录。三篇论文不能覆盖全部生产流程，也不能提供本工厂的验收标准。库存与在制数量从业务 API 获取，文档检索不代替实时查询。

## 1 知识域与发布状态

| 知识域 | 第一批来源 | 回答范围 | 发布边界 |
|---|---|---|---|
| `display_reference` | P01 YOLO-DEI、P02 Mura、P03 Crosstalk | 缺陷与检测原理、方法差异 | 已核对 CC BY 4.0；正式切片仍需质量检查 |
| `mes_process` | 当前八工序目录、角色流程、工艺路线与 BOM 说明 | 项目怎样运行、某工序处于什么位置 | 标记 PROJECT_IMPLEMENTATION；运行路线以业务记录为准 |
| `mes_quality_rules` | 检验项目与有效规则快照 | 本项目检验项及条件说明 | 标记 PROJECT_DEMO_RULE，不能冒充行业标准 |
| `mes_cases` | 将来抽样脱敏的检验、异常、售后案例 | 相似案例及处置经过 | 来源于模拟库则标记 SYNTHETIC；无来源时 UNKNOWN，不默认真实 |
| `mes_live` | 受控业务 API | 当前库存、工单、检验、计划、设备 | 按访问权限实时查询，不做文本知识库快照 |

文档发布状态：`REGISTERED → PARSED → REVIEW_REQUIRED → PUBLISHED → SUPERSEDED/WITHDRAWN`。每次更新生成新版本；禁止原地覆盖导致原引用找不到。默认只检索已发布、未撤回的资料。旧版保留用于历史记录解释，不能与现行规则混用。

## 2 八道工序与知识覆盖

依据 `ProductionWorkshopCatalog.java` 和 `frontend/src/config/operatorProcessStations.js`。这是项目工序顺序，不声称所有显示器工厂采用同一流程。

| 顺序 | 项目工序 | 可形成的项目知识卡 | 首批论文支持程度 |
|---|---|---|---|
| 1 | 主板装配 | 前后工序、设备类型、报工与交接条件 | 三篇均不能提供焊接工艺参数 |
| 2 | 电源板装配 | 工序关系、设备与检验关联 | 三篇均不能提供电源调试规范 |
| 3 | 接口板装配 | 接口功能检查与后续整机检测关系 | 不能提供接口电气验收阈值 |
| 4 | 显示屏加工 | 面板、缺陷概念、初检与终检关系 | P01 点线缺陷；P02 Mura；P03 串扰 |
| 5 | 面板贴附 | 项目工序说明、过程记录与质量关联 | 仅可关联外观/显示异常知识，不据此确定贴附根因 |
| 6 | 外壳装配 | 工序说明、外观检查与报工关系 | 无直接工艺依据 |
| 7 | 整机组装 | 线缆、通电显示、整机联调的项目说明 | 显示异常解释可检索；装配阈值缺失 |
| 8 | 支架底座装配 | 工序顺序、完成条件、终检交接 | 无直接扭矩、结构强度标准 |

首批项目知识卡建议为 18 张：全流程 1、角色职责 1、八工序 8、采购与库存口径 1、订单计划与主管派工边界 1、质检与入库交接 1、五步工位与正式检验项区别 1、YOLO 能力边界 1、复检与不合格品流转 1、售后追溯 1、指标口径 1。它们将在实现阶段经人工核对后发布，本轮不把设计文档自动标成已审核 SOP。

未知参数明确列缺口：焊接温度、贴合压力、螺丝扭矩、实际良率目标、工厂抽样方案。即使公开文章出现类似值，也不能无条件填入项目规范。

## 3 检验规则与界面工位

当前 `QualityServiceImpl.java` 包含来料检、过程检、成品终检等模板；成品终检按产品规格分支生成项目。部分值来自代码默认逻辑，不代表标准组织发布的规则。

| 项目 | 现有代码依据 | 入库要求 |
|---|---|---|
| 老化 | FP-01，4K/高刷与其他产品时长不同 | 保存适用条件；不将所有产品统一成同一时长 |
| 坏点 | FP-02，4K/2K/其他分别有亮点暗点约束 | 精确区分亮点/暗点；按具体检验单的规则快照解释 |
| 亮度 | FP-03，HDR/分辨率/高刷有分支 | 保存 cd/m²、型号条件与版本 |
| 色域与色准 | FP-04/05/06 | sRGB 与 DCI-P3 分开；覆盖率与 ΔE 不混用 |
| 刷新率与分辨率 | FP-07/08 | 不能仅凭产品名推断精确规格 |
| 亮度均匀性 | FP-09，代码示例为 ≥80% | 标记为项目默认值；公式和测量条件需补充后才能判定 |
| 响应时间、接口、HDR、外观 | FP-10 及后续条件项 | 项目编号存在条件生成逻辑，不能跨型号仅凭 itemCode 合并 |

`fpInspectionStations.js` 的五步工位是坏点、色域、漏光、亮度均匀性、屏闪。它们不等于后台完整检验清单：漏光/屏闪部分使用名称匹配或回落映射，界面有该工位不代表已采集独立的真实仪器测量值。该文件还生成抽检样本展示编号并恢复 UNIT 检测矩阵；这些编号不是已证明全链路唯一的成品 SN。

优先引用某张检验单保存的标准快照，其次引用经审核的项目规则版本。源代码仅作为本次现状证据，未来不得把代码中的默认阈值自动覆盖历史检验单。对 `refreshStd`、条件项目编号和工位映射等待核对部分建立数据准备清单，本轮不修改现有逻辑。

## 4 论文入库方法

原版 PDF 存于 `papers/`。`paper-text/` 是逐页文本提取；保留版面阅读顺序、公式、表格或跨页上下文还需要进一步整理。PDF 页序与印刷页码分别保存，回答以“PDF 第几页”避免混淆。

入库单位优先为章节下的概念、方法说明、实验条件或完整表格。初始切片目标 400 至 800 token，最多约 100 token 重叠；表格、实验设置和定义不可机械拆开。正文、参考文献、图注、作者联系方式区分，普通问答不召回作者邮箱和参考文献列表作为知识证据。

英文原文作为主要证据。增加经核对的中文标题、关键词与简短导读用于检索；全文机器翻译如后续生成，应标记衍生文本并保留原文关联。数字、单位、上下标、公式解析失败的片段隔离为 REVIEW_REQUIRED，不发布为自动判定依据。

需要特殊区分的词：点状 Mura 与像素坏点不直接视为同义词；显示串扰与接口通信串扰不混用；漏光、亮度不均、划痕按各自定义建实体。实验论文没有建立本批次缺陷与某个工序的因果关系。

## 5 文档与证据字段

文档：`documentId, title, authors, doi, publisher, sourceUrl, downloadUrl, license, licenseUrl, acquiredAt, sha256, version, language, sourceType, syntheticStatus, reviewStatus, productScope, processScope, validFrom, validTo`。

切片：`chunkId, documentId, documentVersion, pageStart, pageEnd, printedPageLabel, sectionPath, originalText, normalizedText, chineseKeywords, tableIds, embeddingModelVersion, indexVersion`。

知识关系：`claimId, subjectId, predicate, objectId, evidenceChunkIds, sourceType, reviewStatus, extractionModelVersion, validFrom, validTo`。每条已发布关系必须至少有一个可定位证据；模型提取的置信值仅用于人工抽查排序。

项目规则：`ruleId, ruleVersion, productScope, itemName, itemCode, criterion, unit, measurementMethod, environmentConditions, authorityType, approvedBy, effectiveAt`。缺失的测量条件保留为空且说明，不能由模型补全。项目导出版本以导出时间和源代码/业务版本标识，不伪称法规编号。

## 6 RAG 检索与路由

向量库现采用用户确定的 Qdrant，Neo4j 负责关系图谱；两者经独立知识服务统一返回证据，详细存储、版本发布和模型分工见 [09 知识与模型设计](09-qdrant-neo4j-model-roadmap.md)。

问题先分为实时业务查询、知识问答、关系追溯、业务与知识联合分析。库存/数量/状态走业务 API；型号或批次编号先做精确查找；定义与方法走文档检索；多关系问题使用 GraphRAG。

文档检索：在权限和有效版本约束下先建立 dense 向量基线，约 20 个候选、去重后选约 5 至 8 条。后续增加经过验证的 sparse/词法召回与 RRF 融合，重排序为可选；Qdrant payload 文本过滤不等同于 BM25 排序。初始推荐 BGE-M3 多语言嵌入，无独显阶段先关闭 reranker，最终由固定测试集决定。中文术语和英中文别名应专项验证；批次编码不依赖语义相似度匹配。

返回证据包而非只返回一段回答：

```json
{
  "queryId": "示意编号",
  "mode": "hybrid_graph",
  "evidence": [
    {
      "evidenceId": "示意证据编号",
      "kind": "document_chunk",
      "sourceId": "P02",
      "page": 7,
      "content": "实际检索出的原文片段",
      "sourceType": "PUBLIC_RESEARCH",
      "score": 0.8
    }
  ],
  "graphPaths": [],
  "missingInformation": [],
  "asOf": null,
  "syncedAt": null
}
```

以上数值和编号是结构示例。`score` 是相关性分数，不是诊断正确概率；不同召回器分数需要归一化或用排名融合。模型只能引用本次证据包内的 evidenceId。后端验证引用存在，并从服务端资料目录补全标题与链接，不接受模型编造链接。

回答包含：结论、已知事实、引用、适用范围、缺口。适用规则缺失时只给检查建议；证据冲突时并列呈现差异并要求核实。禁止用强制“必须给结论”的提示词掩盖无答案。

## 7 Neo4j 最小图模型

| 节点 | 来源与主键 | 关键关系 |
|---|---|---|
| Material | `material.material_id`，区分成品/原料角色 | HAS_BATCH、BOM_CONTAINS（经版本节点） |
| Batch | `material_batch.batch_id`；兼容映射使用 materialId+batchNo | USED_IN、PRODUCED_BY，均需事件证据 |
| BomVersion | BOM 主键/版本/有效期组合 | PARENT_PRODUCT、COMPONENT |
| Order、OrderItem | 订单和订单行主键 | HAS_ITEM、PLANNED_BY |
| Plan、WorkOrder | 计划/工单主键 | FOR_ORDER、USES_ROUTE、HAS_DISPATCH |
| RouteVersion、ProcessStep | 路线与工序主键，加版本快照 | HAS_STEP、NEXT_STEP |
| InventoryEvent | 库存事务主键 | CONSUMES_BATCH、FOR_WORK_ORDER、PRODUCES_BATCH |
| WorkReport | 报工主键 | FOR_STEP、USES_EQUIPMENT、FOR_WORK_ORDER |
| Inspection、InspectionItem | 质检单与项目主键 | FOR_WORK_ORDER、HAS_ITEM、APPLIES_RULE |
| DefectConcept、DetectionObservation | 标准化缺陷概念；有来源的检测记录 | OBSERVED_AS、SUPPORTED_BY |
| Equipment、Alarm、Maintenance | 各自业务主键 | HAS_ALARM、HAS_MAINTENANCE |
| AfterSalesCase | caseNo | FOR_ORDER、LINKED_INSPECTION、RELATED_BATCH |
| Document、Chunk、Claim | 文档版本、稳定切片 ID、知识声明 ID | HAS_CHUNK、EVIDENCES、MENTIONS |

不建立假的逐台 ProductSerial 节点；抽检样本仅能以 inspectionId+unitNo 表示检验内局部对象。BOM 设计组件关系与真实领料事件关系分开。多个采购入库事务、拆批、返工和退料以事件表达，不能把一张“最新发货单”当全部交付历史。

第一版缺陷检测结果如果尚未持久化，只在本次请求上下文展示，不把浏览器上传的说明当已确认的业务记录。未来需要增加检测运行、图片、模型版本、检验对象绑定才能入业务图。

## 8 关系可靠性与同步

事实关系来自主键、明确外键和库存/报工事务。现有 RCA 的供应商名称模糊匹配、设备报警时间窗口、订单最近发货回落属于候选关联，保存匹配方式与范围；多候选时保留歧义。只有人工确认或可靠键补齐后才升级事实关系。

初始同步采用一次只读全量导入加增量任务。更新游标用 `(updatedAt, primaryKey)` 避免同时间戳遗漏，保留重叠窗口并幂等 MERGE。对未提供更新时间的来源，使用受限全量对账和内容哈希。业务库没有删除日志时，定期对账撤回缺失节点及关系，不能只增不删。同步失败保存检查点，重试不会重复增加数量。

分段图查询的一致性采用 09 的同步 generation 规则：只查询 READY 状态，同步开始即改变 generation；每段前后校验并固定 graphSnapshotId，跨段版本改变返回 STALE/PARTIAL，不把新旧路径拼接为完整追溯。该标识不是 MES 源库的事务快照。文档知识图则使用不可变索引版本与发布清单，避免暂存写入覆盖在线证据。

关系保存源表、源记录、证据 ID、发生时间、同步时间、可靠性等级和有效状态。业务权限及文档权限在遍历之前过滤，并对所有扩展节点检查；禁止先召回越权内容交给模型再要求它别说出来。

GraphRAG 先使用限定模板：案例向上追溯、批次关联工单、设备时间窗口影响、缺陷相关规范和历史案例。限制一至三跳、最多约 100 个候选节点；结果过大时按时间或实体范围澄清，不静默截断后称影响范围完整。

## 9 知识维护与效果验证

人工纠正回答不会直接作为“正确事实”写入图谱。纠正进入待审队列，关联原问题与证据；审核通过才发布新规则或案例版本。原始论文只读保留；删除衍生切片不修改原 PDF。

文档检索用人工定位的相关片段测 Recall@5/10、引用支持率与无答案识别；业务关系用人工核对的 SQL/业务记录路径作为基准。固定模型与测试集，对比纯文本检索、混合检索、加入图路径后的效果。模拟案例只支持系统流程与正确性验证，不能证明真实工厂良率提升。

首批资料知识缺口与后续需求：三篇论文覆盖显示缺陷方法，采购合同、设备维护手册、工艺参数和完整验收方法仍缺失。业务 Agent 可回答系统已有记录，但对这些缺口应说明没有知识依据，不靠自动生成 SOP 填满知识库。
