# MES 知识库与 Dify 接入代码规划 Implementation Plan

> **目录与接入方案已更新：** 最新用户要求采用[13：新助手重建与后端集中目录](13-backend-assistant-v2-design.md)。本文的根 ai-platform、分散 Controller/Service/Mapper 和通用 Provider 路由方案已被替代；保留本文作为接口、测试和任务拆分参考，实施前必须按 13 映射路径与配置，不可直接照搬旧命令。

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task when implementation is explicitly requested. Steps use checkbox (`- [ ]`) syntax for tracking. 本轮仅提交代码布局和实施计划，不执行这些步骤。

**Goal:** 在保留现有 MES 分层与业务流程的基础上，新增 Qdrant/Neo4j 知识服务、受控只读工具、Dify 七 Agent 接入和模型评测部署资产。

**Architecture:** Java 保留业务事实、权限、确定性计算和接入控制；Dify 负责专家规划与调用。独立 Python 服务负责文档/图检索。原聊天入口通过可切换提供方接入，新增功能默认关闭，原有 AI 功能按原路径工作。

**Tech Stack:** 现有 Java 17、Spring Boot 3.5.16、MyBatis、Redis、Vue 3、Pinia、ECharts；独立 Python/FastAPI、Qdrant、Neo4j、Dify；本地 llama.cpp。不在此次接入升级现有 Java/Vue 主版本，不新增 Spring AI 编排依赖。

**Spec:** [11 阶段路线](11-consolidated-roadmap.md)、[07 数量与接口](07-delivery-readonly-api-contracts.md)、[08 七角色规格](08-seven-agent-dify-orchestration.md)、[09 知识设计](09-qdrant-neo4j-model-roadmap.md)、[10 本地部署](10-local-cpu-model-dify.md)。本文把已认可的阶段设计映射到当前源码；字段口径以上述规格为准。

## Global Constraints

- 本轮只读审阅和规划；下文所有 Create/Modify 均为未来动作，不代表文件已经新增或接口已经可调用。
- 新方案固定 SUP、SUPPLY、ORDER、PRODUCTION、QUALITY、EQUIPMENT、AFTERSALES 七角色；Java 不实现新的专家调度循环。
- V1 对生产业务只读，AI 运行/证据/待审反馈可保存于独立命名空间；Dify 不调用 `/assistant/execute`、`/mes/action` 或旧写规划工具。
- 权限取用户、场景、专家工具和任务范围交集；模型参数、前端角色和历史消息不能授予权限。
- `/api` 是当前 Vite 代理前缀：浏览器 `/api/assistant/...` 代理到后端 `/assistant/...`，开发配置目标为 8088。新工具后端路径不重复加 `/api`。
- 初始本地生成模型 4B/Q4_K_M、4096 token、生成并发 1；这不等于只允许一次完整 Workflow 调用模型。
- 第一轮部署配置不更改 MES 数据库/Redis 地址，不执行旧 SQL 修复/种子脚本；不移动既有模块，不清理原有未提交修改，不自动提交 Git。
- 新 Python 环境与现有 `Mobile-Phone-Defect` 的 YOLO 环境隔离；新知识服务不承担图片检测。
- 当前 `.gitignore` 忽略 `/docs/`，本规划文件只是本地规划资料；未来需要版本化的契约、提示词、工作流和评测配置放到新 `ai-platform/`，不要依赖被忽略的文档作为唯一运行资产。

## Review Focus

1. Dify 失联或凭据缺失不得触发旧助手写操作路径或泄露上游异常中的凭据；由 T1/T2 的提供方与失败测试覆盖。
2. 同一物料多订单行、预留归属缺失、分次发货和空数据不得被聚合为确定可发数量；由 T4 的计算测试覆盖。
3. 重复请求、补查后旧 resultRef、跨用户引用和预算并发竞争不得扩大执行范围；由 T1/T7 运行控制测试覆盖。
4. 两库发布半成功、权限撤回和图谱分段更新不得拼出可见的旧证据；由 T3/T6 的发布与图测试覆盖。
5. 用户切换会话、断流、取消以及旧 localStorage 消息结构不得造成串会话、重复启动或假成功；由 T2/T8 的事件与前端测试覆盖。

---

## 1 当前源码审阅结论

本轮直接核查了 Controller、现有助手与 Spring AI 分支、登录会话、关键 Mapper/Service、前端流式处理和测试配置。来源指纹见 `../verification/code-plan-source-review.json`。未读取业务数据库、未调用模型 API；配置中的模型名仅说明文件存在该配置，不证明当前 profile 已激活或账号额度可用。

