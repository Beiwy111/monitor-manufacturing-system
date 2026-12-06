# 第二阶段 Dify 接入 Implementation Plan

> 执行方式：superpowers:executing-plans。用户已授权开始，沿用当前 codex 分支，保留所有已有改动，不提交或推送。

**Goal:** 原入口默认保持旧助手；显式开启后可通过 Java 精简接入层调用 Dify Workflow，支持身份隔离、流式状态、最终回答、取消和错误处理。

**Architecture:** Java 只认证、传输和记录请求状态；Dify 编排；Python RAG 下一阶段实现。本阶段不引入七个 Java Agent，不访问业务数据库。Dify 未配置时使用本机 HTTP 测试服务器验证协议，不虚报真实联调。

**Spec:** 用户最新确认的分工，以及 13 目录设计。当前切片取代早期复杂 Java 运行框架安排；不实现工具预算或专家任务调度。

## 边界与决定

- 保持 enabled=false。knowledge.enabled 新增且默认 false；知识地址/密钥仅独立启用时必填。assetsRoot 当前不用，允许空，填写则检查绝对路径。
- Dify 应用使用 Workflow API；输入 question、history（JSON 文本），输出 answer。调用 streaming 模式；只发布最终成功 outputs.answer，内部 node/text_chunk 不向前端转发。
- 前端兼容 delta/result/done，并增加 run/status。输出是状态流加最终回答，不宣称模型逐 token 输出。
- 运行状态使用有上限、TTL、按用户隔离的进程内登记，仅服务单实例联调。不会保存可信对话记忆或实现编排。重启失去状态/幂等记录；多实例与持久恢复必须在正式扩展前更换共享存储。
- 同一用户/requestId 同内容已完成请求返回缓存，进行中/内容不同返回冲突；不自动重试上游 POST。每用户一次进行中的请求，总并发与记录容量有上限。
- 取消先停止本地等待，已取得 task_id 时尽力调用 Dify stop；不知道 task_id 时不承诺上游停止。HTTP 配置不跟随重定向，错误仅返回固定脱敏信息。
- 不修改旧写操作、语音和通知；新回答仅 type=answer。未开启不改变旧行为。

## Task 1 配置、请求与 Dify 协议

Files: v2/config 原配置；新增 model/AssistantRequest、agent/DifyWorkflowClient、agent/DifySseDecoder；对应测试。

- [x] 写独立知识开关测试、输入边界测试和本地 HTTP SSE 测试，先看到失败。
- [x] 实现可选知识配置、请求白名单/长度限制、Dify POST/stop 和 SSE 解码。
- [x] 验证成功/HTTP 错误/HTTP200失败事件/截断/多行帧/超限/超时/禁止重定向与重试。

## Task 2 鉴权、最小运行登记与旧入口桥接

Files: v2/security/AssistantSessionResolver、runtime/AssistantRunRegistry、application/AssistantFacade、api/AssistantRunController、config/AssistantV2AccessConfiguration；修改原 AssistantController；测试新增与旧入口回归。

- [x] 先写用户隔离、重复请求、取消、开关和不回落测试。
- [x] 实现 Java 请求接入，不实现专家选择/工具循环。
- [x] 原 interpret/stream 增加明确开关分支；鉴权在发送流之前完成；安全错误固定输出。
- [x] 运行定向测试。

## Task 3 前端兼容与配置交接

Files: frontend/src/api/assistant.js、新 NDJSON 解析 utility/test；聊天两入口小改动；backend/assistant/deploy、agents/workflows 配置与节点说明。

- [x] 测试分片、错误、截断、取消及旧事件兼容，再实现解析器。
- [x] 保持旧 UI，加入请求 ID/取消与会话切换隔离；不创建专家卡或知识引用 UI。
- [x] 编写可复现的 Dify 节点/提示词/变量/发布步骤、环境配置、关闭回退说明；不伪造已验证导出。
- [x] 运行后端 quality、Node 测试和前端构建；独立审阅并记录改动与真实联调边界。

## 验证重点

匿名请求不得发送到 Dify；用户不能查看/取消别人的运行；伪造 system/role/tool 不授予权限；失败不调用旧助手；默认关闭时新组件不要求外部凭据；用户切换会话不会把结果写入另一会话；没有 task_id 时不得报告上游已停止。

执行结果：代码与本地模拟验证完成，真实 Dify 联调待用户部署/配置。详见 ../verification/stage2-delivery.md。
