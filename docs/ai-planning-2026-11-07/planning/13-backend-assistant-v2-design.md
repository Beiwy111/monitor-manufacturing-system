# 新助手重建与后端集中目录设计

日期：2026-11-07。状态：修订设计，未创建实现目录、未移动源码、未部署或训练。

本文响应用户“重建新助手、保留规整结构、RAG 与多 Agent 集中到后端”的最新要求，**覆盖 12 中的目录布局、提供方抽象与旧助手复用方案**。07 的数量口径、08 的七角色职责、09 的知识/图谱一致性、10 的本地部署约束、11 的八阶段继续有效。12 的测试场景和任务拆分可参考，但禁止按其旧路径直接创建文件；先按本文映射。

## 1 新助手重建到什么程度

建设一套新的“任务—工具—证据—回答”链路。新的问答不调用旧 AssistantService 的意图分支、全厂快照或旧 SessionStore，不用旧 Spring AI AgentService 来调度六专家。

保留的是已成立的业务基础和入口：登录会话、业务实体/Mapper、经过审核的纯查询、原聊天页面与 NDJSON、语音输入以及 YOLO。保留这些可以避免为“重写助手”而连订单、生产、质检系统一起改动。

旧类临时留在原处，仅用于迁移期间原功能和可控回退。新助手开发与验收完成后切换对话入口；新运行失败时不自动落回旧执行逻辑。旧实现的下线是一次单独、有调用方清单和回归检查的动作，不把两套引擎永久堆在新核心里。

## 2 原助手复用清单

| 当前代码/能力 | 处理 | 原因与边界 |
|---|---|---|
| JwtUtil、AuthService、LoginResponse | 复用登录基础 | 登录角色和用户由服务端解析；原有角色工具配置不能替代记录级授权 |
| Inventory/Order/Plan/WorkOrder 等 entity、Mapper | 复用可确认的模型与精确 SELECT | 缺范围查询时在新模块补 Mapper，不改原 CRUD 语义 |
| 原生产、质检、入库、售后页面 | 保留 | 新助手辅助查询与分析，不接管业务状态机 |
| AssistantController 的 URL 与前端 assistant.js 协议 | 保留接口形状、替换内部委托 | 用户继续用原聊天入口，逐步增加真实任务/引用事件 |
| AsrClient 和 `/assistant/asr` | 复用 | 语音转文本独立于新问答，不重写语音服务 |
| ChatHomeView、AssistantWidget、ChatBubble | 复用页面和显示基础 | 增加任务卡/引用/局部路径，不重做导航和页面布局 |
| ECharts | 复用 | 局部关系展示先使用已安装库 |
| YOLO `/quality/vision/detect` | 复用检测能力 | 新质量专家读取可信结果；语言模型微调不替代视觉模型训练 |
| AssistantTextFormatter 等纯辅助函数 | 逐函数核验后可复用 | 仅显示层使用，不能改坏物料号、单位、引用或结构化证据 |
| AssistantService、AssistantNluClient | 新链路不复用 | 不把旧意图解析、动作串联和自由文本处理继续叠加为新核心 |
| AssistantFactoryContextService | 新链路不复用 | 当前组织全厂业务快照、菜单权限和考勤等上下文；新方案按任务精确查证据 |
| AssistantSessionStore | 新链路不复用 | 当前主要以 sessionId 为键的进程内 Map；不能承担可信运行、任务依赖与恢复 |
| AgentService、AgentToolRegistry、旧 `@Tool` 类 | 新链路不直接复用 | 工具类以列表/详情包装为主，部分可挂写规划；只参考业务来源与角色名称 |
| AgentActionPlan/Execution、MesActionCatalog 等 | 不进入新 V1 | V1 不执行采购、排产、入库、放行等业务动作 |

源码具体例子：OrderAgentTools 中的订单/明细/发货工具主要调用原列表和详情 Service；新的订单交付需要行级归属、共享库存、证据复核，不能只改提示词就获得这些能力。MesRuntimeStore.load 的规范化可保存 Redis，采购需求计算可重建工作台，售后分析可写 AI 记录；这些高层方法不进入新只读工具依赖。

