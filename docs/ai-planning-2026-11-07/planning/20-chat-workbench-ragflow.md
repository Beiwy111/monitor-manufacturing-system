# 新助手聊天工作台与 RAGFlow 接入实施计划

> 执行：superpowers:subagent-driven-development；不提交、不覆盖既有工作。用户已批准上一轮完整方案并补充：工作流直接呈现在聊天回答内，界面美观简洁。

目标：提供独立 Vue 新助手入口，真实展示 Dify 七 Agent 的任务状态与证据；增加 RAGFlow 文档解析适配和可回退的知识导入，不替换现有 Qdrant/Neo4j/Dify。

## 设计与约束

- 原 `/chat` 与悬浮助手保持可用。新增 `/assistant` 页面，复用 MES 登录；不把服务密钥交给浏览器。
- 采用浅色暖灰画布、白色内容卡、青绿色强调；回答内嵌可折叠 Agent 时间线。无模拟进度、无虚构思维链。
- 七 Agent 仍由 Dify 调度。Java 接入层只负责身份、范围、生命周期及协议转换，不写业务数据。
- 当前 Stage5 是独立本机维护运行时。新增本机 Java 工作台网关，通过现有 MES 会话验证，仅支持管理员和原订单白名单；普通角色不默认放开。原 MES 不重启。
- 新网关监听 127.0.0.1:18083，Vite `/api/assistant-workbench` 前缀代理过去。生产部署需要同源反向代理。
- 浏览器 POST `/api/assistant-workbench/runs/stream`，JSON `{text,orderPk,profile,sessionId,requestId}`；profile 为 DELIVERY/ORDER/SUPPLY/PRODUCTION/QUALITY/EQUIPMENT/AFTERSALES/FULL_ASSESSMENT。
- NDJSON：`run {runId}`；`agent {agentId,status,summary?,evidence?,startedAt?,completedAt?}`，status=RUNNING/COMPLETED/FAILED/CANCELLED；`result {data:{reply,facts?,missing?,verdict?,...}}`；`done`；`error {message}`。所有事件源于实际运行时或上游生命周期。
- GET `/api/assistant-workbench/status` 返回配置可用性，不返回密钥；POST `/runs/{runId}/cancel` 与 GET `/runs/{runId}` 都检查用户归属。
- 会话按用户隔离，本地历史需限量；退出或切换身份立即清理界面并取消当前请求。断流不自动重复执行业务工作流。
- RAGFlow 使用隔离服务/API；先离线导出审阅产物，禁止未经审阅替换原证据或直接修改公共图谱。新版解析块需保留文档校验值、页码、RAGFlow 来源 ID。
- 第三方项目不整体复制进业务源目录；固定版本，记录许可证。资源或网络无法满足时，保留完整可运行接入代码并如实记录部署阻碍。

## 任务

- [x] T1 Java 独立工作台网关：真实 MES 认证、Dify SUP API、运行时任务状态、取消、归属与输入边界测试；启动脚本与配置指南。
- [x] T2 Vue 工作台：独立入口、场景/订单输入、会话、聊天内工作流、结果证据与错误恢复；事件状态测试、构建与浏览器检查。
- [x] T3a Python RAGFlow 适配：固定 API 契约、解析/导出、校验与草稿版本、三篇论文离线对比工具；隔离配置通过 Compose 校验。
- [ ] T3b 实际 RAGFlow 解析和检索质量对照：资源探测可用内存约4GiB，尚不满足完整服务与原业务共存的条件，未启动、未替换公开知识版本。
- [x] T4 联调与复核：真实 DELIVERY/FULL、权限与取消验证；状态竞态、恢复残留、大 SSE 事件问题均已复核修复，见 verification/stage7-workbench-summary.md。

## 决策记录

- 在现有 codex 分支原位增量实现：当前大量未提交的新助手文件是本次依赖，另建基于 HEAD 的工作树会丢失它们。不重置、不清理用户修改。
- 不直接移植 Open WebUI Svelte 源码；使用独立 Vue 组件实现已批准的体验。
- RAGFlow 完整服务有额外存储和内存开销，先检测资源，默认不改变现有检索发布版本。
