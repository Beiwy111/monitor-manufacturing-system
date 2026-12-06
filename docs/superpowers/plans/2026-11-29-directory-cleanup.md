# MES directory cleanup implementation plan

> **For agentic workers:** Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Reduce root clutter and retire the legacy Spring AI chat while retaining the current multi-Agent assistant.
**Architecture:** Keep backend, frontend, sql, miniprogram and Mobile-Phone-Defect in place. Group face services under face, tools and JMeter under tools. Archive reports and mixed temporary materials outside the project before removing reproducible caches.
**Tech Stack:** Java 17 / Spring Boot, Vue 3 / Vite, Python, PowerShell, Docker Compose.
**Spec:** User instructions in this chat, 2026-11-29: keep the main framework, remove the old Java/SpringAI assistant, retain the new multi-Agent conversation.

## Global constraints
- Preserve existing user changes; no reset, clean, staging or commits.
- Work in the explicitly requested local folder; a fresh worktree would omit untracked runtime services.
- Preserve production weights, existing credentials, databases, Docker project names and volumes.
- Keep shared production confirmation/execution/audit code used by the new assistant.

## Review focus
- New production operations must keep confirmation and authorization after legacy removal.
- Face startup paths and local credentials must follow the directory move.
- Tests must not recreate tmp/output at the repository root.
- Business notifications and workshop dispatch must work without the legacy chat endpoint.
- No temporary source snapshots or database backups may be silently discarded.

## Task 1: retire legacy assistant
- [x] Run current multi-Agent frontend tests as a baseline.
- [x] Move ai/action production code and tests to assistant/v2/action; update Java imports.
- [x] Remove Spring AI config/service/tools/DTOs, old assistant classes and old controllers/tests.
- [x] Remove old frontend chat/voice entry points and polling, retaining the new workbench.
- [x] Remove Spring AI Maven/config dependencies, preserving independent OCR/vision/finance AI clients.
- [x] Compile and run backend quality tests and frontend unit tests/build.

## Task 2: consolidate paths
- [x] Move compreface and face-antispoof under face; update launchers, local config and docs.
- [x] Move generators/maintenance scripts/schema and performance into tools.
- [x] Route test artifacts to frontend/node_modules/.cache instead of root tmp/output.
- [x] Parse PowerShell scripts and run face tests/path checks.

## Task 3: clean and document
- [x] Move course-report, tmp and output to the external backup; preserve evidence and demos.
- [x] Remove verified reproducible caches/old build outputs; keep installed dependencies.
- [x] Update ignore rules, README and a path map with backup and verification results.
- [x] Perform an independent final review and resolve important findings.

## Progress
- Backup created before edits; its path is recorded in D:/soft/idea/computer-cleanup-backup/latest.txt.
- Ruling: retain the existing checkout and do not commit because the requested working directory contains extensive user changes and untracked services.
- Ruling: preserve mixed historical material by moving it outside the project, rather than guessing which report or database snapshot is disposable.

- Ruling: automatic approval blocked recursive permanent deletion; root caches were safely moved to the external archive instead. No deletion bypass was attempted.

- Baseline: the four failing backend test cases were reproduced in the complete pre-edit snapshot. Narrowed the access-layer configuration fixture to config/api and supplied the missing scheduling preview fixture; subsequent 699-test run passed (9 opt-in cases skipped).
- Review fixes: recognize this checkout's exact old CompreFace directory, preserve foreign-owner and volume guards (4 regression cases RED→GREEN); relocate ignored JMeter report pointer; portable PDF manifest and browser evidence paths.
- Generator incident: an import probe exposed pre-existing top-level generation side effects. Restored all 52 generated files byte-for-byte from before/, recorded generator-restoration.json, and added an explicit main guard. Sentinel probe reproduced an import write before the fix and no writes after it. Final backend clean verify reruns after restoration.

## Final verification
- Backend: mvn -f backend/pom.xml -Pquality clean verify => BUILD SUCCESS, 699 total, 0 failures, 0 errors, 9 opt-in skips. Packaged JAR contains no Spring AI libraries or legacy assistant classes.
- Frontend: 437 unit tests passed; npm run build passed after voice dependency removal.
- Face: 40 Playwright browser cases passed; 25 real model/service Python cases passed; 4 mocked-Docker startup regression cases passed.
- Both isolated assistant runtime directories rebuilt; classpath and classes contain no old Spring AI chain.
- Generator, JMeter archived report, demo manifest, Python syntax and PowerShell parser checks passed. All 52 restored generated files still match the original snapshot.
- No live Docker/model API business acceptance: Docker engine was unavailable, and no paid model calls were made.
- Review: two important migration findings fixed with verification; PDF/evidence path findings also resolved. No deferred review findings.
- Existing unrelated log/SQL whitespace is outside this cleanup; no broad formatting was applied.
