# SDD ledger — plan: planning/15-stage2-dify-access-plan.md

Ruling: 用户已明确批准第二阶段与技术分工，直接实施，不重新申请计划批准。
Ruling: 保留当前 codex/assistant-v2-foundation 分支和未提交第一阶段内容；737 个原跟踪/第一阶段文件记录哈希，限制改动范围。
Ruling: 本阶段 Java 是接入层，不新建专家编排；基础登记使用有界单实例存储，显式不承诺持久恢复。Python 知识服务仍是下一阶段。
Pre-flight: 请求字段 question/history、最终输出 answer、run/status/delta/result/done 事件须由 Java、前端、Dify 文档共同遵守；原协议保持兼容。

Task 1: complete — 先运行新客户端/请求测试确认类缺失，再实现。独立知识开关、默认关闭、SSE 分帧/限长、输入过滤、HTTP 错误和截断均验证。

Task 2: complete — 先运行运行登记/门面/桥接测试确认缺失，再实现用户鉴权、有限内存登记、状态/取消端点与原入口分支。42 项定向测试通过。

Task 3: code complete; live integration pending — NDJSON 测试先因模块缺失失败，后 5 项通过；两聊天入口兼容、停止等待与发送会话绑定完成；前端构建通过。用户确认未部署 Dify，故交付实际节点搭建说明和配置清单，不伪造已导出的可运行 DSL，不安装或开启外部服务。

Review findings resolved: 独立审阅指出取消重复 stop、缺省 sessionId 导致相同 requestId 无法命中缓存。两者均通过失败测试复现后修复：共享 atomic stop-once，缺省 sessionId 使用 requestId。

Additional verification: 实测 OkHttp 的 retryOnConnectionFailure(false) 仍在 503/Retry-After:0 时重放 POST。失败测试确认请求数为 2；改为 one-shot RequestBody 后单次请求验证通过。补充真实 ConfigData profile 模板加载与开启模块 Bean 装配验证。

Final tests: mvn -o -f backend/pom.xml -Pquality test — 134 tests, 0 failures/errors/skipped；node --test frontend/src/utils/assistantStream.test.js — 5 passed；npm.cmd --prefix frontend run build — success。quality 不含真实数据库/服务集成测试，构建有既有动态导入提示。

Final files: 737 个基线文件中 16 个预期文件变更，16 个新增文件；无非预期变更，链接/新增空白检查通过。默认 enabled=false、七角色仍禁用。未提交、未推送、未填写密钥。

## 2026-11-08 真实 Dify 接入检查

Ruling: 用户授权继续原规划并在本地填写应用 API Key。保持当前 codex 分支，不搬动目录、不启动整个 MES，先以隔离测试验证已发布应用 API；避免启动定时任务触碰原业务数据。凭据只读取 Git 忽略文件并传入子进程环境。

新增 DifyLiveIntegrationTest（默认禁用）和 Test-DifyLive.ps1（显式运行）。真实控制器、门面、客户端、JWT 连接真实 Dify/DeepSeek，登录会话存储为测试替身，不称为浏览器端到端验收。

默认门禁检查：5 项全部跳过。显式真实检查：5 项通过，0 失败/错误/跳过；覆盖问答、重放、NDJSON、跨用户查询/取消拒绝、匿名拒绝、本地取消和错误密钥。无生产 Java/前端代码改动，无 MES 数据库访问，无新助手开关变更。完整 MES 启用后浏览器验收仍待完成。

本轮回归：mvn -o -f backend/pom.xml -Pquality test — 134 项通过；Node 流解析 — 5 项通过。独立只读审阅未发现需修复问题。检查真实联调日志与对应 Surefire 报告不含实际应用密钥；`.env.local` 的 Git 忽略已确认。验证记录：stage2-live-integration.json，保留未完成浏览器端到端的明确标志。