## 3 目录方案与取舍

用户已经指定将 AI 内容放入后端，本设计取消项目根部 ai-platform 方案。具体采用“后端集中管理、遵守各语言源码目录、运行独立”的方式。

| 方案 | 结果 | 选择 |
|---|---|---|
| Java 新代码留在现有 assistant 包下，Python/Dify 资产放 backend/assistant | 不破坏 Maven 结构；助手内容都归 backend，且容易单独启动和部署 | 采用 |
| 将 Python、Workflow、模型文件全部塞进 Java assistant 包 | 名称上集中，但混淆编译、打包、解释器、配置与数据 | 不采用 |
| 把 RAG 全部改为 Java | 可以另做，但需要改写文档处理/embedding/图同步实现；用户当前重点是目录规整而非语言迁移 | 本轮不增加这项范围 |

这里的两个源码位置属于同一套后端助手能力：`src/main/java/.../assistant/v2` 是 Maven Java 源码，`backend/assistant` 是非 Java 服务与版本化配套文件。放在同一仓库/后端目录，不表示它们都运行在 Spring Boot JVM 中。

## 4 新目标目录

以下所有新路径均为规划，没有创建。v2 只是迁移隔离命名，避免与旧 AssistantService 等重名；它不是多出一个业务 Agent。

```text
backend/
├─ src/main/java/com/upc/computer/
│  ├─ controller/AssistantController.java     保留原入口，薄委托
│  ├─ assistant/
│  │  ├─ 原有类                              迁移期间原位保留
│  │  └─ v2/                                 新助手 Java 模块
│  │     ├─ api/                             新工具、运行、知识等接口
│  │     ├─ application/                     请求生命周期与新助手门面
│  │     ├─ agent/                           Dify 客户端、事件适配、能力目录
│  │     ├─ knowledge/                       知识服务客户端与证据转换
│  │     ├─ tools/                           领域只读服务和纯计算
│  │     │  ├─ delivery/
│  │     │  ├─ order/
│  │     │  ├─ supply/
│  │     │  ├─ production/
│  │     │  ├─ quality/
│  │     │  ├─ equipment/
│  │     │  └─ aftersales/
│  │     ├─ mapper/                          新增 SELECT Mapper
│  │     ├─ runtime/                         运行、任务、预算、证据记录
│  │     ├─ security/                        身份、范围、工具凭据
│  │     ├─ model/                           请求/响应、DTO 与状态类型
│  │     └─ config/                          新配置与扫描注册
│  └─ 原 controller/service/mapper/entity    既有业务代码原位保留
├─ src/main/resources/
│  └─ application-assistant-v2.yml            新助手独立配置模板
├─ src/test/java/com/upc/computer/assistant/v2/
│  └─ 与新模块对应的测试
└─ assistant/                                助手非 Java 内容统一入口
   ├─ README.md
   ├─ rag/
   │  ├─ pyproject.toml、依赖锁文件
   │  ├─ src/mes_knowledge/
   │  │  ├─ api/、auth.py、schemas.py
   │  │  ├─ ingestion/                       清洗、切片、审核发布
   │  │  ├─ retrieval/                       embedding、Qdrant 检索
   │  │  ├─ graph/                           Neo4j 模型、同步、模板
   │  │  └─ storage/                         原文与发布版本目录访问
   │  ├─ corpus/                             来源清单、已审核知识卡
   │  └─ tests/
   ├─ agents/
   │  ├─ catalog.yaml                        七角色/工具/场景注册定义
   │  ├─ prompts/                            七角色提示词
   │  ├─ workflows/                          七个实际验证的 Dify 导出包
   │  ├─ bindings.json                        节点、工具与模型绑定
   │  └─ README.md
   ├─ contracts/                             API 与 JSON Schema
   ├─ evaluation/                            固定问题、评测和样本审核
   ├─ models/                                本地模型、训练、导出配置
   └─ deploy/                                环境模板与独立部署说明
```

