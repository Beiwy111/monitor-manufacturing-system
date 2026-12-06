# Knowledge engine and spatial layout rebuild implementation plan

> Use executing-plans and verification-before-completion. Independent investigation/implementation scopes use dispatching-parallel-agents.

**Goal:** A full-viewport, readable semantic knowledge workbench with meaningful 2D communities, solid 3D geometry, interpretable actual-vector terrain and live-ingestion verification.

**Architecture:** Preserve authorized datasets, stable IDs and budgeted selection. Replace shelf/component packing with semantic community and intra-community layout; retain existing Canvas/instanced Three rendering where it preserves current features and use mature D3/Graphology/OrbitControls primitives. Evaluate the requested reference implementations before choosing replacements. Terrain derives solely from stored vectors.

**Tech stack:** Vue 3, ECharts Canvas, Three.js, Graphology Louvain, D3 force workers, Python NumPy, existing ingestion services.

**Spec:** User attachment `C:/Users/lenovo/.codex/attachments/5f4dd2b7-030d-4b61-a77c-9245d64f5c32/已粘贴的文本.txt`.

## Constraints and review focus
- Preserve business APIs, account scope, citations, source/ingestion tabs and all four graph views.
- No fabricated relations, semantic classes, progress, embeddings or terrain peaks. No destructive graph migration.
- No secret output or commits of private configuration. Existing dirty work stays intact.
- Fullscreen/immersive resize must preserve renderer identity, camera and selection.
- Alias candidates are not automatically confirmed identities; public/upload scopes must remain separated.
- A pending/failed graph write must not appear as completed GraphRAG.
- Missing retrieval receipt must leave the normal graph visible; no ghost dimming.
- Real upload test must distinguish actual service writes from mocked lifecycle replay.

## Work units
1. Reference/code/data audit: inspect official examples/source/licenses, local HTML, semantic graph statistics and service readiness; record engine choice.
2. Semantic structure/layout: `graphCommunities.js`, `graphImportance.js`, `graphLod.js`, `graphLayout.js`, `graphLayout3D.js`; semantic-only communities, evidence-backed connectivity, suppressed bibliographic/hardware context hubs, two-stage packing and size-bound collision. Add deterministic layout and path tests, then verify real-record screenshots.
3. Full viewport/immersive: `WorkbenchGraphWindow.vue`, `KnowledgeStudio.vue`, `GraphToolbar.vue`; no outer modal margins/backdrop/radius, preserve source tabs, float exit/reset tools and restore sidebar state. Browser viewport and identity checks.
4. 3D clarity/motion: `space/materials.js`, `space/scene.js`, `space/curvedEdges.js`, camera and label helpers; solid lit geometry, readable normal edges, no-receipt fallback, camera fitting and synchronized modest visual motion. Test real pointer/zoom/picking and hidden/resource lifecycle.
5. Semantic terrain: `mes_knowledge/semantic_space.py`, tests, `space/terrain.js` and semantic UI; audit PCA/KDE, compare real-vector nonlinear projection when available, improve actual topic summaries/legend/contours/representatives. No manual mountains. Test deterministic finite output, scope, provenance and browser legend/scatter.
6. Live data audit/ingestion: read-only counts and alias inspection; use authorized login without exposing credentials, upload actual permitted PDF through existing pipeline, verify job stages and actual Qdrant/graph records and incremental frontend update. Record any unavailable credentials/services honestly.
7. Integration: full frontend/unit/build plus targeted backend tests and Chrome screenshots of fullscreen/2D/3D/terrain; inspect screenshots, fix observed defects, write measured results and remaining limits.

No automatic commit/push. Work in the current user-requested local project; do not discard the many preexisting untracked changes.
