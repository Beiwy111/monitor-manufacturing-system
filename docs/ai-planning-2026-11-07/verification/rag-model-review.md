# RAG 与模型路线设计审阅

日期：2026-11-07。对象：planning/09-qdrant-neo4j-model-roadmap.md。独立审阅者：rag_model_design_review。仅审阅规划，未实施或性能测试。

首轮指出两处会影响实施的缺口：

1. 相同文档与 embedding revision 重建索引时，物理 point ID 若不含 indexGeneration，会提前覆盖在线版本。
2. 业务图增量 MERGE 与分段查询的 graphSnapshotId 缺少明确一致性规则。

已修订：

- Qdrant 物理 ID 纳入 indexGeneration；逻辑 chunkId 用于对齐，Neo4j Chunk/Claim 与版本属性不可变，发布清单决定在线版本；撤回仍受实时禁用清单控制。
- 业务图单同步任务使用 READY/SYNCING 与 generation 前后校验，跨段变化返回 STALE/PARTIAL，预算内最多从根重查一次；不声称是源 MES 数据库事务快照。
- 四类首期图能力仍受 08 的专家模板白名单约束；统一 CONFIRMED/CANDIDATE 标签。

限定复核结论：两项已解决，未发现新的实质矛盾，nothing important left。

此结论只表明设计中的关键问题已得到明确规则，不表示 Qdrant、Neo4j、Dify 或模型已部署验证。
