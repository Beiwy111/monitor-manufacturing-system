# MES 目录导航

2026-11-29 整理；backend、frontend、sql、miniprogram、Mobile-Phone-Defect 的主目录保持原位。

## 运行入口

| 内容 | 位置 |
| --- | --- |
| Java 业务后端与新助手接入 | `backend/src/main/java/com/upc/computer/` |
| 新助手业务确认、执行、审计 | `backend/src/main/java/com/upc/computer/assistant/v2/action/` |
| 多 Agent 工作流、契约与 Python RAG | `backend/assistant/` |
| 多 Agent 本机启动 | 根目录 `Start-Assistant.cmd`；部署脚本在 `backend/assistant/deploy/` |
| Vue 前端与新助手界面 | `frontend/src/`；对话路由 `/assistant` |
| 人脸识别 / 活体 | `face/compreface/` / `face/face-antispoof/` |
| 人脸后端配置、迁移与验证 | `backend/deploy/compreface/`；说明在 `backend/docs/face-auth/` |
| YOLO 推理 | `Mobile-Phone-Defect/start-yolo.bat` |
| 数据库初始化、迁移、修复 | `sql/`，另有后端类路径迁移 `backend/src/main/resources/db/` |
| JMeter 压测 | `tools/performance/jmeter/run_tests.py` |
| 代码生成及输入表结构 | `tools/codegen/generate_code.py` 与同目录 `schema.tsv` |
| 一次性维护 / 验证工具 | `tools/maintenance/` / `tools/verification/`；运行前先核对目标环境 |
| 知识上传演示 PDF / 图谱导入 | `docs/examples/pdf/` / `docs/examples/neo4j-upload-demo.cypher` |

## 旧路径对照

| 旧位置 | 新位置 |
| --- | --- |
| `compreface/` | `face/compreface/` |
| `face-antispoof/` | `face/face-antispoof/` |
| `performance/` | `tools/performance/` |
| `generate_code.py`、`schema.tsv` | `tools/codegen/` |
| `patch_dispatch_redis.py` | `tools/maintenance/` |
| `tfinal.ps1` | `tools/verification/` |
| Java `ai/action` 包 | Java `assistant/v2/action` 包 |
| `course-report/`、`tmp/`、其余 `output/` | 下方项目外归档中的 `historical/` |
| 文档加工与历史界面截图 | 归档中的 `historical/docs/` |

## 清理与保留范围

旧 Spring AI 的模型配置、工具适配、对话控制器、旧 NLU/ASR 助手和前端语音抽屉已移除。
新多 Agent 对话、订单助手、生产方案确认与执行、权限校验、审计、知识库及视觉能力保留。
车间拖动派工继续走业务 API；旧助手的额外文字通知和旧语音协办轮询已取消。

前端验证输出统一写入 `frontend/node_modules/.cache/mes/`，不再默认在根目录生成 tmp/output。
各模块单元测试仍随源码保留，JMeter 工具集中到 tools。

`frontend/build/workflowCatalog.js` 是源码，不能按构建产物清理。
模型权重、`backend/assistant/rag/data` 的活动索引和上传数据库、各服务凭据及 Docker 数据卷均保留。
`.idea` 和 `.vscode` 为已有编辑器配置，保留。

## 项目外归档

`D:\soft\idea\computer-cleanup-backup\2026-11-29-151108`

- `before/`：修改前源码及配置快照（含本机私有配置，仅供本机恢复，不提交）。
- `retired/`：从项目移除的旧助手源码与测试。
- `historical/`：报告、临时构建、截图、源码快照、上传数据库备份等历史材料。
- 测试日志与修改前工作区补丁也在该归档目录。

没有执行数据库迁移、重建人脸服务、删除 Docker 卷、Git reset 或 Git clean。
旧路径的绝对地址可能存在于历史报告与归档证据中，不应拿这些历史脚本当当前启动入口。

## 验证记录

后续实训的实际进度在 `docs/training/progress.md`，五段核心业务检查在 `docs/training/baseline.md`，要求对照在 `docs/training/requirements-matrix.md`，隔离验收工具在 `tools/training/`。以下为目录清理阶段历史验证，不替代最新实训记录。

- 后端 clean verify 与打包通过：690 项通过、9 项按配置跳过。
- 前端单元测试 437 项通过，生产构建通过。
- 人脸浏览器回归 40 项、活体 Python 测试 25 项、迁移启动回归 4 项通过。
- 两套多 Agent 独立 Java 运行产物已重建；当前 JAR 和运行 classpath 不含旧 Spring AI。
- 代码生成器已增加显式 main 入口。检查时曾触发旧生成逻辑，52 个生成目标均已从 before 快照恢复并逐文件核对，记录在归档的 generator-restoration.json。
- 永久删除受到自动审批拦截，因此旧代码、历史产物和根目录缓存采用项目外归档；没有绕过审批强制删除。
- 未做真实 Docker 服务启动和付费模型调用验收。