模型权重、数据库卷、含业务信息的导出、运行日志、训练 checkpoint 和实际密钥继续在独立数据目录，不放 Java resources，也不随应用 JAR 打包。三篇论文原件暂不移动；corpus manifest 保存源位置、下载来源和哈希。发布时有明确原件复制/备份清单，不能把开发机临时绝对路径当成线上依赖。

## 5 Java 模块职责与主要新增类

以下路径均相对 `backend/src/main/java/com/upc/computer/assistant/v2/`。

| 子目录 | 核心类 | 做什么 | 不承担什么 |
|---|---|---|---|
| application | AssistantFacade、AssistantRequestService | 解析新请求、关联用户/会话/runId、启动/恢复/取消运行、回传结果 | 不选择专家、不重新实现 Dify 循环 |
| agent | DifyWorkflowClient、DifySseDecoder、DifyEventAdapter、AgentCapabilityCatalog | 传输协议、公开事件转换、读取固定七角色定义 | 不写七个 Java 推理 Agent |
| knowledge | KnowledgeClient、KnowledgeEvidenceAdapter | 调用 Python 知识服务，转换并核验证据引用 | 不在 Java 重写 embedding 和图库查询 |
| tools/delivery | AiDeliveryQueryService、DeliveryQuantityCalculator、MaterialReadinessCalculator、DeliveryFacts、MesRuntimeReadRepository | E0—E5、数量计算、原始运行数据只读 | 不调旧重算、sync 或发货动作 |
| tools/order | AiOrderQueryService | 订单与计划覆盖的补充只读视图 | 不重复实现 E4 数量口径 |
| tools/supply 等 | AiSupplyQueryService、AiProductionQueryService、AiQualityQueryService、AiEquipmentQueryService、AiAfterSalesQueryService | 各领域工具数据与解释所需证据 | 不直接互调专家，不做业务写操作 |
| mapper | AiDeliveryReadMapper 及按需增加的六领域/导出 Mapper | 缺失的带授权条件、范围和分页的 SELECT | 不复制现有全部 CRUD Mapper，不接收模型 SQL |
| runtime | AiRunStore、RedisAiRunStore、AiTaskRegistry、AiTaskBindingService、AiEvidenceStore、AiResultValidator | 幂等、预算、派生范围绑定、证据与结果验证 | 不把模型结论当事实，不产生任务规划 |
| security | AssistantSessionResolver、AiToolAuthorizer、AiScopePolicy、AiRunCredentialService | 复用原认证，执行新工具授权 | 不另建用户体系、不按前端角色扩权 |
| api | AiDeliveryToolController、AiRuntimeController、AssistantRunController、AiKnowledgeController、AiKnowledgeExportController、领域工具 Controller、AiFeedbackController | 薄 HTTP 接口，校验与委托 | 不堆业务计算或提示词 |
| model | AssistantRequest/Result/Event、ToolDtos、DeliveryToolDtos、DomainToolDtos、RuntimeDtos、KnowledgeDtos | 新助手稳定契约；业务 ID/数量/来源/状态分开 | 不修改原业务 entity 结构 |
| config | AssistantV2Properties、AssistantV2PersistenceConfiguration | 配置、特性开关、专用 Mapper 注册 | 不改原业务 Mapper 扫描含义 |

现有纯 Mapper 在新 tools 中通过构造注入复用；只读跨领域整理不要求复制实体类。新模块的依赖方向为 api/application → agent、knowledge、tools、runtime/security → 原 Mapper/认证或外部服务。原采购/生产/质检 Service 不反向依赖新助手，避免循环依赖。

所有 `Ai...Controller/Service/Mapper` 只在实际对应阶段创建，不一次生成几十个空类。纯计算器应可脱离 Spring、数据库和模型单测。

## 6 Mapper、开关和打包必须一起设计

现有 ComputerApplication 只扫描 `com.upc.computer.mapper`。新 Mapper 放 assistant/v2/mapper 后不能假设自动被原扫描发现。

