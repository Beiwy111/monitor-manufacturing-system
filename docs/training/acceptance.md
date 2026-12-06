# MES 实训总验收（2026-11-30）

本轮按照已批准方案连续执行任务 2～13，保留任务 0/1 的既有验收。五段核心业务仍是计划、主管派工、操作员生产、质检和人工仓储入库。`backend`、`frontend`、`sql` 的目录归属不变，旧 Spring AI 助手不恢复。

本页是验收和演示入口；详细执行过程见 [执行记录](2026-11-30-platform-execution.md)，配置与重建见 [部署说明](../../backend/deploy/training/README.md)。实际结果以项目外证据为准，不把安装依赖或启动容器算作业务完成。

## 最终结果

任务 0～13 的实现和实际验收已完成。主工程综合检查 **970 项：956 通过、14 条件跳过，0 失败/错误**；前端 **454 项全部通过并构建成功**；共享契约 **5 项**、通知服务 **9 项**、独立查询 **6 项**通过；既有 Python 图谱检查 **30 项**、构建包一致性回归 **2 项**通过。公开构建脚本最后一次复跑的日志为 `checks/final-public-build.log` / `build-main-tests.log`，总体门禁汇总为 `checks/final-acceptance.json`。

跳过项保留 live 服务、外部模型/视觉及平台条件，不记为通过。默认原数据库配置的 `ComputerApplicationTests` 不运行；改用隔离的真实 Tomcat、两个 Docker MES 节点与原生页面启动验收，避免自动连接或迁移原开发库。

最终五角色原生页面 **12 个阶段、0 页面异常**，唯一人工入库 10 台。新增失败/复检真实回归中，不合格与复检不通过不产生库存；后来 9 台抽检样本全部合格，按原规则放行送检批次 10 台，仍只有一笔入库。没有为验收修改批次/抽检规则。

最终多 Agent 助手普通回答、库存查询、待确认方案 **3 场景通过**。**35 条库存**的编号、物料和三项数量逐项匹配 SQL；发布计划只生成 PENDING 卡片，正常 API 创建的计划 `PP202611030` 保持 DRAFT，未点击确认。真实 AI 行动提醒的 `HIGH`、`AI_GLOBAL_ACTION` 和跳转路径也与原通知契约一致。对应 `checks/final-reviewed-assistant/`、`final-assistant-proof.json`、`final-assistant-notification-contract.json`。

原库 **69 张表的结构和全部记录**、原 Redis 业务态再次精确核对不变，见 `checks/original-preservation.json`。这证明的是本轮原环境保全；实训数据与单据有明确的验收新增。

## 运行位置与数据边界

- 统一实训入口：`http://127.0.0.1:28090`。这是 Docker Desktop 的 Linux 虚拟机部署，未部署公网云主机。
- Compose 项目 `mes-training-20261130`，独立主从数据库、Redis、消息队列、缓存、数据卷和助手应用。原业务端口、原库和原助手配置不切换。
- 私有构建、数据副本和验收文件：`D:\soft\idea\computer-training-backup\all-tasks-20261130-115612`，简称“执行目录”。忽略文件 `tmp/all-training-stage.txt` 保存这个路径。
- 副本最初导入时，69 张原表全部行的独立哈希相等，8 个保护触发器保留。后续业务样本、停机演练、迁移均只发生在实训环境。
- 原数据库结构/全部行与原 Redis 运行态在本轮结束前进行只读精确复核，见执行目录 `checks/original-preservation.json`。原始备份不修改、不删除。

## 实际架构

```mermaid
flowchart LR
  Browser[五角色页面与实时大屏] --> Nginx[Nginx 统一入口 28090]
  Nginx --> A[MES A / 内置 Tomcat]
  Nginx --> B[MES B / 内置 Tomcat]
  A --> Primary[(MySQL 主库 / 业务事务与 outbox)]
  B --> Primary
  Primary --> Replica[(MySQL GTID 从库 / 授权历史查询)]
  A --> Replica
  B --> Replica
  A --> Redis[(共享登录与运行态 / Redis)]
  B --> Redis
  A --> Cache[Memcached / BOM与工艺参考]
  B --> Cache
  Primary --> Publisher[事务提交后的 outbox 发布任务]
  Publisher --> MQ[RabbitMQ]
  MQ --> Notification[独立通知服务 / 幂等收件箱]
  MQ --> A
  MQ --> B
  A --> Integration[独立查询服务 / RMI库存与SOAP追溯]
  B --> Integration
  Integration --> Primary
  Nginx --> Gateway[独立实训助手网关]
  Gateway --> Runtime[多Agent运行服务 / 新Dify应用]
  Runtime --> Primary
  A --> Graph[(Neo4j / 只读维护快照)]
  B --> Graph
```

