# Uploaded knowledge chat implementation plan

**Goal:** Make main chat answer using authorized uploaded RAG and GraphRAG evidence with citations.
**Architecture:** Python source-verified retrieval; Java policy and lifecycle validation; existing Dify answers and Vue citations.
**Spec:** ../specs/2026-11-28-upload-knowledge-chat-design.md

## Constraints and review focus
- Preserve existing working-tree changes and running MES; isolated compile outputs.
- Server-derived ADMIN permission, never a prompt-provided role.
- Reparse/deletion during retrieval/generation must invalidate old evidence.
- Treat upload claims as unreviewed, and document text as untrusted input.
- Graph failure must not fabricate graph evidence; public-source verification stays strict.
- Current uploaded-document scopes/filenames and citation IDs must survive UI and Dify transformations.

## Tasks
- [x] Python: failing tests for query/validate contract, graph expansion and revocation; implement bounded same-job graph retrieval and SQLite-backed evidence verification; run tests.
- [x] Java: failing transport/runtime tests; implement UploadKnowledgeClient and server-authorized retrieval/validation hooks, scope routing, runtime credential loading; run relevant regressions in isolated output.
- [x] Frontend/Dify: failing citation/context tests; support PRIVATE_UPLOAD citations and honest relations in existing UI/model context; regenerate workflow assets without dropping existing nodes; build and verify.
- [x] Integration: review changes, resolve issues, start current versions of required local services, exercise unique-fact RAG/GraphRAG from main chat and deletion/non-admin behavior; clean test data.
- [x] Record exact checks, remaining limitations and startup instructions. No unrelated fixes, commits or pushes.

## Execution ledger
- User explicitly requested implementation of the audited missing path. Existing permission model is retained; no new approval flow or new chat UI is needed.
- Existing main implementation is largely untracked; a new Git worktree would omit it. Edit the current source with scoped backups, using isolated build outputs.
- Baseline from immediately preceding audit: 85 selected Java tests pass; Python 118 pass/1 known regex false-positive; frontend build succeeds.
- Live verification passed for uploaded RAG, graph relations, authenticated browser downloads, citation graph focus, non-admin denial and deleted-document queries. Public GraphRAG regression also passed.
- Preserve the existing live 56-node SUP graph: only patch relevant prompts and source formatting from the exported version. The current generated 66-node graph includes unrelated pending work and was not published wholesale.
- Concurrent quality-collaboration edits required a frozen source snapshot for compilation. Preserve those edits and run the compatible runtime/quality regressions; no source reset.
- See ../../audit/主聊天RAG与GraphRAG接入验证-2026-11-28.txt for checks and limitations.
