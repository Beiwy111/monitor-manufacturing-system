# 代码落点计划自审

日期：2026-11-07。对象：planning/12-code-addition-plan.md。按 writing-plans 的 Self-Review 执行，未委派实现或运行应用测试。

覆盖检查：P0—P7 映射 T0—T11；包含来源/契约、提供方、SSE、RAG、订单计算、六领域只读工具、图同步、Dify 可信交接、前端、评测、训练及导出。

修订点：

- AssistantResult 的 existing body 保留旧 answer/confirm 等结构，Dify 仅生成 answer；包装层不改变旧 REST/NDJSON 返回形状。
- Python 独立检索可以先做；Java 知识代理延后至公共授权完成，避免 T3 依赖尚未创建的 T4 授权模块。
- 明确 ControlContext、维护导出身份和 PendingFeedback 的 DTO 归属；知识 HTTP 客户端归入 assistant/knowledge。
- 新接口在有效 task/scope/运行凭据尚未绑定前默认拒绝；领域 Controller 完成不代表已经开放。
- 既有旧 SQL、运行 Redis 规范化、需求重算和售后 AI 落库不进入只读工具依赖。
- 集成测试与 quality 单测分开，测试配置不回退真实数据库；纯前端事件测试不冒充 UI 端到端测试。

工作区与链接检查结果：code-plan-checks.json。来源指纹：code-plan-source-review.json。没有实施、部署、训练或性能成功声明。
