# 晶程智造知识库与 Dify 多 Agent 规划资料包

日期：2026-11-07；实施更新至 2026-11-08。状态：第二阶段 Dify 接入代码与本地测试已完成，默认关闭；真实 Dify 待部署与配置，知识服务和业务工具尚未实现。

**最新实施进展：[第二阶段交付记录](verification/stage2-delivery.md)。**Java 仅做鉴权与 Dify 接入，原入口默认保留；后端 134 项、前端 5 项测试及构建通过。真实服务联调尚未进行。

**第一阶段记录：[基础结构交付](verification/stage1-delivery.md)。**当时新增默认关闭配置和集中目录，原代码未改，114 项测试通过；后续变化以第二阶段记录为准。

本资料包围绕已有 MES 的完整生产流程设计：采购备料与入库、客户下单、订单审核、生产计划、主管排产派工、操作员完成八道工序、质检与 YOLO 检测、成品入库、售后追溯。新增能力落在现有对话入口，采用 Dify 总协调 Agent 调用业务子 Agent，知识库为各 Agent 提供可引用的依据。

建议阅读顺序：

**先读：[项目统一推进路线](planning/11-consolidated-roadmap.md)。**汇总 P0—P7 的工作内容、阶段产出、验收条件和并行依赖；解释何时搭知识库、接七 Agent、测试本地模型及租 GPU 微调。

**最新源码落点：[新助手重建与后端集中目录设计](planning/13-backend-assistant-v2-design.md)。**按最新要求重建对话核心：Java 新代码集中 assistant/v2，RAG 与七 Agent 资产集中 backend/assistant；明确原助手复用、切换与退役边界。已实施的基础结构和精简接入以最新交付记录为准，后续 RAG/七工作流尚未实现。

**历史任务拆分：[拟新增代码与现有文件改动计划](planning/12-code-addition-plan.md)。**其中接口与测试场景可参考；目录、配置和提供方抽象已由 13 替代，不能按 12 的旧路径直接实施。

**当前统一入口：[1 总协调 + 6 业务 Agent 的完整 Dify 编排](planning/08-seven-agent-dify-orchestration.md)。**包含七个角色的提示词、工具权限、输入输出、交接规则、场景模板及订单交付流程的纳入方式。

**知识与模型最新设计：[Qdrant + Neo4j、模型部署与微调路线](planning/09-qdrant-neo4j-model-roadmap.md)。**按用户新选择拆分向量库与图数据库；说明七 Agent 共用知识服务、无独显环境安排，以及先建立基线、再评测是否微调的顺序。

**本地模型部署细化：[32GB 无独显电脑运行微调模型与 Dify](planning/10-local-cpu-model-dify.md)。**包括模型大小、GGUF 量化、云端导出、CPU 内存与并发预算、Dify 网络接入及七角色共用规则。

1. [完整方案](planning/01-master-plan.md)：业务理解、范围、架构、Agent 分工、接入与实施里程碑。
2. [知识库与项目映射](planning/02-knowledge-design.md)：八道工序、检验项目、论文边界、RAG 和图谱设计。
3. [Dify 工作流蓝图](planning/03-dify-blueprint.md)：总协调与子工作流、输入输出、事件展示、权限和失败处理。
4. [论文整理与入库建议](planning/04-paper-guide.md)：三篇论文的来源、许可、页码与用途。
5. [验收场景](planning/05-acceptance-cases.md)：不依赖虚构库存或工单数字的测试场景和成功标准。
6. [订单交付判断：节点级规格](planning/06-order-delivery-dify-spec.md)：总协调与三个子 Agent 的完整提示词、节点输入输出、业务接口复用清单与判定规则。
7. [订单交付只读接口与数量口径](planning/07-delivery-readonly-api-contracts.md)：六个接口的请求/响应、表字段映射、剩余交付/材料缺口/可发货计算，以及六类专家对完整业务流程的覆盖。
8. [七 Agent 统一编排规格](planning/08-seven-agent-dify-orchestration.md)：以此文统一 Agent 数量、职责、场景预算、提示词和任务交接。
9. [Qdrant、Neo4j 与模型路线](planning/09-qdrant-neo4j-model-roadmap.md)：索引与图模型、发布一致性、知识工具、模型分工、CPU/GPU 决策和阶段验收。
10. [本地 CPU 模型与 Dify 部署设计](planning/10-local-cpu-model-dify.md)：4B 主候选、Q4/Q5 对照、微调产物转换、单模型七角色与本机验收。
11. [项目统一推进路线](planning/11-consolidated-roadmap.md)：将各专项规格合并为阶段流程，并区分已完成规划和未来实现。
12. [代码新增与改动计划](planning/12-code-addition-plan.md)：现有代码复用边界、目标目录、文件职责、接口签名、T0—T11 实施任务和验证方式。
13. [新助手重建与后端集中目录设计](planning/13-backend-assistant-v2-design.md)：最新目录、复用清单、Java/Python/Dify 边界、改动文件与旧实现退役策略；覆盖 12 中冲突的目录和接入设计。

资料目录：

| 目录或文件 | 内容 |
|---|---|
| `papers/` | 三篇原版开放论文 PDF，未经修改 |
| `paper-text/` | 逐页文本提取，页码对应 PDF 文件页序；不等于正式入库切片 |
| `sources.json` | 论文元数据、官方下载地址、许可、SHA-256 和核验信息 |
| `project-source-register.json` | 工艺与检验等项目来源文件清单、哈希和待确认状态 |
| `references/` | 获取链接所用的出版社网页与用户提供的界面参考 |
| `verification/` | PDF 检查、首页预览、原项目文件哈希对比及规划审阅记录 |

此前规划资料限定在 `docs/ai-planning-2026-11-07/`。经用户批准，第一阶段新增实现位于 backend/assistant、Java assistant/v2、新配置模板及对应测试目录；第一阶段未改既有代码。第二阶段仅在原助手 Controller、前端助手入口/解析及对应测试做兼容改动；原业务服务、主配置、依赖配置、SQL 脚本和运行数据库未修改。没有提交 Git、没有清理已有未提交更改。原项目运行数据未通过数据库或业务接口读取，因此文中的“已确认”仅指用户明确说明与当前源码、配置、SQL 定义的对应关系；不据此声称数据库中的每个工单或标准已验证。

设计选择已采用用户确定的 Dify 工作流加业务 API。当前 Spring AI 不作为新方案前置条件。旧对话仅在迁移期间保留，新链路不依赖旧意图解析、全厂快照或会话存储，开启新助手后失败不会自动回落到旧逻辑。

论文直接入口：

- [P01：YOLO-DEI，LCD 缺陷检测（21 页）](papers/P01.pdf)
- [P02：分段 Gamma 校正与 Mura 缺陷检测（18 页）](papers/P02.pdf)
- [P03：串扰缺陷检测（14 页）](papers/P03.pdf)

三篇论文均核验为 CC BY 4.0。公开论文不代表配套图像数据集也已公开或获得下载；本资料包未包含论文实验数据集。原文提取尚未作为生产知识正式入库。