主业务继续拥有计划、派工、质检与库存写事务。拆出的通知和查询服务各自承担真实职责；没有为了微服务把一个入库事务拆成跨服务双写。Neo4j 用于关系追溯，SQL 仍是业务事实来源。

## 任务与验收证据

证据路径相对于执行目录。单元测试之外，下列真实组件、HTTP 和原生页面检查已分别执行。

| 任务 | 交付与验证 | 主要证据 |
|---|---|---|
| 0、1 核心基线与可靠性 | 既有方案版本、资源互斥、幂等、历史来源、持久待办和旧入口边界保留；本轮再跑分布式链路和原生角色页面 | [既有收尾](2026-11-29-core-gates-completion.md)、`checks/task12-role-pages/roles.json` |
| 2 日志与 Tomcat | Log4j2 替换冲突绑定；真实请求与异常、异步 traceId、脱敏及滚动上限验证 | `checks/task2-*`、源 `RequestTraceFilter` / `log4j2-spring.xml` |
| 3 RabbitMQ 与通知服务 | 六交接事件、事务 outbox、消费提交后 ACK、有限重试/死信/重放；实际断线、重启与重复消息 5 场景；角色和账号隔离 | `checks/task3-live-chain.json`、`task3-scopes.json`、`task12-broker-faults.json` |
| 4 Memcached | BOM、工艺、工序、静态库位目录命中；版本失效、回滚不泄漏、失联回源/恢复 4 场景。库存和占用确认不使用缓存 | `checks/task4-live.json`、`task12-cache-faults.json` |
| 5 RMI / SOAP | 独立 JVM、只读账号、真实库存/报工/检验/入库与 SQL 核对；WSDL、签名和本人范围；停止后有界失败/恢复 | `checks/task5-live.json`、`task12-integration-faults.json` |
| 6 主从与读写分离 | 主库 101/从库 102；授权历史接口用从库，GTID 落后/停止回主库，恢复回从库；数据库拒绝只读账号写入 | `checks/task6-replication.json`、`task12-replica-faults.json` |
| 7 分布式状态 | 两节点共享会话/图片；持久版本冲突重试不丢更新；调度只有一个领导者；同一真实助手方案并发确认只执行一次 | `checks/task7-live.json`、`task7-core-chain.json` |
| 8 独立服务与 Linux VM 部署 | 两业务节点、查询/通知/实训助手独立容器；固定镜像摘要；镜像无本机私密 profile/生成密钥；克隆 8 个 Dify 应用且 31 条原记录不变 | `checks/task8-images.json`、`checks/build-*`、`assistant-bindings.private.json`（私有） |
| 9 Nginx | 轮询、最少连接、真实不同 /24 来源 IP；节点停止后原登录继续，恢复加入；完整业务链 81 请求；JMeter 1/5/10 并发六轮 | `checks/task9-nginx.json`、`task9-lb-core-chain.json`、性能目录 |
| 10 实时工作台/大屏 | 提交后广播，五角色授权刷新主库；两节点 21 事件一致；回滚不推送，退出撤销；实际重连与轮询回退，页面无脚本异常 | `checks/task10-realtime.json`、`task10-browser.json`、`task12-frontend-delivery.json` |
| 11 POI 与复用 | 真实 XLSX 三张表；11 检测项、8 历史的编号/数量/日期与 SQL 相等；角色、非法编号、空表和原生下载通过 | `checks/task11-export.json`、`task11-native-download.xlsx` |
| 12 监控、故障与优化 | 管理员指标；MQ 5、缓存 4、主从 4、集成服务 2 场景在审阅修复后再跑；最终 12 个角色操作阶段、唯一入库 10；质检瓶颈前后相同数据/负载比较 | `checks/task12-operations.json`、`review-final-*-faults.json`、`task12-performance-comparison.json`、`final-role-pages/` |
| 13 图谱选做 | 7 场景通过：同一来源从 12 节点/11 关系更新为 23/33；SQL 全部来源/属性核对，权限、实际停机不影响生产、原生 NVL 展示；最终页面再验收 | `checks/task13-graph.json`、`task13-*-export.json`、`task13-hybrid-result.json`、`final-reviewed-graph.log` |

原生五角色验收使用同一条八工序生产链。重复报工请求不会重复累计，检验通过仍需要仓储人工选位确认，唯一入库流水为 10。页面验收曾发现接单后另一个节点返回旧快照，现用主库持久版本验证缓存，并在写操作后要求新鲜读取；保留失败证据并恢复同一夹具验收，没有换一条样本掩盖问题。

## 性能结论及其限制

先测当前版本、定位质检列表 N+1 查询，再只优化列表批量数量读取与同次请求内物料/工单复用。前后 21 条完整质检 JSON 相等，12 张业务表的哈希保持不变。

