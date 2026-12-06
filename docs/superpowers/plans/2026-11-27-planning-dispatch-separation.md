# Production planning and interactive dispatch

**Goal:** Keep inventory/deadline planning separate from personnel dispatch; support a selected order portfolio and actual calculation events in chat.

**Architecture:** Reuse the existing scheduling engine and reviewed-action confirmation. A portfolio adapter allocates shared available inventory once, checks BOM demand, and schedules orders conservatively in deadline order. Dispatch remains a subsequent reviewed operation against saved plans. SSE calculation events come from actual service boundaries, with no timers or simulated results.

**Constraints:** Preserve white UI, role checks, streaming, existing actions and operator inbox delivery. No live plan/dispatch writes during tests. Stock proposals are not shipments or inventory reservations. Do not claim optimal finite-capacity scheduling or certified skill/shift matching where data is absent.

- [x] Remove automatic staffing from production plan previews and correct model tool descriptions.
- [x] Add selected multi-order planning, shared inventory/BOM accounting and conservative sequential schedules; reuse server-side confirmation and transaction handling.
- [x] Emit real calculation stage events and render an inline expandable calculation flow.
- [x] Supply eligible operator options; distinct deterministic avatars and direct selection trigger fresh server validation and confirmation.
- [x] Test planning/dispatch separation, shared resources, invalid selections, stale proposals and permissions. Build and run real read-only/previews and browser checks.

Review focus: no double allocation of stock; inventory-covered orders do not cause unwanted production; invalid deadlines do not generate executable proposals; stale UI cannot replace a newer proposal; selecting a person never directly dispatches.


## Implementation and verification — 2026-11-27

- Planning no longer calls the order staffing preview automatically. Inventory-covered orders ask whether to use stock or explicitly manufacture anew. Both nested and top-level production recommendations use the real stock gap.
- Selected portfolios accept 1–12 unique orders. Available stock is allocated once, valid BOM requirements include loss, shared material shortages block confirmation, and plans are scheduled conservatively in deadline order. Existing open plans are considered; missing routes or impossible deadlines do not create executable proposals.
- Confirming a portfolio rechecks the server-produced snapshot under a transaction and saves draft plans only. Changed inputs invalidate confirmation; a failure rolls back the whole portfolio. Numeric JSON round trips do not falsely invalidate unchanged snapshots.
- Dispatch starts against a saved plan. Operator selections use real accounts, process positions and active tasks. Clicking a person submits a fresh preview, cancels the previous proposal and preserves other assignments; it never directly issues tasks.
- Real service-boundary calculation events use the existing SSE channel. The inline flow and Agent inspector share the same request, with no artificial backend delays. Workflow history supports a 12-order portfolio.
- New components: ProductionCalculationFlow.vue, ProductionPlanningSummary.vue, OperatorAvatar.vue. Existing ProductionParameters.vue, ProductionOperationCard.vue, AgentWorkbenchView.vue and agentWorkbench.js handle interactive selection and history.
- Main backend modules: ProductionPortfolioPlanner.java, ProductionCalculationProgress.java, ProductionTaskService.java, ProductionOperationService.java, ProductionCommand.java, ProductionTaskTools.java, ProductionDispatchSelection.java, MesPlannerAgentService.java, MesPlannerSchedulingService.java, MesDispatchRecommendService.java, MesWorkflowService.java. EverydayChat.java tool instructions now distinguish planning from dispatch.

## Verification scope

Live admin checks use existing orders CO20261115008, CO20261115009 and CO20261115010, and saved plan PP202611005. Preview-only browser checks use real HTTP/SSE, not mocked business results. Selecting the first operation's alternate operator preserves the other seven assignments. Test proposals are skipped, not approved. Business writes and operator receipt are verified in isolated database tests.

Screenshots and local reports (ignored by Git):
- backend/assistant/rag/data/planning-dispatch-separation/planning-flow-1440.png
- backend/assistant/rag/data/planning-dispatch-separation/portfolio-1920.png
- backend/assistant/rag/data/planning-dispatch-separation/dispatch-picker-1440.png
- backend/assistant/rag/data/planning-dispatch-separation/dispatch-picker-1920.png
- backend/assistant/rag/data/planning-dispatch-separation/browser.json
- backend/assistant/rag/logs/planning-all-tests.log
- backend/assistant/rag/logs/planning-ui-tests.log

## Practical limits

This reuses the existing scheduling estimates, with a conservative sequential portfolio schedule; it is not an optimal finite-capacity solver. Personal shift calendars and certified skill availability are not invented. Stock allocation is a proposal, not a reservation or shipment; confirmation rechecks current data. Existing unreserved plans' future material demand is not a complete MRP commitment ledger. Multi-product orders are rejected explicitly by this portfolio path instead of silently planning only their first item. No current UI theme, database structure or model keys changed.

## Final results

- Backend: 54 targeted JUnit tests passed, zero failures/errors/skips; main application compilation passed and port 8088 restarted with the latest classes.
- Frontend: 90 targeted Node tests passed, zero failures; production build passed. Existing bundle/dynamic-import warnings remain.
- Windows Chromium: real SSE/browser runs at 1440×1000 and 1920×1080 passed. No JavaScript page errors; 1440px document has no horizontal overflow. The wide dispatch table scrolls independently.
- Real portfolio: CO20261115009 (40 units) and CO20261115010 (30 units), current data and deadlines, no dispatch table in planning.
- Real dispatch preview: PP202611005 has eight process assignments; direct selection changed the first operator from li_operator to bai_operator, retaining the other assignments and requiring fresh confirmation.
- Two current browser test proposals were cancelled with SKIP; the replaced dispatch proposal had already been cancelled by the edit path. No live APPROVE was sent.
- Screenshots were visually inspected after the final table-width adjustment. No additional user keys/configuration are needed.
