# Face Identity Management implementation plan

**Goal:** Upgrade the existing face dialog into a responsive white 1120px management center with self management, administrator directory, informed delegated enrollment, audit history and verified service status.

**Architecture:** Retain `/auth/face` routes, existing JWT/Redis/current-role guard, scoped CompreFace subjects, transactional replacement and durable cleanup. Reuse existing schema; no historical-photo storage or invented biometric preview. Existing ADMIN role has global user-management scope in this application. Missing user avatars use the existing initials convention, not invented portraits.

**Stack:** Vue 3, Element Plus, Spring Boot, JDBC, CompreFace. Do not change fonts or add dependencies. Preserve existing uncommitted work and runtime configuration. User explicitly requested implementation and startup; no design approval checkpoint.

## Contract

- Existing status GET routes return existing fields plus `managementState` (`BOUND`, `UNBOUND`, `UPDATING`, `ERROR`) and `account:{userId,username,realName,department,roleName,accountStatus}`.
- ADMIN GET `/auth/face/users` accepts `page,pageSize,name,username,department,state,sort` (`updatedAtDesc`/`updatedAtAsc`). Returns `{items:[status],total,page,pageSize,summary:{total,bound,unbound,abnormal},departments:[]}`. Counts and filters are database-derived, paged in SQL.
- ADMIN PUT `/auth/face/users/{userId}` accepts existing capture fields plus `targetUserId` and `subjectConsent:true`; requires ADMIN, current operator password, active target, matching explicit target, current consent version. Logs operator and target separately.
- GET `/auth/face/me/audit` and ADMIN GET `/auth/face/users/{userId}/audit` return `{items:[{id,actorUserId,actorName,actorUsername,targetUserId,targetName,targetUsername,eventType,resultCode,createdAt}],total,page,pageSize}`.
- Authenticated GET `/auth/face/service-status` returns `{state,checkedAt,message}`. State `AVAILABLE` only after actual upstream check, otherwise `UNAVAILABLE`, `DISABLED`, `NOT_CONFIGURED`; describe precisely what was checked.
- Camera adds optional `manualCapture` default false. In manual mode detection remains serial, explicit capture takes and validates the exact submitted frame, emits existing `capture(photo,box)` event; no saving inside camera. Existing login automatic mode remains unchanged.

## Tasks and verification

- [x] Backend: integration tests for denied list/update/audit cross-account access; filter, statistics, pagination; administrator target/consent/password checks; safe replacement failure; operation audit and accurate service probe. Implement targeted APIs/projections and audit mapping without sensitive values. Run face integration/schema tests in isolated Maven output.
- [x] Camera: manual capture button, responsive larger viewport, exact-frame validation, cancellation/consent generation guards and cleanup. Verify existing automatic login and new manual management capture through Playwright.
- [x] Frontend: management overview and account cards; administrator directory filters/statistics/pagination and details; separate capture stage and target confirmation; dedicated password delete confirmation; self/admin audit tab; backend service probe; typed status labels and formatted timestamps. Requests never accept arbitrary user id in self mode. Clear sensitive state on close/target change.
- [x] Verify: Playwright real component/browser flows with intercepted synthetic face service; backend contract tests using H2 and HTTP test service; production build; screenshot desktop/mobile for overflow/layout. Verify local CompreFace read-only readiness, restart backend and probe new authenticated routes without modifying real biometric records.
- [x] Review: target-switch races, failed refresh versus successful mutation, no consent bypass, existing binding preserved after failure, no image/password persistence or feature vectors in payloads/logs. Update user/API documentation and report test limits honestly.

**Live testing limit:** Automated synthetic images verify application behavior, not real recognition accuracy. Real person camera capture/consent is performed by the user; never fabricate or replace existing biometric data for a smoke test.
