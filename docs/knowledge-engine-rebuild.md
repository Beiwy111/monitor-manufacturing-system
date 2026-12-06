# 知识图谱渲染与空间布局重构验收

本轮保留白色工作台、来源/权限筛选、详情、检索轨迹、资料入库，以及原聊天与业务接口。未提交或推送 Git，未删除、合并或改写原始知识节点。

## 根因与实现

| 原问题 | 实际修改 |
| --- | --- |
| 中心拥挤、外围排成行 | 语义实体关系参与 Louvain；文档/片段引用在分区后归属。社区外层碰撞布局、社区内层 D3 力布局，替换按行摆放。2D 与原生三轴 3D 共用语义分区和选点。 |
| 只取高分节点造成断链 | 先保留命中、桥接、代表实体，并补齐真实连接路径，再填充长尾；同时约束节点与边预算。典型默认约 115 个展示节点、180 条边，放大预算最高 150 节点。 |
| 大量“共现”节点和实验环境词占据中心 | 唯一主语—关系—宾语链折叠为展示边，保留原始关系 ID、证据和还原入口；依据出处上下文降低参考文献/实验硬件节点优先级，非按名称删除。 |
| 三维像透明气泡 | 改用写深度的受光实体材质、方向光与半球光；调整真实关系边对比度。无检索回执时保留普通网络可见，不虚假暗化。 |
| 全屏仍有弹窗边距 | 知识工作台 Teleport 到 body，填满视口；沉浸模式隐藏侧栏而不重建图谱，退出恢复。背景 inert，关闭恢复焦点；Dify 窗口维持原逻辑。 |
| 漂浮和连线脱节 | 2D 仅更新图形变换与同一边路径，布局坐标保持不变；3D 标签/边/点共用显示位置。约 2–4px 漂浮，选中/悬停/拖动暂停，支持减少动态效果。 |
| 地形不知表达什么 | 实际向量 PCA + 64×64、带宽选择的 KDE；密度色标与等高线、5 个原文主题、资料数、代表原文及点击溯源。完整密度采用当前授权筛选范围，LOD 仅限制散点，不能删掉未显示主题的山峰。 |
| 地形超出视口 | 三维镜头按实际坐标、视口比例和完整曲面范围适配；地形单独采用较高俯角；主题标签避让并可使用引导线。 |
| 新字段造成向量空间不可用 | Java `KnowledgeSpaceClient` 原来只允许旧字段，拒绝新增地形/主题信息。补充有界白名单、引用 ID/数量/带宽校验，同时兼容旧格式。 |

同名跨文档实体继续复用已有 `EXACT_NORMALIZED` 同类型、同权限域的规范 ID。实际新上传资料发现 6 组跨文档规范实体关联。`Mura defect`、`Mura Defects` 的类型不一致仍未强制融合：只读审查和回滚建议保存在本机验收目录。

## 参考实现与取舍

