# RAG / GraphRAG 知识网络升级与验收

本次保留白色工作台、字体、三栏结构、查询/入库/证据详情以及现有聊天业务。未修改生产订单、派工、库存或质检数据。日期：2026-11-27。

## 查明的问题

- 原 ECharts 布局把所有节点压缩到固定视口，未区分原始图谱和当前展开层级；隐藏片段后仍保留其布局空位。
- 文档/片段的高连接度干扰语义分组；私有上传的实体缺少跨文档规范身份。
- 公共知识库已存在共享实体和真实多跳关系，并非全部文档都可以合理连接。当前私有库只有一份完成入库的 PDF，不能拿它证明跨私有文档融合效果。
- 同步知识接口内部阶段不能当作实时逐跳事件。新增字段区分真实 SSE 边界和同步完成回执。

## 实现

2D 延用 ECharts Canvas；D3-force、Graphology Louvain 在 Worker 中计算真实拓扑社区、带权引力、排斥、碰撞和独立分量排列。第二个投影 Worker 只排列当前展开节点与显示聚合节点，避免隐藏片段仍占空间。布局稳定后停止模拟，保留锚点，结果用短插值更新。

大图默认社区概览，缩放至 135% 展开语义节点，160% 展开片段；点击社区、搜索节点、证据定位、分析钉选均可展开对应内容。聚合连接保留原始边列表，仅为显示用途，不写回事实图。RAG 模式突出文档索引关系，GraphRAG 模式突出实体关系，混合模式可追溯来源。页脚区分原始总数、已展开数和聚合数，不把屏幕外节点声称为当前可见。

3D 按需加载 Three.js，使用实例化球体/文档/关系几何、社区轨道、轻量 GLSL 光晕、批量线段与定向粒子。支持旋转、平移、缩放、点击和详情联动。2D/3D 保留选择及筛选，切换维度重置相机缩放。关闭视图释放实例缓冲、材质、几何和 WebGL 上下文；页面隐藏暂停绘制；减少动态效果设置使用静态显示。DPR 上限 1.5，帧率根据渲染耗时和设备能力限制；标签裁剪、连线预算及 LOD 控制大图负担。

检索事件仅传递经过白名单和权限检查的节点/边/片段身份，未增加 SQL、密钥或私有正文暴露。真实事件包括请求、上下文就绪和回答阶段；向量召回、实体匹配、图谱扩展、证据筛选明确显示完成回执。历史/完成回执不播放假实时数据流。路径高亮严格使用实际返回边，不能因为两个节点均被命中就把它们之间的其他边也标成已遍历。

实体对齐采用作用域、类型、规范名称及可核验别名。相似度只产生候选，LLM 可选审阅也不直接授权合并。公共与管理员上传资料保持隔离，来源节点、原始证据与关系审核状态保留。

## 当前真实数据与迁移

- 当前公开发布版本：18 份文档、290 个片段、11 个关系声明；公共 Neo4j 中另有历史发布版本，不应把所有历史节点累加成当前知识数量。
- 私有已完成上传：P02-Mura.pdf，82 个片段、86 个原始实体、176 条带证据的提取关系。
- 工作台全部授权资料显示 19 份文档、372 个片段、662 个节点（关系声明也作为可追溯节点展示）。
- 只读快照备份公共 Neo4j 1095 节点/1112 关系、私有 Neo4j 169 节点/690 关系和入库 SQLite。
- 私有库添加 18 项有原始依据的身份登记。实际执行回滚并重新激活，原有 169 节点、690 关系逐项比较保持不变；公共库保持只读。
- E5 生成 32 个相似度候选，没有据此生成事实关系或自动合并。68 个未确认私有实体保持原状。

备份、审计和撤销命令详见 [GRAPH_ALIGNMENT.md](../backend/assistant/rag/GRAPH_ALIGNMENT.md)。备份位于本机被 Git 忽略的 `backend/assistant/rag/data/graph-alignment-20261127/`，不应提交私有资料。

## 使用与演示

