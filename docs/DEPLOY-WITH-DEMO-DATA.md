# 从 GitHub 克隆后带数据运行大屏

代码、大屏静态资源、数据库结构和脱敏业务数据均在仓库内。大屏读取后端 `/mes/dashboard/command-center`，原生产大屏读取 `/mes/dashboard/snapshot`；打开前端之前应先恢复数据库并启动后端。

## 1. 环境与导入

需要 Java 17、Maven、Node.js/npm、MySQL 8.0+、Redis 和 Python 3。先克隆仓库，在项目根目录执行：

```powershell
python -m pip install -r tools/data/requirements.txt

# 输入本机 MySQL 的密码，仅保存在当前终端，不写入仓库。
$mysqlCredential = Read-Host '本机 MySQL 密码' -AsSecureString
$env:DEMO_MYSQL_PASSWORD = [Net.NetworkCredential]::new('', $mysqlCredential).Password

python tools/data/public_snapshot.py restore --database mes_demo --user root
```

恢复工具会创建 `mes_demo`，仅接受没有任何表的演示库；已存在业务表时直接拒绝。不要把旧初始化 SQL 再重复执行到这份快照上。也可以解压 `sql/demo/mes-demo.sql.gz` 后，在 MySQL 工具中对**另建的空演示库**执行；推荐使用有防覆盖检查的 Python 工具。

默认 MySQL 为 127.0.0.1:3306。非默认配置使用 `--host`、`--port`、`--user`；密码仍从 `DEMO_MYSQL_PASSWORD` 读取。更改演示库名仅可用 `mes_demo_*`，并同步设置后端 `DEMO_MYSQL_URL`。

## 2. 启动后端

在刚才设置数据库密码的终端中：

```powershell
# 为演示服务单独生成 JWT 密钥；当前原系统配置不会被修改。
$env:MES_JWT_SECRET = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')

# 新增服务使用共享接口包，先安装这个本地 Maven 依赖。
mvn -f backend/services/integration-contracts/pom.xml install
mvn -f backend/pom.xml spring-boot:run '-Dspring-boot.run.profiles=demo'
```

该显式 profile 使用 MySQL `mes_demo`、Redis 第 15 号数据库、HTTP 28086、数据库持久业务待办；关闭随机业务模拟和可选人脸/YOLO服务。请使用空闲的 Redis 数据库索引，避免与其他应用混用；可通过 `DEMO_REDIS_DATABASE` 修改。数据库连接用户不同于 root 时设置 `DEMO_MYSQL_USER`。

数据恢复后，订单、库存、设备、生产和质检图表均从数据库读取，不依赖浏览器缓存或本机之前的 Redis。模型推理、真实人脸和外部多 Agent 服务需要单独配置，未把密钥、模型权重、个人文件或原聊天会话放进仓库；大屏本身不依赖这些服务。

## 3. 启动前端与查看数据

另开终端，项目根目录执行：

```powershell
$env:MES_SKIP_LOCAL_SERVICES = '1'
$env:VITE_API_PROXY_TARGET = 'http://127.0.0.1:28086'
$env:VITE_ASSISTANT_PROXY_TARGET = 'http://127.0.0.1:38083'
Set-Location frontend
npm ci
npm run dev
```

访问前端显示的地址（默认 http://localhost:5173），使用 `admin` / `MesDemo!2026` 登录。新大屏为 `/production/command-center`，原生产大屏为 `/system/board`；主数据包括 70 单及全国演示地区分布。查看计划员、主管、操作员、质检和仓储页面时，可使用对应原演示用户名，口令相同，角色与原有主键关联保留。

数据保留原来的业务日期，某些“当天”指标可能为 0；累计订单、库存和全国分布应有值。2026-12-06 已用独立空库实际恢复并登录验证：新大屏显示 70 单、26 个地区，无页面脚本异常。验证摘要在 `sql/demo/verification.json`。

完整多 Agent 的工作流、网关和运行服务源码也在仓库中；接入参见 `backend/assistant/deploy/WORKBENCH-SETUP.md`。新环境应重新生成角色凭据并明确绑定演示库，不能复用另一环境的密钥/数据库连接。

原项目正常配置、原数据和原助手无需切换为这个 demo profile。实训微服务部署另见 `backend/deploy/training/README.md`。本次公开数据不包含本机私密配置、日志、个人知识库和人脸记录。
