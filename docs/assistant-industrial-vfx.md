# MES 工作台视觉特效升级（2026-11-27）

本次保留现有白色主题、字体字号、文案、三栏结构和业务逻辑。仅增加独立视觉组件及真实执行状态的展示映射，没有修改数据库、接口、权限、调度算法或确认执行流程。

## 参考文件与实现取舍

实际检查了 `The Last Boring Slide (Copy)(1)(1).html` 的 Three.js/WebGL2 场景、GLSL 后处理、Bloom 阈值/模糊合成、动画时间轴及 `portal-in/out`、`flaps`、`fold`、`wash`、`line` 转场，并抽取 office、loop、swarm、lamp 场景截图进行对照。

迁移的是分层几何、玻璃边缘光、轨道、柔光合成和短时揭示的思路；未复制其字体、音频、内嵌资源、运行时或整页 iframe。采用 Three.js + 自定义 GLSL + CSS / 原生 Web Animations，没有额外引入 GSAP。对话窗口使用短 portal 入场；关闭立即执行，避免权限或会话变化时保留旧证据。

## 主要实现文件

| 文件 | 用途 |
| --- | --- |
| `frontend/src/components/assistant/effects/visualEngine.js` | 延迟加载、共享单个 WebGL 渲染器、帧率和尺寸限制、可见性及资源释放 |
| `frontend/src/components/assistant/effects/visualScenes.js` | 分层半透明核心、轨道、粒子、Bloom 合成、白底流光 Shader、四种业务几何图标 |
| `frontend/src/components/assistant/effects/VisualSurface.vue` | 2D 显示画布、异步加载防竞态、鼠标视差、静态降级 |
| `frontend/src/components/assistant/effects/AICore.vue`、`AuroraBackground.vue` | AI 核心与欢迎背景 |
| `frontend/src/components/assistant/effects/AnimatedBorder.vue`、`spotlight.js` | 输入框流光、聚光及卡片鼠标倾斜 |
| `frontend/src/components/assistant/effects/AgentParticleNetwork.vue` | 真实角色节点、调用方向、结果回传、工具执行圆环 |
| `frontend/src/components/assistant/effects/DataReveal.vue`、`SceneTransition.vue` | 精确数值揭示、短场景转场 |
| `frontend/src/utils/workbenchVisualState.js` | 核心状态与已观测协作网络映射 |
| `frontend/src/views/chat/AgentWorkbenchView.vue`、`workbench-theme.css` | 接入上述组件，保留原快捷入口与单一输入框 |
| `frontend/src/components/assistant/WorkbenchComposer.vue`、`AgentInspector.vue`、`AgentCollaborationStream.vue` | 输入、右侧拓扑、中间协作记录的视觉接入 |
| `frontend/src/components/assistant/AnswerEvidence.vue`、`AnswerChart.vue` | 真实指标逐位揭示及已有图表的生长动画 |

## 状态真实性

- 普通问答不生成业务 Agent 网络。
- 计划中尚未调用的角色不生成执行节点或流动连线。
- 显式 `HANDOFF` 展示实际方向；现有查询运行时通过确认规划后的 `AGENT_STARTED` 展示真实调度，通过成功 `AGENT_COMPLETED` 展示角色结果返回。
- 失败、取消和中断不会显示成功回传；历史会话不重播完成后的数据流。
- 等待确认、待补充、部分完成、结果待核对和失败方案有独立核心状态。收到 HTTP 响应不等于业务操作成功。
- 中间协作记录和右侧面板继续使用同一份 SSE 事件；没有新增业务请求或人为延迟。
- 数值动画只揭示最终实际数字，不递增展示虚构的中间统计值。

## 性能与降级

- 所有核心、图标、背景共用一个 WebGL 上下文，渲染到普通 2D 显示画布；不创建全屏透明 WebGL 覆盖层。
- DPR 上限 1.5；背景最长边 768 像素、15fps；几何表面最长边 512 像素、最高 30fps。
- 根据设备报告的逻辑处理器数/内存选择低性能模式（DPR 1、最高 20fps）。这是设备能力启发式，不代表对所有实体低端设备完成性能实测。
- IntersectionObserver 暂停屏幕外渲染；页面隐藏暂停渲染循环；组件销毁释放几何、材质、RenderTarget、监听器、观察器和渲染器。
- `prefers-reduced-motion` 显示静态图标并释放 GPU；WebGL 创建失败或上下文丢失同样降级，不影响输入和业务操作。

## 验证结果

- `npm run build` 通过；保留项目原有 `auth.js` / `mes.js` 静态与动态重复导入警告。
- 相关 Node 回归测试 **97 项通过，0 失败，0 跳过**。覆盖意图路由、权限、会话隔离、操作确认、真实工作流状态、逐字缓冲及新增视觉状态。
- Windows Chrome 浏览器验收通过，页面 JavaScript 错误 **0**。检查 1440、1920、390 宽度；单输入框、中文输入法 Enter、Shift+Enter、发送清空及中心到底部移动；Dify/知识图谱窗口及 Escape 关闭；历史切换。
- 使用本机授权账号实际发送“查询物料库存”，返回 **8 条**真实物料记录；真实 SUP / SUPPLY 节点、调度及回传方向、流式回答、表格均正常。没有执行业务写入。
- 独立受控组件测试验证并发状态、工具圆环、回传、取消、数值原文、四类三维图标及图表。受控事件和数值不作为业务验收证据。
- 验证单上下文、减少动态效果切换、真实 WebGL context loss、浏览器可见性信号、模拟四核能力下帧率上限、屏幕外停止和卸载后上下文/视图均为零。
- 独立代码审查发现并修复“预览响应完成误显示业务成功”及测试夹具 SVG 高度问题；最终无剩余重要发现。

截图、动态录像、机器可读报告位于本机忽略目录 `backend/assistant/rag/data/industrial-vfx/`。其中 `verification.json` 区分真实库存查询与受控组件测试。

复验：项目按原方式启动；运行 `python frontend/tests/workbench-industrial-vfx.browser.py` 可执行无凭据组件验收。测试模块的 `verify(token)` 支持使用本机已授权登录令牌运行真实只读查询，勿把令牌写入仓库或日志。

刷新当前前端即可看到效果，本轮不需要重启 Spring Boot、Dify、Qdrant 或 Neo4j，也没有上传到 GitHub。
