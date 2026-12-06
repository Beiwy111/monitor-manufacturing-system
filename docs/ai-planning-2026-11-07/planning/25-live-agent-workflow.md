# 动态Agent协作展示实施计划

用户已批准上一轮方案：将AgentScope式动态协作交互适配到现有Vue界面，保留Dify七Agent、原MES、既有业务权限与证据链。本轮自行实现Vue展示与事件适配，不拷贝React代码、不安装AgentScope运行时或引入新API。采用writing-plans/subagent-driven-development及完成前验证流程。

## 契约

现有NDJSON agent/result事件保持兼容。新增type=workflow状态事件：

`{type:'workflow',runId,plan:{action,requiredAgents,dependencies,confirmedAt},events:[{seq,kind,agentId,taskId?,fromAgent?,toAgent?,status,label,detail,at}],invalidated:false}`。

- plan只来自运行时已确认计划，不包含原始提示词/模型推理/密钥；requiredAgents限定六业务角色，dependencies来自实际业务依赖。
- events在真实生命周期变更时追加，seq为单运行内递增正整数，有界最多128条。本轮任务量固定，超限需显式截断标志不得假装完整。允许kind为PLAN_CONFIRMED、AGENT_STARTED、STEP_STARTED、STEP_COMPLETED、HANDOFF、AGENT_COMPLETED、SUMMARIZING、CANCELLED；status为RUNNING/COMPLETED/FAILED/CANCELLED（HANDOFF是已发生交接）。步骤的失败使用STEP_COMPLETED+FAILED，不能标为完成检索。
- 自然运行observe增加workflow同结构（无type/runId也可，网关包装）；任务返回taskId。网关只发送变化的workflow快照并在GET恢复中保留。旧运行无此字段保持原展示，不虚构事件。
- 新任务事件与最终result之前保证最新observe已读取；最终业务DATA_CHANGED清空workflow事件/计划并invalidated=true，恢复/历史不可复活旧交接或来源。取消/断流终止动画，未实际调用的计划节点不当已执行。

## 界面

运行期间协作面板默认展开，显示总协调阶段、已确认角色的紧凑节点、当前任务与真实步骤、最近调用/交接记录。只依据dependencies展示等待前序关系，不把独立角色固定串联或假定已经并行。

计划角色未开始仅标“待调用/等待前序”；执行中节点高亮和轻量动画；完成/失败有明确图标。完成后自动收为摘要，可展开全过程。保留业务/论文/图片依据，18px聊天正文保持不变；移动端换行，支持减少动画偏好。旧历史无plan仍展示实际观察到的Agent。

## 实施与责任

- [x] 后端：NaturalLanguageRuntime真实事件记录、WorkbenchGatewayServer转发/恢复/失效，兼容旧协议；定向测试计划/依赖/短步骤/交接/取消/失效/脱敏。
- [x] 前端：agentWorkbench状态归并/恢复/持久化，AgentWorkflowCard动态面板，流解析接受workflow；测试乱序/重复/终态/旧历史/失效；构建。
- [x] 父任务：集成核查、独立运行时隔离编译与部署、真实Dify库存及售后调用、浏览器观察运行与完成界面，文档更新。

Ruling：沿用已授权工作区及assistant目录，不重排项目/提交/重置现有改动。仅在确认独立JVM身份后更新18082/18083；不编译覆盖运行中backend/target或runtime-build/classes，不重启原8088/Docker/Dify。任何完成声明以实际测试和联调结果为据。

## 验证结果与当前部署

- 后端相关六套测试首轮78项通过；修复取消/失效/迟到快照边界后，网关套件18项通过。其余源文件未再改动。测试输出隔离在assistant/rag/data/live-workflow-build；未覆盖运行中的backend/target。
- 前端66项Node测试通过，生产构建通过；保留原有依赖注释、动态导入及包体积警告。
- 真实订单100交付：ORDER、SUPPLY、PRODUCTION，23条事件，3次前序交接；流结束与GET恢复快照一致。交付结论仍按原证据规则为INSUFFICIENT_EVIDENCE，不因可视化而承诺交期。
- 真实库存浏览器查询：仅SUPPLY，8条事件；运行展开、完成收起和恢复通过。
- 真实订单100售后浏览器查询：QUALITY→AFTERSALES，20条事件，33.1秒，EVIDENCE_READY；实际显示检验来源核对、公开RAG/GraphRAG检索、质量依据交接。历史刷新和390px移动端无横向溢出，无页面脚本异常。
- 用真实订单交付记录回放验证键盘展开、停止后的未调用角色、历史无动画、移动布局；回放标明用途，不作为新业务检测记录。
- 初次售后请求遇到DeepSeek10秒读取超时，工作流正确失败。后续原MES登录超时，用户按原方式重启8088后完成浏览器复测。本轮未更改原MES业务代码/表或Dify应用；只更新独立18082/18083运行时与Vue助手展示。
- 两次任务审查与最终跨层审查通过，没有遗留阻塞项。无需新增密钥或GPU；刷新生产协作助手即可使用。

验证日志、真实流快照和截图保存在被Git忽略的backend/assistant/rag/data/live-workflow-review与同级data目录。它们仅用于本机验证，未加入用户聊天历史或业务表。
