# 第二阶段交付：Java 精简接入与 Dify 配置交接

日期：2026-11-08。状态：代码与本地模拟测试完成；用户尚未部署 Dify，真实模型和 Workflow 联调待配置后进行。

## 改动顺序

1. 记录 737 个基线文件，核对旧入口和 Dify 官方 API。未改变分支或提交用户改动。
2. 调整配置：knowledge.enabled 默认 false；只有启用知识服务才要求知识地址/密钥。assets-root 暂可空。主开关继续 false。
3. Java 增加请求过滤、Dify Workflow HTTP/SSE 客户端。只发送 question/history 与服务端用户标识，返回最终成功 answer，禁止重定向与自动重放；敏感异常不向前端透传。
4. 增加现有登录身份解析、有限单实例运行登记、状态/取消接口。相同请求幂等、不同用户隔离；Java 不规划专家或调用业务写工具。
5. 原 AssistantController 只新增新链路开关分支；关闭仍使用旧逻辑，开启失败不回落。语音、通知、execute 路由保持原实现。
6. 前端保留原协议，提取可测试解析器，增加 requestId、运行事件与停止等待；主聊天页将回复绑定发送时的会话，账号变化时避免写入其他账号界面。
7. 提供 backend/assistant/deploy/STAGE2-DIFY-SETUP.md 配置清单、agents/workflows/stage2-minimal-workflow.md 节点与提示词、contracts/stage2-access.md 接口契约。

完整新增/修改路径见 stage2-file-checks.json：16 个预期修改、16 个新增，无非预期改动。

## 验证

- 后端 quality：134 项通过，0 失败/错误/跳过；不含真实服务 IntegrationTest。
- 前端 Node：5 项通过；前端构建通过，存在原有动态导入提示。
- 本地 HTTP 模拟覆盖成功、HTTP 错误、HTTP200 内失败、SSE 截断、分帧/限长、重定向、超时、取消与禁止自动重放。
- 独立审阅发现的重复 stop 和缺省 sessionId 重放问题均先复现后修复。
- 开启模块 Bean 装配与真实 ConfigData profile 模板加载测试通过，无外部服务连接。
- 默认开关仍关闭，七角色登记未启用，原主配置/业务数据库/业务服务未修改。

## 使用前需要用户完成

部署 Dify → 在 Dify 配置可用模型 → 搭建并发布最小 Workflow → 将应用 API 基地址/应用密钥放进 Java 启动环境 → 追加 assistant-v2 profile 并开启新链路 → 实际验证成功、失败、取消和关闭回退。

模型密钥配置在 Dify；Dify Workflow 应用密钥配置在 Java，两者不同。不要在聊天中发送密钥。

## 当前限制

RAG/GraphRAG 和真实业务 API 尚未实现，不能查询实际库存或判定交付。七专家只登记，未真正编排。本阶段状态是有限内存记录，重启丢失，不能用于多实例持久恢复。取消上游属于尽力操作，未取得 task_id 时不能保证上游停止。最终回答在工作流成功后一次输出，不宣称逐 token 流式生成。

没有安装 Dify/Docker、调用真实付费模型、租 GPU、提交或推送代码。后续真实联调前保持主开关关闭。
