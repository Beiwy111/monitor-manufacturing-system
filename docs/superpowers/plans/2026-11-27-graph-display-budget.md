# Knowledge graph smart display implementation plan

> **For agentic workers:** Use superpowers:executing-plans or subagent-driven-development for task execution.

**Goal:** Rich, readable, bounded views of real knowledge in both 2D and 3D.

**Architecture:** Keep full authorized data for search/details; compute importance and display projection separately. Share selection, LOD and aggregation in the existing canvas controller. Aggregate edges must retain actual source edges; no database mutations.

**Tech Stack:** Vue, existing Graphology/Louvain, D3 force workers, ECharts Canvas, Three.js.

**Spec:** Latest user request in this conversation: smart selection, 60–120 visible nodes / 80–180 edges, bounded local exploration, bridge priority and collision avoidance.

## Global constraints
- Preserve white UI, filters, details, search, sources, RAG/GraphRAG and 2D/3D.
- Never synthesize factual edges, scores, citations or retrieval events.
- No unrelated refactoring or commits of pre-existing workspace changes.

## Review focus
- A single high-degree document must not flood the view.
- Search and citation targets hidden inside groups remain reachable.
- More communities than the budget must still respect the budget.
- Blank reset and dimension switches retain filters and consistent selection.
- Aggregation links remain explicitly visual, backed by original edges.

### 1. Importance and budgeted LOD
Files: graphImportance.js, graphLod.js and tests in frontend/src/components/assistant/knowledge/.
Interface: buildGraphLod retains its return shape; options add searchHits, retrievalHits, expansionCounts and budgets. Aggregate nodes expose memberIds, count, aggregateKind and stable id; importance metadata is returned separately from immutable source nodes.
- [x] Add boundedness, bridge, sparse/disconnected, search and source-trace tests.
- [x] Implement semantic weighted ranking, representative quotas, incremental groups and edge budget.
- [x] Run pure-module tests.

### 2. Layout and labels
Files: graphLayout.js, graphLayout3D.js, KnowledgeGraph2D.vue, space/scene.js and focused tests.
- [x] Verify existing overlaps and label priority behavior.
- [x] Improve community spacing and screen-space label collision handling without continuous physics.
- [x] Verify layout collision/performance and label tests.

### 3. Controller and interaction
Files: DynamicKnowledgeGraphCanvas.vue, GraphToolbar.vue, KnowledgeStudio.vue and UI tests.
- [x] Pass search/retrieval separately; cache ranking per topology.
- [x] Expand aggregate pages of 16; focus only local neighbors, blank restores global, expose accurate visible/full counts.
- [x] Keep 2D/3D policy identical; preserve source/filter state.

### 4. Real-data verification
- [x] Run unit suite and production build.
- [x] Exercise actual catalog and uploaded graph with browser screenshot tests: default, bridge, search, expand/collapse, zoom and dimension changes.
- [x] Record measured counts, overlaps, graph connectivity and remaining limitations in docs.