解决方式：在 `AssistantV2PersistenceConfiguration` 中增加仅针对 `com.upc.computer.assistant.v2.mapper` 的 MapperScan，保持原启动类和原 Mapper 包不动。专用 mapper 目录只放 Mapper 接口，不能扫描整个 v2 以免把普通服务接口注册为 Mapper。

新开关统一为 `assistant.v2.enabled`。Properties 默认关闭；所有新 Spring 组件与 Mapper 配置遵守同一条件注册规则，不能出现“Service 已注册但 Mapper 因开关未注册”的启动失败。配置读取类可常驻，其余新模块关闭时不要求连接 Dify、Python、Qdrant 或 Neo4j。

旧 AssistantController 只做明确分支：关闭时保持原路径；开启时只调用 AssistantFacade。开启却缺必要配置/模块时明确失败，不能自动回到旧 AssistantService。不再新建 12 中的通用 AssistantProvider/ExistingAssistantProvider/AssistantProviderRouter 三层抽象。

新配置 namespace 与旧 `mes.ai`、`assistant.nlu`、视觉/ASR 参数区分。全量切换后旧 Spring AI 是否关闭，以调用方盘点为依据；不删除其他业务页面使用的模型配置。没有新建第二个 Spring Boot 应用或 Maven 子模块，不修改父 POM 打包结构。

`backend/assistant` 不会自动进入 JAR：Java 必须读取的 catalog/schema 使用显式配置的助手资产根路径，启动核验版本和哈希；部署包提供与 JAR 配套的 assets 目录并设置资产路径。不能依赖工作目录恰好是仓库根目录。Python 单独安装/启动，Dify 单独部署/导入，模型单独服务；它们的版本由同一部署 manifest 关联。

## 7 RAG 与 GraphRAG 集中管理后的运行方式

```mermaid
flowchart TD
    CHAT[原对话页面] --> ENTRY[原 AssistantController 入口]
    ENTRY --> NEW[assistant.v2 新请求与运行服务]
    NEW --> DIFY[Dify 总协调与六专家]
    DIFY --> TOOL[assistant.v2.api 工具与权限]
    TOOL --> READ[assistant.v2.tools 只读计算]
    READ --> DB[原 Mapper 与 MES 数据]
    TOOL --> CLIENT[assistant.v2.knowledge]
    CLIENT --> RAG[backend/assistant/rag Python 服务]
    RAG --> Q[Qdrant]
    RAG --> N[Neo4j]
    RAG --> DOC[原始资料与发布清单]
    DIFY -. 推理 .-> MODEL[API 或本地 4B 量化模型]
```

Java 暴露原定 `/knowledge/query`、`/knowledge/graph/trace` 给受控 Dify 工具，验证用户/任务范围后访问内部 Python API。Python 再验证受信范围与内部凭据；即使文件放在后端目录，服务间授权仍不能省略。

RAG 初版保留文献引用、产品/规则版本和权限过滤；GraphRAG 保留候选关系、断链、同步 generation 检查和证据回查。实时库存与数量继续经业务 API，不因为放进同一目录而改成图数据库账本。

目录归并不等于用 Java 启动七个 Python/模型进程。Qdrant、Neo4j 和 Dify 仍是独立服务；七角色可以共享一个本地模型端点，CPU 初始单生成并发、4K 上下文，按原设计逐步验证。

## 8 多 Agent 内容统一管理

`backend/assistant/agents/` 保存全部角色相关的可版本化资产。catalog.yaml 是角色名、workflow 名、工具白名单与场景预算的受控定义；prompts 存正文，workflows 存实际导出，bindings 存节点映射与环境需要重绑的引用，不存密钥。

