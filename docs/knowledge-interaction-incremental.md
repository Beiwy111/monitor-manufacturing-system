# 知识图谱交互与增量入图（2026-11-28）

本轮仅修改知识工作台及其测试，复用 ECharts Canvas、Three.js 和已有布局 Worker。白色主题、三栏、筛选、来源详情、RAG/GraphRAG 模式、聊天与业务执行接口保留；没有改写 Neo4j、Qdrant 或业务数据库。

## 可见行为

- 2D 滚轮以鼠标所在位置为中心平滑缩放；3D 在鼠标射线与相机目标平面的交点缩放。两者范围均为 25%–500%，同步顶部百分比及按钮。
- 空白拖动与节点拖动区分，移动超过点击阈值不会误选；节点点击聚焦，空白点击恢复全局。搜索仍覆盖当前权限与筛选范围内的完整数据。
- 节点尺寸按类型、重要性、桥接作用和屏幕邻距共同限制；碰撞布局保留已有节点锚点。保留最多 120 个显示节点、180 条显示边的预算，片段按需展开。
- 节点轻微浮动与布局坐标分离；2D 浮动小于 1 屏幕像素，拖动时暂停。少量实际边上绘制弱光点，选中时局部增强；真实检索动画仍只使用后端证据回执中的路径。
- 2D 动效约 25 次/秒；3D 根据帧耗时降频，限制像素比。隐藏页暂停，减少动态效果设置生效，卸载释放渲染资源。

## 入库联动

1. 在“资料入库”上传文件，继续使用现有后端解析、切片、向量化、实体/关系抽取及入库流程。
2. 文件处于排队/运行时，即使切回“图谱浏览”，上传组件仍以现有轮询间隔检查完成状态；浏览器页面隐藏则暂停，恢复时继续。
3. 只有观察到真实完成状态，才请求当前账号授权的完整任务详情，核查完成状态、片段与关系引用后合并。初次加载的历史完成列表不冒充新事件。
4. 当前来源允许显示时增量合并新文档、片段和有依据的关系；选取最多 16 个新增代表节点参与全局预算。其余仍可搜索和展开，没有为了连通而补造边。
5. 右栏出现“新增知识已入图”，点击“定位新增文档”可查看实际资料及来源。如果当前筛选排除了文件，提示“文件已入库，当前筛选未显示”，自动更新不会清除用户筛选。
6. 重复完成通知去重；删除或重试会撤销旧任务对应证据；账号、权限变化和卸载时取消请求，晚到响应不能恢复旧数据。

修复了原先两个问题：上传页隐藏后不再检查完成状态；“查看图谱”通过 key 重建整个工作台。另修复隐藏面板被按零尺寸 resize，返回图谱意外缩至 25% 的问题。增量布局显式保留当前屏幕变换，避免世界范围扩大引起旧节点整体缩放。

## 主要修改文件

路径相对仓库根目录：

- `frontend/src/components/assistant/WorkbenchGraphWindow.vue`：保留工作台实例，传递完成、失效、定位事件。
- `frontend/src/components/assistant/knowledge/KnowledgeStudio.vue`、`GraphNodeDetailPanel.vue`：串行接收增量事件、身份/失效检查、新增提示与定位。
- `frontend/src/components/assistant/knowledge/ingestion/KnowledgeIngestionWorkspace.vue`、`ingestionCompletion.js`、`useKnowledgeDatasets.js`、`knowledgeLibrary.js`：隐藏标签页轮询、详情校验、去重、合并及失效处理。
- `frontend/src/components/assistant/knowledge/DynamicKnowledgeGraphCanvas.vue`、`graphIncremental.js`：新增节点优先级与共享显示预算。
- `frontend/src/components/assistant/knowledge/KnowledgeGraph2D.vue`、`graphMotion.js`、`graphLayout.js`：鼠标缩放、尺寸、动画、布局锚点与屏幕变换保持。
- `frontend/src/components/assistant/knowledge/KnowledgeGraph3D.vue`、`graphLayout3D.js`、`space/scene.js`、`space/camera.js`：三维缩放、局部动效、入场及生命周期。
- `frontend/src/components/assistant/knowledge/useSemanticSpace.js`：同权限、同来源的增量刷新等待期间保留已有投影；权限/来源/发布版本变化立即清空。
- 对应单元测试及 `frontend/tests/knowledge-incremental.browser.py`。

## 验证结果与边界

- 前端 Node 测试 374 项通过，0 失败、0 跳过；生产构建通过。构建仍有既有的混合静态/动态导入提示。
- Windows Chrome，实际已授权目录及 PDF 任务导出数据回放：节点总数 335 → 662；Canvas、ECharts 实例、控制器均未重建；20 个保留的原始节点位置最大变化小于 0.001px。隐藏上传页继续检查、任务完成入图、新文档/片段展示、来源定位、重复通知幂等、2D/3D 滚轮和隐藏停止渲染，共 9 项通过。
- 图谱预算浏览器测试 8 项通过：默认 96 节点、180 条连线，测得 0 对节点图形重叠；2D/3D 默认节点集合一致，搜索、展开、折叠和模式切换正常。
- 三维真实记录指针测试 6 项通过，文档/片段/曲面拾取、旋转中断聚焦和空白复位正常；卸载后 GPU 几何体、纹理计数为 0。
- 3000 节点人工性能夹具测试 7 项通过：首次布局约 1.76 秒，显示仍限 120 节点/180 边，采样帧耗时约 4.7ms、6 次 draw call。此为本机单次采样，不代表长期平均帧率。
- 原有入库页面浏览器测试通过，覆盖上传、失败重试、删除和片段定位。

**边界：** 本轮上传浏览器测试使用真实 PDF 字节和已存储的真实解析结果，HTTP 上传及任务完成时序被拦截回放；没有重新执行一次线上 PDF 解析/Embedding/Neo4j 写入，因此不将回放结果称作新的真实入库验收。没有填造片段、关系或业务数据。

复测（仓库根目录，前端开发服务已启动）：

```powershell
python frontend/tests/knowledge-incremental.browser.py
python frontend/tests/knowledge-budget.browser.py
python frontend/tests/knowledge-network.browser.py
python frontend/tests/knowledge-space-renderer.browser.py --catalog backend/assistant/rag/data/graph-alignment-20261127/public-catalog.json
python frontend/tests/knowledge-ingestion.browser.py
cd frontend
$testFiles = @(rg --files src -g '*.test.js')
node --test --test-concurrency=1 @testFiles
npm run build
```

真实导出文件及测试输出保留在本机被忽略的数据目录；换机复测需准备自己授权范围的导出数据。截图和报告位于 `backend/assistant/rag/data/knowledge-budget/`，增量报告为 `incremental-report.json`。

开发模式刷新浏览器即可，无需新增 Key、重启后端或运行数据库迁移。演示时可在资料入库选 PDF，排队后切回图谱浏览，等待右栏提示，再点击“定位新增文档”；全量资料仍通过筛选、搜索和社区展开查看。
