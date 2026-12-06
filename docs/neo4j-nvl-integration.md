# MES Neo4j 官方 NVL 接入说明

更新日期：2026-11-28。

## 渲染与数据

知识管理工作台的 Neo4j 页面使用 `@neo4j-nvl/base` 2.1.0 和 `@neo4j-nvl/interaction-handlers` 2.1.0。Vue 组件直接创建 NVL 实例，Canvas 绘制、关系箭头和布局由 NVL 实现。旧 ECharts Neo4j 画布及自编坐标排列已退出该页面的运行路径。其他 GraphRAG 页面保留原来的三维知识图谱、语义星图及知识地形组件和依赖。

数据来自既有 `/assistant-v2/knowledge/neo4j` 后端查询。MES 登录身份、私有文档所属用户、公开版本与撤回资料校验保持不变。浏览器不连接 Bolt、不接收数据库密码、不提交任意 Cypher。原始节点 elementId、labels、授权 properties、关系 elementId、type、起点与终点均保留在前端数据模型及详情面板中；来源和知识证据仍取自原始属性。

后端已有 2000 节点 / 5000 关系的返回上限以及属性白名单。长证据文本会由后端截断，并附 Truncated 标记；NVL 接入没有放宽这些限制。“全部已载入图谱”仅代表当前授权快照，不能将其当成超出返回上限的数据库全量。大库可按文档读取，管理员也可通过原生控制台继续查询。

## 展示与交互

默认改为“核心知识概览”：依据原始 entityKind、名称及真实关联，优先展示缺陷概念、检测方法和有意义的业务概念。普通 Mention、编号词条、泛泛词条不再占据默认概览；相同名称只取一个原始记录作为视图代表，不合并数据库实体。保留连接核心实体所需的真实 Claim / 证据片段，不虚构实体间连线。重复的同向、同类型证据连线优先展示一条，反向关系仍独立保留。展开邻居、搜索或“全部已载入图谱”可以查看其他真实记录。没有这些语义类型的资料仍使用文档路径概览。

默认布局为官方 `forceDirected`；可切换官方 `hierarchical` 和 `circular`。缩放、平移、节点拖拽、点击、双击和悬停使用官方交互处理器。搜索结果可定位节点，双击或详情按钮展开已载入的真实邻居。右侧显示原始节点、关系属性和证据，可以隐藏以扩大画布。

核心视图中每个节点均显示完整名称，采用官方 `Node.html`，使用 textContent、自动换行和固定屏幕字号，没有省略号截断。修正了覆盖层以节点直径框左上角为原点的偏移，避免文字背景遮住节点。大图最多使用 120 个 HTML 标签及选中节点，其余节点保留 NVL 原生 caption；不再直接隐藏名称。原始文档标题完整保留，文件名显示时去掉 P01 / P02、编号、验证前缀与扩展名，例如 P02-Mura.pdf 显示为 Mura。页码证据显示为“证据 · 第 N 页”。原始属性不修改。

连线使用更深的蓝灰色和较粗线宽，关系文字随缩放调整，悬停或点击可以读取完整关系类型。密集视图默认只展示选中邻域的关系文字，可打开“关系名称”显示所有已绘制关系的真实类型。

布局仍由 NVL forceDirected 计算。为了适应宽屏，初始适配或主动重置时，用官方 setNodePositions 对已生成的整张图统一横向疏开（单次最多 1.9 倍），再通过官方 fit 预留名称与底部工具栏空间；不对单独子图排序摆放、不计算另一套力导向布局、不产生新关系。用户拖拽固定的节点不会执行该整体调整。主动缩放或平移后保留用户视角；增量刷新不执行横向适配。NVL 层次布局使用 right / bin，Vite 为其官方 Worker 预打包 bin-pack，避免 Worker 中 CommonJS 导入失败。

## 增量更新与动态效果

文件发布事件触发后端重新查询已入库的 Neo4j 数据。快照按原始 ID 比较，用 `addAndUpdateElementsInGraph`、`updateElementsInGraph`、`removeNodesWithIds` 和 `removeRelationshipsWithIds` 更新同一个实例。普通刷新不会先清空画布；新增记录自动进入视图并短暂高亮，既有记录属性更新会同步显示。已有节点在邻居加入时暂时固定，待 NVL 布局完成再释放。不会每次重新创建实例或强制重新适配视角。

授权身份、数据来源或文档范围变化时清理旧范围；失效事件和读取失败会清除旧图及文档列表，避免继续展示失效的私有资料。

原生能力包括布局运动、官方 fit 聚焦过渡、节点拖拽、新增元素和样式更新。应用的短暂金色高亮通过官方样式 API 实现。没有实现边上流动粒子、持续漂浮或呼吸特效；不会为这些效果引入另一套图谱引擎。收起扩展通过官方移除 API 和布局重算完成，不声称存在独立的渐隐动画 API。

## 兼容性与许可

运行环境为 Vue 3 / Vite 8；NVL 使用官方 Canvas 渲染器显示文字，其 forceDirected 加速需要现代浏览器的 WebGL2。官方包说明覆盖 Canvas2D / WebGL2 浏览器；不承诺旧版 IE 或禁用图形能力的浏览器可用。界面提供初始化错误提示。遥测通过 `disableTelemetry: true` 关闭。

