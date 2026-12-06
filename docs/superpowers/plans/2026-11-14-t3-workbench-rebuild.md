# T3-style MES workbench reconstruction

Approved user specification: reconstruct the existing Vue assistant into a dark three-column workspace, preserve real business APIs and streaming events, add truthful Agent inspection and structured production tables. This replaces the previous light visual system rather than adding another layer of overrides.

## Source analysis
Inspected upstream https://github.com/pingdotgg/t3code on 2026-11-14:
- `apps/web/src/index.css`: dark canvas #000, neutral surfaces, 52px toolbar, 46rem chat width, system/Inter font stack and semantic borders. User requests no glass/gradients, so omit upstream optional glass treatment.
- `AppSidebarLayout.tsx`, `Sidebar.tsx`: bounded side width, compact rows, hover actions, sidebar controls.
- `chat/ChatCanvas.tsx`, `ChatView.tsx`: flexible min-width:0 workspace, scrollable timeline, composer reserve.
- `chat/ComposerSurface.tsx`, `ComposerControlsBar.tsx`: textarea surface plus bottom action/model controls.
- `chat/TimelineWorkEntryRow.tsx`, `TimelineUserMessageRow.tsx`: compact icon/label/preview tool rows, expandable monospaced execution details, quiet user surfaces.
- `RightPanelTabs.tsx`, `chat/ThreadDetailsPanel.tsx`: secondary panel with restrained tabs and compact context sections.
- MIT license copyright T3 Tools Inc. retained in frontend/THIRD_PARTY_NOTICES.md.

The supplied `docs/ui-reference/current-mes.png` and `target-t3code.png` do not exist in the workspace at start. User asked asynchronously for alternate paths. Continue with actual upstream source; never claim comparison to a missing screenshot.

## Implementation ownership and sequence
1. Root: replace all workbench scoped CSS with one scoped theme stylesheet, rebuild parent sidebar/header/timeline/composer template, retain existing script business logic. New Vue components use TypeScript; existing JS orchestration stays compatible. Add Inter/JetBrains Mono local package fonts, Lucide icons and sanitized Markdown dependencies.
2. Agent UI: rebuild AgentWorkflowCard compact tool rows; add typed AgentInspector component driven by actual message workflow/steps/evidence. Inspector is collapsible 300px; no fabricated RAG/data agents or execution events.
3. Business results: typed BusinessQueryAnswer/WorkbenchMarkdown and pure presentation helpers. Surface actual work order rows from facts. Keep full model response and evidence reachable. Reject invalidated snapshots. Sanitize all Markdown HTML.
4. Existing business components: replace light CSS with shared dark tokens, preserving forms, permissions, evidence links, YOLO images, pagination and direct order submission.
5. Integration: real read-only inventory/production queries, desktop 1440 and 1920 screenshots, inspector toggle/mobile/no-overflow, Markdown security, form and history regression. No actual test order submission; intercept write endpoints in browser tests.

## Design rules
240px sidebar / flexible main / 300px inspector; 52px headers; 14px prose, 13px rows, 11–12px metadata; 4–8px controls, restrained 10px composer. Canvas #090909, sidebar #111111, input #171717, hover #202020, divider #272727. No global body theme mutation. Attachments only offered if real supported behavior is implemented; unsupported upload affordance must explain unavailable capability, not pretend to upload.

## Verification ledger
Implemented and validated. Existing workspace contains uncommitted assistant and business work; no reset, checkout, commit, schema change, original backend restart or production writes.

- 124 relevant Node tests passed; production build passed (pre-existing dependency/chunk warnings).
- Real production query returned four actual work orders; real inventory query retained table/filter data. Each stream included 12 events, with actual PRODUCTION and SUPPLY selection respectively.
- 1440/1920 screenshots verified 240px/300px columns, #090909 canvas, #171717 composer, inspector collapse, history, and mobile layout. No page errors.
- Order browser fixture verified optional remark + single read/revise/confirm sequence with no live writes. Markdown browser security check passed 12 assertions.
- Found and corrected global admin title/background conflicts through assistant-scoped variables and removal of admin-only class on this route.
- Inspector projects real natural-order SUP/ORDER steps and separate business-service events, preserving absent lifecycle status as recorded rather than pretending completion.
- Independent read-only review: no blocking correctness/security/data-authenticity findings, 47 focused tests passed.
- Missing target reference screenshots remain an explicit comparison limit; final outputs and complete file list are in docs/ui-verification/t3-workbench/README.md.