| 角色 | Workflow 名 | 主要工具域 |
|---|---|---|
| SUP | mes_supervisor_v1 | 只调用六专家；固定节点完成运行控制与复核 |
| SUPPLY | supply_inventory_v1 | 采购、库存、齐套、入库/可发 |
| ORDER | order_planning_v1 | 订单、计划覆盖、交付需求 |
| PRODUCTION | production_dispatch_v1 | 工单、工序、派工、报工与约束 |
| QUALITY | quality_inspection_v1 | 检验、适用规则、可信 YOLO 结果 |
| EQUIPMENT | equipment_support_v1 | 设备状态、报警维护和影响候选 |
| AFTERSALES | aftersales_trace_v1 | 案件、订单、批次、生产检验路径 |

catalog 和 Dify 导出不能各改一套：每次修改后运行绑定/工具 schema 校验及固定场景，版本 manifest 记录两者哈希。Java 只装载验证后的能力定义、执行边界与预算，不读 catalog 来自行编排业务专家。

订单交付继续是 ORDER/SUPPLY/PRODUCTION 的三专家场景；复杂质量/售后才增加必要专家。辅助 HTTP、Code、校验节点不增加业务 Agent 数量。跨专家需要返回 collaborationRequests，经 SUP 批准和受控范围绑定后调用。

## 9 对现有文件的修改计划

| 现有文件 | 修改方式 | 保持的行为 |
|---|---|---|
| `controller/AssistantController.java` | interpret 与 stream 根据 v2 开关薄委托；新请求预先鉴权 | URL 和 NDJSON 兼容；ASR/notice 原功能迁移前保留 |
| 原 `AssistantControllerAgentBridgeTest.java` | 继续覆盖旧分支；新增 v2 开关与不回落测试 | 旧路径回归可验证 |
| `frontend/src/api/assistant.js` | 扩展 onEvent/signal、状态查询/取消 | 原 onDelta 与基本返回兼容 |
| `frontend/src/views/chat/ChatHomeView.vue` | 连接新运行状态、任务/引用/路径组件 | 原聊天入口和布局 |
| `frontend/src/components/assistant/AssistantWidget.vue` | 共享新事件逻辑，紧凑展示 | 原悬浮入口与语音 |
| `frontend/src/stores/chat.js` | 新增可选 messageId/runId，按发送时会话归并 | 旧 role/text 历史可读 |
| `.gitignore` | 对 backend/assistant 的本地环境/缓存/训练产物补充忽略规则 | 既有规则保留 |

新 Java Controller 都放 v2/api，不再向原 controller 目录增加一排 AI Controller；新 Service 和 Mapper 同样收进 v2。原业务分层不移动，新模块内部仍按 API/应用/领域查询/Mapper 分工。

新前端组件仍放 `frontend/src/components/assistant/`，新增 `AgentTaskPanel.vue`、`EvidencePanel.vue`、`TraceGraphPanel.vue`；状态放 assistantRun store，纯事件解析单独文件。前端不可直接访问 Qdrant/Neo4j，引用点击必须走后端鉴权。

V1 结果 type 仅 answer，只有建议，不能生成旧 proposalId/confirm 卡。旧历史批准卡切换后不能被新运行复活；需要业务动作时提供现有页面入口而非自动执行。原 `/assistant/execute` 与 `/agent` 等旧入口先记录调用方并隔离新路径，最终退役时单独调整/关闭，不能只删除类导致语音通知、旧接口或测试无法启动。

## 10 12 号计划到新目录的映射

| 12 中的拟定位置/类 | 本版位置或处理 |
|---|---|
| 根 `ai-platform/knowledge-service/` | `backend/assistant/rag/` |
| 根 `ai-platform/knowledge/` | `backend/assistant/rag/corpus/` |
| 根 `ai-platform/dify/` | `backend/assistant/agents/` |
| 根 `ai-platform/` 下 contracts、evaluation、models、deploy 四个目录 | 对应 `backend/assistant/` 下同名目录 |
| 原包 `controller/Ai...`、新 AssistantRunController | `assistant/v2/api/`，原 AssistantController 不搬 |
| 原包 `service/Ai...QueryService` | `assistant/v2/tools/对应领域/` |
| 原包 `mapper/Ai...ReadMapper`、导出 Mapper | `assistant/v2/mapper/` |
| `assistant/query` 的交付计算类/Redis 读取器 | `assistant/v2/tools/delivery/` |
| `assistant/dify` | `assistant/v2/agent/` |
| `assistant/knowledge` | `assistant/v2/knowledge/` |
| `assistant/runtime`、`assistant/security` | 分别为 `assistant/v2/runtime`、`assistant/v2/security` |
| `dto/assistant` | `assistant/v2/model/` |
| AssistantIntegrationProperties、application-dify.yml | AssistantV2Properties、application-assistant-v2.yml |
| AssistantProvider、ExistingAssistantProvider、AssistantProviderRouter | 不创建；旧入口开关 + 新 AssistantFacade 足够 |
| 新测试散在原 controller/service 等包 | 新模块测试集中 `src/test/java/.../assistant/v2/`；既有测试原地保留 |

