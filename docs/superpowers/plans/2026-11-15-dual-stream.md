# MES dual-channel streaming implementation plan

> Execution: superpowers:executing-plans, in this existing dirty workspace as explicitly authorized. Do not move the untracked implementation into another checkout or reset unrelated work.

**Goal:** Real-time model deltas and truthful Agent/tool lifecycle on one authenticated POST SSE connection, preserving the existing MES interface and actions.
**Architecture:** Keep Dify, the Java runtime and gateway, Python knowledge service, Vue. Content negotiation adds SSE v2 alongside the existing NDJSON compatibility response. Typed events wrap validated existing observations; real response_llm tokens are the only model deltas. No LangGraph migration or synthetic typing.
**Spec:** C:/Users/lenovo/.codex/attachments/f8662620-e0f4-49b3-b149-69baf424580b/已粘贴的文本.txt

## Constraints / rulings
- No business writes in tests, no auth relaxation, no layout/typography redesign, no original MES restart unless actually necessary.
- Runtime lifecycle observations are sampled at up to 250ms, preserving individual start/end events even if fast tools finish between observations; disclose this bounded observation latency.
- Existing finalized snapshots are the authority for numbers; a full immutable business table is a structured snapshot, not simulated token output.
- Preserve current sequential Dify dependency rules. Test concurrent event isolation with controlled services; do not claim the live Dify graph is parallel unless observed.
- No full persisted event replay in this batch. Keep authenticated GET current task/result recovery, retain partial text, never replay a write on reconnect.

## Tasks
- [x] 1. Add Java typed task-event schema and SSE writer/translator. Include identities, monotonic sequence, timestamp, explicit heartbeats every10s. Test protocol/ordering/fast tools and NDJSON compatibility.
- [x] 2. Add stable tool call IDs to runtime events and forward only validated fields. Model lifecycle from actual Dify streaming. Mark failures and cancellation accurately; snapshot exposes accumulated partial text for recovery.
- [x] 3. Add robust SSE parser and protocol adapter; preserve UTF8 boundaries, reject scope mismatch/sequence gaps, ignore duplicate events. Keep NDJSON fallback for older servers and legacy assistant.
- [x] 4. Bind message/conversation scope, preserve final streamed text unless invalidation requires correction; prevent terminal state regressions. Fix scroll-follow using actual user position. Keep Inspector based on authentic observed events.
- [x] 5. Ordinary greeting/capability questions use the existing supervisor response LLM without invented business agents; don't route through order intake when explicitly a read-only conversational request.
- [x] 6. Run unit suites, isolated Java builds, update existing Dify application if prompts change, restart independent services only. Real A/B/C/D/F/G/H browser validation, controlled concurrent/timeout checks, timestamps and screenshots. Review and document any incomplete capabilities.

## Completion ledger
- Existing Dify response_llm already supplies native text_chunk events: preserved its prompts and app; no DSL publish or new key required.
- Added SSE negotiation; old NDJSON transport remains. Red protocol test failed on content type, then passed. UTF8 byte split, duplicated/gapped/scope-mismatched events, partial EOF, idle timeout, cancellation and malformed typed/legacy pairs covered.
- One independent read-only review found three issues: symbolic UNAUTHORIZED mapping, partial-recovery persistence, mismatched event envelopes. All corrected; auth and mismatched-envelope regressions demonstrated red then green.
- Frontend 164/164 tests pass; production build passes (existing third-party annotation/dynamic import warnings).
- Runtime/orders 162 tests across 22 classes: 159 passed, 3 pre-existing database-integration skips, 0 failures/errors. Gateway and runtime isolated builds pass. Controlled SQL timeout preserves toolCallId and emits FAILED without exposing raw exception text.
- Real Chromium + MES + Dify: greeting, inventory 21 rows, delivery clarification and order100, RAG, stop, switch, disconnect all passed. RAG:207 real deltas,22 visible intermediate text states. No business writes in acceptance.
- Original MES8088 PID12884 and frontend5173 PID33012 unchanged. Only runtime18082/gateway18083 restarted.
- Real browser auth expiry regression passes: fetch401, HTTP200/business401, login return and retained history. No additional secrets or Dify configuration required.
- Screenshots and wire timing evidence: docs/ui-verification/dual-stream/. Report: docs/assistant/dual-stream-implementation.md.

## Review focus
- Cross-session or delayed events never alter another message.
- Fragmented Chinese UTF8/SSE CRLF and duplicate/gapped sequences.
- Disconnect before completion retains partial content, doesn't invent success or rerun a write.
- Real tool failure vs optional unavailable research vs successful business facts.
- Auth/data invalidation prevents stale evidence from remaining presented as current truth.
