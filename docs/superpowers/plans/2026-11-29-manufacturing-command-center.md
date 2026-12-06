# Manufacturing Command Center Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans to implement task-by-task.

**Goal:** Deliver a real-data globe/China distribution and monitor factory dashboard in the production sidebar.
**Architecture:** Read-only Spring service aggregates business records and reuses the production snapshot. Vue dashboard composes Three.js globe/factory scenes, ECharts and real order lists.
**Tech Stack:** Existing Java 17/Spring Boot/MyBatis, Vue 3, Three.js, ECharts, Node test runner, Playwright.
**Spec:** `docs/superpowers/specs/2026-11-29-manufacturing-command-center-design.md`

## Global Constraints
- Preserve existing uncommitted work; no simulated business counts or database writes.
- Admin/manager access; local map assets and origin configured explicitly.
- Unknown geography remains unknown, joins cannot multiply monetary totals.

## Review Focus
- Duplicate customer profiles and multiple deliveries must not multiply orders.
- A city name in a street or ambiguous profile must not become an invented destination.
- No data, backend failure, WebGL failure and stale snapshots remain understandable.
- Switching views repeatedly must release WebGL contexts/timers/resources.
- Actual factory running state alone drives product movement.

## Task 1: Business aggregation and geography
- [x] Add focused failing tests for one-order/multiple-delivery aggregation, unknown/ambiguous geography, exclusions and role guard.
- [x] Add geography catalog/resolver, read-only mapper, aggregation service and authenticated endpoint.
- [x] Verify focused Maven tests and compare aggregates to local database; record data sufficiency.

## Task 2: Dashboard and local visual assets
- [x] Add geography/earth public assets and attribution.
- [x] Implement globe, flat map, factory and chart components with data-driven rendering and cleanup.
- [x] Add dashboard composable/view, role-guarded route and production menu extras.
- [x] Build frontend and validate selection/empty states with Node tests where meaningful.

## Task 3: Runtime validation and review
- [x] Start local backend/frontend without exposing secrets or enabling demo mutations.
- [x] Verify authenticated API, compare totals, browser inspect full HD/laptop layout, view switching and city filters; save screenshots.
- [x] Run backend tests, request focused independent review, fix material findings and record final verification.

## Execution ledger
Ruling: Implement in current checkout — existing uncommitted changes are the active user's project; a clean HEAD worktree would omit them. No commits or unrelated changes.
Ruling: Proceed with the user's detailed authorized feature request using existing tech and sensible reversible design decisions; do not add an approval round for implementation.
Ruling: Existing business records suffice; no synthesized database rows. Explicitly disclose 12 existing training-labeled orders and 15 unlocated orders.
Ruling: Extract a nonpersisting runtime read for this endpoint; existing runtime migrations and old dashboard behavior stay intact.
Review: Fresh independent reviewer found no remaining Critical/Important findings after profile ambiguity, city prefix matching, selection reactivity, nonpersisting reads and metric wording fixes. H2 regression verifies read-only normalization preserves persisted JSON/version.

Final verification: {'backend': {'tests': 887, 'failures': 0, 'errors': 0, 'skipped': 14, 'passed': 873}, 'frontendModelTests': {'passed': 5, 'failed': 0}, 'frontendBuild': 'passed', 'browserChecks': 10, 'independentReview': 'no remaining Critical or Important findings', 'businessRecordsInserted': 0}
