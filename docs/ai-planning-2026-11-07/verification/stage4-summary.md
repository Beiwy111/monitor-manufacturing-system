# 第四阶段交付记录：Neo4j 与 GraphRAG

日期：2026-11-08。第四阶段公开文献 GraphRAG 已在本机运行，独立 Dify 应用已发布。原 MES 和助手入口保持现状；真实订单图同步尚未启用。

## 按步骤修改了什么

| 步骤 | 文件位置（相对项目根） | 实际结果 |
|---|---|---|
| 1. 独立图数据库 | backend/assistant/deploy/neo4j.compose.yml、neo4j-maintenance.compose.yml、Start-GraphLocal.ps1、Update-GraphLocal.ps1、GraphLocal.Common.ps1 | 独立容器/卷，本机17474/17687，正常运行数据库只读；维护窗口使用跨进程锁，导入后恢复只读 |
| 2. 有出处的概念图 | backend/assistant/rag/corpus/research-claims.json、src/mes_knowledge/graph/{schema,store,publish}.py | 3篇论文、125正文切片、11概念/方法、8研究声明、10出处关系；新图版本绑定现有向量版本 |
| 3. 与RAG融合 | graph/{config,search}.py、api.py、cli.py、requirements.txt/requirements.lock.txt | 增加graph_assisted和固定图追踪模板，原vector默认接口保持兼容；图证据回查Qdrant，处理版本变更/撤回/预算/故障 |
| 4. 业务维护导出 | backend/src/main/java/com/upc/computer/assistant/v2下新增api/GraphExportController、config/GraphExportConfiguration、security/GraphExportAccess、mapper/graphexport、tools/graphexport | 新增默认关闭的订单链只读导出，独立凭据和订单白名单，7条固定SELECT；不修改已有业务类/表 |
| 5. 维护图导入 | graph/{business,business_store}.py、tests/fixtures/business-order-demo.json | 校验导出包、按订单与版本隔离、幂等导入、失败失效；实际Neo4j仅导入明确synthetic的5节点4关系样例 |
| 6. 独立Dify问答 | backend/assistant/agents/workflows/stage4-graph-rag.yml | 已发布独立应用；证据校验、DeepSeek回答、引用与检索状态输出，保留第三阶段应用 |
| 7. 指南与验收 | backend/assistant/contracts/stage4-graph-*.md、deploy/STAGE4-GRAPHRAG-SETUP.md、rag/graph-visualization.cypher、各目录README及本目录stage4-* | 提供实际接口、启动/备份/可视化说明与可回查测试记录 |

代码仍遵循 Java 接入/业务查询、Python 检索/图谱、Dify 编排的分工。没有把Python塞入JAR，也没有在Java实现Agent推理。

## 本机部署结果

- Neo4j Community 5.26.32，镜像 `neo4j:5.26.32-community`，实际digest `sha256:42ef3ebfd671ebd01fdebb6dcbe80cf7b45eef2aa3d346ef4132f7ef31e67d2f`。计划中的5.26.33无可用官方Docker tag，故采用已验证tag。
- 正常数据库为read-only；独立Compose项目mes-graph-local，内存上限1.5GiB，CPU上限2，未占用MES数据库/端口。
- Python图查询在18081，复用已有Qdrant/E5 CPU推理，无新增付费API。Python驱动neo4j6.4.0仅安装于专用venv。
- 图版本 `a7eb1afb84ba485584fd6a6e9d56f004`，绑定向量版本 `e50f2fcba0834b5b86c5970b5befddb3`；原125个向量点未重建。
- Dify应用 `7d20a448-fd0f-46ca-b062-b988fde2bfbc`，发布版本 `2026-11-08 08:52:38.585955`（API版本时间字符串）；发布图与本地DSL完全一致，已核对中文无乱码。
- Java接入、知识与业务维护导出仍未启用；没有重启MES、修改业务数据或Git提交。

## 验证结果与证据