| 当前文件/能力 | 发现 | 对接决定 |
|---|---|---|
| `controller/AssistantController.java` | `/interpret` 与 `/interpret/stream` 先检测 AgentService，有则走 Spring AI，否则走旧 AssistantService；也有 `/execute` | 增加明确提供方选择；Dify 分支独立，旧两个分支保留 |
| `assistant/AssistantService.java` | 约 1841 行，包含既有理解与业务行为 | 不继续往此大类堆 Dify、图谱或新业务计算 |
| `ai/service/AgentService.java`、`ai/tool/AgentToolRegistry.java` | 已有角色工具分配，也能挂写操作规划工具 | 保留旧功能；不能将旧工具对象整个交给 Dify |
| `application-ai.yml` | 存在 DeepSeek 模型配置；另有百炼视觉/语音等配置 | 不改现有 key、模型名或启用状态；Dify 独立配置 |
| `AuthService`、`JwtUtil`、`LoginResponse` | JWT 加 Redis 登录会话；角色、用户由服务端确认 | 复用认证结果，新工具做记录级与字段级授权 |
| `CustomerPortalServiceImpl`、`CustomerPortalMapper` | 客户归属主要依据服务端 customerName 精确匹配 | 不虚构已存在 customerId/tenantId；记录局限，禁用模糊名称扩权 |
| `InventoryMapper.listByMaterialId` 等 | 存在可复用精确查询；一些 Mapper 只有全表 list | 精确查询可复用，全表过滤改用新增范围查询 Mapper |
| `MesSnapshotService.buildSnapshot` | 内部可能同步入库任务 | 禁止用作新只读事实入口 |
| `PurchaseServiceImpl.calculateRequirements` | 删除并重建采购需求工作台记录 | 不复用高层方法，新建纯材料计算 |
| `WorkOrderProgressService.sync...`、`MesRuntimeStore.load` | 进度同步写库；load 可规范化后 save Redis | 只读查询不调用；另建 Redis 只读读取器 |
| `AfterSalesRcaMapper` / `AfterSalesServiceImpl` | Mapper 中有事实 SELECT，也有候选回落；高层 RCA/triage 可写分析 | 单方法审核、提取原始事实；不挂 AI 报告生成接口 |
| `QualityVisionController` | `/detect` 与 `/report` 分开 | 保留 YOLO；先只消费可信绑定结果，缺持久化就返回缺口 |
| `frontend/src/api/assistant.js` | fetch 解析 NDJSON，只识别 delta/result/error，尚无取消 signal | 扩展兼容事件处理；保持旧调用参数可用 |
| `ChatHomeView.vue`、`AssistantWidget.vue` | 共用 assistant.js；均有旧确认卡 | 新增独立展示组件，Dify 结果只允许 answer，不生成确认卡 |
| `stores/chat.js` | 按用户名存 localStorage，消息基本是 role/text | 兼容旧结构；运行状态与凭据不以浏览器存储为权威 |
| `ChatBubble.vue` | 以文本、列表和表格渲染，不是完整 Markdown 渲染器 | 引用单独做卡片，不依赖模型 Markdown 链接来保证可点击 |
| `backend/pom.xml`、`frontend/package.json` | 已有 OkHttp/WebFlux/Jackson/JUnit/Mockito、ECharts；前端无测试脚本 | Java 不为 HTTP 接入再引入 SDK；前端测试优先 Node 内置测试运行器验证纯事件函数 |

## 2 新代码放在哪里

只新增一个顶层 AI 配套目录 `ai-platform/`；后端继续 Controller/Service/Mapper 分层。下面是目标布局，不是立即创建空目录和空类。

```text
computer/
├─ backend/src/main/java/com/upc/computer/
│  ├─ controller/                  新只读工具和运行接口
│  ├─ service/                     新领域只读 Service
│  ├─ mapper/                      新受限 SELECT Mapper
│  ├─ dto/assistant/               工具、运行、知识与前端事件契约
│  ├─ config/                      AssistantIntegrationProperties
│  └─ assistant/
│     ├─ provider/                 旧提供方包装、Dify 提供方与路由
│     ├─ dify/                     Dify HTTP/SSE 协议适配
│     ├─ knowledge/                独立知识服务 HTTP 代理
│     ├─ runtime/                  运行、范围、任务、结果与证据登记
│     ├─ security/                 登录解析、工具授权与短期凭据
│     └─ query/                    数量计算、原始数据读取和字段过滤
├─ frontend/src/
│  ├─ api/assistant.js             小范围兼容扩展
│  ├─ utils/assistantEvents.js     事件解析与归并
│  ├─ stores/assistantRun.js       运行状态，不存凭据
│  └─ components/assistant/        任务卡、证据卡、局部路径
└─ ai-platform/
   ├─ contracts/                  JSON Schema、OpenAPI、测试 fixtures
   ├─ knowledge/                  来源 manifest、已审核知识卡
   ├─ knowledge-service/          独立 Python 检索服务
   ├─ dify/                       七 Workflow 导出、提示词、绑定清单
   ├─ evaluation/                 固定问题、评测与数据集检查工具
   ├─ models/                     模型/训练/导出配置，无权重
   └─ deploy/                     隔离环境说明与配置模板
```

模型权重、向量/图数据库卷、原始含业务数据的导出与密钥放项目之外。三篇论文原件继续保存在既有资料目录，并在新 manifest 记录来源、哈希及外部路径；发布/迁移时核对原件可用性，不复制出两套各自更新的论文。

## 3 预计调整的现有文件

| 文件（仓库相对路径） | 调整范围 | 时机 |
|---|---|---|
| `backend/src/main/java/com/upc/computer/controller/AssistantController.java` | interpret 两入口委托提供方路由，Dify 入口鉴权；ASR、execute、notices 业务语义不改 | T1/T2 |
| `backend/src/test/java/com/upc/computer/controller/AssistantControllerAgentBridgeTest.java` | 适配新路由依赖，保留旧分支与 NDJSON 兼容断言 | T1 |
| `frontend/src/api/assistant.js` | 可选 onEvent/signal；新增运行查询与取消函数；保留 onDelta 和旧返回值 | T8 |
| `frontend/src/views/chat/ChatHomeView.vue` | 捕获发送时会话 ID，连接运行卡/证据卡，支持取消和恢复 | T8 |
| `frontend/src/components/assistant/AssistantWidget.vue` | 使用同一事件适配，展示紧凑任务状态和引用入口 | T8 |
| `frontend/src/stores/chat.js` | 旧消息兼容；新增 messageId/runId 可选字段，不保存完整工具明细 | T8 |
| `.gitignore` | 仅新增 ai-platform 虚拟环境/缓存/本地凭据/训练产物忽略规则 | T0 |

不计划改业务 entity、生产数据库 schema、八工序页面或旧 YOLO 训练项目。新增 SQL 仅存在于范围查询 Mapper，不需要生产表迁移。若将来发现必须补业务字段，应作为独立改动重新说明，当前返回 UNKNOWN/候选，不能偷偷补表。

`backend/pom.xml` 与 `frontend/package.json` 初版预计无需增加依赖。新 Python 依赖由独立 pyproject/锁文件管理；如果选定 Dify 版本的安全工具包装必须实现额外插件，按 T7 的固定 HTTP 分支方案实现，不先扩大 Java 依赖。

## 4 公共契约与边界

### 4.1 Java 类型归属

下列为未来文件和类型约定，DTO 使用 Java record，相关细项允许放同文件的嵌套 record，避免每字段一个类。