NVL 2.1.0 的 `LICENSE.txt` 是专用许可，不是 MIT/Apache 通用开源许可。许可写明只能与受 Neo4j Aura Terms of Service 约束的 Aura，或受 Neo4j Subscription Agreement 约束的 Neo4j 商业数据库产品配合使用。当前部署是否具备这类授权：**待确认**。用户已要求记录此条件；本次代码接入和功能验证不代表获得商业部署授权。部署前应由使用方确认适用协议或向 Neo4j 核实。

许可原文另随前端发布在 `public/licenses/Neo4j-NVL-LICENSE.txt`，第三方声明已登记这两个包及版本。

NVL 自身包含 d3-force 等传递依赖，MES Neo4j 页面的代码没有直接使用这些库渲染或计算布局；调用的是 NVL 官方 `forceDirected`。没有更换 Vue 框架，也没有嵌入不安全 iframe。

“原生控制台”保持现有管理员和本机环境入口限制，使用独立标签页打开真正的 Neo4j Browser，由 Browser 自己完成认证。不传递 MES token 或数据库凭据。当前没有确认部署 Bloom，因此没有添加假入口。

## 实际验证记录

2026-11-28 在 Windows / Microsoft Edge 158.0.4370.45 中运行本地 MES（前端 `http://127.0.0.1:5175`，沿用现有后端和知识服务）。先运行官方交互示例，再验证 MES 的真实登录和后端返回；未拦截接口或注入演示图数据。

- 前端 428 项测试通过；生产构建成功。构建仍有项目既有的依赖注释、分包和动态导入警告。
- 私有库最终实际快照 663 节点 / 1957 关系；公共库 335 节点 / 325 关系。逐条核对 NVL ID、关系方向及授权快照，全部已载入视图保留所有返回记录。
- 实际鼠标操作验证节点悬停、点击、拖拽、画布平移和关系点击；验证搜索定位、邻居展开、层次布局、缩放、刷新和详情面板隐藏。
- 将本次真实接入说明 `neo4j-nvl-integration.md` 和实施计划 `2026-11-28-neo4j-nvl.md` 上传到当前验证账号的私有库。两份文档完成真实抽取和入库，保留在私有库中。第二次入库从 654 增至 663 节点，9 个新增节点自动加入并高亮，未销毁画布或重置缩放。普通刷新也保留选择状态。
- 用户主动缩放、平移、拖拽或搜索定位后，取消仍在等待的自动 fit，避免先前布局完成事件覆盖用户视角。
- GraphRAG 浏览页仍可打开；浏览器已分别切换三维图谱、语义星图和知识地形，确认各自画布挂载并保存截图。其渲染代码未改动。

验证脚本：`frontend/scripts/verify-neo4j-nvl.mjs`。默认只读验证现有数据；仅显式设置 `NVL_VERIFY_UPLOAD` 才上传指定真实文件。可用 `NVL_VERIFY_USER`、`NVL_VERIFY_PASSWORD` 指定本地验证身份，凭据不进入前端产物；默认使用项目已有演示账号。设置 `NVL_VERIFY_INTERACTIONS=1` 运行鼠标操作检查，`NVL_VERIFY_OUTPUT` 可指定截图目录。

证据：`output/nvl-verification/result.json`、`output/nvl-interactions/result.json`。截图包括 `overview.png`、`search-expanded.png`、`hierarchical.png`、`incremental.png`、`public.png`，以及 `output/nvl-interactions/relationship.png`。浏览器检查未报告页面 JavaScript 异常。

## 官方参考

- [NVL 使用文档](https://neo4j.com/docs/nvl/current/)
- [NVL API](https://neo4j.com/docs/api/nvl/current/)
- [官方示例运行页](https://neo4j.com/docs/api/nvl/current/examples.html)
- [官方脚手架](https://github.com/neo4j-devtools/nvl-boilerplates)
- [官方交互处理器](https://neo4j.com/docs/nvl/current/interaction-handlers/)
- [Neo4j Browser](https://github.com/neo4j/neo4j-browser)
- [Neo4j Bloom](https://neo4j.com/docs/bloom-user-guide/current/)

实现时同时对照了安装包内的类型定义和 `skills/neo4j-nvl-skill`。许可原文位于 `frontend/node_modules/@neo4j-nvl/base/LICENSE.txt` 与 interaction-handlers 包中。

## 2026-11-28 清晰度优化复验

本轮验证均为只读，没有新增或删除数据库记录。真实私有库的核心视图为 17 节点 / 21 关系，公共库为 27 节点 / 22 关系。所有核心节点都有完整标签，浏览器检查无省略截断、标签均位于画布内。宽屏适配后节点中心横向覆盖约 72%–79% 的画布（调整前约 46%–50%），为文字、边距与控制栏保留空间。

可用 `frontend/scripts/verify-neo4j-clarity.mjs` 复核；截图和测量数据位于 `output/nvl-clarity/uploads.png`、`public.png`、`clarity-result.json`。这些数值来自当前授权快照，不是对所有知识库布局形状的承诺。

本轮知识图谱相关测试 171 项通过，生产构建成功。使用生产预览（5176）完成 NVL 原生鼠标交互、搜索展开、刷新保持视角、全量记录、官方布局切换，以及原有三维/星图/地形入口复验，13 项浏览器检查通过且无页面异常。全量前端测试为 434 项，其中 432 项通过，2 项聊天图片测试失败（AgentWorkbenchView.test.js 的剪贴板图片和图片问题上传场景）；本轮未修改该聊天模块。
