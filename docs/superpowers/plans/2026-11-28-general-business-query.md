# General business query implementation plan

**Goal:** All six specialists accept composable typed conditions and follow-up queries while preserving existing reads, traces, A2A collaboration and authorization.

**Architecture / design:** Add an optional versioned `querySpec` to the existing planner envelope. The LLM translates language into a closed field catalog and expression tree, rather than the server adding phrase rules. Execute validated predicates over the existing freshly authorized read models. No model-generated SQL. Legacy plans remain compatible. Publish only the relevant SUP planner nodes to the local Dify after backing up the current graph.

**Tech stack:** Existing Java 17 / Jackson / MyBatis runtime, Python Dify node builders, Vue presentation. No new dependencies.

**Decisions:** Work in the existing dirty workspace to retain the user's unpublished application. Do not commit, reset, or replace unrelated changes. User has authorized implementation and testing; routine implementation choices are made here without a separate approval round.

## Contract

`querySpec = {version:1, mode:NEW|REFINE|REPLACE, queries:[{domain,where,orderBy:[{field,direction:ASC|DESC}],limit:null|1..500}], unresolved:[]}`.

- Domains: ORDER, INVENTORY, PRODUCTION, QUALITY, EQUIPMENT, AFTERSALES, MAINTENANCE, ALARMS, STOCK_MOVEMENT, mapped to the existing six roles.
- `where`: null (all), `{and:[...]}`, `{or:[...]}`, `{not:...}`, or `{field,op,value}`. Operators EQ, NE, GT, GTE, LT, LTE, IN, NOT_IN, CONTAINS, BETWEEN, IS_NULL, NOT_NULL. Exact field/type/operator validation, depth and size limits; missing/invalid values use three-valued logic, including under NOT. No arbitrary identifiers or expressions.
- NEW is independent; REFINE intersects with the exact prior displayed IDs, freshly read under current authorization. Empty remains empty. REPLACE requires a confirmed prior same-domain query and supplies the complete replacement predicates; the planner carries unaffected conditions forward. No implicit carryover on a new topic.
- Multi-domain prior selections are stored server-side, never accepted as model row IDs. Incomplete/overlarge previous results cannot silently become a global query.
- Derived order overdue is current-day evidence from existing order-line/shipment logic, not approval status. Other unsupported derived concepts must appear in unresolved and yield clarification.
- Return applied conditions, exact matched/returned counts, truncation and missing-field caveats in evidence and display.

## Tasks / verification

- [x] Typed field catalog and expression compiler/evaluator. Tests: all domains, nested AND/OR/NOT, numeric/date/string types, nulls, enum values, sort/limit, malicious/unknown fields, structural limits.
- [x] Runtime integration and persisted query/selection scope. Tests: six roles, multi-domain plans, refinement, replacement, empty and truncated prior sets, permission changes, owner isolation, factual recount and original trace/A2A behavior.
- [x] Planner contract, dynamic catalog, Dify node round trips and prompt instructions; retain existing plan schema compatibility. Test unknown fields rejected and no filter loss through nodes.
- [x] Applied-condition presentation; tests for conditions and result counts.
- [x] Review, full relevant backend/frontend/Python regression, deployment and real browser natural-language probes across six agents and successive questions. Capture run IDs/results without credentials.

Completed: published SUP and deployed shared runtime; 399 backend tests (396 passed, 3 skipped), 160 Python tests passed, final 96 frontend tests passed; 19 final real-browser rounds passed, including six specialists, comparison boundaries, replacement and quality A2A. See `backend/assistant/verification/general-query-live-2026-11-28.md` for outcomes and limitations.

## Review focus

Permission filtering always precedes predicates; NOT does not turn unknown into true; no silent predicate dropping; follow-ups must not expand a prior set; trace and workflow requests still route to their dedicated tools; date fields and quantities retain their business meanings.