阅读了 [G6 复合布局](https://g6.antv.antgroup.com/en/manual/layout/combo-combined-layout)、[force-graph](https://github.com/vasturiano/force-graph)、[3d-force-graph](https://github.com/vasturiano/3d-force-graph)、[three-spritetext](https://github.com/vasturiano/three-spritetext) 文档、源码与许可证。实际 Chrome 打开了 3d-force-graph 的 directional-links-particles、large-graph、collision-detection、dynamic、click-to-focus、fit-to-canvas、bloom-effect 七个 Demo，均返回 200、绘制 Canvas 并通过拖动/滚轮交互。

G6、force-graph、3d-force-graph、three-spritetext 为 MIT；另参考 [ECharts-GL SurfaceView](https://github.com/ecomfe/echarts-gl/blob/master/src/chart/surface/SurfaceView.js)（BSD-3-Clause）、[Plotly surface](https://plotly.com/javascript/3d-surface-plots/)（Plotly.js MIT）。未复制分发上述实现，也未新引入另一套渲染器。继续复用项目的 Graphology/Louvain、D3-force/D3-force-3d、ECharts Canvas、Three.js/OrbitControls，保持已有选择、权限、溯源和四种三维模式共用一个 WebGL 生命周期。

本地参考 HTML 使用统一场景生命周期、双渲染目标纹理过渡、portal 四边形映射、分块翻页 Shader，以及阈值提取/下采样/上采样 Bloom 合成；它没有直接使用 UnrealBloomPass。借鉴的是连续空间、光照和短缓动，不引入其 2.8–3.2 秒演讲转场、全屏翻页或持续重 Bloom，以免遮挡业务图谱。

真实 372×384 向量的对比：PCA 前两维保留 21.96% 方差，10 近邻保留率 31.02%；隔离环境 UMAP 为 56.69%，但冷运行 30.83 秒且密度会扭曲。生产保留确定性 PCA，界面显示方差和“投影密度不等于质量/检索得分”。没有手工补山峰。详见 `backend/assistant/rag/SEMANTIC_SPACE.md`。

## 真实入库与接口验收

两份具有原始来源及 CC BY 4.0 标记的 PDF 经 Chrome 页面文件选择器上传，没有拦截或伪造业务 API 响应。

| 文件 | 新片段 / 384 维非零向量 | 实体 | 关系 |
| --- | ---: | ---: | ---: |
| Engine-Rebuild-Verification-P01-YOLO-DEI.pdf | 52 | 61 | 45 |
| Engine-Rebuild-Verification-P03-Crosstalk.pdf | 42 | 47 | 53 |

全部 9 个阶段实际成功。逐项核对 Qdrant 向量 ID/原文、Neo4j 文档/片段/实体/证据关系；原有 P02 和第一次上传 P01 的文件及明细校验值保持不变。新关系为自动抽取的 **CO_OCCURS 共现**，不意味着已确认根因或因果。

第二次入库时，页面从 **424 片段 / 813 原始节点**自动更新为 **466 片段 / 944 原始节点**，出现新增通知，渲染器 ID、镜头位置和目标均相同。最终全库为 21 份可访问文档（含 18 份公开文档），466 个真实向量点、5 个投影主题。展示预算不影响原始数据总数、搜索和溯源。

公开目录分页与真实库核对通过：290 个公开片段、11 条经过来源验证的 Claim、13 条证据链接。两次上传的原文下载校验、限定文件检索、最终 MES 语义接口也通过。

## 测试与查看

- 全前端 Node 测试：396 通过；Python 地形测试 9 通过；Java 网关测试 6 通过。
- 前端生产构建通过，保留既有纯注解/动态导入提示。
- Chrome 实际数据：全视口、沉浸模式、四种三维模式共用渲染器、原文主题面板、真实上传自动入图通过，无页面/WebGL 错误。
- 662 节点真实导出：默认 114 展示节点（含聚合）、180 边，二维碰撞检查 0；局部展开、搜索、还原通过。数值与当前资料量/缩放有关，不是硬编码目标。
- 3,000 节点压力样本：布局约 3.5 秒，近距离 150 展示节点，6 次绘制调用，采样帧约 3.8ms；隐藏暂停和反复切换资源有界。此为本机样本，不是跨设备 FPS 保证。
- 实际文档/片段/曲面鼠标拾取、旋转取消镜头动画、空白复位通过。卸载几何计数为 0，并释放 WebGL 上下文；Three r185 的共享 DFG 查找纹理计数可能保留为 1，不将其当成应用纹理泄漏。

本机证据：`backend/assistant/rag/data/engine-rebuild/`（已忽略，不含凭据）；`tmp/semantic-layout-browser/`、`tmp/graph-reference/browser/`、`tmp/frontend-final-tests.txt`。

使用现有启动方式。此次已重新加载知识 API 与 MES 后端使网关生效；前端 Vite 自动更新。无需新增 Key。打开“联合知识图”，可直接查看全屏工作台、切换 2D/3D/知识地形，点击主题看来源；上传其他资料后留在图谱页即可观察真实完成通知。若会话过期，重新登录原 MES 账号即可。

## 主要修改文件

- `frontend/src/components/assistant/WorkbenchGraphWindow.vue`
- `frontend/src/components/assistant/knowledge/KnowledgeStudio.vue`、`KnowledgeStudioHeader.vue`
- `knowledge/graphCommunities.js`、`graphImportance.js`、`graphLod.js`、`graphLayout.js`、`graphLayout3D.js`
- `knowledge/DynamicKnowledgeGraphCanvas.vue`、`KnowledgeGraph2D.vue`、`KnowledgeGraph3D.vue`
- `knowledge/graphMotion.js`、`graphLabels.js`、`graphAppearance.js`
- `knowledge/space/scene.js`、`materials.js`、`curvedEdges.js`、`camera.js`、`mapping.js`、`terrain.js`
- `knowledge/semanticSpace.js`、`KnowledgeTerrainLegend.vue` 及对应测试
- `backend/assistant/rag/src/mes_knowledge/semantic_space.py` 及测试、对比脚本
- `backend/src/main/java/com/upc/computer/assistant/v2/runtime/KnowledgeSpaceClient.java` 及测试

没有修改原业务数据库数据、Agent 调度、聊天流式协议或人脸登录配置。
