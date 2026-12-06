# Character streaming and Agent motion

User supplied an explicit implementation spec and requests direct execution. Keep current white UI, existing streaming source and business actions; no additional design approval is needed.

## Design
- Keep the real Dify text_chunk → Java SSE → message.text source intact. Do not manufacture backend deltas. Add a per-WorkbenchMarkdown visual queue that alone owns displayedText, not the parent message or Inspector.
- Use Intl.Segmenter graphemes, retain the final unsettled grapheme across delta boundaries, rAF scheduling around22ms/character with adaptive backlog acceleration, and <=240ms completion drain. Never animate restored history or complete nonstream responses. Cancellation freezes the visible prefix; received source stays intact for recovery/history.
- Respect prefers-reduced-motion; flush immediately when reduced motion is enabled/background tab hides, cancel rAF on unmount. No additional UI buttons.
- Reusable 17px AgentStatusIndicator: genuine RUNNING only spins, completed green, failed red, queued/idle/cancelled static. Use real role and tool status in Inspector and inline workflow; historical start logs say started and remain static, not infinitely spinning.
- Supervisor currently owns the whole Dify workflow lifecycle. Preserve that factual lifetime rather than inventing planning completion/new executions. Real PLAN_CONFIRMED/SUMMARIZING observations continue supplying phase text.
- Existing safe Markdown and stable business-table components remain; only the changing text leaf redraws during visual character ticks.

## Execution / verification
- [x] Pure queue tests: timing, split emoji/combining sequences, bursts, adaptive bounded drain, cancel, history, reduced motion, isolation, cleanup.
- [x] Integrate component-local display/cursor and status indicator; no layout changes.
- [x] Full frontend suite/build; native backend streaming verified using actual wire.
- [x] Browser continuous-frame tests against real greetings/inventory/order/RAG; controlled8sec tool and burst/failure/cancel tests. Compare spinner transforms over time and text-length progression; screenshot/video evidence, performance sampling.
- [x] Document results and limitations, review changed boundary paths.

## Ledger
- 171 frontend tests pass; build passes with existing annotation/dynamic-import warnings. No backend source change needed: real model Streaming remains enabled and actual SSE delta/final equality verified.
- Real greeting/inventory/delivery/RAG:32/11/31/70 distinct visible text states; continuous Supervisor rotation187/385/886/483 distinct transforms. Inventory remains complete21rows. Completion drain measured77–262ms including frame sampling.
- Controlled8sec task: both actual mounted component rings rotate each second.500-ish grapheme burst settles without missing/duplicated source; COMPLETED/FAILED/CANCELLED/INTERRUPTED/reduced-motion checked.
- 5200 UTF16-character visual load at780px width:64 text updates,2 parent/Inspector/table updates,251ms main-thread work over1.076s, no >50ms long tasks. Unconstrained harness width produced933ms work and long tasks; preserve this limitation rather than claiming universal performance. Latest realistic-width metrics in performance.json. Partial Markdown root stable, bold/emoji/code/table/sanitization checked.
- Native model stop/switch/transport-failure retested with animation enabled: all server CANCELLED; no continuing text or rotating roles.
- Independent review found frozen display blocking GET recovery. Red regression observed; fixed leaving frozen state only on explicit stopped=false authoritative recovery; browser recovery passes.
- Existing Supervisor lifetime covers whole Dify workflow. Do not invent a terminal planning call/new summation call; display genuine PLAN_CONFIRMED/SUMMARIZING details while it runs.
- Original8088/5173/18082/18083 process IDs unchanged in this batch. No API keys, SQL changes, workflow redeploy or real business writes.
- Verification: docs/ui-verification/stream-motion/. Report: docs/assistant/stream-motion-implementation.md.
