# Conversational Order Implementation Plan

> Use superpowers:subagent-driven-development for independent interface and Dify tasks; root implements transactional business boundary and reviews integration.

**Goal:** Natural-language order intake, product selection, durable drafts, explicit confirmation and actual execution records in the existing assistant.

**Architecture:** Existing Dify SUP gains an isolated intake branch, returning a field patch only. New Spring endpoints under `/assistant-v2/orders` manage owner-scoped drafts and invoke existing CustomerPortalService/MesWorkflowService only on explicit confirmation. Existing read-only gateway/query behavior remains ADMIN-only. CUSTOMER/ORDER/ADMIN may use order intake.

**Tech Stack:** Existing Vue, Java17/Spring, MySQL, local Dify/DeepSeek. No new purchased API.

**Spec:** User-approved conversational ordering design in this chat, 2026-11-14.

## Constraints
- Keep existing frontend/backend processes and services intact while developing. Isolated compile directory, no overwrite of live target/classes.
- Preserve existing dirty workspace; no resets or commits. Work in existing checkout because this feature integrates uncommitted assistant modules.
- No live test orders. Commit behavior tested with mocked services or database rollback.
- Identity/roles loaded from current server-side user and role records. CUSTOMER customerName fixed to bound account; ADMIN/ORDER explicitly provide customerName.
- New assistant-owned draft table only; no business table schema edits. Transaction locks and order creation/result commit in the same transaction, repeated confirmation returns saved result.
- Draft changes invalidate previous version. Confirmation never accepts order fields or relies on LLM approval.

## Shared contracts
Spring base `/assistant-v2/orders` (browser prefix `/api`), normal Result wrapper.
GET `/status`: `{available:true, roles:[...], canQuery:boolean}`; current authenticated role must be ADMIN/ORDER/CUSTOMER.
POST `/turn`: `{sessionId,requestId,text}` -> `{handled:boolean,reply,orderDraft?,steps:[{agentId,label,status,detail?}]}`; handled false means fall back to existing read-only workflow (ADMIN only).
POST `/drafts/{id}/revise`: `{version,requestId,fields:{materialId?,quantity?,requiredDeliveryDate?,receiverName?,receiverPhone?,receiverAddress?,customerName?,remark?}}` -> same envelope.
POST `/drafts/{id}/confirm`: `{version,requestId}` -> same envelope; explicit button only.
POST `/drafts/{id}/cancel`: `{version,requestId}` -> same envelope.
GET `/drafts/{id}` -> same envelope, owner checked; reload before re-enabling history actions.
Draft: `{id,version,status:COLLECTING|READY|SUBMITTED|CANCELLED|EXPIRED,fields:{...},products:[{materialId,materialCode,materialName,specification,unit}],missing:[{field,label}],expiresAt,result?:{orderId?,orderNo,status,message}}`.
Intake: Spring POSTs gateway `/assistant-workbench/order-intake` with original Authorization and `{text,context}`. Response raw `{action:ORDER|QUERY|CANCEL,fields:{quantity?,productQuery?,requiredDeliveryDate?,receiverName?,receiverPhone?,receiverAddress?,customerName?,remark?},clearFields:[],question:string}`. Context JSON string includes current date/timezone and current draft. No role/owner/permissions from model.
Workflow SUP optional `order_intake` string input. Intake branch returns `order_intake_json`, never touches stage5 run endpoints; standard branch unchanged.

## Tasks and verification
- [x] Root: Spring authentication, SQL draft repository, transaction-safe service, parser client, tests for ownership, versions, missing fields, invalid products/date/quantity, role boundaries and idempotent confirm.
- [x] UI task: separate order API/component; connect turns, candidate selection, revise/cancel/confirm, observed action steps and recoverable states; keep existing query/history intact. 93 frontend Node tests + production build passed.
- [x] Dify/gateway task: branch DSL generator and gateway intake adapter; bounded input, explicit roles, validated output, no write tools; original query branch unchanged. Deployed only SUP after backup, reused app key. Two real LLM stages; Python30 and eight live cases passed.
- [x] Root integration review and fixes. Isolated Java tests/build. Additive schema prepared; user restarted original backend. Independent gateway updated with verified process identity and separate build directory. 47 scoped backend tests passed, including three real-DB transaction tests.
- [x] Live intake/product selection, actual business creation in rollback transactions; browser layout/flow and existing inventory regression passed. No test business orders remain. Setup and implementation documented in backend/assistant/deploy/CONVERSATIONAL-ORDER-SETUP.md.

## Review focus
- Natural language quantities vs order IDs; ambiguous product/relative date.
- New user/role switched, forged draft IDs, stale tabs and double confirmation.
- Network response lost after commit; retry resolves same result.
- User pauses order to query inventory; draft persists without broadening read scope.
- Product disabled/changed before confirmation; re-preview instead of silently substituting.
