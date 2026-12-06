# MES 真实流式输出改造与验收

本轮保持 Vue 白色界面、既有业务接口、订单确认流程、Dify 编排和 Python 知识服务。没有引入 LangGraph，也没有截取最终回答做打字机效果。修改已加载到本地独立助手服务；无需新 API Key。

## 实际链路

Vue fetch POST → Vite 透明代理 → Java WorkbenchGateway18083 → Dify 原生流式工作流。Dify `response_llm` 的 `text_chunk` 直接进入消息增量；Java18082 记录真实 Agent/工具生命周期，由网关约250ms采集并逐事件发送。网络或依赖变慢会增加观察延迟，这不是硬实时保证。任务规划/工具进度先显示，模型在取得核验依据后生成回答。

## 文件

|文件（仓库相对路径）|修改|
|---|---|
|backend/src/main/java/com/upc/computer/assistant/v2/runtime/TaskEventStream.java|typed事件模型、SSE序号与身份、生命周期转换、心跳|
|backend/src/main/java/com/upc/computer/assistant/v2/runtime/WorkbenchGatewayServer.java|Accept协商、逐帧flush、10秒心跳、局部文字GET恢复、保留NDJSON|
|backend/src/main/java/com/upc/computer/assistant/v2/runtime/NaturalLanguageRuntime.java|实际调用开始时分配toolCallId，同次调用结束沿用|
|frontend/src/utils/taskEventStream.js|UTF8/CRLF解析、事件配对/顺序/会话验证、重复过滤、45秒空闲超时、取消|
|frontend/src/api/agentWorkbench.js|请求SSE、旧服务回退、鉴权错误与取消处理|
|frontend/src/utils/agentWorkbench.js|会话绑定、保留工具标识、部分文字与终止状态恢复|
|frontend/src/utils/agentInspector.js|用真实调用ID合并步骤，同名工具不相互覆盖|
|frontend/src/utils/workbenchRouting.js|普通问候/能力介绍直接进入协调流，写意图继续原有下单链路|
|frontend/src/views/chat/AgentWorkbenchView.vue|切会话停止当前请求、底部跟随、恢复状态保存、区分取消与失败|
|frontend/tests/workbench-sse.browser.py|真实服务浏览器验收及截图、事件时间采样|

相关测试：TaskEventStreamTest.java、WorkbenchGatewayServerTest.java、taskEventStream.test.js、agentWorkbench.test.js（API）、agentInspector.test.js、AgentWorkbenchView.test.js。

## 协议

`POST /api/assistant-workbench/runs/stream`，请求参数与权限保持原状。`Accept: text/event-stream` 返回 SSE；旧客户端仍可使用 `application/x-ndjson`。响应 `Cache-Control: no-store`、`X-Accel-Buffering: no`，每帧立即flush。

```text
id: <独立事件UUID>
event: message_delta
data: {"event_id":"…","task_id":"…","conversation_id":"…","sequence":12,"timestamp":"…","type":"message_delta","agent_id":"SUP","tool_call_id":null,"payload":{"text":"实际文字片段","legacy":{"type":"delta","text":"实际文字片段","runId":"…","seq":2}}}

```

sequence在单次任务内递增；task_id是运行ID；Agent子任务ID保留在投影里；tool_call_id关联同一工具的开始/完成/失败。payload中的legacy只承载已授权、已脱敏的原有投影，方便复用既有渲染器；前端校验其类型必须与外层一致。

实际使用 task_started/planned/completed/failed/cancelled、agent_started/progress/completed/failed、tool_started/completed/failed、message_started/delta/completed、heartbeat。approval_required和stream_error作为schema预留；原有订单确认仍用原接口，不凭空生成审批事件。传输中断由客户端明确标记；连接已经断开时无法保证再发送错误事件。

## 前端与恢复