| 文件，均在 `backend/src/main/java/com/upc/computer/` 下 | 必要类型/责任 |
|---|---|
| `dto/assistant/AssistantRequest.java` | text、sessionId、clientRequestId、module、conversation；历史项为 user/assistant 文本，不接受 system/tool 角色 |
| `dto/assistant/AssistantEvent.java` | type、runId、seq、payload、schemaVersion；同时保留旧 delta.text/result.data 外层兼容字段 |
| `dto/assistant/AssistantResult.java` | 包装公开 body；existing 保留原 answer/confirm 等 Map 结构，Dify 由嵌套 DifyAnswer 生成固定 answer，含 reply、sessionId、provider、runId、runStatus、taskResults、citations、graphRefs、missingInformation |
| `dto/assistant/ToolDtos.java` | 嵌套 ToolContext、ToolEnvelope<T>、QueryRef、ResultRef、EvidenceRef、ScopeRef；身份只由可信解析器生成 |
| `dto/assistant/DeliveryToolDtos.java` | 嵌套 ResolveOrderRequest/ResolvedOrderScope、DeliveryContext、FulfillmentEvidence、MaterialReadiness、ProductionExecution、RevalidationRequest/Result；字段逐一按 07 |
| `dto/assistant/DomainToolDtos.java` | InventoryFilter、PurchaseContext、PlanningCoverage、WorkOrderProgress、InspectionContext、QualityMetrics、VisionObservation、EquipmentContext/Events、AfterSalesContext/Progress 等领域类型，字段按 08 与源记录明细白名单 |
| `dto/assistant/RuntimeDtos.java` | RunRecord、TaskPlan、TaskBinding、TaskResultDraft、RegisteredResult、RunEvent、EvidenceDraft、PendingFeedback、ControlContext；ControlContext 为服务器验证调用方/运行/任务后的控制身份，不能从模型 JSON 反序列化获得 |
| `dto/assistant/KnowledgeDtos.java` | KnowledgeQuery、GraphTraceQuery、EvidenceBundle；以及仅维护导出使用的 ExportRequest、GraphExportPage、MaintenancePrincipal；后者由独立维护凭据解析，不属于普通用户/Agent 身份 |

对外所有业务 ID 用字符串，Java 内部解析为 Long；数量使用 BigDecimal，并以十进制字符串传输，null 与 0 分开，附 unit/basis。为兼容现有项目 REST 接口，业务工具控制器返回 `Result<ToolEnvelope<T>>`；Dify 工具包装器解包 `code/data` 并处理错误，不能把错误 message 当工具事实。NDJSON 则保持事件直出，不额外套 Result。AssistantResult.body 在原 `/interpret` 中继续放入 Result.data，在流式 result 中继续放入 event.data，不能把新的包装层直接暴露给旧前端。

### 4.2 提供方路由

`assistant.integration.provider=existing|dify`，默认 existing。existing 保持现有行为：有 AgentService 用 Spring AI，否则用 AssistantService。Dify 只对配置允许的测试用户/角色开启；开关由服务端配置决定，不由用户文字或前端字段选择。

拟接口：`AssistantProvider.interpret(AssistantRequest request, LoginResponse session, Consumer<AssistantEvent> sink): AssistantResult`。`AssistantProviderRouter.select(LoginResponse session): AssistantProvider`。控制器在提交流之前解析身份；Dify 必须有有效登录会话，existing 的兼容边界由现有测试固定，不趁此次接入重写旧认证。

Dify 失败返回有界错误/部分结果，不能在同一次运行里自动改走拥有写能力的旧助手。人工切回配置只影响后续新请求。Dify 结果的 action/confirm/proposalId 字段禁止进入旧执行确认卡。

### 4.3 运行与授权

Redis 使用独立 `mes:dify:` 前缀，复用现有连接但不复用 `mes:runtime:state` 或 `mes:ai:plan:` 业务内容。TTL 初始 24 小时，运行绝对上限初始 10 分钟、运行凭据不超过运行期限；这些是可调整实施默认值，不是性能保证。超过留存期返回 EXPIRED，不能从浏览器或模型摘要重造证据。未确认 Redis 持久化前，不声称它是永久审计系统。

`userId + sessionId + clientRequestId` 原子登记到 runId；run 中保存 Dify task_id/workflow_run_id。相同请求返回同一运行，不能重复创建 Workflow。运行进度与事件 seq、预算消耗用 Redis 原子操作；记录服务不可用时 fail closed。

MES 登录 token 不传给模型。Dify 控制节点持有短期运行凭据，通过受控变量/header 注入；API 还验证调用方凭据与固定 agentId。contextRef/scopeRef 只是引用，单独持有引用不能访问数据。知识服务内部接收 Java 签发的有时限范围凭据，不能接受模型自报 allowedRoles/tenantId。

既有客户归属使用经登录会话验证的 customerName，并复用 `getOrderByIdAndCustomer` 的精确检查；不能声称这已经解决企业重名或真正多租户隔离。对需要跨部门的工具返回摘要范围或 BLOCKED_BY_SCOPE；初期全链路验收用受控 ADMIN 测试账号，各角色逐个开放。未定义组织归属的场景不得自动全厂放行。

### 4.4 前端事件与 Dify 事件

NDJSON 保留 delta/result/error/done，扩展 run_started、plan、task、evidence。新事件携带 runId/seq，用于去重；只有已登记控制事件可以形成任务卡。不能把任意 node_started 当某专家真的执行过，更不能把模型生成的“我已查询”当事件。

第一版可先提供“任务进度实时、最终答案校验后输出”。仅最终公开回答节点的文本可映射为 delta；专家内部文本和规划内容不直接外发。需要完整引用/数量校验的最终答案先缓冲，通过后输出，不能为了逐 token 效果先泄露未验证结论。已有 Spring AI 分支本身也是 chat 完成后一次发送 delta。

