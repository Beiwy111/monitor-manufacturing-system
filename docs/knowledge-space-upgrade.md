# MES 三维知识空间升级

## 使用方式

保持现有知识管理工作台和白色界面。进入「联合知识图」后点击「3D」，在旁边选择：

- **三维图谱**：真正的三轴力导向关系布局，按现有 Louvain 社区、真实连线权重和节点碰撞计算；缩放或展开社区查看更多节点。
- **语义星图**：每个粒子对应实际 Qdrant 片段向量的 PCA 三维投影。原始高维归一化向量上的确定性 K-means 提供主题分组，名称取自实际来源文档。
- **知识地形**：同一批实际投影点的二维高斯 KDE 密度曲面；山峰表示片段较集中，不代表质量更高。筛选资料时重新计算可见片段密度。
- **检索路径**：沿现有真实检索事件或完成回执显示命中节点、核验关系及来源。没有返回的阶段和路径不会补造。

左侧「混合 / RAG / GraphRAG」仍控制知识来源展示，与空间模式分开。2D 模式继续保留。
GraphRAG 纯实体模式没有片段向量坐标，语义视图会明确提示切换三维关系图或 RAG，不会给实体套用片段位置。
拖动旋转、右键平移、滚轮缩放；点击节点看右侧原文。放大可展开 LOD，社区可展开或折叠。
点击回答中的已核验引用编号，例如 [S1]，打开该回答的三维路径并定位确切片段。外部原文链接仍在来源列表中。
语义空间只给真实片段提供向量坐标；定位没有向量的实体或文档时自动返回关系图，不生成假坐标。

## 数据与架构

新增只读接口：`GET /api/assistant-v2/knowledge/space`。Vite 沿原代理规则去掉 /api 前缀；MES 路由为 /assistant-v2/knowledge/space。
公开资料要求有效 MES 登录；上传资料和合并范围沿用现有 ADMIN 权限。内部知识 Key 由现有本机配置读取，不增加浏览器密钥。
接口返回坐标、统计簇、密度、版本与说明；不返回原始 Embedding、数据库密码或内部 Key。
每次读取都复核当前发布版、撤回文件、已完成上传任务及模型签名，缓存由实际向量内容和授权范围共同决定。删除、换版或模型变化不会复用旧投影。

使用已有 NumPy 实现 PCA / K-means / KDE，新增前端依赖 d3-force-3d。没有更换 Embedding 模型，也没有改变现有 MySQL、Qdrant、Neo4j、聊天执行及 RAG 排名。
PCA 是有损投影；本机合并范围前三轴累计解释约 28.5% 的方差。因此空间接近不能替代实际向量相似度，更不能作为事实关系或根因。
不生成 Query 的假位置。聚类不等于实体融合，沿用已有可审计的实体规范化与候选审核流程。本轮没有为视觉连通性修改 Neo4j。
检索详情展示后端实际保留的向量余弦相似度及召回位置。它是混合检索的向量组成部分，不是 RRF 融合分、不良率或正确概率；关键词独立命中、图谱独立扩展没有向量评分时留空。没有改变现有 RRF 排序顺序或证据筛选。
旧上传任务缺少历史逐任务模型回执时，仅接受现有固定版本 E5 collection 与当前签名一致的数据，并返回该限制；新任务保存模型签名。不同模型不合并投影。

## 工程改动

后端：
- `backend/assistant/rag/src/mes_knowledge/semantic_space.py`：真实向量读取、确定性投影、聚类、KDE、缓存和授权范围复核。
- `backend/assistant/rag/src/mes_knowledge/api.py`：内部受控读取接口。
- `backend/assistant/rag/src/mes_knowledge/ingestion/jobs.py`：新任务模型签名回执。
- `backend/assistant/rag/src/mes_knowledge/retrieval.py`、`graph/search.py` 与 Java `KnowledgeEvidenceClient.java`：保留真实检索评分来源，图谱与向量去重后不丢失已测得分。
- `backend/src/main/java/com/upc/computer/assistant/v2/runtime/KnowledgeSpaceClient.java`：固定内部地址代理及数据契约校验。
- `backend/src/main/java/com/upc/computer/controller/WorkbenchKnowledgeController.java`：沿用登录与管理员检查。

