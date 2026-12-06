# Complete knowledge graph and live PDF ingestion

Goal: display every authorized graph node, and demonstrate real PDF parsing, chunking, indexing and graph growth.
Architecture: reuse catalog pagination validation, private ingestion jobs and ECharts. Add an authorized combined overview, remove canvas paging, use density-aware node sizes and document filtering. Existing private access controls remain unchanged. Upload previews are explicitly provisional until both index writes succeed.
Decisions: keep public and uploaded source filters; merge display only, never promote private content to public. No fake entities, stages, artificial delays or new frameworks.

- [x] Graph readers: validate complete uploaded job records, load authorized jobs with bounded concurrency, merge nodes without duplication. Test incomplete jobs, private failure and isolation.
- [x] Whole-graph canvas: remove 24-node page limit, density-aware markers/labels, retain search/focus/filter/zoom, accurately label displayed and filtered totals.
- [x] Upload receipt: show actual stage counts and graph preview from returned chunk/entity/relationship records; publish-only navigation, distinguish pending graph from indexed graph; refresh overview on return.
- [x] Verify unit tests/build and real PDF upload, Qdrant points, Neo4j records and source retrieval, screenshots. Remove only test-created indexed upload afterward, retain an unmodified PDF copy for the user's demonstration.


## Verified results
- 28 targeted frontend tests passed; both existing graph and ingestion browser regression scripts passed.
- Frontend production build passed. No server restart or credential changes required.
- Real Chromium UI at 1920×1080 and 1440×1000: zero page errors and no document horizontal overflow. Actual ECharts model contains all nodes, not merely an updated counter.
- Public graph: 335/335 nodes. Combined authorized baseline: 662 nodes / 1313 edges.
- Real upload: unmodified 21-page CC BY 4.0 P01-YOLO-DEI PDF, SHA-256 checked against corpus manifest. 52 chunks, 61 entities, 45 extracted candidate relations.
- Qdrant read-only verification: 52 vector points. Neo4j: 114 stored nodes = one document + 52 chunks + 61 entities. Frontend renders 157 nodes, including deduplicated relation nodes.
- After upload: 819 rendered nodes / 1697 edges. Scoped retrieval returned five hits from that exact job, with filename and page location.
- Only test-created upload jobs were deleted; Qdrant and Neo4j cleanup verified zero remaining records for the test job. Existing P02-Mura.pdf and public release preserved.
- Browser verification script is local and ignored: backend/assistant/rag/data/knowledge-full-browser.py.
- Reports/screenshots: backend/assistant/rag/data/knowledge-full-demo/verification.json and PNG files in the same folder.
- Operator demonstration guide: docs/KNOWLEDGE-GRAPH-DEMO.md.

Known boundaries: private uploads remain admin-only, following the existing controller. This is the complete graph of the selected authorized knowledge sources, not every business label in the Neo4j database. Extracted relation candidates remain unreviewed; shared terms across different documents are not fused into a fabricated cross-document causal graph.
