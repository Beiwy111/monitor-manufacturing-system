# MES 专业工程实训 4-3 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans or superpowers:subagent-driven-development to implement the approved stage task-by-task. 用户已于 2026-11-29 授权分阶段实施；先验收核心链路、逐步优化。实际进度见 `docs/training/progress.md`，未勾选的项目不能视为完成。

**Goal:** 围绕生产计划、主管派工、操作员生产、质检、仓储库存优先优化真实业务闭环，同时逐项落地实训要求并保留新多 Agent 助手。

**Architecture:** 保留主业务工程，新增独立集成查询服务和异步通知服务。先建立五类角色的端到端基线和可靠性保障，再接入交接通知、生产基础查询缓存、核心远程查询和数据路由；完成多实例部署后验证各角色工作台与大屏实时更新。

**Tech Stack:** 现有 Java 17 / Spring Boot / Vue / ECharts；拟增量接入 RMI、SOAP、RabbitMQ、Memcached、MySQL 主从、Nginx、Docker Compose、Log4j2、POI。

**Spec:** `docs/superpowers/specs/2026-11-29-engineering-training-design.md`。

**用户审阅入口:** [项目改造方案](../../training/2026-11-29-project-proposal.md)。其中“环境与助手数据一致性”是任务 7、8 的前置约束，不能仅更换前端/主后端地址就复用原助手绑定。

## Global Constraints

- 核心写业务先保留原事务归属；通知和展示可异步，库存/资源/数量确认必须依据有效持久化状态。
- 先验证并改进真实业务问题，不以接入组件代替闭环优化。

- 主目录不改名、不搬迁；旧 Spring AI 助手不恢复。
- 保留原账号、角色范围、写操作确认、审计及新多 Agent 对话。
- 不覆盖用户既有未提交改动；不运行代码生成器覆盖业务代码。
- 实训数据库与当前开发库隔离；先备份再迁移，保留初始化和恢复步骤。
- 沿用 Java 17；新依赖的具体版本在对应阶段核对兼容性后固定，不顺便升级全项目。
- 新能力使用独立 profile 和显式配置启用；当前启动方式在未启用时仍可用。
- 只读接口、报表、RMI、SOAP、WebSocket 均保留鉴权和数据范围检查。
- 不把安装了组件或引入了依赖单独算作业务实现完成。

## Review Focus

核心优先级：生产计划 → 主管派工 → 操作员生产/报工 → 质检 → 仓储入库和库存；订单、采购、售后暂为关联与回归范围。

1. 事务回滚、MQ 断开和消息重复时，不丢通知、不重复产生业务结果；由任务 3 验证。
2. 缓存失效失败和从库延迟时，授权、库存决策及写后读取仍正确；由任务 4、6 验证。
3. 请求在不同实例间切换后，会话、图片、方案和状态可继续使用；由任务 7、9 验证。
4. WebSocket 连接分布在不同实例时，都能收到已提交业务的更新；由任务 10 验证。
5. 停用实训 profile 或回退部署时，不形成双写、重复调度或误接原开发库；各任务检查，任务 8、12 集成验证。

## 目录归属

以下是拟新增位置，目前不创建空工程或修改 Maven 结构。

| 位置 | 责任 |
| --- | --- |
| `backend/src/main/java/com/upc/computer/training/` | 实训配置、缓存、数据路由、远程调用适配、事件发布、推送及监控接入 |
| `backend/services/integration-contracts/` | RMI 接口和可序列化 DTO，不含数据库和业务写入 |
| `backend/services/integration-service/` | 独立 RMI / SOAP 只读服务 |
| `backend/services/notification-service/` | MQ 消费、通知数据及通知查询接口 |
| `backend/deploy/training/` | 镜像构建、Compose、Nginx、MySQL 主从与环境模板 |
| `sql/training/` | outbox、通知幂等及主从初始化脚本 |
| `frontend/src/` | 原页面、通知、大屏和报表入口的增量改动 |
| `tools/training/` | 构建顺序、验收与故障演练工具 |
| `tools/performance/jmeter/` | 压测计划与结果采集 |
| `docs/training/` | 要求对照、接口、部署、测试结果和演示步骤 |

