# Semantic space API

`GET /api/assistant-v2/knowledge/space?scope=public|uploads|all&releaseId=<optional>&jobId=<optional>`

The MES proxy requires a current login for public data and an administrator session
for uploads or all. Session authorization is checked again after the backend read.
The fixed internal endpoint `/internal/knowledge/space` uses the public service key
only for public requests and the distinct ingestion key for uploads/all. Collection
names, arbitrary URLs, roles, model names and vectors are not request parameters.
`releaseId` is valid for public/all; `jobId` is valid for uploads/all and must select
a currently completed job. Unknown/deleted jobs return 404 and changed releases 409.

The normal MES `Result.data` is the flat object:

```text
status: READY | EMPTY | MODEL_MISMATCH
revision: SHA-256 of algorithm/scope/authorization state/model/actual vector contents
method: PCA
dimensions: 3
cacheHit: boolean
total: integer
points: [{id, position:[x,y,z], clusterId}]
clusters: [{id,label,count,centroid:[x,y,z],keywords,summary,summaryKind,summaryChunkId,
            documentCount,documents:[{id,label,count,chunkIds}],
            representatives:[{id,documentId,label,location,excerpt}],representativeChunkIds}]
landscape: {size,bounds:[xmin,xmax,ymin,ymax],heights:[],clusterIds:[],
            method,normalization,bandwidth:[x,y],bandwidthFactor,peakCount,sampleCount,contourLevels}
explainedVariance: [fractionPC1,fractionPC2,fractionPC3]
limitations: string[]
```

Public point IDs are `chunk:<release>:<document>:<chunk>`; upload IDs are compact JSON
arrays `["chunk","<job>","<chunk>"]`, identical to existing frontend graph node IDs.
Positions are actual PCA coordinates without aesthetic jitter or synthetic query
nodes. K-means runs in the original normalized embedding space with deterministic
farthest-point initialization. Labels are discriminative literal phrases from authorized
source chunks, with real document titles as fallback. They are statistical keywords,
not LLM domain assertions or graph entities. Summaries are source excerpts, and up to
three representative chunks favor proximity to the original embedding centroid and
document diversity. Stable chunk IDs open the existing original-source detail view.
Cluster IDs are local to the projection revision.

The 64×64 landscape is Gaussian KDE of the first two PCA axes. Arrays are row-major:
rows ascend in Y, columns ascend in X. Heights are relative density in [0,1]; cell
cluster IDs select the largest local density contribution. Density is neither source
quality nor retrieval confidence. A bounded deterministic leave-one-out likelihood
comparison selects among 0.6, 0.8, 1.0 and 1.25 times axis-specific Scott bandwidths.
The lower bound is tied to grid spacing, not an absolute coordinate scale. No peak
count is targeted. The continuous color ramp and 10% contours measure the same linear
relative density as height. Filtering recomputes density from visible actual samples
with the original bandwidth and removes hidden document/excerpt metadata.
EMPTY/MODEL_MISMATCH responses have no points,
no clusters, size=0 and empty terrain arrays/bounds. Original RAG scoring is unchanged.

Each request reads current public manifest/withdrawals, current completed upload jobs,
and actual authorized Qdrant vectors. Per-job source text/chunk identity is validated.
Authorization state is rechecked before serving even a cached result. Changed vector
bytes and source metadata invalidate the cache. Eight authorized projection entries
are kept in server memory; raw vectors are never cached in response objects or sent
to browsers. Bounded representative source excerpts are returned to the same authorized
scope as the existing catalog; full source chunks are not duplicated in this API.
The local projection budget is 5,000 points with one concurrent computation.

All-scope projection requires the same pinned embedding signature and dimension.
Mismatched models return MODEL_MISMATCH with no mixed coordinates. Existing uploads
without historical per-job signatures rely on the fixed versioned E5 collection and
matching currently configured pinned model; this limitation is returned explicitly.
New upload jobs persist their model signature. No database migration is required.

`PYTHONPATH=src python scripts/verify_semantic_space.py` exercises the real internal
API handler using read-only Qdrant/SQLite access and exports only safe projection
responses under ignored `data/semantic-space-verification/`. The local verification
found 290 public plus 82 upload vectors, 372 combined points, and verified cache hits.

## Terrain comparison and rendering references

`scripts/compare_semantic_terrain.py --umap` uses the same authorized read path, opens
SQLite read-only, and writes only derived metrics/images under ignored verification
data. UMAP is installed in an isolated experimental environment; production dependencies
are unchanged. On 372 actual 384-dimensional embeddings, the first two PCA axes retain
21.96% of variance and 31.02% of the original ten nearest neighbors. UMAP 0.5.9.post2
(`metric=cosine`, 15 neighbors, minimum distance .15, seed 42) retains 56.69%, but its
cold fit took 30.83 seconds and its density is not original-space density. Production
retains deterministic PCA with this limitation visible. Old 32-grid isotropic KDE had
three local maxima above 5% relative density; the data-selected 64-grid KDE has six. These are observations,
not acceptance targets or fabricated mountains.

Reviewed official [ECharts-GL surface example](https://github.com/ecomfe/echarts-gl/blob/master/test/surface.html),
[SurfaceSeries](https://github.com/ecomfe/echarts-gl/blob/master/src/chart/surface/SurfaceSeries.js)
and [SurfaceView](https://github.com/ecomfe/echarts-gl/blob/master/src/chart/surface/SurfaceView.js):
continuous Z color mapping, grid triangles, lighting normals, resize and nearest-sample picking.
ECharts-GL is BSD-3-Clause (Baidu, 2017). Reviewed official
[Plotly contour/camera examples](https://plotly.com/javascript/3d-surface-plots/)
and [surface conversion source](https://github.com/plotly/plotly.js/blob/master/src/traces/surface/convert.js):
contour density intervals, color scale, picking and camera framing. Plotly.js is MIT
(Plotly Technologies, 2016–2024). No upstream implementation is copied or redistributed;
the existing shared Three.js mesh/camera lifecycle is retained to preserve interactions
and avoid a second WebGL context. Existing Three.js notices remain applicable.

The MES `KnowledgeSpaceClient` accepts either the original compact response or the
complete bounded topic/density schema. It rejects unknown keys, raw vectors, foreign
representative IDs, mismatched per-topic document/chunk totals, malformed bandwidth,
and source summaries without the cited representative excerpt. The public/upload
transport credentials and stable point-ID scope checks are unchanged.

## Retrieval score provenance

Query hits retain `score` only when the vector candidate query actually returned a
cosine measurement, paired with `score_kind: "cosine"`. This is the vector component,
not the BM25/RRF fusion score, confidence, or correctness probability. Hybrid results
keep the original reciprocal-rank-fusion order; they are not sorted by displayed
cosine. Lexical-only and graph-only evidence receives no invented score. When graph
and vector retrieval return the same evidence reference, deduplication preserves
the measured vector component. `retrieval_rank` is the one-based final returned
evidence order, not a new ranking decision or a raw vector-candidate rank.

The live before/after proof in `data/semantic-space-verification/retrieval-score-*.json`
compares unchanged evidence IDs/order for vector, hybrid, and graph-assisted queries.
`score-mes-result.json` is an actual MES-normalized public query response with two
scored vector components and two unscored graph-only hits.
