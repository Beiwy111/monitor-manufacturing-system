# 第四阶段 Neo4j / GraphRAG Implementation Plan

**Goal:** 独立Neo4j可视化与证据图检索接入现有Qdrant RAG；提供隔离、默认关闭的订单检验链导出/导入能力，不切换原MES助手。

**Spec:** 09-qdrant-neo4j-model-roadmap.md §5、12-code-addition-plan.md T6、13-backend-assistant-v2-design.md。用户已批准执行第四阶段，不再次请求设计审批。

**Architecture:** 公开文献概念图与维护业务图分域。Python固定Cypher模板+原文回查，Dify仅调用公共知识API。Java独立维护导出只读，不修改业务表。Neo4j Community 5.26.32、Python driver 6.4、现有E5/Qdrant。

## 决定与约束

- Ruling: 沿用当前codex分支及目录原位新增，不创建/搬迁工作树或提交用户已有变更；已有stage1–3大量未提交文件是依赖，复制/提交会扩大风险。记录基线hash，仅改本阶段文件。
- Ruling: 第一版概念关系采用逐条原文校验的研究声明，不调用LLM自动批准关系；SOURCE_VERIFIED只指原文支持，不表示工厂规范或真实根因。18张项目卡继续DRAFT。
- Ruling: 公开图固定绑定一个现有vector release，新graph generation先写完校验再独立原子发布；读取同时校验两版本。Qdrant重建后旧图失效并明确降级vector，不错误混用。无需重建现有125个向量点。
- Ruling: Community没有企业级角色隔离；正常Neo4j数据图配置只读，维护导入需显式窗口，API拒绝在可写维护状态使用图。固定模板不是数据库角色授权替代。Neo4j仅本机端口，公开/业务图严格按domain和generation过滤。
- Ruling: 本轮订单业务图提供受限维护导出和同步/校验，未启用真实MES端点、未把业务关系交给公共Dify。私有专家scope运行授权留到第五阶段，当前普通业务图查询只维护CLI可用。若数据缺关联不补造链路。
- Ruling: 已有执行计划按任务落地；独立Java导出遵循并行任务技能委派，Python由主任务实现，最终一次整体审阅。不对旧业务执行修复或数据库写入。

## Task 1 公共概念与版本化图发布

- [x] 新增 graph/{schema,store,publish}.py、corpus/research-claims.json；先测错误出处、DRAFT、悬空实体、Qdrant映射不一致和失败不发布，再实现。
- [x] 独立neo4j.compose.yml、维护overlay、私有env；固定版本/内存/本机端口；下载、导入后恢复只读，验证真实Cypher及拒写。
- [x] Document/Chunk/Claim/DefectConcept/Method节点，所有Claim有原文引用与研究限定，图版本不可覆盖。

## Task 2 GraphRAG融合和API

- [x] graph/search.py：实体别名解析→固定模板→Qdrant原文回查→有预算的融合；查询前后验证版本及撤回。
- [x] query增加默认vector、可选graph_assisted；新增仅公开DEFECT_KNOWLEDGE trace。禁止任意Cypher、业务ID和自报角色。
- [x] 测版本变化、撤回、Neo4j不可用降级、无实体不乱扩展、截断和引用一一对应。

## Task 3 订单/检验维护图

- [x] Java独立默认关闭的维护凭据+订单白名单导出，固定SELECT、限定字段、完整性标志、关联核验及测试。
- [x] Python导出包schema验证、generation同步、订单隔离和删除后不留当前边；只支持已验证关系、不将同物料等同批次。
- [x] 隔离模拟fixture验证；真实业务维护API未启用时如实报告，不混入公开图或模拟为真实订单。

## Task 4 Dify、可视化、验证与交付

- [x] 独立第四阶段Workflow使用graph_assisted证据，保留第三阶段vector应用；秘密变量通过本地配置。
- [x] Neo4j Browser可视化查询与维护指南、导出/索引备份和恢复。
- [x] 真实图/向量/API/Dify问题、故障降级测试；Python及后端回归；一次独立审阅后修复；记录未完成的生产授权/业务数据验收。

## 完成记录与验收范围

2026-11-08完成以上任务，详见../verification/stage4-summary.md。5.26.33尚无可拉取的官方Docker tag，因此使用5.26.32-community并记录实际镜像digest。独立Dify公开知识演示与真实Neo4j/Qdrant联调、图故障降级均通过。业务图跨订单/替换验证包含离线仓储替身测试，真实Neo4j只导入显式synthetic示例；本阶段7条Java新SELECT尚未连接真实MySQL，不以第三阶段的14条投影验收替代。真实订单导出启用、业务角色授权、前端入口切换和七Agent编排均未实施，保留为后续任务。
