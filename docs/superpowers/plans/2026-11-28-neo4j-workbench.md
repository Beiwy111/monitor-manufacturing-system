# Neo4j workbench entry implementation plan

## Follow-up: embed the real graph directly (current user request)

The user rejected a Browser-only entry. Replace the guide pane with a Canvas graph backed by authenticated MES → knowledge API → fixed read-only Neo4j queries. No browser database credentials, arbitrary Cypher, or full cross-owner database export. Public current-release and completed own-upload scopes only. Preserve the existing workbench graph, ingestion, and chat tabs.

- [x] Add bounded node/edge snapshot reader with real element IDs and evidence properties.
- [x] Add MES session proxy, strict request/response validation, owner filtering and sanitized failures.
- [x] Embed document/source selection, node/edge details, search, refresh and upload-event refresh.
- [x] Verify database IDs and relationships against both live Neo4j instances, including foreign-upload denial.
- [x] Verify actual Chrome UI with real MES login and no mocked graph responses.
- [x] Final view fitting, focused review and documentation. All 335 public graph centers fit the real Chrome viewport; PDF node click and relationship evidence verified with no mocked responses/page errors. Independent review found no critical/important issues. Existing RAG explore returns 4 evidence hits and 3 graph paths after service reload.

Current validation artifacts: tmp/neo4j-guide/embedded-api-verification.json and embedded-browser-verification.json. Services were reloaded only for the new endpoints, preserving local configuration. Original implementation below is historical and superseded by this direct embedded graph.

**Goal:** Let the local MES administrator demonstrate existing public and upload Neo4j databases from the knowledge workbench.

**Architecture:** Preserve the existing graph and its authorization. Add an explicit ADMIN-only, loopback-only navigation tab with a separate Browser link, public/private Bolt addresses and bounded read-only Cypher examples. Neo4j authenticates separately; never embed credentials, execute arbitrary queries through MES, expose private ports, or restart services. The public Browser can also connect to the existing private Bolt endpoint.

**Tech stack:** Existing Vue 3, Node test runner, Python Neo4j driver, Chrome/Playwright.

**Ruling:** User already requested implementation and preservation of existing business functions throughout this session; proceed with this narrow entry instead of another approval round. `canIngest` means any authenticated user and must NOT authorize this admin entry. Use explicit `roleCode === ADMIN`, with Neo4j still enforcing independent authentication.

- [x] Add and run failing tests for explicit admin/local gating and read-only scoped query templates.
- [x] Add guide model and Vue pane; wire tab into existing header/window without destroying graph state.
- [x] Validate query templates against both live databases, without writes; test browser navigation/copy/access gates, existing graph retention and production build.
- [x] Document actual counts, user connection steps and limitations; no commit/push or credentials in artifacts.

Validation: 8 Node tests passed; production build passed with existing dynamic-import warnings. All 8 query examples executed against real databases. Actual ADMIN session in Chrome verified tab visibility, source selection, clipboard content, isolated Browser popup, return to original graph and closing back to assistant, with zero page errors. Ordinary-role/remote-host gating tested in Node plus SSR header rendering. Native Neo4j Browser opening verified; database credentials were not injected into the Browser during UI tests, while independent Python driver reads verified both databases. Transient MES connection refusal recovered during testing without this task restarting any service.
