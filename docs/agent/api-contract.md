# API协议

## 已有主链路
- POST /assistant-workbench/runs/stream：text、sessionId、requestId、可选previousRunId；Bearer MES登录凭证，实时NDJSON（非伪造字符动画）。
- GET /assistant-workbench/runs/{id}；POST .../{id}/cancel：同用户会话授权校验。
- POST /stage5/natural/runs：内部BOOTSTRAP密钥；query、ownerUserId、previousRunRef。
- POST /stage5/runs/{id}/plan：内部SUP角色密钥；action/intents/orderPk/orderNo/keyword/period/question，仅固定字段，无SQL。
- /tasks/{role}/begin、/research、/complete：角色密钥和当前任务校验，结果写入助手内存，不写MES业务数据。

## 本轮知识服务
POST /internal/knowledge/query：{query,top_k:1..8,mode:vector|hybrid|graph_assisted}。使用现有服务密钥，仅公共研究域；graph_assisted现在使用BM25+向量召回后关联Neo4j。响应有release_id、hits、retrieval_method、graph_paths、limitations；保留旧协议字段。
POST /internal/knowledge/documents/parse：{filename,content_base64}。相同服务鉴权，输入≤4MiB，展开ZIP≤20MiB；支持PDF/DOCX/MD/TXT/HTML/XLSX/CSV。返回filename/version/sections(location,text)/review_status=DRAFT/persisted=false/warnings。不写知识库，不执行宏/公式/脚本，不联网拉取引用；扫描PDF没有OCR则422。此接口尚未代理到聊天附件上传，不能视为端到端文件问答已完成。
GET /internal/knowledge/evidence/{release}/{chunk}：保留现有版本、撤回校验。

## 事件兼容
原有runId/seq/taskId/agentId/kind/status/at继续有效；运行时workflow事件增加eventId和runRef。网关snapshot→delta→result为真实Dify片段。任务取消、事实变更、权限失效仍阻断旧证据。尚未统一更名为所有task_started/tool_started等外部事件名。

## 查询口径
当前记录不等于历史快照；时间分别按order_date/inspected_at/opened_at/updated_at筛选。未完成工单只取已知未完成状态；未知状态不推断。库存可用>0筛选和≤0筛选基于记录quantity_available；≤0不是安全库存预警，也不是按订单BOM算出的缺口。完整明细无UI分页，无100行截断；受系统容量影响的超大响应应报错，不静默丢行。

新增意图MAINTENANCE/ALARMS/STOCK_MOVEMENT复用现有结构化plan，role分别EQUIPMENT/EQUIPMENT/SUPPLY；准确时间字段分别start_time/reported_at/handled_at。不得对流水直接求和当成当前可用量。

容量：本地依赖响应上限4MiB，单条网关事件2MiB，浏览器解析缓冲2Mi字符；超限明确失败。未来大规模报告仍需独立流式导出，不宣称可任意规模导出。

## 2026-11-15 流式与日期补充
- NDJSON协议兼容：run/workflow/agent/snapshot/delta/result/done；delta保持runId、严格递增seq，仅来自最终回答节点，未经复核的模型分析不变成业务事实。
- workflow.events增加可选eventId、runRef并透传至页面；旧事件无此字段仍可读。agent.steps增加固定工具ID（E1–E4/Q1/D1/A1及OVERVIEW_*）。RUNNING任务可先有空evidence，工具返回后才补入真实证据。
- 业务读取进行中重复begin/提前complete返回409；取消后的读取结果不进入有效任务结果。
- 计划JSON字段不变。明确日期由服务端解析，SQL采用[startInclusive,endExclusive)，结束日期包含整天，Asia/Shanghai。overview.period=CUSTOM，dateField说明按哪个业务字段筛选；当前记录更新日期过滤不是历史库存快照。
- maintenance.maintenanceSummary为可选设备汇总数组，只有明确请求停机时长统计时返回；原overview完整保留。

## 2026-11-15 范围组合（兼容旧计划协议）
Dify planner 仍只有 action/intents/orderPk/orderNo/keyword/period/question。warehouse_code、location_code、customer_name 由 Java 从明确原文提取，不新增模型自由字段。确认后的 scope.selectors 与 scope.criteria 返回给追问上下文；每个 overview 同时返回 selectors/filter。

登记工具的 Request 新增可选 selectors（旧五参数构造兼容）：INVENTORY/STOCK_MOVEMENT 支持 warehouse_code、location_code；ORDER 支持 customer_name；其余域拒绝。固定 SELECT 用 MyBatis 绑定值等值匹配，没有字符串拼接。没有给非管理员扩大权限。

maintenanceSummary 兼容保留 recorded_downtime_minutes，新增 interval_union_minutes（字符串分钟，最多两位小数，未知为 null）、valid_interval_count、missing_interval_count、interval_basis。只合并本次返回记录的同设备有效开始/结束时间，不补查跨期记录、不代表净停机或 OEE。

## 重启续问（兼容 previousRunId / previousRunRef）
已完成运行的最小范围可以在独立服务重启后继续引用，接口字段不变。网关校验原用户和原sessionId，runtime重新检查当前权限；本地文件绑定namespace/ref/owner/expiresAt/payload并做HMAC校验。最多7天有效、每个服务512条、64KiB/条，容量淘汰、过期或不可写时可能提前无法恢复，不能保证长期历史持久化。

恢复只提供明确范围与必要提问/计划，所有业务数字重新读取。旧GET运行结果仍按内存运行有效期处理；不恢复旧回答、事件和进行中的工作流，不恢复取消任务。签名密钥复用本地已有内部密钥，换密钥后旧记录无效；目录为backend/assistant/rag/data/conversation-context/{runtime,gateway}，原业务数据库不变。