新增服务可拥有自己的 Maven 工程；现有 `backend/pom.xml` 不因目录整理而变成新的大聚合工程。共享契约先构建，再构建客户端与服务端。

## 执行依赖

任务 0 → 1 → 2 → 3 → 4 → 5 → 6 → 7 → 8 → 9 → 10 → 11 → 12。

任务 13 为选做收尾，可在核心链路稳定后实施。每项开工前依据此处的业务边界补齐该项短实施清单与确切测试断言，不一次性修改所有模块。

## Task 0：固定五类角色生产闭环与性能基线

2026-11-29 最终收尾：本任务与任务 1 的单实例 Gate 已通过。下方早期批次记录保留审计时间线，其待办现已由 [第四轮收尾](../../training/2026-11-29-core-gates-completion.md) 接续完成。925 项后端检查（14 条件跳过）、443 项前端、五角色页面与真实助手对话均有本轮证据；原有数据保留，原助手预览按机制新增一条审计。未切换原运行环境。

**Files:** 新增 `docs/training/requirements-matrix.md`、`docs/training/baseline.md`；复用现有 JMeter 工具。

- [x] 选择同一组可重复使用的实训数据，记录备份和恢复位置。使用项目外备份及独立 `mes_core_audit_172145` 副本，见业务基线。
- [x] 以计划员、主管、操作员、质检员、仓储人员账号跑通同一条计划→工单→派工→报工→送检→检验→入库链；记录数量口径、状态、单据关联和每次交接。订单等上游数据仅作为关联输入，同时回归新助手确认与登录权限。
- [x] 运行后端质量测试、前端单元测试和构建；把当前真实结果写入基线，不能把历史结果当成本次结果。首批717项、第三批当前工作区811项后端检查（均9跳过），443项前端测试与外部构建通过，见第三轮交付记录。
- [x] 采集计划方案生成、主管派工列表/确认、操作员待办/报工、质检待检/详情、仓储待入库/库存查询的数据库访问次数、耗时、错误率及角色交接延迟；记录环境和负载。

**Gate:** 有可重跑的功能与性能基线；没有未经说明的失败。
**Rollback:** 本任务不改变运行行为。

2026-11-29 记录：五角色/8 工序/10 台真实 API 链路已贯通，首批动作 SQL/耗时与第三批固定查询基线均已采集；角色交接端到端页面时延、原环境真实助手对话仍有明确未验收项，任务 0 的 Gate 不提前关闭。

## Task 1：先保证核心生产闭环可靠

**Files:** 核查并按问题修改 MesPlannerSchedulingService、MesDispatchRecommendService、MesResourceOccupancyService、MesWorkflowService、QualityServiceImpl、MesRuntimeStore 及相关 Mapper；如需补关键待办持久化，新增 `sql/training/003_core_task_persistence.sql`。前端检查现有计划、派工、操作员、质检和仓储的提交反馈。

**Interfaces:** 原业务接口与角色分工沿用；新增请求去重标识和版本信息时保持兼容。按计划/工单/工序/派工/报工/检验版本/入库流水关联，提交动作以主库当前有效状态为准。数量按现有批次、抽检和复检规则确认。

- [x] 已由 `CoreProductionReliabilityTest`、`ConcurrentDispatchClaimTest`、`MesWorkflowInboundQtyTest`、`InspectionRoundHistoryTest`、`DurableCoreRuntimeTest` 及新增版本/来源测试提供等价覆盖：完整闭环、资源并发冲突、重复报工、检验有效版本及重复入库。保留先失败再修复的证据，具体对应见第四轮记录。
- [x] 计划保存/提交前核验影响执行的物料、工艺和资源条件；重复提交不重复建单。
- [x] 派工确认以数据库并发控制保证资源占用有效；取消或完成后按原业务规则释放，不因两次提交重复分配。
- [x] 接单、开工、报工和送检分别校验归属与状态；同一请求的网络重试不重复累计数量。
- [x] 核对待检、待入库和库存流水的持久化来源；需要时补主库记录，保证缓存缺失可恢复。不能把 Redis 单份运行态作为唯一业务凭据。
- [x] 检验通过按既有规则生成后续任务；仓储仍需人工确认入库。任务状态、有效数量、库存变化和流水须保持事务一致，旧检验版本不得重复推进。
- [x] 在独立测试环境/命名空间模拟缓存缺失、失败回滚和重试；禁止清空当前共享 Redis 或原开发库。回归五个角色与新助手同一业务动作的确认和审计。

