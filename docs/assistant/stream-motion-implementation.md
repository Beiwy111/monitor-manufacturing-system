# 逐字输出与真实 Agent 动画验收

本轮只修改已有 Vue 前端的显示层与动态反馈。后端上一轮已启用 Dify 原生 Streaming，继续实时转发 response_llm 的 text_chunk；真实浏览器再次校验增量拼接与最终回答完全相等，没有切割完整答案制造假流。无需新密钥或服务重启，刷新生产协作助手即可。

## 主要文件

|文件|作用|
|---|---|
|frontend/src/utils/textStreamBuffer.js|独立字素簇队列、rAF调度、加速、收尾、冻结/恢复、清理|
|frontend/src/components/assistant/WorkbenchMarkdown.vue|正文组件内displayedText、光标、动态效果偏好、卸载清理|
|frontend/src/components/assistant/AgentStatusIndicator.vue|可复用真实状态图标与旋转圆环|
|frontend/src/components/assistant/AgentInspector.vue|角色与工具使用统一状态组件|
|frontend/src/components/assistant/AgentWorkflowCard.vue|聊天内执行中的真实任务/角色显示旋转反馈|
|frontend/src/utils/agentInspector.js|运行态“执行中”，Supervisor显示实际协调阶段|
|frontend/src/components/assistant/WorkbenchComposer.vue|生成中允许编辑下一条问题，仍禁止重复发送|
|frontend/src/views/chat/AgentWorkbenchView.vue|正文绑定真实生成/中断状态，已接收任务提示与滚动跟随|

测试新增/调整 textStreamBuffer.test.js、AgentStatusIndicator.test.js、AgentInspector.test.js、AgentWorkflowCard.test.js、agentInspector.test.js，以及 frontend/tests/workbench-motion*.browser.py。

## 字符显示实现

原始message.text仍保存已收到的完整模型增量。每个Markdown正文组件单独维护显示队列和显示文本，字符动画不写回父消息。Intl.Segmenter按grapheme分段，跨delta暂留最后一个未确定字素，避免拆开emoji ZWJ/组合音标/代理对。正常约22ms一个字符，积压时自适应加速；结束后目标240ms内排空（实际屏幕帧/测试采样可多一帧）。没有新数据时不补字。

恢复历史/非流式接口结果直接显示；减少动态效果设置生效时立即显示全文并关闭光标/旋转；后台标签页不累积隐藏动画。取消/失败立即冻结可见前缀，原始收到内容继续保留，GET明确恢复后可以显示权威结果。组件卸载清理rAF和媒体/可见性监听。

安全Markdown渲染沿用原模块，消息外层保持稳定，代码块、列表、粗体、中文emoji和表格通过增量测试。MES业务表格仍按完整真实数据块展示，不对单元格逐字处理。纯视觉tick只更新正文叶组件；滚动仅在用户位于底部时跟随。

## Agent 动画

17px SVG局部圆弧，2px线宽，1秒linear infinite旋转，1.8秒轻微透明度呼吸；RUNNING才启动。完成绿色对勾、失败红色错误、取消中性符号、等待时静态时钟、未调用为空心圆。历史“已开始”日志不持续旋转，不把记录中的起始状态当作当前运行状态。

Supervisor当前真实生命周期包含整个Dify协调工作流，因此保留其真实开始/结束。右侧显示实际PLAN_CONFIRMED与SUMMARIZING阶段，不凭空制造“规划已完成后再次调用”的生命周期。各专业Agent仍只按真实执行事件启动/停止。

## 动态验证（Windows Chromium，正常动画模式）

|真实场景|原生delta数|可见正文状态数|Supervisor不同旋转矩阵|完成后屏幕收尾|
|---|---:|---:|---:|---:|
|问候/能力说明|37|32|187|249ms|
|库存21条完整数据|7|11|385|77ms|
|订单100交付|35|31|886|244ms|
|RAG知识问答|154|70|483|262ms|

通过requestAnimationFrame连续采样文字、光标和computed transform，不以静态截图证明动画。主场景录屏与连续帧JSON位于docs/ui-verification/stream-motion；verification.json记录具体结果，无未捕获页面异常。

受控场景明确与真实业务分开：8秒工具等待UI每秒均检测到两个圆环持续旋转；生成期间输入框可编辑。单次大增量产生10个可见文本状态，无重复或遗漏；完成、失败、中断、取消和系统减少动态效果均通过。未把受控工具数据写入MES。

另使用真实模型复验停止、切换会话、主动断开传输，三次服务端均确认CANCELLED，显示队列冻结、Spinner停止，未自动重发请求。结果见stop-verification.json。

性能：在接近实际聊天区域的780px宽度下，5200字符受控长回复，正文64次更新，而父组件、Inspector和库存表各2次；1.076秒观察窗口内主线程任务约251ms、脚本约5.7ms、布局约84ms，无超过50ms长任务。CDP最新数值见performance.json。复测过程中，不限制容器宽度的测试页面曾出现933ms主线程工作和6次长任务，不能据此宣称任意布局都同样流畅；验收使用现有聊天区相近宽度。这是本机受控测试，不等同整机CPU使用率或所有生产设备的性能保证。

171项前端单元/组件测试全部通过，生产构建成功；保留原有第三方pure注解/动态导入构建提示。独立审查发现中断后的显示冻结妨碍恢复问题，已补失败→通过测试，并通过浏览器验证GET恢复后的完整文本显示。

## 保留边界

- 业务查询必须先取得真实数据才生成结论，首字等待时长仍受业务/模型服务影响；等待期间显示真实阶段，不虚构思考步骤或百分比。
- 业务表格和原有订单HTTP响应不做假逐字动画。当前Dify执行依赖、写入确认逻辑均未改动。
- 动画开关使用系统/浏览器prefers-reduced-motion，不新增页面按钮。没有Intl.Segmenter的旧浏览器降级为直接显示。
- 快速取消只冻结当前可见前缀，已接收但尚未展示的数据仍保存在原消息用于历史/恢复；不会丢弃业务事实。
- 原后端、前端及独立助手服务进程都未重启，白色主题、布局、字体和数据库不变。
