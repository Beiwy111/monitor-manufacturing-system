# 现有架构与本轮扩展

Vue3 AgentWorkbenchView → /api/assistant-workbench（Vite代理）→ Java网关18083 → Dify SUP18080 → 本地只读运行时18082 → MyBatis固定SELECT/MySQL。
质量与售后：运行时 → Python知识服务18081 → Qdrant16333 + Neo4j。模型仍是已配置DeepSeek。没有部署新的LangGraph或Node后端。

当前角色：SUP总协调、ORDER订单、SUPPLY物料库存、PRODUCTION生产、QUALITY质量、EQUIPMENT设备、AFTERSALES售后；共1+6。KNOWLEDGE为意图，由QUALITY执行知识任务，不是假装新增一个Agent。报表CSV是基于已授权事实的确定性导出工具，尚非独立报表Agent。财务Agent未启用。

运行边界：当前独立查询链路为ADMIN预览，每次操作重新核验activeAdmin，事务只读且回滚；订单草稿已有ADMIN/ORDER/CUSTOMER独立入口和人工确认。不能把这些边界当作全角色正式投产完成。

动态编排已存在：模型输出封闭计划，服务端校验意图/订单/范围，Dify调用所需角色；订单交付依赖ORDER→SUPPLY→PRODUCTION，售后依赖QUALITY。角色可多选，但任意依赖DAG、真正并行调度和通用重试尚未新增。

本轮：九类概览（含维修、报警、库存流水）统一由BusinessToolRegistry执行；增加明确状态筛选、KNOWLEDGE纯知识路径、来源链接、CSV、BM25融合、受保护的临时文档解析。未改业务表、原MES入口或白色三栏布局。

## 2026-11-15 流式执行边界
自然语言工具采用“锁内登记 → 锁外授权事务/工具调用 → 锁内检查取消并登记结果”；HTTP自然语言路由不再占用旧预览路由的全局锁。旧预览串行行为保留。网关独立观测线程负责更新实际Agent快照，HTTP写线程持续转发最终模型原生token。没有定时拆分完整答案的伪打字机，没有输出内部思考链。