1. 打开生产协作助手 → 联合知识图 → 图谱浏览。
2. 在全部可访问资料查看社区概览，点击带环轨道的社区展开；点击节点查看片段、文档和邻接关系。
3. 切换 RAG / GraphRAG / 混合，或点击 3D 拖动旋转；2D 作为日常默认模式。
4. 在公开资料检索输入“Mura 分段伽马校正”，打开右侧“检索轨迹”，查看实体、1/2 跳关系及证据定位。
5. 对话中可问：“Mura 缺陷与分段伽马校正、CNN 分类、APSO 参数优化有什么关系？请用知识图谱关系和论文证据解释。”打开当前回答证据查看实际路径；当次问答是否选择 GraphRAG 由真实路由决定。
6. 资料入库仍使用原上传入口；新文件解析、片段化、索引完成后刷新资料，显示实际新增节点。未经审核的抽取关系不能当作已证实工业根因。

现有模型、Qdrant、Neo4j 配置继续复用，本次不需要新增 Key。可选语义审阅默认关闭，启用方法及权限边界在 GRAPH_ALIGNMENT.md。

## 验证记录

- 前端单元/组件测试：301 项通过；生产构建通过，保留已有依赖注释和分块警告。
- 后端定向 Java 测试：138 项通过；Python 对齐/图谱/入库回归：25 项通过（其中包含图谱查询用例）。
- Windows Chrome：社区展开/折叠、文档范围、关系筛选、搜索、节点详情、最短路径、同范围刷新保留选择、2D/3D 切换、缩放、资源释放与资料入库交互通过。
- 真正授权的只读问答：28.5 秒完成，552 个 SSE 事件，9 个检索事件；4 个核验片段、3 条关系路径，含 1 跳与 2 跳。经过生产前端事件归一化后，13 个节点和 13 条有向边准确对应。
- 原始公共检索、SSE、规范化路径和权限探测记录：本机 `.playwright-mcp/graph-retrieval-live-*.json`。
- 真实资料浏览器验收使用本机只读导出和真实问答回执重放，明确区别于现场在线问答；截图/报告在 `backend/assistant/rag/data/knowledge-network/`。
- 大图性能使用明确标识的 3000 节点测试图，不作为真实业务或知识记录入库。本机一次测量初始布局约 5 秒（Worker 内），展开全部 3000 节点后为 4 次批量绘制调用；逐次选择的 GPU 几何数量保持有界，隐藏页面停止绘制。结果受设备与当前负载影响，具体测量见 browser-report.json。

可复跑：
```powershell
cd D:\soft\idea\computer\frontend
$tests = rg --files src | Where-Object { $_ -match '\.test\.js$' }
node --test $tests
npm run build
cd ..
python frontend/tests/knowledge-studio.browser.py
python frontend/tests/knowledge-network.browser.py
python frontend/tests/knowledge-network-real.browser.py
python frontend/tests/knowledge-ingestion.browser.py
```

真实资料重放测试需要本机审计导出和已捕获的真实 SSE 文件；这些私有/运行期文件不随 Git 上传。其他电脑可重新生成审计和真实查询回执，或运行独立的组件测试图。

## 主要修改文件

- 布局/层级：graphLayout.js、graphLayout.worker.js、graphCommunities.js、graphLod.js、DynamicKnowledgeGraphCanvas.vue。
- 渲染/交互：KnowledgeGraph2D.vue、KnowledgeGraph3D.vue、graphAppearance.js、graphSymbols.js。
- 工作台：KnowledgeStudio.vue、GraphToolbar.vue、GraphNodeDetailPanel.vue、RetrievalTracePanel.vue、useKnowledgeDatasets.js。
- 真实检索：retrievalTrace.js、agentWorkbench.js、KnowledgeRetrievalTrace.java、KnowledgeEvidenceClient.java、NaturalLanguageRuntime.java、WorkbenchGatewayServer.java、Python graph/search.py。
- 对齐：graph/alignment.py、alignment_audit.py、schema.py、store.py、publish.py、ingestion/jobs.py、indexes.py、evidence.py、workbenchGraph.js。
- 新增对应单元、集成和浏览器测试；新增 d3-force、graphology、graphology-communities-louvain 依赖。

## 明确边界

社区颜色代表拓扑分组，不代表人工审核过的工艺分类。不同资料间无事实依据的孤立子图继续独立。Embedding/LLM 相似判断目前是审阅建议，不会自动写入事实关系；本次未调用可选 LLM 审阅。2D/3D 数据流是实际事件驱动的视觉提示，不是对模型内部思维的展示。未进行千人并发或独立显卡性能基准；3000 节点测试只代表本机浏览器渲染与布局情况。

