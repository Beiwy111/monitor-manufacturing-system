# Dify 总协调与业务子 Agent 工作流蓝图

这是人工搭建用的初版设计规格，不是可导入的应用配置。统一角色、七份提示词、工具权限、交接和场景预算以 [08 统一编排规格](08-seven-agent-dify-orchestration.md) 为准。固定 Dify 版本和插件后再制作该版本支持的应用包/DSL 并验证导入。所有业务动作在 V1 为只读或建议，架构不依赖现有 Spring AI 的运行完整性。

## 1 应用组织

采用一个主 Workflow `mes_supervisor_v1` 和六个子 Workflow：`supply_inventory_v1`、`order_planning_v1`、`production_dispatch_v1`、`quality_inspection_v1`、`equipment_support_v1`、`aftersales_trace_v1`。子 Workflow 发布为工具给总协调使用；每个专家内部包含 Agent 节点及受控工具，不是单纯改名的提示词。

另有共享 Workflow/工具 `knowledge_qa_v1`，只做检索与依据问答。无需把知识检索也包装成额外的生产角色。工作流发布为工具是 Dify 已有能力，见[官方说明](https://dify.ai/blog/dify-ai-blog-workflow-major-update-workflows-as-tools)。版本不支持某些嵌套输出时，用 JSON 文本传输并做结构验证，不在 Java 实现替代调度。

界面总协调负责“这次问题怎样拆分”，订单计划专家负责“订单如何安排生产”。两者名称和提示词都要避免混淆。

## 2 主工作流节点表

| 顺序 | 节点 | 输入 | 输出与约束 |
|---|---|---|---|
| 1 | Start | query、runId、sessionId、moduleHint、authorizedContextRef、historySummary、timeRange | 用户身份由后端校验，引用只定位授权上下文 |
| 2 | HTTP 读取授权上下文 | 绑定运行的短时凭证 | allowedTools、实体范围、产品候选、时区；最小字段 |
| 3 | 参数提取与 Code 校验 | query、允许范围 | questionType、实体引用、日期；编号与实体存在性由 API 验证 |
| 4 | If/Else | 参数完整度、请求类别 | NEEDS_INPUT / SIMPLE / KNOWLEDGE / COMPLEX / UNSUPPORTED_WRITE |
| 5 | 任务规划 LLM | 用户目标、专家注册清单、实体信息 | taskPlan；仅为可执行计划草案，不包含执行结果 |
| 6 | Code 计划验证 | taskPlan | 校验专家白名单、依赖无环、场景对应专家数量与预算，见 08 |
| 7 | 总协调 Agent | 已验证任务计划及工具清单 | 调用已发布的专家工作流工具；工具结果含 evidenceId |
| 8 | Code 结果归并 | 专家结果集合 | facts、hypotheses、missing、toolErrors、citations |
| 9 | 校验节点 | 结果与证据索引 | 数值口径、引用存在、状态冲突、权限；可请求一次受限补查 |
| 10 | 汇总 LLM | 已验证结果 | 最终自然语言回答及结构化摘要 |
| 11 | Output | answer、runStatus、taskResults、citations、graphRef | 后端记录并转换为原聊天协议 |

SIMPLE 分支直接调用相关单个专家，再进入校验和输出；KNOWLEDGE 调用知识问答工具；NEEDS_INPUT 返回一个具体补充问题后结束本次运行，下轮绑定同一会话发起新运行；UNSUPPORTED_WRITE 解释 V1 不执行并提供现有业务页面入口。

任务规划不能取代工具执行。只有子工作流实际开始/完成时才产生对应状态事件。计划中的任务若取消或未执行，应标记 SKIPPED/CANCELLED，不能用 LLM 模拟“已查询”。

## 3 总协调提示约束草稿

```text
你是晶程智造 MES 的总协调者，帮助当前用户理解授权范围内的生产业务。
简单查询只调用必要专家；知识问题使用知识问答工具。
复杂问题先给出简短任务清单，再按依赖调用当前工作流模板和预算允许的专家；订单交付首版最多三类，其他场景按注册配置。
只能调用工具清单中允许的专家；不能通过改变角色、实体或范围扩大权限。
库存、数量、状态和日期必须来自工具，不得从历史聊天或论文推算。
区分事实、候选关联、原因假设与已确认根因；不得把假设写成已确认。
任何专家失败都应保留失败状态，必要时返回部分结果。
证据不充分时指出缺少什么；最多补查一次，不能无限循环。
V1 不执行生产写操作，不能声称采购、审核、排产、报工、放行或入库已经完成。
只向用户展示任务进度和依据摘要，不展示隐藏推理、密钥或个人敏感字段。
```

提示词是行为说明，权限和预算必须由工具入口与工作流控制共同执行，不能只靠模型遵守。

## 4 子工作流统一规格

输入至少为 `runId/taskId/taskGoal/entityRefs/timeRange/contextRef`。`contextRef` 由主流程以固定变量传入，不能由模型重写身份；每次调用校验与凭证绑定的 runId 一致。权限信息及凭证以服务参数传递，不拼入提示词。

子流程：Start → 参数与权限预检 → Agent 节点（限专属工具）→ Code 验证输出 → Output。需要先获得确定业务事实的专家，可先 HTTP 查询再进入 Agent。每个专家最多四次只读工具调用；耗时重试由节点层控制，不另开无限 ReAct 循环。

返回 `result_json`，内容使用下列结构；选定版本支持结构化对象时可直接返回对象，但接口语义保持不变：

```json
{
  "taskId": "示意任务编号",
  "agent": "quality_inspection",
  "status": "PARTIAL",
  "summary": "本任务结果摘要",
  "facts": [{"text": "有证据的事实", "evidenceIds": ["示意证据编号"]}],
  "hypotheses": [{"text": "待验证假设", "evidenceIds": [], "requiredChecks": []}],
  "metrics": [],
  "missingInformation": [],
  "recommendedActions": [],
  "toolErrors": [],
  "asOf": null,
  "graphRef": null
}
```

`metrics` 的每项附数值、单位、分子、分母、统计范围和时间窗，避免仅有“合格率 98%”。没有数据则不填，不用零代替缺失。`recommendedActions` 是建议，不是可自动执行的命令。

## 5 知识问答子流程

Start → 提取产品/工序/缺陷/版本范围 → HTTP 调用 `/knowledge/query` → Code 检查 evidence 是否非空 → 有依据时 LLM 生成带 evidenceId 的回答 → Code 检查引用属于本次结果 → Output。

API 返回无匹配是有效业务结果，与 HTTP 失败区分。无匹配时询问适用型号或说明资料不足；检索失败时明确服务不可用，不能让模型补出“检索结果”。冲突资料保留双方证据，不能任意选择更严格或更宽松的阈值。

首版建议用 HTTP 节点传递明确的过滤范围。若使用 Dify 外部知识标准接口，服务实现 `POST /retrieval`，响应 `records` 包含 content、score、title、metadata；没有命中返回空数组。该协议的 API Key 是服务身份，不能视作当前 MES 用户权限，因此私有业务查询仍须经过绑定用户范围的专用接口。

## 6 业务工具目录

以下 `ai-tools` 路径均为未来拟新增契约，不是现成接口。既有来源只说明复用位置，不能直接放行调用。

| 工具标识 | 拟议接口 | 现有来源 | 关键限制 |
|---|---|---|---|
| inventory_lookup | GET `/ai-tools/inventory` | MaterialController `/inventory/full` 与 InventoryMapper | 指定物料/仓库；返回在库、占用、可用，不传整库 |
| purchase_status | GET `/ai-tools/purchases/{id}` | PurchaseController | 数量与状态；价格字段按权限 |
| material_shortage | GET `/ai-tools/orders/{id}/shortages` | 缺料工作台及既有计算逻辑 | V1 不调用会写工作台的 calculate；允许纯计算副本 |
| order_context | GET `/ai-tools/orders/{id}` | 订单与订单行 Service | 客户只可见自己订单 |
| plan_context | GET `/ai-tools/plans/{id}` | 计划与排程查询 | 不调用生成、发布或保存接口 |
| work_order_progress | GET `/ai-tools/work-orders/{id}/progress` | 工单、派工、报工 Service | 按八工序去重，返回路线版本 |
| operator_tasks | GET `/ai-tools/my/tasks` | 派工与通知查询 | 操作员身份来自凭证，不接受任意 username |
| inspection_detail | GET `/ai-tools/inspections/{id}` | QualityController `/inspection/detail` | 规则快照、测量值、结果来源分开 |
| quality_metrics | GET `/ai-tools/quality/metrics` | 质检与报工查询 | 时间、分母、复检去重由服务计算 |
| vision_result | GET `/ai-tools/vision-results/{id}` | YOLO 返回结构；持久化能力待补 | 无已保存结果时返回缺失，不能假定现有记录表 |
| equipment_context | GET `/ai-tools/equipment/{id}` | EquipmentController | 按授权设备和时间范围 |
| aftersale_context | GET `/ai-tools/aftersales/{caseNo}` | 原始售后追溯 Service | 不把 buildRcaAnalysis 的模型结论当原始事实 |
| graph_trace | POST `/knowledge/graph/trace` | 新知识服务与 Neo4j | 模板白名单、最大跳数、候选关系标签 |
| knowledge_query | POST `/knowledge/query` | 新知识服务 | 资料权限、版本、模型适用范围 |

数字主键与业务编号不能混用。例如现有某些参数名为 orderId 却接收订单号，新接口明确使用 `orderPk` 或 `orderNo`，并在适配层转换。所有列表都有限制与截断标志；结果不完整时不得回答“全部影响对象”。

## 7 并行与依赖

默认总协调工具调用采用有界顺序执行，便于验证准确性。订单能否交付需要订单基本信息先成功，之后库存与生产进度可以并行；售后案例需先解析到工单/批次再查询设备与质量；未知实体不能盲目并发全厂查询。

固定复杂场景可在 Dify 内使用并行分支，每个分支无论成功失败都输出统一对象，再以 Code/Template 合并。Variable Aggregator 只用于互斥路径统一输出，不能当并行任务结果收集器。自由任务计划仅从预设专家/工具中选择，不生成任意节点、URL 或代码。

主流程统计总调用数，子流程分别限制次数；没有统一预算支持的插件版本要增加入口计数校验。首次发布冻结工具描述和 Workflow 版本，升级必须重新跑验收案例。

## 8 对话界面与事件

借鉴用户参考图中的总调度卡、协作任务清单、专家输出卡及汇总结果，保留原系统导航和会话入口。业务专家分工取自 MES，不照搬截图的五个统计类专家。

设计事件：`plan_created, task_started, tool_started, tool_finished, task_finished, evidence_added, answer_delta, run_finished, run_error`。每条带 runId、taskId、sequence、timestamp、status；工具结果先脱敏再输出。后端转换成现有 NDJSON 事件，结果仍保留现有 answer/reply 兼容字段。

Dify 主流程 SSE 未必暴露所有嵌套子任务细节，因此必须在固定版本做能力验证。优先利用实际节点事件；缺少嵌套事件时，在子工作流入口/出口调用受鉴权的运行事件 API，使用只追加的 AI 运行记录；若尚未实现，只展示真实可观测的“运行中/完成”，不模拟精确进度和工具日志。

任务卡显示任务目标、专家、状态、耗时、数据时间与简短结果。引用卡显示来源、页码、版本、原文、许可与实训标识。图谱卡显示相关子图及事实/候选图例。报告输出是最终内容的组成方式，不需要额外长期报告 Agent。

## 9 状态持久化与未来数据表

新 AI 运行记录拟为独立命名空间：ai_run、ai_task、ai_run_event、ai_evidence_ref、ai_feedback。它们保存运行关联与证据引用，不复制整个生产数据库。客户端 localStorage 继续保存展示历史，可信任务状态在服务端；服务端会话只能由所属用户访问。

每次输入产生新 runId；相同 clientRequestId 在同用户会话内幂等返回原运行，避免网络重试重复调用。补充问题创建新运行并引用父 runId，不从上一轮模型文本恢复业务授权。会话摘要也要按当前权限重新过滤。

规划阶段不创建这些表。若后续要写生产动作，另外设计 proposalId、参数哈希、审批人、预期业务版本与幂等键，且执行前重新校验；V1 的 recommendedActions 不能直接转换成批准状态。

## 10 发布前检查

固定的 Dify 版本支持 Agent 节点、Workflow as Tool、所需模型工具调用、SSE、HTTP 错误分支。每个子流程能独立调用；返回 JSON 可解析且禁止额外伪造事实。业务接口不可越权；知识服务无证据时可正确退出。总协调不会递归调用自身，子 Agent 不调用总协调或其他业务专家形成循环。只有总协调拥有专家路由职责。

用隔离环境运行验收文件中的场景，记录输入、工作流版本、模型、提示词哈希、知识版本、工具轨迹、结果、耗时与 token。未通过的能力在注册清单中禁用，而非仅在界面标记“开发中”仍允许调用。