JMeter 使用同一 Docker VM、11 类只读接口、1/5/10 并发，每轮 10 秒、100 毫秒思考时间；测量期间不进行构建、故障或业务写入。12 轮均无错误。

| 10 并发 | 优化前 | 优化后 |
|---|---:|---:|
| 质检列表 p95，单节点 | 447 ms | 40 ms |
| 质检列表 p95，双节点轮询 | 260 ms | 67 ms |
| 混合接口 p95，单节点 | 141 ms | 46 ms |
| 混合接口 p95，双节点轮询 | 153 ms | 49 ms |
| 混合吞吐，单节点 | 60.60 请求/秒 | 69.30 请求/秒 |
| 混合吞吐，双节点轮询 | 60.00 请求/秒 | 67.19 请求/秒 |

这些是短时本机基线，不代表生产容量、跨地域云网络表现或所有接口都会同比提速。前端传输压缩/缓存头及单次浏览器首屏采样另存 `task12-frontend-delivery.json`，不与后端吞吐混为一个指标。

入口 JS 实测原始传输 709,449 字节、gzip 273,468 字节；版本资源 immutable、入口 HTML no-cache。已登录浏览器的大屏导航样本 FCP 524 ms，浏览器缓存可能已预热，不作为冷启动或公网体验结论。

## 独立审阅与修复

完成了一次新上下文只读终审，没有委派实现或第二轮审阅。原审阅为 0 Critical、7 Important、1 Minor。最后一项涉及现有助手通知的优先级、业务类型和真实单据编号，影响分类、链接与去重，因此按用户要求保留助手契约，将它重定为 Important 一并修复；**没有遗留的阻断项或延期小问题**。

| 问题 | 已观察失败的回归与最终修复 |
|---|---|
| 工艺维护遗漏缓存失效 | 五个原生入口没有调用版本变更，回归先失败；现保存路线/工序、排序、停用均纳入同一事务，跨节点预热后实际更新通过 |
| 快照分开发布及返回 null | 并发发布/失效实际返回空值，现内容、版本、时间作为一个不可变条目发布；150 万次并发读回归通过 |
| GTID 请求间串用判定 | 120 万次并发探针中实际产生错误结果；现返回每次请求的局部结果，共享值仅作运行观察 |
| 旧派工通知恢复丢失 | 新通知分支提前返回，空远程收件箱时恢复测试失败；现始终按真实接收人重建仍待接的持久派工，用真实派工号去重 |
| 中文账号被新服务拒绝 | 合法中文身份的签名/收件箱测试先失败；共用 UTF-8 账号契约，保留原字符串、长度/控制字符与签名检查；真实中文主管 RMI/SOAP 和定向中文质检账号收件箱通过 |
| 不合格/复检无跨节点推送 | 失败/转复检/复检失败的事件测试先失败；现提交后发送质检变更，主管与质检在两节点均收到；仓储仅在合格路径放行 |
| 图谱发布 5,000 与读取 1,001 不一致 | 600 份报工、1,200 条关系的合法来源被截断；现导出/读取遵守 schema-v1 的 5,000 上限，越界明确返回 413，正文读取 8 MB/3 秒有界 |
| 通知字段丢失 | HIGH、业务类型和真实 REMIND 派工号回归先失败；新列保存白名单元数据，历史仅从消费摘要一致的事件原文恢复，原字段不覆盖 |

修复还有两处由真实环境验收发现的构建/迁移问题：MySQL 字段探测的 shell 参数传递已修正，迁移连续两次幂等成功，213 条已有收件箱和去重记录的原字段保持不变；重复打包可能复用旧的处理后 JAR，现强制创建新 JAR，并核对三种运行包中全部 **10 个共享契约类**都与当前构建一致。旧 ASCII 校验字节码导致的真实 RMI 401、所有失败断言与恢复记录均保留。

最终定向回归 18 项通过，真实容器边界回归 6 场景通过，随后完成 970 项综合检查及受影响的四组故障演练。证据见 `checks/review-*-red.log`、`review-batch-green.log`、`review-native-regressions.json`、`review-notification-migration.json`、`task8-contract-artifacts.json` 与 `review/review-result.json`。

