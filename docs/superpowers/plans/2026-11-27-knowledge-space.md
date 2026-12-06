# Three-dimensional Knowledge Space Implementation Plan

User specification: C:/Users/lenovo/.codex/attachments/2497f99f-8e51-411d-aba3-234e6f3b894e/已粘贴的文本.txt. User explicitly requests direct implementation, sequential delivery and actual testing. Keep the existing dirty development checkout and do not commit unrelated work.

Goal: real 3D graph physics plus real-vector semantic galaxy and knowledge-density landscape, with shared rendering, faithful retrieval events and preserved knowledge-management operations.

Architecture: retain 2D ECharts and authorized catalog/ingestion services. Add d3-force-3d Worker coordinates and a read-only projection endpoint; use current NumPy for deterministic PCA, k-means and KDE rather than adding a second embedding/retrieval framework. One lazily mounted Three renderer handles graph, galaxy, landscape and retrieval views with ID-preserving interpolation.

Reference HTML findings: the reference uses a shared graphics/context abstraction, low-resolution multilevel Bloom threshold passes, exposure/tone controls, grain and transition shaders driven by a scene timeline. Reuse short camera easing, light wash, curved trajectories, selective glow and a persistent renderer; avoid its long presentation beats, full-screen dark styling, random terrain and decorative data.

## Global constraints
- No fabricated nodes, edges, query positions or semantic distributions.
- No change to raw high-dimensional retrieval ranking.
- Scope and authorization must be checked for every cached projection response.
- Raw vectors and credentials stay backend; front end gets only authorized coordinates, clusters and density.
- White UI/fonts/sidebars/business operations remain.
- Existing verified canonical identity/candidate review stays; no further Neo4j mutation required.

## Work / interfaces
- [x] Backend: semantic_space.py, API and MES proxy. GET /api/assistant-v2/knowledge/space with scope public/uploads/all, optional releaseId/jobId. Result: status, revision, method, dimensions, cacheHit, total, points[{id,position:[x,y,z],clusterId}], clusters[{id,label,count,centroid}], landscape{size,bounds:[xmin,xmax,ymin,ymax],heights,clusterIds}, limitations, explainedVariance. Test genuine Qdrant reads, auth, model mismatch, degenerate vectors, deterministic outputs, deletion and release invalidation.
- [x] True graph physics: graphLayout3D.js/worker/test. computeGraphLayout3D(nodes,edges,options) -> positions[{id,x,y,z}], bounds{min,max}. Three-axis forces, collision, community gravity, component packing; no random-z lift. Test non-planarity, deterministic convergence, collision, 1000/3000 performance.
- [x] Renderer: KnowledgeGraph3D.vue + focused space modules. visualMode graph3d/galaxy/landscape/retrieval; network.positions3d/bounds3d; semanticSpace contract above. Same renderer/camera across 3D modes, actual node ID interpolation, curved edges, glass/Fresnel/glow, density surface/contours, controlled introduction/focus, manual camera interruption, reduced motion/disposal.
- [x] Main frontend: keep source mode separate from visual mode; semantic request cancellation, scope-key validation, mode toolbar, controller Worker integration and selected-source detail/score. Citation location from verified evidence only.
- [x] Verify: existing full front tests/build; meaningful new backend and layout tests; Chrome actual authorized graph/vector records with four 3D modes, morph/context count, source filtering, picking/camera, cache/release change, unavailable fallback, reduced motion and performance.

Review focus: late private response after identity change; stale coordinate cache after deletion; missing embeddings must not render substitute points; no one-to-one mapping invented for entities versus chunks; manual orbit must cancel auto focus. Regression coverage belongs to the relevant task above.