前端：
- `knowledge/graphLayout3D.js`、`graphLayout3D.worker.js`：三维力、碰撞、社区和分量布局，支持终止 Worker。
- `knowledge/KnowledgeGraph3D.vue`、`knowledge/space/`：共享 Renderer / Camera、实例化水晶节点、文档薄片、粒子、弧形边、密度 Shader、镜头和模式插值。
- `knowledge/DynamicKnowledgeGraphCanvas.vue`：LOD 与真实三维 Worker 集成，取消过期任务，等待当前坐标后首次挂载三维场景。
- `knowledge/semanticSpace.js`、`useSemanticSpace.js`：数据校验、筛选映射、授权变更同步清空、请求取消及拒绝旧响应。
- `knowledge/KnowledgeStudio.vue`、`GraphToolbar.vue`、`GraphNodeDetailPanel.vue`：模式入口、准确数量、空间说明与证据详情。
- `WorkbenchMarkdown.vue`、`KnowledgeSources.vue`、`WorkbenchGraphWindow.vue`、`AgentWorkbenchView.vue`、`utils/knowledgeCitationLinks.js`：仅对已核验引用建立节点定位，不转换未知引用或代码块内文字。

以上 knowledge/ 相对路径位于 frontend/src/components/assistant/knowledge/。

## 渲染和性能边界

三种空间及检索路径共享一个 Three Renderer；相同片段 ID 在真实坐标之间插值，不匹配的节点渐隐渐现。
入场中心来自真实社区成员的中心，不写回数据。动画只控制视觉，不阻塞后端或生成执行事件。
节点使用 InstancedMesh / Points，连线使用批量 BufferGeometry。按需标签、视口判断、边数量预算和 LOD 限制绘制量。
限制设备像素比，耗时较高时降低像素比和帧率；页面隐藏暂停、卸载释放 GPU、支持 reduced-motion，WebGL 不可用时回到 2D。
本机投影上限 5000 个实际向量，每次最多一个投影计算；超过上限会明确失败，不拿截断点集冒充全库。

## 运行和验证

本机已安装依赖，并重新加载知识服务与 MES 后端；不需要填写新 Key。前端开发模式刷新即可。
新电脑/拉取代码后：frontend 运行 npm ci；后端及知识服务继续使用已有启动方式与本机配置。
细节见 `backend/assistant/rag/SEMANTIC_SPACE.md`。

实际只读接入：公开 290 + 上传 82 = 372 个向量；合并工作台显示 19 份文档、662 个图谱节点（包含实体、关系、文档，不能与向量数混为一谈）。
Python 17 项、Java 8 项针对性测试通过；内部 HTTP 和 MES 登录后的 public/uploads/all 均验证，第二次读取命中缓存。
未登录被拒绝；非管理员私有范围拒绝在控制器测试中验证。没有猜测普通用户密码，也没有新增账号。
前端完整单元测试 336/336 通过，后续来源模式调整的 13 项针对性测试也通过；生产构建通过（保留原有大包和动态导入提示）。Windows Chrome 工作台实际资料浏览 9 项检查通过、3000 节点压力图 7 项检查通过；资料入库和原知识工作台浏览器回归也通过。
评分保留另通过 17 项 Python 和 23 项 Java 测试；真实查询四个片段中两项有实际向量分数、两项图谱独立命中无评分。浏览器实际展示 0.8887（原值 0.88865846）且标明非概率；另验证图谱独立命中不显示虚构分数。三种检索模式修改前后证据 ID 顺序一致。
另有 6 项真实鼠标交互检查通过：文档与片段的悬停和点击精确定位、地形选中实际最近片段、手动拖动中断镜头、空白点击复位、共享渲染器、卸载后 GPU 几何与纹理资源归零。
3000 节点完整展开使用 5 次绘制调用、5 个几何资源；过渡期间单帧采样 13 ms，不将单次 CPU 帧耗时描述成稳定帧率。

浏览器资料使用实际只读导出和真实 SSE 回执重放，覆盖模式切换、保持同一 Renderer、372 点映射、片段定位、真实一/二跳证据、引用打开图谱、隐藏暂停、降级。
实时接口另外通过现有管理员账号实际访问。浏览器重放不声称是另一轮实时业务检索。
3000 节点仅是明确标注的压力测试图，不进入业务数据库或知识库。

可复跑：
```powershell
# 在项目根目录
python frontend/tests/knowledge-space-real.browser.py
python frontend/tests/knowledge-space-renderer.browser.py
python frontend/tests/knowledge-score.browser.py
python frontend/tests/knowledge-network.browser.py
python frontend/tests/knowledge-studio.browser.py
python frontend/tests/knowledge-ingestion.browser.py

# frontend 目录
$testFiles = rg --files src | Where-Object { $_ -match '\.test\.js$' }
node --test --test-concurrency=1 $testFiles
npm run build
```

实际截图与报告在 backend/assistant/rag/data/knowledge-space/；
真实 API 接入/缓存证据在 backend/assistant/rag/data/semantic-space-verification/；
这些本机实际资料产物沿用 .gitignore，不随代码上传。

