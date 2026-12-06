# 在 MES 内直接展示 Neo4j 图谱

进入 **生产协作助手 → 联合知识图 → Neo4j**，自动读取并展示当前 MES 账号有权查看的真实 Neo4j 节点与关系，无需再次登录数据库，也无需输入 Cypher 或点击 Run。

## 默认看图入口

1. 点击 Neo4j，默认展示「我的私有库」已发布资料。
2. 切到「公共知识库」查看公开资料，或选择单篇文档。
3. 滚轮缩放、拖动平移，点击节点或关系查看原始 Neo4j ID、标签和属性。
4. 默认「结构概览」保留已载入节点和真实索引骨架；点击节点展开关联，或切换「全部关系」。没有生成虚假连接，也不修改数据库数据。
5. 上传 PDF 并完成发布后，回到本页会重新读取图谱；也可点击刷新。节点和关系数量来自后端实际查询，并显示返回上限是否截断。

默认视图通过现有受权限控制的 MES 后端读取 Neo4j，由 MES 图谱组件负责布局。它展示的是数据库真实图谱，不是原生 Browser 页面。数据库密码不会传到前端。

## 可选：原生控制台

需要执行 Cypher 时，点击工具栏「原生控制台 ↗」，在独立窗口打开真实 Neo4j Browser。此入口使用独立 Neo4j 认证和数据库账号权限，不继承 MES 的私有资料过滤。

### 原生控制台操作步骤

1. 连接选择「上传资料库 · 17688」。首次连接在原生窗口内用已有 Neo4j 账号登录，核对连接地址为 `bolt://127.0.0.1:17688`。
2. 选择「查看上传文件与切片数量」，在原生编辑器点击 Run，查看表格。
3. 选择「展示文件、切片与实体」，点击 Run，切到 Graph，点击节点查看原始属性。
4. 选择「查看实体关系与原文依据」，点击 Run；查看关系属性中的 kind、quote、chunkId。共现关系不等于已证实的因果关系。
5. 在 MES「我的私有库」上传 PDF，等待真实入库完成，再回到 Neo4j，重新执行文档统计与图谱查询。上传任务生成的 jobId 可以用于进一步限定单篇文档；示例设置 LIMIT，未显示的节点并不代表未入库。
6. 选择「公开知识库 · 17687」，核对原生窗口实际连接地址为 `bolt://127.0.0.1:17687`，按需登录后执行对应查询。

选择示例只是把只读语句填入编辑器，不会自动执行。需要更大画布时可以点「独立窗口」。窗口保留原生数据库管理能力。

## 账号和数据范围

- 入口只对本机 MES ADMIN 显示。
- 原生 Browser 使用独立 Neo4j 认证，权限以数据库账号为准，不继承 MES 的用户资料隔离。管理员可能看到历史版本、其他账号与测试任务，所以数量可能多于 MES 图谱浏览的当前发布范围。
- 连接及查询 URL 不携带密码、MES Token 或 API Key。首次需要登录时，请仅在原生窗口输入数据库账号。
- 两个实例通过 localhost / 127.0.0.1 的独立 Browser 来源隔离连接存储，避免切库时复用另一实例连接。若此前在原生 Browser 手动连接过其他实例，以原生 Instance 栏为准，可在该菜单重新连接。
- 两个实例可使用不同密码。已有本机配置分别在 `backend/assistant/deploy/.env.ingestion.local`（MES_INGEST_GRAPH_PASSWORD）和 `.env.neo4j.local`（MES_GRAPH_PASSWORD）；不要提交这些文件。
- 公共实例保持已有只读模式。上传实例的操作权限由登录的 Neo4j 账号决定。

## 部署配置

`backend/assistant/deploy/neo4j.compose.yml` 为 Browser 配置 CSP，只允许本机 `localhost:5173`、`127.0.0.1:5173`、`[::1]:5173` 与自身来源嵌入。没有开放任意网站，也没有修改数据卷或数据库记录。本机已应用配置；其他电脑更新 compose 后通过 `backend/assistant/deploy/Start-GraphLocal.ps1` 应用。

原生 Browser 的 `dbms / db / cmd=edit / arg` 参数用于设置目标与编辑器内容，依据 [Neo4j 官方 URL 参数说明](https://neo4j.com/docs/browser/operations/browser-url-parameters/)。嵌入策略采用 [Neo4j HTTP 静态内容 CSP 配置](https://neo4j.com/docs/operations-manual/current/configuration/configuration-settings/#config_dbms.security.http_static_content_security_policy_header)。