| 检查 | 结果 | 证据 |
|---|---|---|
| Python全套测试 | 40通过，2条已有依赖/本地Qdrant警告 | stage4-python.log |
| Java quality profile | 170通过，0失败/错误/跳过，包含新增17项导出测试 | stage4-quality.log；backend/assistant/verification/stage4-java-export.md |
| 前端assistantStream | 5项通过，未修改前端源码 | 本轮命令执行结果；并非整站浏览器验收 |
| Python依赖 | pip check无冲突 | 本轮命令执行结果 |
| 真实Neo4j/Qdrant/API | 3个编写的冒烟问题均找到预期声明且原文回查一致；拒绝写入/私有模板/任意Cypher；原vector接口兼容 | stage4-graph-live.json |
| Dify真实问答 | 正常图问答和业务根因/交期边界问题成功；最终发布前再次运行成功 | stage4-dify-live.json、stage4-dify-publication.json |
| 真实故障演练 | 停止独立Neo4j后Dify明确降级vector；显式trace返回503，原vector200；之后恢复只读 | stage4-fault-injection.json、stage4-dify-live.json |
| 维护互斥 | 两个启动/维护脚本持有整段窗口锁；竞争锁时在修改Docker前拒绝 | rag/tests/test_graph_scripts.ps1；实际重复导入同包保持快照id |
| 原业务保护 | 本阶段开始记录的627个backend/src、frontend/src文件hash均未变化；私有env被忽略，Git可见资产无本地密钥值命中 | stage4-preservation.json |

这里的公开问答测试是人工编写的冒烟样例，不是独立测试集上的准确率评测。后端quality不是全生产环境验收；本阶段7条新增SQL尚未连接真实MySQL执行，不能借用第三阶段14条投影的验收结果。

一次独立代码审阅后修复了三个问题，均先复现后通过回归：证据过滤后出现不连根的二跳路径、无效替换包让旧业务快照仍显示READY、维护脚本并发可能交错切换只读状态。另外，真实Dify运行发现模型错误声称图不可用，已改为结束节点按工具结果输出状态并拒绝矛盾声明；最后发布核对修复了Windows shell输出编码导致的中文乱码。

## 使用与需要配置的地方

现在可以打开[Dify第四阶段工作流](http://127.0.0.1:18080/app/7d20a448-fd0f-46ca-b062-b988fde2bfbc/workflow)，输入“Mura与分段伽马校正、APSO有什么关系？请给出处”。模型和知识服务密钥已沿用，不需要再配置API。

需要可视化时打开[Neo4j Browser](http://127.0.0.1:17474)，连接bolt://127.0.0.1:17687，用户neo4j，密码仅从本地backend/assistant/deploy/.env.neo4j.local读取MES_GRAPH_PASSWORD。可执行rag/graph-visualization.cypher中的分域/版本查询。详细步骤见[部署指南](../../../backend/assistant/deploy/STAGE4-GRAPHRAG-SETUP.md)。

真实业务导出以后才需配置独立维护key和订单白名单并进行数据库/权限验收；这不是Dify模型key。目前不用打开这个开关。

## 本阶段的边界与下一阶段

- 这是固定实体/关系模板的局部GraphRAG，并非微软GraphRAG的社区聚类流水线。
- 文献中研究声明不等于工厂标准或批次根因；18张项目卡仍为DRAFT，尚未发布。原文匹配证明出处存在，不保证模型所有解释正确。
- 业务图只覆盖可证明的订单→订单行→计划→工单→检验关联；真实订单、物料批次、设备、售后尚未同步。多订单隔离与替换主要以离线仓储替身验证，真实Neo4j只验收了标注synthetic的示例。
- Dify当前是7个处理节点的知识工作流，不是7个Agent。下一阶段再把经过授权的实时业务API和本阶段知识工具交给“1总协调+6业务Agent”，保持数量计算在Java、文献/图谱仅提供证据。
- 本轮未切换MES聊天入口、未部署本地生成模型、未微调，也不需要租GPU。