- 文字直接追加进当前消息并沿用安全Markdown渲染；业务表格是核验后的真实结构化快照，不模拟逐字出现。终态确认前不会把message_completed单独视为任务成功。
- 右侧沿用实际任务/工具事件，正在执行时自动展开、完成时自动收起；未调用Agent保持未调用。没有展示隐藏推理或生成假进度。
- 会话切换会取消正在等待的任务；迟到事件仍绑定原消息且不能复活取消状态。新任务等待前次取消处理结束，避免全局控制器竞态。
- 用户向上阅读时不强制滚到底部；发送新问题后恢复跟随。复制、表格、历史和原下单逻辑保留。
- 网络中断保留部分文字；45秒没有任何传输数据时退出等待。`GET /runs/{id}`读取同一用户任务的当前状态/部分文字/最终结果，恢复后保存历史。不会自动重试任务或重放业务写操作。
- 鉴权失败仅清除产生该请求的当前登录；不会清除后来新登录的用户。

## 验证结果

前端164项单元/组件测试全部通过；生产构建成功，仍有原有第三方pure注解及动态导入提示。Java运行时/订单边界共162项，159通过、3跳过、0失败/错误；3项跳过是未启用MES_ORDER_DB_TEST的订单真实数据库集成测试，未用真实订单写入做验收。独立runtime和gateway编译成功。并行状态隔离、同名工具交错、SQL工具超时失败（保留原toolCallId且不泄露异常详情）、SSE任务超时、断流、授权和旧NDJSON均有受控测试；生产数据没有用Mock替换。

真实 Chromium1440×1000、1920×1080；原 MES + Dify + 知识库：

|场景|结果|
|---|---|
|问候/能力介绍|32个真实文字增量，4个生成中的可见正文状态，未调用业务Agent|
|库存|21条真实记录全部在库存表显示；1次工具开始/结束，7个正文增量|
|订单澄清|真实协调回答询问订单，无虚构业务调用|
|订单100交付|ORDER、SUPPLY、PRODUCTION；4次工具开始/结束；返回INSUFFICIENT_EVIDENCE，35个正文增量|
|LCD/Mura知识|QUALITY检索；graph_assisted，知识与图谱均MATCHES，4条匹配；207个模型增量，22个生成中的正文状态；保留实际资料引用|
|生成中停止|服务端CANCELLED；保留2字符部分输出，无持续加载|
|生成中切会话|服务端CANCELLED；新会话无串入消息，原任务部分输出19字符|
|主动断开流|明确中断提示、取消原任务；服务端CANCELLED，无自动重发|

浏览器无未捕获页面异常。逐帧内容与接收时刻、结构化报告、完成与执行中截图保存在 `docs/ui-verification/dual-stream/`。第一轮库存行数断言误统计到折叠执行记录表格；修正为库存表本身后核实21/21，并非删减数据。

另已运行auth-expiry.browser.py：fetch401、HTTP200/business401、重新登录返回助手及历史保留均通过。当前服务已加载改造，直接刷新页面，无需重新配置API或Dify。

## 明确边界

1. 当前Dify图仍按原业务依赖顺序执行。本轮验证并发事件隔离，没有把生产图改为并行；并行测试使用受控事件。
2. 目前是经过实际生命周期日志的约250ms观察转发，不是运行时直接push；原始事件与时间保留，短工具也不会凭空补步骤。
3. 不支持Last-Event-ID持久事件回放/恢复同一条模型输出流。GET恢复适用于网关仍保留的任务；运行详情通常保留10分钟，网关重启后不能恢复该运行的部分文字。已有安全会话上下文持久化不受影响。
4. 原有下单草稿、确认提交仍走受保护业务HTTP接口。没有为其合成流式字块，也没有新增审批或自动提交行为。
5. 字数少的库存引导语在很短时间内完成是正常模型行为，不人为减速；阶段等待时间取决于真实Dify、业务和知识服务。
6. 本轮未修改模型提示词、Dify应用或数据库；只重启18082/18083，8088和5173的原进程保持不变。
