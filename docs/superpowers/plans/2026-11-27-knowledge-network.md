# Knowledge network implementation plan

User-authorized direct implementation; preserve white theme, typography, sidebar, detail panel, ingestion, evidence and permission boundaries. Current render library is ECharts Canvas; its bounded world-to-viewport layout and per-document provenance fanout are the primary layout limitations. Public graph has evidence-verified claim nodes; upload identities need audit before fusion.

Architecture: keep existing workbench and ECharts 2D; compute deterministic weighted force/collision and Louvain communities in a Worker, in a world sized for node count. Project LOD/community aggregates without inventing knowledge facts. Add a lazy, instanced Three.js 3D exploration canvas with shared selection/filter/layout model. Preserve actual query/handoff receipts; extend retrieval trace with only observed paths and completed retrieval evidence. Cross-document identity fusion is scoped, evidence-preserving and additive; similarity only proposes candidates.

Work split under dispatching-parallel-agents skill: independent layout/LOD algorithm, backend entity alignment/migration, retrieval-event transport; main owns renderer/workbench integration and final browser acceptance. Existing dirty checkout is the user's active system, so do not reset it or substitute HEAD-only code.

- [x] Audit frontend/data/Neo4j/retrieval pipeline and write scoped design findings.
- [x] Implement tested weighted force + collision + Louvain + Worker + LOD/aggregation.
- [x] Implement 2D material/glow/labels/paths and smooth camera/layout; lazy instanced 3D interaction.
- [x] Implement canonical alignment/candidate review, source preservation, read-only audit, backup and rollback-safe migration.
- [x] Connect actual retrieval trace/stages/paths and evidence locating to workbench.
- [x] Run unit/integration/build/performance and real-browser interaction tests, inspect screenshots, report limitations honestly.

No arbitrary Neo4j deletion, private/public scope merging, fabricated semantic edges, fake timed retrieval, or simulated business results. Only additive reviewed identity relations may alter existing graph; snapshot must precede it. New inferred relations remain explicitly unreviewed and grounded in exact quotes. UI aggregates are display-only and distinguishable from knowledge entities. Documents/chunks remain accessible through search, selection, RAG mode and evidence links even when LOD hides them.
