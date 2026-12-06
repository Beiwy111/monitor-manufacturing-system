// Native Browser owns authentication; never pass MES tokens or database credentials.
export function canOpenNeo4j(roleCode, hostname) {
  return roleCode === 'ADMIN' && ['localhost', '127.0.0.1', '[::1]', '::1'].includes(hostname)
}

// Separate local origins isolate native Browser connection storage between databases.
export const neo4jSources = [
  { id: 'public', title: '公开知识库', browser: 'http://127.0.0.1:17474/browser/', bolt: 'bolt://127.0.0.1:17687',
    description: '论文与公开参考资料的图谱。该实例日常以只读模式运行。', credentialFile: 'backend/assistant/deploy/.env.neo4j.local', credentialKey: 'MES_GRAPH_PASSWORD' },
  { id: 'uploads', title: '上传资料库', browser: 'http://localhost:17474/browser/', bolt: 'bolt://127.0.0.1:17688',
    description: '知识工作台上传文件生成的文档、片段、实体与证据关系。新 PDF 请在这里查看。', credentialFile: 'backend/assistant/deploy/.env.ingestion.local', credentialKey: 'MES_INGEST_GRAPH_PASSWORD' },
]

const queries = {
  public: [
    { id: 'documents', title: '1. 查看文档与切片数量', hint: '表格按图谱版本区分；历史版本不会被误算成一个文档的新切片。', query: `MATCH (d:Document)
OPTIONAL MATCH (c:Chunk)-[:PART_OF]->(d)
RETURN d.title AS 文档, d.graph_release AS 图谱版本,
       count(c) AS 片段数
ORDER BY 文档 LIMIT 100` },
    { id: 'chunks', title: '2. 展示文档与片段连接', hint: '运行后选择 Graph；点击片段查看页码和原始片段 ID。', query: `MATCH p=(c:Chunk)-[:PART_OF]->(d:Document)
RETURN p LIMIT 120` },
    { id: 'evidence', title: '3. 展示实体、关系与证据', hint: 'Claim 是带来源的关系陈述；SUPPORTED_BY 指向支持它的原文片段。', query: `MATCH p=(a:Entity)-[:SUBJECT_OF]->(r:Claim)-[:OBJECT]->(b:Entity)
OPTIONAL MATCH evidence=(r)-[:SUPPORTED_BY]->(c:Chunk)-[:PART_OF]->(d:Document)
RETURN p, evidence LIMIT 120` },
    { id: 'overview', title: '4. 查看节点类型统计', hint: '统计由 Neo4j 当场计算；工作台的聚合节点不计入数据库实体数。', query: `MATCH (n)
RETURN labels(n) AS 节点标签, count(*) AS 数量
ORDER BY 数量 DESC LIMIT 50` },
  ],
  uploads: [
    { id: 'documents', title: '1. 查看上传文件与切片数量', hint: '上传前后各执行一次。新文件按入库任务 ID 区分；重复上传可能去重。', query: `MATCH (d:UploadDocument)
OPTIONAL MATCH (d)-[:HAS_CHUNK]->(c:UploadChunk)
RETURN d.name AS 文件, d.jobId AS 入库任务ID, count(c) AS 片段数
ORDER BY 文件 LIMIT 100` },
    { id: 'chunks', title: '2. 展示文件、切片与实体', hint: '切换到 Graph 视图，点击片段可查看真实 text、location；实体通过 MENTIONED_IN 连接原文。', query: `MATCH p=(d:UploadDocument)-[:HAS_CHUNK]->(c:UploadChunk)
OPTIONAL MATCH mentions=(e:UploadEntity)-[:MENTIONED_IN]->(c)
RETURN p, mentions LIMIT 120` },
    { id: 'evidence', title: '3. 查看实体关系与原文依据', hint: '点击连线查看 kind、quote、chunkId 和 reviewStatus。CO_OCCURS 仅表示原文共现，不代表因果。', query: `MATCH p=(a:UploadEntity)-[r:EVIDENCED_RELATION]->(b:UploadEntity)
MATCH (c:UploadChunk {id:r.chunkId, jobId:a.jobId})
RETURN p, c, r.kind AS 关系类型, r.quote AS 原文依据,
       r.reviewStatus AS 审核状态 LIMIT 120` },
    { id: 'overview', title: '4. 查看节点类型统计', hint: '上传完成后重新运行，核查实际入库结果；不使用动画节点数量代替数据库统计。', query: `MATCH (n:UploadNode)
RETURN labels(n) AS 节点标签, count(*) AS 数量
ORDER BY 数量 DESC LIMIT 50` },
  ],
}

export function neo4jQueries(scope) { return queries[scope] || [] }

export function nativeBrowserUrl(scope,queryId='chunks') {
  const source=neo4jSources.find(s=>s.id===scope),query=neo4jQueries(scope).find(q=>q.id===queryId)
  if(!source||!query)throw new Error('Unknown local Neo4j view')
  const url=new URL(source.browser)
  url.search=new URLSearchParams({dbms:source.bolt,db:'neo4j',cmd:'edit',arg:query.query}).toString()
  return url.toString()
}
