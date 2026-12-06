# 质量分析与售后追溯实施计划

> 使用 subagent-driven-development 分工实现，父任务集成与真实验证；本次沿用用户已授权的架构和目录，不另改业务结构。

**目标**：自然语言质量/售后问题得到业务证据、可追溯YOLO记录、公开RAG/GraphRAG依据与明确的验证建议；聊天显示真实取证步骤。

**架构**：Java负责鉴权、固定只读查询、视觉证据旁路归档与引用校验；Python现有知识API提供Qdrant/Neo4j证据；Dify总协调与六专家保持现有角色。与原业务表、质检放行及售后结案隔离。

**已有缺口**：历史YOLO原始检测未保存；检验项可能仅有摘要且可能被重建。不能把摘要视为原图、模型版本或真实检测框。新增归档只能覆盖之后有真实检验单绑定的检测；旧记录明确缺失。

## 契约和边界

- 保留当前查询计划七字段和自然入口。具体订单AFTERSALES默认协查QUALITY，QUALITY完成后AFTERSALES接收同一运行的检验、质量统计、视觉业务摘录及queryRef；不把模型摘要转述为证据。未交接角色或其他运行的引用仍拒绝。无订单概览不虚构批次或案件。质量问题的其他协查按用户明确要求选取。
- Q1增加`qualityMetrics`和`visionEvidence`；后者区分`SOURCE_RECORD_MISSING`、`RECORDED_SUMMARIES_ONLY`、`RECORDED`，每条视觉记录带检验单、服务器时间、图像哈希、模型声明、是否模拟、框明细及来源。摘要不得补造框数/模型版本，图片数不等于产品数。
- 新的视觉记录仅从服务器实际推理返回保存到assistant私有数据目录，真实检验绑定和当前权限校验成功才归档；归档失败不改变原检测/放行结果。旧detect无绑定调用保持兼容。业务数据不写入公开知识库。
- 自然QUALITY/AFTERSALES工作流增加固定`POST /stage5/runs/{ref}/tasks/{ROLE}/research`；请求无模型生成参数，后端用白名单缺陷/方法词检索Python graph_assisted。返回任务包新增`knowledgeEvidence`与`steps`。
- `knowledgeEvidence`字段：`status,query,requested_mode,mode_used,graph_status,release_id,graph_release_id,hits,graph_paths,limitations,missing_information,retrieved_at`，hits/graph_paths沿用Python原始字段和来源。失败降级并明确原因，不伪造命中。
- 最终结果增加`knowledgeEvidence:[{agentId,...bundle}]`、`analyses:[{agentId,status,summary,findings,hypotheses,actions,missing}]`。模型输出结构化分析；`findings/hypotheses/actions`每项为`{text,evidenceRefs,verification?}`；引用仅允许本任务业务queryRef与本次知识evidence_ref。无效引用不展示为有依据结论。
- 实际步骤`steps:[{id,label,status,detail?,at}]`：BUSINESS_READ、VISION_REVIEW、KNOWLEDGE_RETRIEVAL、ANALYSIS。前端只渲染真实事件，不模拟进度；数据变化清除旧分析及引用。

## 分工与验收

- [x] 业务与视觉证据：新增归档/读取类、Q1统计和备注分层，最小兼容接入原检测接口；验证鉴权、绑定、模拟数据、损坏/缺失文件、独立样本口径。
- [x] 知识客户端：固定本机Python接口，限定查询词、超时/大小/返回字段及引用链校验；复用现有本地知识密钥。
- [x] 编排与结果：research路由、依赖、结构化分析引用校验、真实步骤、DSL与提示词；旧订单交付兼容。
- [x] 聊天展示：业务统计、视觉摘要/原始证据区别、论文页码/安全来源链接、图谱关系与分析建议；默认折叠，历史兼容。
- [x] 独立服务验证：隔离构建，回归业务/RAG/前端测试；备份DSL后更新本机Dify，实际查询质量、售后及交付，单元测试覆盖知识失败降级。仅更新确认身份的独立助手进程，未覆盖原MES运行中的classes。
- [x] 原MES新归档接入激活：用户按原`mvn spring-boot:run`方式重启8088后，2026-11-09 15:38起验证新进程已监听；MES快照HTTP/业务码均200。不绑定检验单的中性图片检测返回`rawResultValid=true`及`archiveStatus.status=UNBOUND`，确认新代码已加载且测试未归档到真实检验单。真实绑定归档由隔离测试覆盖，本次不向生产记录插入测试证据。

## 审查重点

历史文本/模型输出不得升级为原始YOLO证据；未绑定/模拟记录不得变成真实订单缺陷；候选批次关系不得变成根因；无知识命中和服务不可用需显式降级；引用/依赖/日期或数据变更不能绕过既有权限与复核。

Ruling：沿用当前工作区和已建立的assistant目录，保留所有既有未提交改动，不自动提交。先让用户看到具体实现和验证结果，不重复请求已有实施授权。

## 本轮验证记录

- Java新助手套件：218项，213通过、5项条件跳过，0失败/错误；输出在被忽略的`assistant/rag/data/quality-flow-build`，原`backend/target`未由本轮构建改写。
- Dify编排纯函数测试20项、前端相关测试50项、Python RAG测试72项通过；前端构建成功（沿用项目已有打包警告）。
- 本机Dify七应用已发布，QUALITY/AFTERSALES各10节点。真实订单100质量查询取得1条检验、165条检验项、1条不合格品记录；知识取得4条片段、2条有原句/页码的Neo4j关系。历史视觉仅有摘要，明确未取得原图/原始检测结果。
- 售后链按QUALITY→AFTERSALES执行，当前该订单案件/任务/结案记录均为0，未编造售后活动。实际订单交付仍走ORDER→SUPPLY→PRODUCTION，证据不足时不承诺交期。
- 浏览器验证现有管理员登录、MES快照接口、自然质量问答、真实Agent步骤和研究证据展开。现有YOLO服务使用本机CPU完成中性测试图推理；测试未绑定真实检验单，也未改写业务表。
- 最终结构化交接版本的浏览器售后查询完成：SUP、QUALITY、AFTERSALES均COMPLETED；两份分析引用校验通过，AFTERSALES实际引用本轮Q1与A1凭据；每个业务Agent各取得4片段/2图关系。QUALITY显示4个真实步骤，AFTERSALES显示3个真实步骤。
- 引用校验只验证已授予的来源，不是对模型语义正确性的证明。归档绑定和权限已由隔离测试覆盖，生产后端已加载新接入。配置和重启说明见`backend/assistant/deploy/WORKBENCH-SETUP.md`。
