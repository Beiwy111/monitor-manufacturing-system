# Stage7 RAGFlow 接入核验（2026-11-09）

## 已实际完成

- 新增 `backend/assistant/rag/src/mes_knowledge/ragflow/`：固定版本 HTTP client、草稿规范化、审批校验、隔离 Qdrant 暂存、三篇原论文比较 CLI。无需新增 Python 依赖。
- 官方标签 `v1.0.0` 的 commit 经 `git ls-remote` 和外部 shallow checkout 核验为 `db1cd5929a7885a3074547791f5ecc4d2f891739`。查看了 tagged HTTP 文档及 Go handler/router/constants；修正旧示例仅用 run 字段的问题，优先识别真实 `ingestion_status`。
- 上传只接受本地、受登记 SHA 约束的 PDF；固定 origin/显式主机 allowlist、远程 HTTPS、无代理继承、无重定向；不访问文档内容里的 URL。响应/累计字节、文件大小、页数/块数、轮询时间均设上限；错误不回显上游正文/密钥。
- 支持真实 HTTP upload → parse → poll → paginated chunks。每个上传成功后先保存 receipt；可 export 恢复，无自动 POST 重试；重复或变化的分页拒绝。
- 草稿保留 PDF hash、原文本 hash、RAGFlow dataset/document/chunk ID、原始 content/positions、表格纯文本。页号缺失/格式错误保留 NEEDS_REVIEW，不虚构页码。
- 显式审阅绑定整个草稿 SHA、真实审核人/时间、全部草稿 chunk ID、逐页审核文本；要求每块单页且在审核文本内有唯一精确字符偏移。拆分使用独立 draft_chunk_id，保留真实 ragflow_chunk_id。
- stage 只创建新的 `mes_ragflow_stage_<uuid>` collection，沿用现有384维 E5，保留 citation payload 字段；写入 STAGED_NOT_PUBLISHED manifest，不改 active.json、不更新图谱、不写业务。失败没有可发布 manifest，旧 active 保持不变。
- 新部署脚本 `Prepare-RagflowLocal.ps1` 和 `STAGE7-RAGFLOW-SETUP.md`，私有 env example。生成真实可验证 compose：官方6服务（Elasticsearch/MySQL/MinIO/Kvrocks/NATS/RAGFlow），单独项目/卷/网络，只映射127.0.0.1:19380、19381；关闭 signup、随机密码、Windows当前用户 ACL。

## 实际验证结果

1. `backend/assistant/rag/.venv/Scripts/python.exe -m pytest -q`：**72 passed，2 warnings**（32个新增 RAGFlow 测试实例；既有40个一并通过）。warnings 为既有 FastAPI/Starlette 的 httpx 弃用提示和内存 Qdrant payload index 提示。最后对照 Go `internal/common/pagination.go` 增加了每页最多100条的契约约束与回归测试。
2. 新测试通过 httpx.MockTransport 检查真实请求格式、授权头、Go 状态与旧状态兼容、HTTP/API失败与错误脱敏、重定向拒绝、大小限制、重复分页、超时、upload receipt 恢复；内存 Qdrant 检查新collection写入、人工审阅校验、精确offset、来源hash、拆分来源和失败不发布。
3. `python -m mes_knowledge.ragflow --help` 实际成功，暴露 ingest/export/parse/compare/review-template/validate-review/stage。
4. `compare --out data/ragflow/baseline-comparison.json` 实际读取现有归档 PDF/文本、检查登记hash，使用现有 tokenizer 重新计算125块。完整逐页字数保存在被忽略的数据目录，未改原数据。

| 原论文 | PDF页数 | 现有块数 | 全页提取字符数 | RAGFlow状态 |
|---|---:|---:|---:|---|
| P01 | 21 | 45 | 52855 | NOT_PARSED |
| P02 | 18 | 46 | 52505 | NOT_PARSED |
| P03 | 14 | 34 | 38974 | NOT_PARSED |

5. Prepare 实际在外部 `C:/Users/lenovo/.cache/mes-ragflow-v1.0.0` 生成私有配置，执行 upstream `docker compose config --format json` 并重写端口隔离，最终 `config --quiet` 通过。核验仅6个预期服务、2个loopback端口、5个隔离卷，没有默认密码；无镜像 pull、无服务 start。
6. Probe：20逻辑线程，总内存31.68GiB、空闲5.69GiB降至约3.56–4.4GiB；Docker VM15.46GiB；C约18GiB/D约40GiB/E约116GiB空闲。Start 守卫实测因资源不足拒绝，未触及现有服务。Docker实际数据盘空间仍需在未来启动前单独检查。

## 未完成 / 不作结论

- **未运行真实 RAGFlow 服务、未配置真实 dataset/API key、未调用真实解析端点、未产出三篇论文的 RAGFlow OCR/表格结果。** HTTP集成测试使用 mock transport，不能当作远端服务验收。
- 未声称检索准确率、解析表格质量、性能或资源消耗获得提升。比较程序只给客观计数/匹配与待审项；真实质量须与三份原PDF逐页核验。
- 未把任何新集合切换为公开active；无自动发布命令。真正切换需独立的全文检索/引用回归、发布审批和回滚记录。RAGFlow 自身作为检索后端仍是后续可选项。
- 当前机器可用内存不足以安全并行启动额外完整栈。脚本采用16GiB空闲主机内存、14GiB Docker内存、4线程、50GiB磁盘的保守门槛；不是 v1.0.0 最低配置 benchmark。可准备另一资源充足的隔离主机，配置HTTPS origin后按部署指南执行三篇 ingest/export/compare。
- 固定版本是本次核验基准，不宣称最新或免于漏洞；正式生产应另查当前安全公告和镜像digest。没有复制或修改上游业务代码，没有提交 Git。

官方核验链接：[HTTP API](https://github.com/infiniflow/ragflow/blob/v1.0.0/docs/references/http_api_reference.md)、[Go document handler](https://github.com/infiniflow/ragflow/blob/v1.0.0/internal/handler/document.go)、[Go router](https://github.com/infiniflow/ragflow/blob/v1.0.0/internal/router/router.go)、[状态常量](https://github.com/infiniflow/ragflow/blob/v1.0.0/internal/common/constants.go)、[PDF位置测试](https://github.com/infiniflow/ragflow/blob/v1.0.0/internal/ingestion/component/chunker/pdfcrop_cgo_test.go)、[Docker配置](https://github.com/infiniflow/ragflow/blob/v1.0.0/docker/docker-compose.yml)、[Apache-2.0](https://github.com/infiniflow/ragflow/blob/v1.0.0/LICENSE)。