**Gate:** 原核心流程在单实例下可重复通过；提交、重试和并发场景中状态、数量及资源占用可核对；没有未经确认的业务规则变更。
**Rollback:** 保留迁移和原状态来源；切回旧配置时仍能读到有效任务，不通过删除业务记录处理冲突。

2026-11-29 首批：`CoreProductionReliabilityTest` 18 项与真实 MySQL/HTTP 并发、回滚验收已通过；报工重试/余量、送检归属、源质检入库凭据与抽检历史恢复已加固。新成品入库复用原唯一库存流水号，无原库迁移；旧无来源流水保留待核对。资源争抢及关键待办完整持久化尚未完成，不提前勾选整个任务。

2026-11-29 第二批：`ConcurrentDispatchClaimTest` 23 项、设备状态推荐回归及真实 MySQL 11 组竞态通过；主要工作流互斥、批量预锁、终态工单和数据库主键派工编号已加固。全量后端 742 项、9 跳过、0 失败。旧 CRUD/模拟器等直接写入口、方案版本和关键待办持久化仍须继续；阶段 Gate 保持未关闭。见 `docs/training/2026-11-29-dispatch-reliability.md`。

2026-11-29 第三批：用户本次要求的待办持久化、旧 HTTP 管理入口校验和固定性能基线已全部完成，见 `docs/training/2026-11-29-core-persistence-baseline.md`。当前工作区811项质量检查通过（9跳过）；重启恢复、60次直写拒绝、3,661次固定查询通过。原库未迁移，助手内部服务与运行构建保留。总任务0/1仍需方案版本、历史来源核对及页面/真实对话验收，未关闭整个阶段 Gate。

## Task 2：日志与诊断基础

**Files:** 修改 `backend/pom.xml`；新增 `backend/src/main/resources/log4j2-spring.xml`、`training/observability/RequestTraceFilter.java` 及对应测试。

- [x] 先写 `RequestTraceFilterTest`：请求与异步处理能关联同一 traceId，异常路径保留耗时，日志不记录口令或原图；先观察失败。
- [x] 使用 Log4j2 作为日志实现，排除冲突绑定；开发与实训日志等级分离，配置大小/日期滚动及保留上限。
- [x] 运行上述测试、日志启动检查和后端质量回归；验证异常可由 traceId 找到。

**Produces:** 后续消息和远程调用可沿用的 traceId 约定。
**Rollback:** 配置与依赖成组回退，不同时保留多套日志实现。

## Task 3：RabbitMQ 与独立通知服务

**Files:** 新增 `training/events/`、notification-service；修改 `SystemNotificationService` 及核心业务交接通知调用；新增 `sql/training/001_event_outbox.sql` 和 `002_notification_dedup.sql`。

**Interfaces:** 事件信封包含 `eventId`、`eventType`、`aggregateId`、`occurredAt`、`schemaVersion`、`traceId`；拟覆盖 `production.plan.submitted`、`production.dispatch.created`、`production.reported`、`quality.inspection.submitted`、`quality.inspection.passed`、`warehouse.inbound.confirmed`。事件按实际业务提交点逐一接入；报工与送检分别处理。只有已提交的结果产生通知，消费者不直接代替派工、质检或库存事务。

