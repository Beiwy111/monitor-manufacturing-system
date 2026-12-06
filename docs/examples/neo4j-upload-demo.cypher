// Neo4j 上传入图演示；连接 bolt://127.0.0.1:17688，数据库 neo4j。
// 每一段分别复制到 Browser 运行，不要一次粘贴整个文件。
// 以下查询只读。:param 只设置 Browser 会话参数，不修改数据库。

// 1. 上传前记录文档/切片/实体数量；上传后再次运行对比。
MATCH (n:UploadNode)
RETURN count(CASE WHEN n:UploadDocument THEN 1 END) AS 文档数,
       count(CASE WHEN n:UploadChunk THEN 1 END) AS 切片数,
       count(CASE WHEN n:UploadEntity THEN 1 END) AS 实体数;

// 2. 列出已有文档及切片数；上传后再次运行，复制新文件那一行的入库任务ID。
MATCH (d:UploadDocument)
OPTIONAL MATCH (d)-[:HAS_CHUNK]->(c:UploadChunk)
RETURN d.name AS 文件名, d.jobId AS 入库任务ID, count(c) AS 切片数
ORDER BY 文件名;

// 3. 单独运行，替换占位文字。也可以在 Browser 左侧 Parameters 面板设置字符串参数 jobId。
:param jobId => "替换成上一步新文件的入库任务ID"

// 4. 只统计选中文档的节点和语义关系，避免跨文档累加或多表连接重复计数。
MATCH (n:UploadNode {jobId:$jobId})
WITH count(CASE WHEN n:UploadDocument THEN 1 END) AS 文档数,
     count(CASE WHEN n:UploadChunk THEN 1 END) AS 切片数,
     count(CASE WHEN n:UploadEntity THEN 1 END) AS 实体数
OPTIONAL MATCH (a:UploadEntity {jobId:$jobId})-[r:EVIDENCED_RELATION]->(b:UploadEntity {jobId:$jobId})
RETURN 文档数, 切片数, 实体数, count(r) AS 语义关系记录数;

// 5. 查看新文件的全部切片，选择 Table；location 保存页码等来源位置。
MATCH (d:UploadDocument {jobId:$jobId})-[:HAS_CHUNK]->(c:UploadChunk)
RETURN d.name AS 文件名, c.id AS 切片ID, c.location AS 来源位置,
       c.metadata AS 来源元数据, c.text AS 切片原文
ORDER BY 来源位置, 切片ID;

// 6. 新文件完整图谱，选择 Graph。没有 LIMIT；包含孤立节点及所有本任务内部连线。
// Browser 的可视化节点上限和结果条数上限仍可能限制显示，可在 Settings 中调整。
MATCH (n:UploadNode {jobId:$jobId})
OPTIONAL MATCH (n)-[r]->(m:UploadNode {jobId:$jobId})
RETURN n, r, m;

// 7. 实体与引用原文关联，选择 Graph；点击实体/片段查看属性。
MATCH p=(e:UploadEntity {jobId:$jobId})-[:MENTIONED_IN]->(c:UploadChunk {jobId:$jobId})
RETURN p;

// 8. 展示关系证据，选择 Table。CO_OCCURS 表示共现；UNREVIEWED 表示未经审核。
MATCH (a:UploadEntity {jobId:$jobId})-[r:EVIDENCED_RELATION]->(b:UploadEntity {jobId:$jobId})
MATCH (c:UploadChunk {id:r.chunkId, jobId:$jobId})
RETURN a.name AS 实体一, r.kind AS 关系类型, b.name AS 实体二,
       r.quote AS 原文依据, c.location AS 来源位置, c.id AS 切片ID,
       r.extractionMethod AS 抽取方式, r.reviewStatus AS 审核状态
ORDER BY 关系类型, 实体一;

// 9. 按关系类型统计，区分真实语义候选和共现，不能把共现当因果。
MATCH (a:UploadEntity {jobId:$jobId})-[r:EVIDENCED_RELATION]->(b:UploadEntity {jobId:$jobId})
RETURN r.kind AS 关系类型, r.reviewStatus AS 审核状态, count(r) AS 数量
ORDER BY 数量 DESC;

// 可选：查看当前连接数据库的全部节点和连线（包括孤立节点）。
// 这是全库查询，可能含历史版本和其他上传任务；数千节点时优先使用步骤6的单文档全图。
MATCH (n)
OPTIONAL MATCH (n)-[r]->(m)
RETURN n, r, m;
