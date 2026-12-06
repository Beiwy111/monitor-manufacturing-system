# MES Agent 扩展实施计划

> 执行：按 executing-plans 在当前授权工作区内逐项实现、验证并记录；不提交或重置已有改动。

**Goal:** 在现有真实业务与 Dify/RAG 链路上补齐可测试能力，避免重复搭建。
**Architecture:** Vue3 保持当前白色 T3 布局。Java 校验身份、执行固定只读查询和订单审批；Python 管理知识检索；Dify 选择现有六个业务 Agent。报表先作为真实结果导出能力，财务模块在核实授权后再接入，不伪造新 Agent 完成状态。
**Spec:** 用户本轮粘贴的完整 MES 扩展要求（2026-11-14）。

## 约束与审查重点
- 真实业务表只读，不新增生产订单、不修改状态或权限，不改变数据库结构。
- 先复用当前管理员授权边界，不放宽到未经验证的角色。
- 旧协议仍兼容；只有实际执行步骤才发出完成事件。
- 部分缺失不能当作零；RAG 公共研究不能冒充企业 SOP。
- 多轮不能继承其他用户上下文或把上次结果当实时事实。
- 文档来源/撤回/索引版本必须贯穿检索；失败不能编造。

## 执行任务
- [x] 审查：实库 information_schema、Controller/Mapper、Dify、RAG、前端，建立八份开发文档。
- [x] P0 工具：新增只读工具登记及执行边界，接入现有 overview 调用；拒绝未知工具/参数，保留身份复核与固定 SQL。
- [x] P0 查询：为常见明确状态筛选和多轮追问提供可验证实现，所有结果完整展示；未知条件仍澄清。
- [x] P0 知识问答：新增 KNOWLEDGE 意图，复用 QUALITY 执行器和本地 RAG/GraphRAG；纯知识问题不误查全厂检验表；返回真实引用。
- [x] P1 检索：补 BM25 + 向量融合，保留版本/撤回过滤；加入非 PDF 文档解析与扫描 PDF 明确失败机制。
- [x] P2 报表：从真实已返回结果导出完整 CSV，防公式注入；不新建财务假数据。
- [x] 联调：运行 Java/Python/前端测试，独立编译、仅重启助手服务，发布映射的 Dify 应用并只读浏览器验证；记录其余未完成范围。

## 实施文件
Java：assistant/v2/runtime 的 NaturalLanguageRuntime、KnowledgeEvidenceClient、新工具登记；现有 Mapper 和测试。
Python：agents/scripts、prompts/stage5；rag/src/mes_knowledge 与对应测试。
Vue：AgentWorkbenchView、独立引用/导出工具；保持 Inspector 和流式消息协议。

## 验证
每个行为新增失败测试再实现。Java 使用 deploy/Build-AssistantRuntime.ps1 的隔离输出目录；Python 使用 rag/.venv。业务写入只使用隔离测试替身，不在真实库提交。

本计划记录本轮可运行增量，不代表用户完整功能目录已全部完成；未实现范围统一列在remaining-tasks.md。