上述都是未来新增代码路径变更，不是要移动当前业务源码。新阶段的执行命令相应改为后端助手路径，例如 `python -m pytest backend/assistant/rag/tests`；Maven 仍在 backend，前端构建仍在 frontend。只有创建真实运行资产后才更新实现级路径清单，不能照搬 12 的旧目录命令。

## 11 按八阶段实现和验证

1. **准备契约与基础边界。** 在 backend/assistant 下 contracts、rag/corpus、evaluation 三个对应目录整理契约、数据来源/知识卡、测试问题；新接口字段沿用 07/08/09，不改变数量含义。
2. **建立新助手接入。** 新 v2 门面、配置、Dify 传输、运行存储、身份解析；验证开关关闭不影响旧系统，开启不再调用旧 NLU/AgentService。先验证未微调 4B 本地模型与 API 对照。
3. **知识检索与只读业务。** Python RAG 先能返回来源；Java v2/tools 完成订单 E0—E5 和授权，其他领域按需增加。知识服务与工具权限都通过才给 Dify 真实数据。
4. **最小图谱。** 在 rag/graph 中建概念/业务图，Java 维护导出接口归 v2/api；限定路径、同步和证据一致性。
5. **七 Workflow。** agents 中集中提示词和导出；先三个订单专家场景，再加入质量/设备/售后；运行绑定与预算由 v2/runtime 校验。
6. **原入口切换与评测。** 两个聊天入口接任务/引用/路径，验证取消重连与历史兼容；新逻辑独立工作，旧逻辑只作迁移保留。
7. **可选微调。** 审核样本、训练配置集中 models/evaluation，准备完成后短租 GPU；不向现有后端/YOLO 环境安装训练框架。
8. **本地发布。** 合并导出、GGUF 量化、下载校验、分角色模型替换；通过回归再逐步退役旧对话实现。

第一批只实现阶段 1/2 与少量文献检索，不生成全部领域空类、不建整套训练框架、不重做原有业务模块。目录只是约束未来落点，每个阶段按实际交付新增文件。

关键新增验证：v2 关闭时所有新依赖缺席仍可启动；v2 开启时 Mapper 正确注册且没有普通接口误注册；新链路没有对旧 NLU/SessionStore/AgentService 的调用；原接口行为可迁移；任何失败不自动调用旧写工具；从非仓库工作目录启动仍能定位固定版本资产；Java/JAR、Python 和 Dify 分别可部署。

## 12 旧实现退役策略

先冻结旧逻辑，停止往里追加新需求。完成两入口迁移后，列出旧 AssistantService、NluClient、SessionStore、FactoryContextService、Spring AI 对话工具、写卡和 notices 的真实调用方；未迁移者明确列单独任务。默认先不移动旧文件到 legacy 包，避免无收益地改 import。

当相关调用方都已迁移/停用且回归通过，才能移除对应旧 Bean、Controller 路径或依赖。AsrClient、通用格式化、原业务接口、独立视觉服务和其他业务模型调用不随旧助手一起删除。无需先清空旧助手才能建设新系统，也不把旧全厂快照当作新模块的临时捷径。

本轮只交付设计修订。当前代码、文件位置、数据库、配置与依赖均未按上述方案改变。