- [x] 先写 `NotificationDeliveryTest`：事务回滚不发有效通知；MQ 断开后可补发；同一 eventId 重投只生成一次结果；消费者重启可恢复；先观察失败。
- [x] 事务内保存 outbox；发布确认后更新投递状态；消费者在持久化与幂等记录提交后确认消息，失败进入有限重试及死信处理。
- [x] 通知服务拥有新的通知存储；原通知查询接口通过适配器读取，原页面继续可用。明确旧通知历史的迁移/保留方式，避免两个模块同时写同一份通知。
- [x] 逐一验证计划提交后主管可见、派工后目标操作员可见、送检后质检员可见、检验通过后仓储可见、入库后相关进度更新；保存目标账号/角色范围、重复消息和停机恢复证据。

**Gate:** 新增服务承担真实通知职责；消息可靠性检查通过。
**Rollback:** 配置只允许旧同步方式或新异步方式之一生效；已发布事件保留幂等记录。

## Task 4：核心生产基础查询缓存

**Files:** 新增 `training/cache/ProductionReferenceCache.java` 及配置；接入 MesPlannerSchedulingService、MesDispatchRecommendService 等反复读取基础资料的位置，修改对应资料保存后的失效逻辑，新增缓存测试。

**Interfaces:** 初始选择计划和派工重复读取的 BOM、工艺路线、工序及库位目录；缓存键带版本与数据范围，例如 `mes:training:v1:production-reference:{scope}:{type}:{id}:{version}`，这类基础资料 TTL 初始建议 300 秒。实时可用库存、人员/设备占用和执行确认结果不套用五分钟缓存；提交前重新核验主库。

- [x] 先写 `ProductionReferenceCacheTest`：首次查询加载数据库；第二次命中不重复查库；写成功后失效；回滚不发布新值；缓存不可用可回源；权限范围不串用；先观察失败。
- [x] 接入 Memcached，提交后失效并处理失效失败的重试；对缓存、主库、从库的关系做统一约定，避免回源到滞后从库后再次缓存旧值。
- [x] 记录计划/派工基础查询的命中、数据库查询次数与耗时对比；必要时再为只读进度摘要设计短时缓存，不能影响动作确认。

**Gate:** 可展示课件要求的完整读、写、缓存更新链路。
**Rollback:** 停用业务缓存后读取数据库，保留原 Redis 职责。

## Task 5：核心生产只读 RMI / SOAP 服务

**Files:** 新增上述 integration-contracts、integration-service；主工程新增 `training/integration/` 客户端适配；新增 `docs/training/integration-contracts.md`。

**Interfaces:** 拟定 RMI `InventoryQueryRemote.query(InventoryQueryRequest)` 返回库存查询 DTO；SOAP `GetWorkOrderTrace` 返回生产工单、报工与检验的只读进度/追溯结果。请求须携带可信身份与范围，不能相信前端自行声明的角色。

- [x] 先写 `InventoryRmiContractTest`、`OrderTraceSoapTest`：合法查询、无权限、记录不存在、无效参数、远端不可达；先观察失败。
- [x] 服务查询独立实训数据；优先接入计划/派工的库存参考读取，以及生产进度、报工/质检追溯的数据入口，保留外部 REST 契约。远程结果用于展示/预检；计划、派工和入库确认仍重新核验主库。
- [x] 分别启动独立 JVM，验证真正的跨进程 RMI 调用、WSDL 和 SOAP 请求/响应。
- [x] 执行超时/断连、数据范围和原业务回归，保存协议及调用证据。

**Gate:** 真实 MES 页面或业务入口使用远程查询，包含失败处理。
**Rollback:** 未启用实训 profile 时沿用原本地查询；切换时只有一条有效查询链路。

## Task 6：MySQL 主从与读写路由

**Files:** 新增 `backend/deploy/training/mysql/`、`training/datasource/`、`application-training.yaml`、主从初始化与验证脚本。

**Interfaces:** 默认主库；通过显式 `@ReadReplica` 声明历史生产记录、历史检验和历史库存流水等可容忍复制延迟的查询。当前可执行待办、写事务、授权校验、人员/设备占用、库存决策、方案确认和写后强一致读取固定主库。只读账号权限与读路由分别验证。

- [x] 先写 `ReadWriteRoutingTest`：只读标注走从库；写事务及嵌套读取走主库；事务结束正确清理上下文；异步执行不继承错误路由；先观察失败。
- [x] 在独立实训数据副本上配置主从复制，保留复制状态、备份与重建步骤。
- [x] 实际验证读写连接的 server_id、复制延迟、从库停止及恢复；明确延迟时的主库读取策略。

