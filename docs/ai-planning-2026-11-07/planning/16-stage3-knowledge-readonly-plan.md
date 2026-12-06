# 第三阶段知识检索与只读业务 Implementation Plan

> 执行：已批准的09/13设计；执行技能执行既定计划，独立Java/知识卡任务按并行任务技能分工。保留当前codex分支，不提交、不推送、不移动原项目文件。

**Goal:** 三篇公开论文可经Python/Qdrant返回可回查证据；订单E0—E5有默认关闭的保守只读实现。

**Architecture:** Python负责文献处理、嵌入、发布清单和检索；Java负责数量计算与MES会话权限；Dify后续消费通过权限验证的工具。Neo4j及七专家上线属于后续阶段。

**Tech Stack:** Python 3.13独立venv、FastAPI、ONNX Runtime CPU、Qdrant 1.20.0；既有Java17/Spring/MyBatis。

**Spec:** 09-qdrant-neo4j-model-roadmap.md；13-backend-assistant-v2-design.md；07-delivery-readonly-api-contracts.md。

## 决定与约束

- Ruling: BGE-M3在设计中是候选；当前无独显、Dify已占用资源，先用官方intfloat/multilingual-e5-small ONNX CPU建立384维基线。记录固定revision、query/passsage前缀、mean pooling/归一化；更换模型必须新建collection，不能混向量空间。
- 首版仅发布PUBLIC_RESEARCH公开文献，所有请求固定公共资料域；拒绝任意tenant/role/product范围参数。服务密钥不是MES用户授权。项目卡DRAFT不入公开索引。
- 原PDF及提取文本通过哈希与页数核验，复制到独立发布目录；论文方法不是工厂放行标准。
- Qdrant仅绑定本机，独立卷/项目，读写密钥分离；查询服务使用只读凭据。服务鉴权、未知release/withdrawn拒绝和资源上限须测试。
- 每次重建新的generation，完整计数校验后原子发布；读请求固定release，模型版本不一致拒绝；撤回清单即时生效；不删除在线索引或MES数据。
- Java接口默认关闭，现有业务不改；缺失/歧义/截断不当0、不做确定交付承诺。Dify暂不持有MES登录token或调用未完成运行授权的业务工具。

## Task 1 来源、切片与发布

Files: rag/src/mes_knowledge/{corpus,indexing}.py；rag/tests/test_corpus.py；rag/corpus/papers.json。
- [x] 测试文件hash、页序、稳定chunkId、token上限、未审核拒绝和旧版本不覆盖，先观察失败。
- [x] 页内token窗口切片，保留原文offset/页码与文献元数据；不声称OCR/表格已完整人工审核。
- [x] 暂存generation、校验point计数、原子release清单；恢复/撤回行为测试。

## Task 2 检索API及CPU环境

Files: rag/{pyproject.toml,requirements.txt}；src/mes_knowledge/{config,embedding,retrieval,api,cli}.py；tests/test_retrieval.py/test_api.py；deploy/knowledge.compose.yml。
- [x] 先测公共域限制、Bearer鉴权、引用回查、版本漂移/撤回拒绝、Qdrant失败503。
- [x] 建独立venv、固定依赖/模型revision，启动独立Qdrant并生成本地密钥，不显示值。
- [x] 真模型/真Qdrant入库三篇论文，中文测试问题记录命中、页码、耗时及无答案局限；不以cosine分数冒充正确概率。

## Task 3 只读交付接口与项目卡（独立任务）

Files: Java v2/tools/delivery、api、mapper、security、独立config及tests；corpus/project-cards.json。
- [x] E0—E5服务端会话授权、scope/query短时绑定、数量纯计算和更新复核测试。
- [x] 新Mapper专用条件扫描，仅SELECT、禁止模型SQL，数据不足明确PARTIAL/UNKNOWN。
- [x] 18张源码可追溯知识卡，DRAFT标记和人工确认清单，不自动发布。

## Task 4 受控演示与交付

- [x] Python公共文献API真实验证；Dify知识问答演示仅用公共资料，独立应用不覆盖旧测试应用/原MES。
- [x] 回归Python与后端quality，独立审阅安全/正确性边界，记录实测结果与未完成的真实数据库/浏览器验收。
- [x] 更新README、运行指南、来源备份和停机/恢复说明。原助手和七Agent启用状态保持不变。

## 验收记录

本计划第一版切片已执行；详见 ../verification/stage3-summary.md。Java成功输出保留PARTIAL，完整质量/库存分配与Dify业务授权未完成。真实MySQL已完成14条只读投影核验；MES浏览器端到端、Neo4j和七Agent运行仍未验收。
