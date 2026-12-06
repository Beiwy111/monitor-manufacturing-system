# Per-user private libraries implementation plan

**Goal:** Give every existing MES user an isolated private knowledge library with distinct work-relevant starter documents, usable from the existing chat and knowledge workspace.
**Architecture:** Keep the existing services and indexes. SQLite owns library membership and document ownership. Every private request carries a server-derived user ID through authenticated internal transport; retrieval and semantic projection filter authorized document IDs before touching indexes. No administrator bypass in normal user endpoints.
**Tech stack:** Spring/Java, FastAPI/SQLite/Qdrant/Neo4j, Vue, existing Dify.

## Decisions
- User explicitly authorized implementing and initializing all users' libraries. Proceed in place, preserve prior changes, compile isolated snapshots.
- Existing ownerless upload belongs to the existing admin account (verify its ID from real roster); never distribute it to other accounts.
- Persist a library record per existing user; lazy create for future authenticated users. No new accounts/passwords.
- Create two distinct, account-labeled role reference documents per user from actual project workflows and UI capabilities; identify source modules and date. They are onboarding/reference material, not approved SOPs, real customer records, fabricated measurements or official limits.
- Keep public knowledge available. Private chat, download, list, search, deletion, retry, graph details, semantic-space metadata and caches must all use the same owner boundary.
- User-supplied owner IDs, prompt roles, foreign job IDs and foreign citations cannot override the authenticated owner.

## Tasks
- [x] Inspect current users/roles and source workflows; prepare ownership migration backup and failing cross-user tests.
- [x] Implement durable libraries/owner columns, owner-scoped ingestion/chat/validation/semantic-space requests, and migration.
- [x] Derive owners from actual MES sessions and runtime policy; update frontend private-library entry for all authenticated users; preserve graph provenance/citations and change admin-only prompt wording.
- [x] Verify Java/Python/frontend regressions, build and reload required local services (MES controller changes require MES reload).
- [x] Generate and import role-specific account documents idempotently; verify every job completes and every user has a library and documents.
- [x] Live-test two accounts including same-role accounts, foreign download/retry/delete/search/citation/space denial, own RAG/GraphRAG and browser UI; document counts and limitations.