**Gate:** 同时证明主从复制和应用层路由；业务一致性回归通过。
**Rollback:** 数据源统一回主库；不把删除从库当作回退原开发库。

## Task 7：多实例状态与并发准备

**Files:** 改造 `ChatImageMemory`、`MesRuntimeStore`、`MesDashboardLiveTask` 和相关确认/锁逻辑；新增 `training/cluster/` 与共享存储配置。

- [x] 先写 `CrossInstanceStateTest`、`ConcurrentRuntimeUpdateTest`：A 实例上传后 B 可读取；两实例并发更新不覆盖彼此；同一方案并发确认只执行一次；调度不会按副本数量重复；先观察失败。
- [x] 图片文件采用共享存储，元信息及到期控制共享；Redis 运行状态改为带版本的原子更新或同等可验证的并发控制。
- [x] 拆分演示模拟任务与真实业务任务；实训验收关闭随机模拟数据，必要的后台任务采用单执行者控制。
- [x] 多 Agent 独立运行时暂保持单实例；逐项核对经 MES 多实例转发时的登录、图片和确认行为。

**Gate:** 在直接访问两个不同端口时通过同一组跨实例用例。
**Rollback:** 保持单 MES 实例；保留共享数据及迁移版本，不能把并发冲突静默当成功。

## Task 8：可重复的容器与服务器部署

**Files:** 新增 `backend/deploy/training/compose.yaml`、各组件构建文件、`.env.example` 和 `tools/training/build.ps1`、部署文档。

- [x] 构建顺序固定为契约、主后端、独立服务、前端；处理本机绝对路径和后端读取前端图片的目录依赖。
- [x] 先验证一个 MES 实例，再启动两个；应用在容器网络中通过服务名连接，保留原持久化数据与密钥配置边界。
- [x] 核心实训、现有 AI、人脸/视觉、图谱使用可选启动组，不要求所有重型服务同时启动。
- [x] 将助手依赖中的固定主后端、Agent、对话网关地址提取为带原开发默认值的配置；为实训环境设置独立数据库读账号、数据目录及 Dify 下游绑定。逐项验证 MES、助手与图谱读取的是同一套实训数据，保留原环境入口与应用绑定。
- [x] 在干净环境及最终服务器/虚拟机分别验证启动、健康、初始化、重启和恢复。记录实际地址与资源，不事先宣称已完成云部署。

**Gate:** 从源码和配置模板可重复部署；核心业务与新助手入口可访问。
**Rollback:** 回到上一套镜像和配置；数据库按有记录的兼容迁移策略处理，不自动清卷。

## Task 9：Nginx 负载均衡

**Files:** 新增 `backend/deploy/training/nginx/` 的轮询、最少连接和 IP 哈希配置；新增 `tools/training/test-load-balancing.*` 及 JMeter 场景。

- [x] 先写多客户端验收用例：可识别响应实例；登录在实例间切换仍有效；长连接正常；节点故障后行为符合配置；先观察未配置状态下的失败。
- [x] 配置两套后端与三种算法，使用明确的实训实例标识验证请求分布。IP 哈希使用不同真实客户端来源，不依赖伪造请求头证明。
- [x] 处理助手流式响应、WebSocket 升级、超时和缓冲；压测以可重复业务查询为主，不自动触发付费模型。
- [x] 保存相同业务数据和负载下的单实例/多实例对比，不预设提升百分比。

**Gate:** 三种算法、跨实例登录和节点故障用例都有实测证据。
**Rollback:** Nginx 指向上一套单实例 upstream。

## Task 10：五类角色工作台、大屏实时联动与浏览器优化

**Files:** 新增 `training/dashboard/` 推送端；修改五类角色工作台的数据接入、`useRoleWorkbenchDashboard.js`、`useGlobalBusinessMonitor.js`、`useManagerDashboard.js`、`BoardView.vue` 及 Nginx 配置。