技术依据：[JDK 17 流式响应处理](https://docs.oracle.com/en/java/javase/17/docs/api/java.net.http/java/net/http/HttpResponse.BodyHandlers.html#ofInputStream())、[Maven JAR 强制重建参数](https://maven.apache.org/plugins/maven-jar-plugin/jar-mojo.html#forceCreation)。流式返回后正文可能尚未完整到达，因此单独限制读取；JAR 后处理后不能仅凭源码未变判断产物仍有效。

## 组件复用与文件定位

| 组件/已有资产 | 本次实际用途与位置 |
|---|---|
| 内置 Tomcat | 两个 Spring Boot MES 节点的 HTTP 与异步响应，无额外 Tomcat 工程 |
| Jackson | 既有 REST、事件信封、签名 DTO、指标与图谱快照 JSON |
| Log4j2 | `backend/src/main/resources/log4j2-spring.xml` 与 `training/observability` |
| Apache POI | `training/export/QualityExcelExporter`，三表 XLSX；复用 `QualityReportPanel.vue` / `api/qualityReportExport.js` |
| RabbitMQ Java 客户端/Spring AMQP | 事务 outbox、独立通知消费与各节点的实时广播 |
| JDBC / MyBatis / HikariCP | 原事务与固定参数 SQL、显式只读路由、独立服务权限及池指标 |
| Vue / Element Plus / ECharts / 原三维车间 | 保留原页面布局；在现有工作台和大屏更新授权数据 |
| 现有助手运行态与确认服务 | 新增共享文件/持久版本并发支持，普通对话、SQL 实数查询与待确认方案回归 |
| GraphExportService / BusinessGraphStore / Neo4j NVL | 扩展既有来源导出和不可变代次发布；主管工单页复用官方 NVL 画布，不新建第二套图谱工程 |

核心实现按职责放在 `backend/src/main/java/com/upc/computer/training/`；独立服务在 `backend/services/`；SQL 迁移在 `sql/training/`；镜像/Nginx/主从配置在 `backend/deploy/training/`；验收脚本在 `tools/training/`；JMeter 在 `tools/performance/jmeter/`。

## 演示与复现

1. 启动已有实训环境，访问 28090。按计划员→主管→操作员→质检员→仓储人员登录，展示原来的页面与人工确认；不要对原开发数据库运行夹具工具。
2. 管理员携带登录令牌请求 `/api/training/operations`，观察请求、JVM、线程、池、缓存、outbox、消息/死信与主从状态；响应不含口令和模型密钥。
3. 在计划向导看远程库存参考，在工单详情看 SOAP 追溯；停止独立查询服务时界面可提示失败，核心确认仍核对主库。
4. 质检页面选择已保存记录，点“导出所选记录”，打开三张表核对工单、批次、版本与数量。
5. 主管“生产工单”页面点击“关系追溯”，看图谱与来源明细。图谱只读且是维护快照；来源改变时返回 409，维护或停机时返回 503，核心生产仍可继续。
6. 对故障、并发和性能采用已有脚本复现。会产生数据的脚本只接受受限实训配置；生成的测试单据和审计保留，不清除业务数据来凑对比。

重建顺序、端口、图谱维护和回退命令见部署说明。当前未向公网发布，也没有把原环境切换成新架构。停用实训环境只停止此 Compose 项目，保留卷和项目外备份；不能使用全局 Docker 清理或带 `-v` 的销毁命令。

## 实施裁定与限制

- 保留已有未提交工作区，用外部源码快照和构建输出隔离；不自动提交、重置或移动主目录。如果后续要合并，先审阅实际工作区差异。
- 既有批准方案作为实施依据，连续执行，不重复要求用户批准设计；每阶段以真实检查关闭。
- 云化验收采用实际可用的 Docker Linux VM；公网域名、TLS、云主机和跨机容灾属于后续生产部署，不虚报完成。
- MySQL 导入只转换副本文件中不兼容的可执行注释/终止符，原始备份不变；保留触发器并用全部行哈希核对，转换错误会破坏副本，因此不跳过核对。
- 质量 profile 会排除部分 `IntegrationTest`，综合门禁显式覆盖离线集成测试，保留 live/平台条件跳过；跳过不记为通过。
- Memcached 只用于参考资料，事务脏上下文与确认操作回主库；误扩大范围会造成库存决策过期，因此不缓存实时库存/占用。
- 入库来源沿用已存在的 `ITQI + 质检主键` 唯一编号契约，并核对工单、物料、批次和流水类型；没有这个明确来源的历史流水只保留工单关联和缺失诊断，不从备注/相同数量推断。
- 图谱采用维护时发布不可变代次，未接入 MQ 增量同步，因此不宣称实时图谱，也不需要制造重复/旧 MQ 事件来验收不存在的同步链。
- 本轮没有提交 Git；项目外快照、配置、证据和数据卷仍是恢复依据，必须保留。最终评审使用这些快照与当前源码实际差异，而非空的提交区间。

审阅没有打开私密凭据与原库全量内容，数据保全由独立哈希证据和执行者最后的只读复核承担；审阅没有再运行会写数据的故障夹具，执行者已经复跑受影响场景。这两个判断的代价是依赖证据的真实性，因此原始失败、成功日志和数据保全摘要均保留，最终不删除项目外目录。

中文账号验收保留了原有操作员固定车间的绑定要求，未为了创建测试账号绕过派工规则。真实生产使用原绑定人员；中文账号的通知、签名和远程查询另有独立真实协议验证。最终没有自动提交、合并或推送 Git。
