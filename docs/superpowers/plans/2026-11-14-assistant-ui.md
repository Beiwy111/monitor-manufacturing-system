# Assistant UI and direct order submission

User-approved scope: adapt the existing Vue assistant to the typography and compact layout of T3 Code; show real Agent activities while running and collapse on completion; improve the order form and allow one explicit submission without a separate save action.

Reference: https://github.com/pingdotgg/t3code/blob/main/apps/web/src/index.css (system sans stack, 52px top bar, constrained chat column, neutral borders and small control radii). Adapt spacing for Chinese business forms. No dependency or source migration required.

## Tasks
1. Shell: `AgentWorkbenchView.vue` scoped presentation only. Neutral sidebar, 52px header, constrained readable messages, compact composer. Preserve route/session/API behavior.
2. Process: `AgentWorkflowCard.vue` and tests. Show actual latest step detail in the visible live summary, keep deeper evidence expandable, collapse terminal runs to a single compact control.
3. Orders: `OrderFlowCard.vue`, `orderAction` in parent and tests. Compact product selector, readable inputs, optional remarks. Submit captures unsaved values, checks current version, revises once if necessary, confirms returned ready version once. Abort, stale version or revision failure must prevent confirmation. Lost response uses read-only recovery.
4. Verification: targeted Node tests, frontend production build to isolated assistant data output, browser checks on desktop/mobile with order confirmation mocked (no real orders), existing status/login and query display smoke checks.

## Execution decisions
- Continue in the existing workspace because assistant modules are uncommitted and shared with the running development app; no reset or checkout.
- Only frontend presentation and order submission sequencing change. Existing Java APIs already validate optional remarks and confirmation, so no backend restart or new credentials are required.
- Preserve explicit submit click, customer identity lock, version checking, draft recovery and historical read-only views.
- Split independent component implementation through the subagent-driven-development skill; parent script and CSS ownership are separate.

## Verification ledger
- Shell, process card and direct-submit form implemented. No backend or configuration changes.
- 72 targeted Node tests passed; Vite production build passed (existing dependency annotation/chunk-size warnings).
- Browser: real login/status passed; desktop and 390px mobile form layout passed; input text measured 15px / rgb(32,32,32); remarks omitted and one read → revision → confirmation sequence verified with intercepted order endpoints, no business or draft writes.
- Mounted browser workflow fixture shows real-step detail while running and collapses on completion; composer remains below 80px; no page errors.
- Browser platform-font inspection confirms Microsoft YaHei for Chinese, using the scoped system sans stack.
- Independent source review: no actionable findings; 42 component/view tests passed.
- Live inventory regression passed in 19.6s: SUPPLY selected, eight actual workflow events, provisional findings and final inventory table, PCB filtering, pagination, completed collapse, read-only run recovery, history and mobile layout; zero page errors.
- Completion: no service restarts, no new keys, no real order creation. Frontend dev server serves the updated Vue components.