**Interfaces:** 拟用 `production.changed` / `dashboard.changed` 事件携带事件编号、变更范围和版本；服务端按账号/角色过滤，客户端刷新自己的已授权数据。断线重连重新获取有效待办和进度，不仅依赖曾经收到的通知。通知服务的共享消费队列与每个推送节点的广播订阅分开。事件触发的强一致刷新走主库或进行版本校验，避免从库延迟造成画面倒退。

- [x] 先写 `DashboardPushTest` 与浏览器用例：未登录不可订阅；两节点上五类角色收到各自授权的待办/进度更新；回滚不广播；断线重连和轮询回退有效；先观察失败。
- [x] 依次接入计划提交、主管派工、操作员报工/送检、质检结论和仓储入库的提交后事件；优先更新各角色待办与进度，再汇总大屏。保留现有布局、图表和三维车间。
- [x] 配置页面/响应压缩、静态缓存和必要的异步加载；记录传输体积、首屏与更新延迟。

**Gate:** 操作真实业务后大屏更新；展示期间关闭随机模拟数据；权限和重连回归通过。
**Rollback:** 前端恢复现有轮询，保留原 REST 数据入口。

## Task 11：POI 与组件复用验收

**Files:** 新增 `training/export/QualityExcelExporter.java` 和导出接口；修改现有质检页面/API；新增 `QualityExcelExportTest`。

- [x] 先写导出测试：列头、数量、日期与数据库记录一致；用户只能导出授权范围；空结果可打开；非法条件拒绝；先观察失败。
- [x] 用 POI 实现包含生产工单、批次和检验版本关联的真实质检记录 XLSX 导出，接入现有页面。保留 Jackson JSON 使用与 Log4j2 日志证据。
- [x] 整理实际复用位置；额外组件选做按成员分工记录，不能仅列 Maven 依赖。

**Gate:** 导出的工作簿可解析、可打开且与业务数据一致；组件复用有代码和操作证据。
**Rollback:** 隐藏新增导出入口，不影响现有质检动作。

## Task 12：运维、故障演练与总验收

**Files:** 新增 `training/observability/` 健康和指标配置、`tools/training/` 演练脚本及 `docs/training/acceptance.md`。

- [x] 在有访问控制的前提下提供健康、JVM、线程、连接池、请求耗时、错误率及缓存/消息状态；不公开敏感配置。
- [x] 验证停掉一个 MES 节点、MQ 暂停、缓存失联、从库延迟/停止等场景，记录发现、诊断、恢复和数据一致性结果。
- [x] 选择实测瓶颈优化，保存相同环境和负载的前后对比。
- [x] 运行五角色生产闭环、并发派工、重复报工/入库、复检版本、权限及新助手确认回归，整理架构图、部署步骤、组件复用和课件要求对照。

**Gate:** 每个必做项都有真实功能、部署说明、验证结果和演示步骤；未完成项明确列出，不以容器已启动代替验收。

## Task 13：Neo4j 选做收尾

**Files:** 复用现有 `backend/assistant/`、GraphExportService 和图谱界面，不新增第二套图谱工程。

- [x] 固定计划→工单→派工→报工→检验→入库追溯样例（保留上游订单关联），对照 MySQL 与图谱结果。
- [x] 按已有 GraphExportService 补齐确有持久化来源的核心关联，验证数据导入、更新、混合查询和授权范围；若接 MQ 增量同步，增加重复事件和旧版本事件检查。
- [x] 保留图谱重建步骤和数据来源记录，不替代核心写业务数据库。

**Gate:** 达到课件选做要求，并能复现查询和更新。

## 阶段完成规则

每项先用能够证明目标行为的失败用例，再实现并跑相关回归；涉及真实外部组件时同时做集成验证。用户于 2026-11-30 授权连续完成任务 2～13，任务 0/1 的验收保留。现在所有任务均已实现并通过真实验收；一次独立终审后的八项兼容性/并发修复完成，主工程 970 项、前端 454 项及最终角色/助手/图谱验收见 docs/training/acceptance.md。实际部署为 Docker Desktop Linux VM，原运行环境不切换。
