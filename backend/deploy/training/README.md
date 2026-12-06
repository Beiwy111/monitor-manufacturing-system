# 实训部署与文件位置

主业务继续在 `backend/src`，页面继续在 `frontend/src`，SQL 继续在 `sql`。本目录只保存部署配置；新增独立服务在 `backend/services`，验收脚本在 `tools/training`。

本轮实际部署目标是本机 Docker Desktop 的 Linux 虚拟机，项目名 `mes-training-20261130`。访问 `http://127.0.0.1:28090`，使用实训副本中的账号。原 8088、5173 和原多 Agent 服务不切换。公网云主机尚未部署。

| 位置/组件 | 用途 |
|---|---|
| MES A/B，28088/28089 | Spring Boot 内置 Tomcat，两份相同业务程序 |
| Nginx，28090 | 页面与统一入口，提供三种负载均衡配置 |
| MySQL，23306/23307 | 独立主从副本；确认、库存、授权使用主库 |
| Redis，26380 | 两节点共享登录；业务待办另有带版本的数据库持久化 |
| RabbitMQ，25672/25673 | 已提交业务的异步通知与角色页面更新 |
| Memcached，21211 | BOM/工艺/静态库位参考缓存，失联回数据库 |
| notification-service，28094 | 独立消息消费者与收件箱存储 |
| integration-service，28095 | SOAP 追溯与内部 RMI 库存参考 |
| assistant-runtime/gateway，28082/28083 | 独立实训助手、只读实训数据和新 Dify 应用 |
| Neo4j，27474/27687（graph profile） | 独立、默认只读的核心业务关系快照 |

私有配置、初始化副本和验收证据在项目外。当前位置由忽略文件 `tmp/all-training-stage.txt` 指向。不要把 `stack.env`、助手 env、`stack-private.json`、SQL 备份加入 Git 或 Docker 构建上下文。

已有环境的重新构建与启动，在项目根目录执行：

```powershell
$trainingStage = (Get-Content tmp/all-training-stage.txt).Trim()
./tools/training/Build-TrainingStack.ps1 -Stage $trainingStage
./tools/training/Start-TrainingStack.ps1 -Stage $trainingStage
# 本轮已配置图谱，使用：
./tools/training/Start-TrainingStack.ps1 -Stage $trainingStage -WithGraph
```

构建脚本先安装共享契约、验证独立服务和主工程、验证前端，再从独立输出目录生成镜像。原 `backend/target` 与原助手工作目录不会被构建覆盖。真实组件的验收脚本还需独立执行，结果见 `docs/training/acceptance.md`。

脚本强制重新创建 JAR，防止依赖改变但源码未变时沿用旧的重打包文件；镜像构建前检查三个运行包内的共享契约类逐字节一致。这个检查曾在真实环境发现旧 ASCII 身份校验残留，不能用“单元测试已通过”代替运行包核对。

首次建立环境时，按顺序使用 `prepare-stack.py` 创建私有配置和原数据的只读备份；启动独立 MySQL/MQ/Redis/缓存；运行 `migrate-stack.py` 的增量建表；用 `replicate-stack.py` 初始化空从库；创建独立助手应用并配置模型；最后构建并启动应用。原数据库不执行这些迁移。已有同名项目时初始化工具拒绝重新生成另一套口令，应继续使用已记录的外部目录。MySQL 初始化目录只供空数据卷的第一次启动使用。

助手初始化使用 `clone-assistant-apps.py` 与 `configure-assistant-model.py`。前者复制明确列出的应用，核对原记录未变，后者从已配置环境取得模型连接并写入外部私有文件。可选知识/人脸组当前关闭；任何实训助手绑定都不回退到原业务数据库。

回退到单节点时，仅停止本项目的 `mes-b`，Nginx 会继续使用 A。停止整套实训环境可运行同一 Compose 配置的 `stop`；保留数据卷和外部目录。恢复后运行启动脚本。主库始终是业务事实来源；从库、缓存和图谱均可从事实重建。

