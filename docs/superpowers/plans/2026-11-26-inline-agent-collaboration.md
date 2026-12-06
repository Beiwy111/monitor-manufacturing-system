# 对话内实时协作流实施记录

目标：保留现有白色 UI 和业务路径，将真实执行过程按发生顺序显示在回答之前，与右侧共用事件。

实施选择：用户已指定交互方案，直接增量实现；不增加模型角色、不模拟推理或进度、不另发查询请求。

- [x] 为事件投影、普通问答不展示、重试/并行/取消状态及回答时序建立测试。
- [x] 添加中间协作流组件，复用 inspectAgentMessage、头像和状态组件；业务办理也显示，结束自动折叠，可手动展开。
- [x] 原生规划只返回工具选择/结束决策；结束后单独流式生成公开回答。实际执行时发送可读摘要和交接事件。
- [x] 构建、单测、真实订单预览与日常问答浏览器验证；不确认业务写入。

主要文件：frontend/src/utils/collaborationTimeline.js、components/assistant/AgentCollaborationStream.vue、views/chat/AgentWorkbenchView.vue；后端 EverydayChat、TaskToolStream、ProductionTaskService。原查询/Dify/RAG 入口保留。
