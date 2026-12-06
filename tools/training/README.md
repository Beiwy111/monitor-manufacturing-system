# 核心生产流程隔离验收工具

2026-11-30 的完整部署与总验收入口见 [部署说明](../../backend/deploy/training/README.md) 和 [总验收](../../docs/training/acceptance.md)。新环境使用 `mes-training-20261130` / MySQL 23306 / Redis 26380；下文早期 26379 副本步骤保留历史用途。两套配置不能互换。

本轮构建/启动为 `Build-TrainingStack.ps1` / `Start-TrainingStack.ps1`。实时页面、通知/缓存/主从/集成故障、POI、指标、图谱和前端传输均有同目录专项审计脚本。`core-flow-audit.py --pause-after-dispatch` 保存派工状态，`--resume` 只接受原结果文件中的同一数据库/端口及派工阶段，用于图谱离线期间继续同一业务链。不要把这些夹具脚本当作生产数据整理工具。

这些工具用于测试副本，不能对原开发库运行。它们不改 backend/frontend/sql 的目录归属，也不会启动现有多 Agent 助手。

- `core-flow-audit.py`：使用五类角色通过真实 HTTP 完成 8 工序的 10 台计划、派工、领料、报工、质检和入库；校验最终数量及唯一成品流水。
- `--verify-retries`：增加超量报工拒绝、相同请求并发重试、完成后重试与同一任务并发入库检查。
- `--verify-rollback`：只在副本上临时增加一条拒绝本次流水号的约束，验证真实事务回滚后移除约束，再完成正常入库。
- `--sql-log`：可选，统计独立测试实例同步 MyBatis 标准日志中的 SQL 执行数。并发检查时该计数是重叠采样，不用于性能比较。
- `CoreFlowAuditMain.java`、`Start-CoreFlowAudit.ps1`：编译外部测试启动器，检查副本地址，关闭定时模拟任务，再启动 28088；不打进正式应用。
- `dispatch-claim-audit.py`：真实 MySQL 上验证同计划重复确认、人员/设备互斥、排队释放、终态工单、真实维保状态、创建/接单和批量/接单并发；同样只接受受限副本配置。

## 准备条件

1. 在项目外备份原数据库、Redis 运行态与源码。使用单独命名的 `mes_core_audit_六位数字` 数据库副本，复制业务表和原质检证据保护触发器。
2. 创建 `mes_core_` 开头的测试账号，只授予这个副本的权限。原库账号不交给测试实例；程序会拒绝有全局写权限的测试账号。
3. 使用独立 Redis 26379，HTTP 28088；这些端口被占用时先核对进程，不终止不明服务。
4. 用外部 Maven POM 将原 backend 源码/资源路径设为绝对路径，并把 build.directory 指向外部运行目录的 `backend`。先执行后端质量测试。不要对原 `backend/target` 运行 clean 或拿它替代助手活动构建。
5. 将 MySQL 副本名、用户名、密码、mysqlPort、redisPort、httpPort、jwtSecret 保存到项目外的私有 JSON。模板只包含字段说明，不在仓库放实际凭据。

本轮现成运行目录是 `D:\soft\idea\computer-training-backup\2026-11-29-172145\checks`，已有独立 POM、私有配置、依赖 classpath 和进程日志。Java 17、Maven、Python 的 `pymysql` 必须可用。

```powershell
$run = 'D:\soft\idea\computer-training-backup\2026-11-29-172145\checks'
./tools/training/Start-CoreFlowAudit.ps1 `
  -ConfigPath "$run\audit-env.json" `
  -RunDirectory $run `
  -DependencyClasspathFile './backend/assistant/rag/data/stage5-classpath.txt'

# 等 app.log 显示启动成功，再运行；只输出测试结果，不输出登录凭据或令牌。
python ./tools/training/core-flow-audit.py `
  --config "$run\audit-env.json" `
  --accounts ./tools/performance/jmeter/accounts.local.csv `
  --output "$run\core-flow-final.json" `
  --sql-log "$run\app.log"
```

脚本会在副本中取消旧进行中派工、恢复测试设备空闲、将测试角色账号口令设为私有账号清单里管理员对应的测试口令，并创建新的测试订单。测试数据库为一次性验收副本；不要把这些夹具修改合回原库。

验收后仅停止 PID 文件对应、命令行同时包含 `CoreFlowAuditMain` 与 `--server.port=28088` 的测试 JVM；独立 Redis 也须核对 PID 与配置路径后停止。保留数据库副本和外部证据供复核，无需删除原库、共享 Redis、Docker 卷或现有助手服务。


## 待办持久化阶段

新增工具：

- `core-runtime-migration.py`：只接受独立副本和受限账号。先备份旧 `mes:runtime:state` JSON，再显式建表/导入；默认仅检查，`--apply` 才执行。已有 `core` 记录永不覆盖，重复导入保留当前版本。
- `Start-CoreFlowAudit.ps1 -EnablePersistence`：只为独立测试 JVM 开启数据库待办；普通启动默认仍使用原 Redis。迁移表不存在、未导入或 JSON 损坏会拒绝，不自动清空或回退。
- `core-flow-audit.py --pause-before-inbound`：完成真实 8 工序和质检后，保留一张待入库任务，用于缓存缺失与 JVM 重启恢复。
- `core-persistence-audit.py --phase prepare/verify`：验证 60 次旧核心 HTTP 写入均被拒绝、身份伪造无写入，并在只删除测试缓存键及重启后核对待入库 ID/数量/来源；两个不同源质检任务并发入库核对真实收据和登录操作员。
- `core-performance-baseline.py`：先校验 28088 进程、真实数据源环境、26379 和持久化启动参数，再登录。五类角色、11 个只读页面数据接口，暖机后 1/5/10 并发各两轮，每轮默认 30 秒；固定请求间隔 100ms。外部结果包含 JTL、CPU/RSS、分位数、吞吐、数据库前后指纹和 SQL 计数口径。
- `test_core_audit_guards.py`：无网络写入，检查工具会拒绝原数据库、原 Redis 和错误进程。

性能工具另以串行方式采集每个页面数据接口及离线三方案求解各 5 次。它不测真实模型时延，也不把接口耗时当作浏览器渲染耗时。记录本机共享负载和现有 30 秒快照缓存，不能把该结果当作生产容量或提升百分比。

当前阶段使用项目外 `persistence-20261129-202310/checks` 的独立源码、POM 和输出；不要把负对照或其他测试产物复制进原 `backend/target`。从阶段 before 加上 `owned-source-files.json` 清单构建，可避开其他同时进行的未完成代码。外部负对照恢复后必须刷新源文件时间戳或验证重新编译，避免 Maven 沿用故意破坏的旧 class。

SQL 迁移在 `sql/training/003_core_task_persistence.sql`，启用配置在 `backend/src/main/resources/application-training-core.yaml`；本阶段没有在原库执行迁移，没有启动或替换原助手运行产物。已有历史无来源流水保留核对，不能用迁移把它们猜测关联到新的质检单。