切换 Nginx 算法时，把 `nginx/round-robin.conf`、`least-connections.conf` 或 `ip-hash.conf` 写入外部 `nginx-active.conf`，先在容器内 `nginx -t`，再 `nginx -s reload`。默认恢复为轮询。来源 IP 验收使用实际不同 /24 网络，不能用伪造请求头代替。

## 新环境初始化顺序

以下仅用于**不存在同名项目/卷的新环境**。当前环境已经初始化，不能重复导入初始化 SQL。`prepare-stack.py` 会拒绝覆盖已有配置或同名卷；从库初始化会拒绝覆盖已有业务数据。

```powershell
$trainingStage = 'D:\soft\idea\computer-training-backup\新的外部目录'
python tools/training/prepare-stack.py --stage $trainingStage
docker compose --env-file "$trainingStage/stack.env" -f backend/deploy/training/compose.yaml up -d --wait mysql-primary mysql-replica rabbitmq memcached redis
python tools/training/migrate-stack.py --stage $trainingStage
python tools/training/replicate-stack.py --stage $trainingStage
python tools/training/clone-assistant-apps.py --stage $trainingStage
python tools/training/configure-assistant-model.py --stage $trainingStage
./tools/training/Build-TrainingStack.ps1 -Stage $trainingStage
./tools/training/Start-TrainingStack.ps1 -Stage $trainingStage
```

助手复制需要已有本机 Dify 服务和明确的角色绑定，模型工具需要环境中已配置的模型连接。不会在没有模型凭据时生成一个伪装成功的助手。新环境先关闭可选图谱，完成真实业务样本后再明确配置订单主键。初始化备份含完整源表定义，**只允许用于空实训卷，不能向已有数据库执行**。

## 图谱更新和重建

复用 `GraphExportService`、`backend/assistant/rag` 的 `BusinessGraphStore`/验证器/不可变代次和现有 `Neo4jGraphCanvas`。主管工单页“关系追溯”是入口。只有配置中的样本订单可查；导出仅管理员，浏览仅管理员/主管/计划员。

本轮样本订单主键为 185，初始派工快照与完成入库后的快照各保留一个代次。新样本需先运行 `prepare-graph.py --stage $trainingStage --order-id <明确订单主键>`，更新构建和实训节点配置；不能默认导出全部客户订单。

下面是**维护发布/重建**，会短暂重建本项目的 Neo4j 容器以切换只读状态，保留其数据卷。期间图谱接口显示维护提示，生产业务继续使用 SQL。

```powershell
$trainingStage = (Get-Content tmp/all-training-stage.txt).Trim()
$sampleOrder = 185
docker compose --env-file "$trainingStage/stack.env" -f backend/deploy/training/compose.yaml -f backend/deploy/training/graph-maintenance.yaml --profile graph up -d --no-deps --wait neo4j
# 使用现有 RAG 虚拟环境，发布仍走原来的图谱校验与代次机制。
./backend/assistant/rag/.venv/Scripts/python.exe tools/training/publish-business-graph.py --stage $trainingStage --accounts tools/performance/jmeter/accounts.local.csv --order-id $sampleOrder --label rebuild
docker compose --env-file "$trainingStage/stack.env" -f backend/deploy/training/compose.yaml --profile graph up -d --no-deps --wait neo4j
```

发布失败也应执行最后一条恢复只读的命令，再诊断外部错误记录。不要在原 17474/17687 图谱上执行维护命令。每次读图会用当前 SQL 比对代次指纹以及全部节点/边的来源编号和有效属性；过期返回 409，停机/维护返回 503。发布不改 SQL。图谱没有接入 MQ 增量同步，业务发生变化后按上述步骤重新发布，旧代次留作来源追查。

schema-v1 导出/发布/读取的节点和关系各限 5,000，超过范围明确拒绝，不能发布一个读取时会被静默截断的样本。每个 SQL 投影还有限行与查询超时，接近上限时按不完整来源处理。图谱读取正文有大小与时间限制。

`business-graph-audit.py` 是有业务写入和停机演练的完整验收，使用专门两段式夹具；日常重建只运行上面的维护发布命令，不要重复运行整条验收来刷新图谱。