Dify Workflow 不自带跨次会话状态，历史由本项目的授权会话上下文显式提供。Dify `user` 使用服务端构造的稳定去标识 ID；task_id 用于停止，workflow_run_id 用于结果/恢复，二者不能混用。参考 [Workflow API](https://docs.dify.ai/en/api-reference/guides/workflow)、[运行接口](https://docs.dify.ai/en/api-reference/workflow-runs/run-workflow)、[流式契约](https://docs.dify.ai/en/api-reference/guides/streaming)。

## 5 分阶段实施任务

所有运行/测试命令均为未来验证安排，本轮不执行。步骤后的提交由用户后续工作方式决定，本轮不自动 Git commit。

### T0 / 阶段一 P0：契约、来源和可复现环境

**Files — Create：**

- `ai-platform/README.md`：组件职责与阶段入口。
- `ai-platform/contracts/{assistant-event,tool-envelope,expert-result,supervisor-result,knowledge-evidence}.schema.json`：事件、工具、专家、总协调和知识契约，JSON Schema 中固定版本 1.0。
- `ai-platform/contracts/fixtures/`：授权/越权、部分发货、库存归属缺失、证据缺失、断流等固定脱敏样例。
- `ai-platform/knowledge/sources.json`、`ai-platform/knowledge/cards/`：来源 manifest 与按审核批次新增的知识卡。
- `ai-platform/evaluation/cases.jsonl`、`ai-platform/evaluation/validate_cases.py`：问题 ID、分组、证据定位、预期结果/拒答、真实性标记。
- `ai-platform/deploy/versions.json`、`ai-platform/deploy/README.md`：记录实际选定版本、端口和启动依赖，安装前验证兼容后固定版本；不写漂移 latest。
- `ai-platform/deploy/compose.knowledge.yml`、`compose.test.yml`、`.env.example`、`dify.env.example`：前者为 Qdrant/Neo4j/知识服务独立卷，测试配置使用独立测试库与端口；Dify 使用固定版本的官方部署包，项目只维护接入参数模板，不复制修改整套上游源码。

**Modify：** `.gitignore` 增加 `.venv`、本地 env、运行产物和训练权重排除项，不取消既有忽略规则。

**Interfaces：** 产出统一 schemaVersion、caseId、documentId/documentVersion/chunkId 与 modelRevision。后续任务只按此版本消费。

- [ ] 核对源文件及现有工作区状态，确认没有移动或覆盖用户改动；从 05/07 提取代表性固定案例。
- [ ] 完成上述 schema 和校验器；命令 `python ai-platform/evaluation/validate_cases.py` 对正常样例成功，对无 sourceRef/重复 caseId 样例明确失败。
- [ ] 审核知识卡后才标 PUBLISHED，未审核卡保持 DRAFT；完成版本表后再进入部署任务，不先搭无用脚手架。

### T1 / 阶段二 P1：提供方切换与最小运行边界

**Files — Create（Java 主目录前缀见第 4 节）：**

- `config/AssistantIntegrationProperties.java`：只绑定 assistant.integration。
- `assistant/provider/AssistantProvider.java`、`ExistingAssistantProvider.java`、`AssistantProviderRouter.java`。
- `assistant/security/AssistantSessionResolver.java`：封装 JwtUtil + AuthService；不另建登录体系。
- `assistant/runtime/AiRunStore.java`、`assistant/runtime/RedisAiRunStore.java`：运行幂等、owner 和期限；具体 Redis 实现放后者。
- `dto/assistant/AssistantRequest.java`、`AssistantEvent.java`、`AssistantResult.java`、`RuntimeDtos.java`。
- `backend/src/main/resources/application-dify.yml`：独立 opt-in profile，值从环境注入；凭据缺失时禁止启用 Dify，不输出凭据内容。

**Modify：** `AssistantController.java` 的 interpret 两入口与已有 `AssistantControllerAgentBridgeTest.java`。

**Interfaces：** provider 接口见 4.2；`AiRunStore.startOrGet(LoginResponse owner, AssistantRequest request): RunRecord`，`getOwned(String runId, LoginResponse owner): RunRecord`，`append(String runId, RunEvent event): long`。event seq 由存储生成，不能用前端数字。

**Test：** 新 `backend/src/test/java/com/upc/computer/assistant/provider/AssistantProviderRouterTest.java`、`assistant/runtime/AiRunStoreTest.java`，使用受控替身或隔离 Redis，不连接现有运行数据。

- [ ] 写失败用例：existing 分支与原行为一致；Dify 未启用/凭据缺失不得接管；未登录 Dify 请求 401；重复 clientRequestId 相同 runId；不同用户不能读同 runId。
- [ ] 运行目标单测确认缺少实现而失败；实现路由、运行幂等及旧提供方包装，不写任何专家调度逻辑。
- [ ] 在 backend 运行 `mvn -Pquality '-Dtest=AssistantProviderRouterTest,AiRunStoreTest,AssistantControllerAgentBridgeTest' test`，要求全部通过；原 AIP 写卡仅 existing 模式保持，不迁入 Dify。

### T2 / 阶段二 P1：Dify 传输适配与本地基座验证

**Files — Create：**

- `assistant/dify/DifyWorkflowClient.java`：只处理 start/stop/detail 与 HTTP。
- `assistant/dify/DifySseDecoder.java`：增量 UTF-8、SSE 分帧、ping、失败与终态。
- `assistant/dify/DifyEventAdapter.java`：Dify 事件转公开 AssistantEvent，按节点白名单与已登记记录过滤。
- `assistant/provider/DifyAssistantProvider.java`：组合客户端、运行存储与契约验证。
- `controller/AssistantRunController.java`：运行状态/事件与取消，所有请求校验 owner。
- `ai-platform/models/local-model-manifest.json`、`ai-platform/models/README.md`、`ai-platform/evaluation/model_smoke.py`：记录基座、量化、模板与 CPU 测试配置，不存权重。

**Interfaces：** `DifyWorkflowClient.start(RunRecord run, Map<String,Object> inputs, Consumer<Map<String,Object>> events): void`；`stop(String taskId, String difyUser): void`；`detail(String workflowRunId, String difyUser): Map<String,Object>`。Map 仅限外部传输边界，进入业务逻辑即转换强类型 DTO。

新增前端可调用后端路径：`GET /assistant/runs/{runId}`、`GET /assistant/runs/{runId}/events?afterSeq=...`、`POST /assistant/runs/{runId}/cancel`。重连读取已登记状态，不能重发 `/workflows/run`。取消先记录禁止新增任务，再停止 Dify 已知 task_id；停止结果未知时保留停止请求状态并回查，不能因浏览器 Abort 就声称远端停止。

**Test：** 新 `assistant/dify/DifySseDecoderTest.java`、`DifyAssistantProviderTest.java`、`controller/AssistantRunControllerTest.java`；本地假 HTTP 服务使用 JDK 测试服务器，不增加 SDK。

- [ ] 写失败用例：中文 UTF-8 被分包、ping 无 data、HTTP 200 内 workflow_failed、输出不符合 schema、上游错误含敏感文本时脱敏、专家内部输出不进入 delta、取消 task_id 不混用 workflow_run_id、结果只输出一次。
- [ ] 对接 `POST /workflows/run` 的 streaming 请求；Workflow 输入放 inputs，user 后端固定；相同用户后续查询/取消使用同一 user。已可能接受的请求不盲目重试启动。
- [ ] 在 backend 运行 `mvn -Pquality '-Dtest=DifySseDecoderTest,DifyAssistantProviderTest,AssistantRunControllerTest' test`；再对隔离 Dify 的最小无业务写入工作流做联通验证。
- [ ] 先用未微调 4B Q4_K_M 测试本机，记录 4K/单生成/峰值内存与工具格式；不达标保留 API 基线，不租 GPU 来掩盖接口问题。

### T3 / 阶段三 P2A：独立 Qdrant RAG 服务

**Files — Create：** `ai-platform/knowledge-service/pyproject.toml`、锁文件、`src/mes_knowledge/` 下：

- `app.py`、`settings.py`、`schemas.py`：服务入口、环境配置、严格 DTO。
- `ingestion/parse.py`、`chunk.py`、`publish.py`：页码解析、语义切片、不可变发布。
- `retrieval/embeddings.py`、`qdrant_store.py`、`search.py`：BGE-M3 适配、向量存取、过滤与证据返回。
- `storage/documents.py`、`release_registry.py`：原文定位与 release manifest；显式单写者及原子文件替换。
- `api/knowledge.py`、`api/evidence.py`、`auth.py`：只允许可信内部调用；维护入库命令独立于 Agent HTTP 工具。

此任务独立产出 Python 服务与契约；先以维护身份和公共已审核资料完成隔离检索测试。Java 的知识代理放入 T4，与共享工具授权一同完成，不能在授权模块尚未完成时先公开用户资料。

**Interfaces：** `parse_document(source: SourceManifest) -> list[Page]`；`chunk_document(pages: list[Page], source: SourceManifest) -> list[Chunk]`；`publish_release(manifest: ReleaseManifest) -> ReleaseReceipt`；`query_knowledge(request: KnowledgeQuery, scope: VerifiedScope) -> EvidenceBundle`。Python 类型统一定义在 schemas.py；Java KnowledgeDtos 与 JSON schema 对齐。

RAG-only 发布暂不要求 Neo4j 就绪；启用 GraphRAG 后走双库发布门槛。物理 point ID 含 indexGeneration；query 先过滤权限/版本，引用只指向已发布内容。reranker、sparse 作为有评测依据的后续扩展，不先写无使用场景的抽象框架。

**Test：** `tests/test_chunk_provenance.py`、`test_release_visibility.py`、`test_retrieval_scope.py`、`test_knowledge_contract.py`。

- [ ] 写失败用例：跨页表格保留出处与单位、撤回立即不可见、同维度不同 embedding 不混库、暂存失败不覆盖旧版、角色过滤发生在内容返回前、恶意资料不能被当成系统指令。
- [ ] 在独立环境实现并运行 `python -m pytest ai-platform/knowledge-service/tests -q`；数据库测试只用独立临时 collection/实例。
- [ ] 导入已审核的三篇论文片段和知识卡，输出固定问题检索报告；结果缺依据时返回 missingInformation，不生成标准答案填空。

### T4 / 阶段三 P2B：订单交付只读工具与确定性计算

**Files — Create：**

- `controller/AiDeliveryToolController.java`：只映射 E0—E5，不实现数量计算。
- `service/AiDeliveryQueryService.java`：组织 E0—E5 数据、范围、指纹与 queryRef。
- `mapper/AiDeliveryReadMapper.java`：订单/行/计划/工单/发货及相关范围的参数化 SELECT。
- `assistant/query/DeliveryQuantityCalculator.java`、`MaterialReadinessCalculator.java`：纯函数，BigDecimal，无 DAO/HTTP/写入依赖。
- `assistant/query/MesRuntimeReadRepository.java`：直接只读 Redis JSON，不调 MesRuntimeStore.load 或规范化保存。
- `assistant/query/DeliveryFacts.java`：计算输入快照与映射状态，含源记录指纹，不假设所有业务表同一更新时间。
- `dto/assistant/ToolDtos.java`、`DeliveryToolDtos.java`。
- `assistant/security/AiToolAuthorizer.java`、`AiScopePolicy.java`、`AiRunCredentialService.java`。
- `assistant/runtime/AiEvidenceStore.java`：业务查询与证据不可变登记，供 E5 与专家结果引用。
- `dto/assistant/KnowledgeDtos.java`、`assistant/knowledge/KnowledgeClient.java`、`controller/AiKnowledgeController.java`：暴露既定 `/knowledge/query`、`/knowledge/graph/trace` 与证据查看路径；先校验运行/范围、再代理 T3/T6 Python 服务并登记证据。图服务未完成时相应能力返回 unavailable，不伪装成功。

**Interfaces：** `AiDeliveryQueryService.resolve(ResolveOrderRequest, ToolContext): ToolEnvelope<ResolvedOrderScope>`；`context(String orderPk, ToolContext): ToolEnvelope<DeliveryContext>`；`fulfillment(String orderPk, ToolContext): ToolEnvelope<FulfillmentEvidence>`；`materials(String orderPk, String fulfillmentQueryRef, ToolContext): ToolEnvelope<MaterialReadiness>`；`execution(String orderPk, ToolContext): ToolEnvelope<ProductionExecution>`；`revalidate(String orderPk, RevalidationRequest, ToolContext): ToolEnvelope<RevalidationResult>`。

纯函数：`DeliveryQuantityCalculator.calculate(DeliveryFacts): FulfillmentEvidence`；`MaterialReadinessCalculator.calculate(DeliveryFacts, FulfillmentEvidence): MaterialReadiness`。外层 Service 登记 queryRef，纯函数不生成运行状态。E2 必须校验 E4 引用，不能信模型传的 remainingQty。

复用 `InventoryMapper.listByMaterialId`、现有 getById 类查询作为已授权实体的原始数据；无范围查询的部分在新 Mapper 补充，不为 AI 把旧全表 list 全部加载到内存再筛选。新 Mapper 只有 SELECT，无任意表名或模型生成 SQL。`@Transactional(readOnly=true)` 只是辅助手段，不能替代代码无写依赖的保证。

**Test：** 新 `service/AiDeliveryQueryServiceTest.java`、`assistant/query/DeliveryQuantityCalculatorTest.java`、`MaterialReadinessCalculatorTest.java`、`MesRuntimeReadRepositoryTest.java`、`assistant/security/AiToolAuthorizerTest.java`、`mapper/AiDeliveryReadMapperIntegrationTest.java`、`controller/AiKnowledgeControllerTest.java`；新增 `backend/src/test/resources/application-ai-tools-test.yml` 仅从专用测试环境变量读取数据库/Redis 地址。测试显式校验测试库名和独立连接配置，缺失即停止，不回退默认生产连接。

T4 的 Controller 首先由受控测试夹具验证，缺有效 task/scope/运行凭据时默认拒绝；T7 完成实际计划登记与绑定后才允许 Dify 调用。Controller 完成不等于工具已经可对真实用户开放。

- [ ] 以 07 固定口径写用例：已发60/订单100且有精确归属时剩余40；同物料两行各100、发货60但无行归属时不能任意扣某行；共享库存100面对两个各80的需求不得两边各确认80；FROZEN 不算可用；PASSED 未入库不算可发；八道各报100不汇总为800；空/冲突证据返回 null+原因，不按0补全。
- [ ] 写负面用例：不同 customerName 精确授权不匹配、超出任务范围、伪造 queryRef、已撤回证据、读取旧 Redis 数据不触发 save、任何写方法均不被调用。
- [ ] 实现 E0—E5；通过 `mvn -Pquality '-Dtest=AiDeliveryQueryServiceTest,DeliveryQuantityCalculatorTest,MaterialReadinessCalculatorTest,MesRuntimeReadRepositoryTest,AiToolAuthorizerTest' test`。
- [ ] Mapper 集成测试只在独立测试 MySQL 数据集运行，不在 quality profile 中误认为已执行；命令 `mvn '-Dtest=AiDeliveryReadMapperIntegrationTest' test` 配合专用 test profile/连接，并核对实际执行测试数。

### T5 / 阶段三补充、阶段五依赖：六领域只读接口

每个领域按一组 Controller + Service + 必要 SELECT Mapper 增加，先用到哪个场景再落哪个文件；不提前创建全部空服务。

| Create（各行文件位于对应 controller/service/mapper 包） | 对应 08 工具 | 主要已有数据来源 |
|---|---|---|
| `AiSupplyToolController`、`AiSupplyQueryService`、`AiSupplyReadMapper` | S1—S4 | Inventory、PurchaseOrder/Item、InventoryTransaction、Runtime 原始待办；复用材料计算器 |
| `AiOrderToolController`、`AiOrderQueryService` | O1 | ProductionPlan/Item；订单 E0—E5 不再重写 |
| `AiProductionToolController`、`AiProductionQueryService`、`AiProductionReadMapper` | P1—P3 | WorkOrder、ProcessStep、DispatchTask、WorkReport、PlanSchedule；不调 sync |
| `AiQualityToolController`、`AiQualityQueryService`、`AiQualityReadMapper` | Q1—Q4 | QualityInspection/Item、Nonconforming、可信视觉 observationRef |
| `AiEquipmentToolController`、`AiEquipmentQueryService`、`AiEquipmentReadMapper` | D1—D3 | Equipment、AndonAlarm、Maintenance、明确关联派工/报工 |
| `AiAfterSalesToolController`、`AiAfterSalesQueryService`、`AiAfterSalesReadMapper` | A1—A3 | AfterSalesCase、原始记录和逐条审核的 RCA Mapper SELECT |

另新增 `dto/assistant/DomainToolDtos.java`。当已有 Mapper 可满足授权精确查询时不重复创建等价 SQL；表中新增 Mapper 只承载缺失的范围/分页查询。

**Interfaces：** 按 08 固定 HTTP 路径与工具 ID。各 Service 方法采用 `query(领域Request, ToolContext): ToolEnvelope<领域Result>`；按域命名入口 inventory/purchase/coverage/progress/inspection/metrics/vision/equipment/events/caseContext/caseProgress/similarCases。API Schema 逐工具写明确请求响应，不开放任意 queryType/SQL。领域 DTO 由 DomainToolDtos 内对应 record 定义。

未持久化视觉结果第一版返回 `EVIDENCE_UNAVAILABLE`，当前请求若有服务器绑定观察则返回并注明临时；本计划不改 YOLO 检测或另建历史视觉表。质量指标严格区分产品/样本/图片/框数。售后旧生成报告只可作为“既有 AI 建议”注明来源，不作为事实接口。

**Test：** 六个 `service/Ai{Supply,Order,Production,Quality,Equipment,AfterSales}QueryServiceTest.java` 按领域逐个新增，另 `assistant/query/AiReadOnlyBoundaryTest.java` 检查新路径未依赖写入或全厂快照服务。

- [ ] 各领域先写对应反例：重复库存分配、计划覆盖未知、跨操作员任务、样本率错作批量良率、设备时间相邻错作因果、售后模糊批次错作确定关系。
- [ ] 实现一个领域并单独通过目标测试后再进入下一个，最终运行 `mvn -Pquality '-Dtest=Ai*QueryServiceTest,AiReadOnlyBoundaryTest' test` 并确认匹配到全部计划测试。

### T6 / 阶段四 P3：Neo4j 与受控业务图同步

**Files — Create：** Python `src/mes_knowledge/graph/{schema,store,templates,sync}.py`、`retrieval/graph_search.py`、`api/graph.py`；Java `controller/AiKnowledgeExportController.java`、`service/AiKnowledgeExportService.java`、`mapper/AiKnowledgeExportMapper.java`；契约 `ai-platform/contracts/graph-export.schema.json`。

**Interfaces：** `trace_graph(request: GraphTraceQuery, scope: VerifiedScope) -> EvidenceBundle`；`sync_business_page(page: GraphExportPage, generation: str) -> SyncReceipt`；`AiKnowledgeExportService.page(ExportRequest, MaintenancePrincipal): GraphExportPage`。ExportRequest 含固定 source 枚举、cursor/pageSize；GraphExportPage 含脱敏记录、关联键、sourceObservedAt、nextCursor、complete，不接收任意表名。

`/ai-internal/knowledge-export/...` 仅受独立维护凭据与白名单范围保护，永不挂到 Dify 专家工具；Python 不持有生产 MySQL 写凭据。先在隔离数据副本验证，再按允许范围只读同步。updatedAt 不可靠的表用受限对账和哈希，删除要撤回。

概念关系人工审核后发布；业务关系仅源记录确定时 CONFIRMED。业务图 READY/SYNCING、generation 前后核对；文献双库版本遵守 09 的不可变发布清单。图路径一至三跳分段并报告截断，模板受专家与 scope 限制。

**Test：** Python `tests/test_graph_scope.py`、`test_graph_generation.py`、`test_cross_store_release.py`；Java `service/AiKnowledgeExportServiceTest.java`。

- [ ] 写失败用例：同 batchNo 不同 materialId 不串链、租户/角色不可见实体不进入路径、任一段 generation 改变返回 STALE、撤回文档不从图恢复、导出中断可幂等续跑、维护接口不能被普通 run token 调用。
- [ ] 实现最小概念图与订单/检验链；运行隔离 pytest 与 Java 目标测试，通过后才扩展设备/批次/售后。

### T7 / 阶段五 P4：Dify 七工作流与可信交接

**Files — Create：**

- `ai-platform/dify/prompts/{supervisor,supply,order,production,quality,equipment,aftersales}.md`：从 08 定稿迁入，可版本化维护。
- `ai-platform/dify/workflows/`：七个实际验证后导出的应用包，应用名固定为 08 的 mes_supervisor_v1 等；按安装版本真实导出格式保存，不手写虚假可导入包。
- `ai-platform/dify/{bindings.json,README.md}`：节点 ID/角色对应、工具绑定、模型别名、无密钥迁移步骤。
- `ai-platform/contracts/ai-tools.openapi.yaml`：只包含受控只读与运行控制接口；按当前 Controller 契约生成/核对，不自动暴露所有 springdoc 路径。
- Java `controller/AiRuntimeController.java`、`assistant/runtime/AiTaskRegistry.java`、`AiTaskBindingService.java`、`AiResultValidator.java`、`AiEvidenceRevalidationService.java`；扩展 T1 的 AiRunStore 和 T4 的证据存储。

**Interfaces：** `registerPlan(String runId, TaskPlan proposed, ControlContext): TaskPlan` 验证后登记，不由 Java 生成计划；`bind(String taskId, ControlContext): TaskBinding` 落实 ROOT/FROM_RESULT/SAME_AS；`registerResult(String taskId, TaskResultDraft, ControlContext): RegisteredResult` 检查 queryRefs/字段/范围后回填事实；`revalidate(List<EvidenceRef>, ToolContext): RevalidationResult` 只支持已登记来源。

控制接口按需暴露 `/ai-runtime/runs/{runId}/plan`、`/ai-runtime/tasks/{taskId}/bind`、`/ai-runtime/tasks/{taskId}/result`、`/ai-runtime/runs/{runId}/events`，以及既定 `/ai-tools/evidence/revalidate`。字段与幂等规则记录到 OpenAPI；范围派生只按已批准关系模板，不接受任意 JSONPath/Cypher。

运行凭据通过固定节点变量/工具封装注入，不放模型可填参数。若所用 Agent 工具不能隐藏/固定这些参数，改为 Dify 内的受控工具 Workflow 或模型结构化选择后固定 HTTP 分支；这些辅助节点不是新的业务 Agent，也不把调度移回 Java。只具备静态工具 key 时不能开放个人业务数据。

**Test：** Java `assistant/runtime/AiTaskBindingServiceTest.java`、`AiResultValidatorTest.java`、`AiBudgetConcurrencyTest.java`；工作流场景 fixtures `ai-platform/evaluation/workflows/{order-delivery,quality-trace,scope-denied,cancelled}.json`；执行器 `ai-platform/evaluation/run_workflow_cases.py`。

- [ ] 写失败用例：三个专家的订单 profile 不能额外召六类、每专家首轮+唯一补查约束、四次工具预算含重试、并发消费不超预算、上游 resultRef 失效导致下游不得引用、客户范围派生到内部设备被拒绝、模型覆盖事实数字被拒绝。
- [ ] 先接 ORDER/SUPPLY/PRODUCTION 形成订单场景，再接 QUALITY/EQUIPMENT/AFTERSALES；每个子 Workflow 发布为工具后绑定 SUP，不建立 Java AgentOrchestrator。
- [ ] 运行目标 Java 测试与隔离 Dify 场景执行器；确认真实任务事件、取消与重连；导出包导入新测试环境后重新绑定工具/凭据/模型并复测。

### T8 / 阶段六 P5：原聊天界面增量接入

**Files — Create：**

- `frontend/src/utils/assistantEvents.js`：`consumeNdjsonChunk(state, text): ParsedEvents`、`reduceRunEvent(run, event): RunState`，仅纯解析/归并。
- `frontend/src/stores/assistantRun.js`：按 runId 保存可公开状态，刷新后从后端恢复；不替代 chat store。
- `frontend/src/components/assistant/AgentTaskPanel.vue`、`EvidencePanel.vue`、`TraceGraphPanel.vue`：任务、引用、局部路径；图优先复用 ECharts。
- `frontend/tests/assistantEvents.test.mjs`：Node 内置测试；没有实际 UI 渲染断言的纯函数测试不伪称完整端到端测试。

**Modify：** assistant.js、ChatHomeView.vue、AssistantWidget.vue、stores/chat.js；不改菜单、路由、采购生产质检页面，不重写 ChatBubble.vue 的原文本格式。

**Interfaces：** `interpretStream(data, {onDelta?, onEvent?, signal?}): Promise<AssistantResult>` 保持旧 onDelta；新增 `getAssistantRun(runId)`、`getAssistantRunEvents(runId, afterSeq)`、`cancelAssistantRun(runId)`。旧消息无 runId/metadata 时按原样展示。客户端保存 messageId/sessionId 关联，不用当前 activeSession 接收已经发出的旧会话响应。

- [ ] 写失败用例：NDJSON 半行/UTF-8、重复 seq、旧 delta/result 无 runId、流中 error、取消 reader 清理、切换会话后事件回到原消息、result 不重复追加全文、Dify action/confirm 不显示旧批准按钮。
- [ ] 实现事件/store/组件并接入两个入口，运行 `node --test frontend/tests/assistantEvents.test.mjs`；再在 frontend 执行 `npm run build`。
- [ ] 以测试账号手工或浏览器自动化验证两个入口的发送、切换、取消、刷新恢复、权限变化后证据不可访问；禁止用截图样例数字代替真实工具输出。

### T9 / 阶段六 P5：系统评测与错误归因

**Files — Create：** `ai-platform/evaluation/evaluate.py`、`metrics.py`、`collect_feedback.py`、`tests/test_metrics.py`、`tests/test_dataset_split.py`；Java `controller/AiFeedbackController.java` 提供 `POST /assistant/runs/{runId}/feedback`，用于当前用户对自己 run 的待审反馈，仅存独立 AI 数据，不修改知识事实。运行过期则拒绝新增关联反馈；TTL 内的待审反馈由维护任务脱敏导出供审核，浏览器不直接导出其他用户记录。

**Interfaces：** `evaluate(cases_path, run_manifest) -> EvaluationReport`；`collect_feedback(run_id, user_feedback) -> PendingFeedback`；反馈引用原 evidenceId，不把用户文字自动当正确答案。报告包含模型/量化/提示词/知识版本、工具调用正确性、数字一致性、引用支持与端到端耗时。

- [ ] 用人工标注样例验证指标能识别错误引用、分母错误、候选关系伪称确定、训练测试近似重复；报告模拟/真实数据性质。
- [ ] 固定基座、RAG、图谱、Agent 等对照变量逐项测；命令 `python ai-platform/evaluation/evaluate.py --cases ai-platform/evaluation/cases.jsonl --manifest <本次运行清单>`，输出结果和失败 caseId，不覆盖旧报告。
- [ ] 资料问题回 T3、图关系问题回 T6、计算问题回 T4/T5；只有证据完整但模型行为持续失败才进入 T10。

### T10 / 阶段七 P6：可选微调配置与数据工具

**Files — Create：** `ai-platform/models/train/qlora.yaml`、`dataset_info.json`、`README.md`；`ai-platform/evaluation/prepare_sft.py`、`validate_sft.py`。训练依赖使用独立云端环境，不加入 backend 或 YOLO 环境。

**Interfaces：** `prepare_sft(reviewed_cases, split_manifest) -> TrainingDatasetManifest`，按原始案例/文档版本分组划分；训练配置绑定准确基座 revision/tokenizer/template。原文论文、实时库存和未经审阅的旧 AI 报告不能自动进入目标答案。

- [ ] 先验证少量人工审阅样本和测试留出，运行 `python ai-platform/evaluation/validate_sft.py --manifest <数据清单>`，重复组、缺来源和未审样本必须报错。
- [ ] 数据与环境都准备好后短租 GPU 试跑显存与吞吐，再进行 QLoRA；训练命令、参数和版本写入 manifest，使用现有框架能力，不自写训练循环。
- [ ] 保存 adapter、完整 checkpoint、数据/环境/评测；未改善则停止替换，业务系统继续用通过验收的基座/API。

### T11 / 阶段八 P7：导出与本地模型替换

**Files — Create：** `ai-platform/models/export/export.yaml`、`release-manifest.schema.json`、`verify_release.py`、`rollback.md`。更新模型 manifest 与 Dify bindings 中的模型别名，不改领域查询或 Java 调度逻辑。

**Interfaces：** release manifest 必含 baseRevision、adapterHash、tokenizer/chatTemplateHash、mergeConfig、quantization、ggufSha256、engineVersion、evaluationReportRef；`verify_release(manifest) -> ValidationReport`。

- [ ] 云端用匹配的高精度基座合并 adapter，再转换 GGUF 并分别量化 Q4/Q5；不直接改训练 4-bit 文件后缀。
- [ ] 下载、校验与备份后释放训练实例；本地单服务装载新别名，运行 T2/T7/T9 的既有验收，量化版本单独评价。
- [ ] 先切一个解释节点、再订单专家、最后 SUP；任一关键指标退化就切回旧别名。保留一个常驻生成实例，取消时释放请求，避免七份模型占内存。

## 6 第一批真正实施时的最小范围

建议先执行 T0—T2 的可审阅切片，加 T3 的少量文献检索；T4 的口径测试可同时准备。第一次不创建六领域全部 Controller，也不导入全量图谱或开始微调。

第一批可验收结果应是：旧助手不变；新增配置关闭时与原行为一致；开启测试范围后能调用一个已验证模型/Dify 最小工作流；能够返回可定位的论文证据；失败时不落回旧写操作路径。随后才完成 E0—E5 和订单三个专家，再扩展质量/设备/售后。

## 7 自审结果与尚未声称的事实

已逐项将八阶段映射为 T0—T11，固定提供方、事件、领域口径、知识代理、维护导出与 Dify 控制边界；现有关键来源经过只读核查。实施所需的 GPU/模型性能、数据库数据完整性、Dify 实例和模型账号可用性尚未验证。

本轮没有创建上述任何实现文件，没有升级依赖、没有运行应用/模型/接口测试，也没有使用或展示配置中的密钥。后续实现按具体任务推进，不把“用户同意八阶段”当作立即启动全部部署和训练的指令。
