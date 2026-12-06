# Graph interaction and incremental ingestion implementation plan

> Use superpowers:executing-plans / subagent-driven-development and verification-before-completion.

**Goal:** Cursor-anchored zoom, readable stable micro-motion, and real completed-ingestion updates without remounting the workspace.

**Architecture:** Reuse ECharts Canvas and Three.js; retain bounded LOD and full-source details. Existing ingestion polling emits verified publication/invalidation events; the authorized dataset composable merges verified job records. Controller passes added IDs to renderers, preserving previous layouts.

**Tech stack:** Vue, existing D3 workers, ECharts, Three.js, Python Playwright/Chrome.

**Spec:** Current user request, sections 1–10. Preserve layout, white theme, filters, details, real evidence and 2D/3D; no invented edges/progress or database facts.

## Review focus
- Pending upload completes while graph tab visible.
- Repeated completion, retries, deletions and credentials changing during fetch.
- Zoom anchored under cursor while LOD changes and sliders reflect actual zoom.
- Added-node placement must not move unchanged components unnecessarily.
- Decorative motion must never count as real retrieval or animate in reduced-motion/hidden state.

### 1. Render interaction
- [x] Shared pure motion/size helpers and focused tests.
- [x] 2D smooth wheel, anchored zoom, stable pan/drag, bounded glyphs, micro-motion and sparse real-edge decorative flow.
- [x] 3D corresponding interaction, readable glyphs and bounded motion; old layout remains stable.

### 2. Incremental data lifecycle
- [x] Actual completion/invalidation events from existing ingestion polling, including hidden upload tab.
- [x] Authorized completed-job fetch, validation, idempotent merge, race/revocation checks.
- [x] Window and Studio receive updates without remount; source/filter restrictions remain intact; new-document locate affordance.
- [x] Controller highlights a bounded new subset, new edges/nodes enter from their actual community context.

### 3. Verification
- [x] Unit regressions for motion and ingestion lifecycle.
- [x] Chrome interaction and actual-record replay for incremental insertion, unchanged renderer identity, zoom, picking and details.
- [x] Full frontend suite and production build; document measured results and any limits.

Verification evidence and live-upload boundary: `docs/knowledge-interaction-incremental.md`. Browser export replay does not claim a new live ingestion/database write.
