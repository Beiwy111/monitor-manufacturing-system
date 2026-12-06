# Evidence-safe entity alignment

Original entity IDs and all document/chunk/claim evidence remain intact. `canonical_id`
(public) and `canonicalId` (uploads) identify only confirmed, same-type normalized names
or uniquely declared catalog aliases. NFKC, case folding, whitespace and Unicode hyphen
normalization are deterministic. Unknown nouns and equipment identifiers do not merge.
Conflicting types, ambiguous aliases and transitive alias bridges are rejected.

Public IDs use `public:display_reference`; private IDs use `admin_uploads`. These scopes
never merge with each other. Public rendered identity also includes graph release ID;
private source evidence always retains its job ID. Removing a document removes its
evidence from the projection, even when another document shares the same concept.
An identity is not a relation or an additional piece of evidence.

The existing literal mention extractor is reused for uploads. Its source IDs, chunk
citations and relation review status remain unchanged. Existing stored upload details
and search results are annotated on read, so no reupload or destructive rebuild is
required. Relations extracted by rules remain `UNREVIEWED`.

## Audit, backup and optional overlay

From `backend/assistant/rag` in PowerShell:

```powershell
$env:PYTHONPATH='src'
.venv/Scripts/python.exe -m mes_knowledge.graph.alignment_audit --audit data/graph-alignment-audit
```

This reads both configured Neo4j instances, saves all nodes and relationships with
properties and SHA-256 checksums, backs up the upload SQLite database using SQLite's
backup API, saves the active public receipt, and writes a grounded private assignment
plan plus the exact rollback command. Backups live in ignored `data/`; they can contain
private evidence and should stay local. Do not run while uploads/publications are writing.
This logical snapshot is for alignment recovery/audit, not a substitute for a Neo4j
administrative disaster-recovery backup.

```powershell
.venv/Scripts/python.exe -m mes_knowledge.graph.alignment_audit --apply data/graph-alignment-audit
.venv/Scripts/python.exe -m mes_knowledge.graph.alignment_audit --rollback data/graph-alignment-audit
```

Apply verifies the snapshot checksum, recomputes the plan, checks that each original
entity and supporting literal chunk still exist, and creates separate versioned
`EntityAlignmentRelease`/`EntityAlignmentAssignment` nodes. It never edits or deletes
original nodes, relationships, credentials, public release pointers or database access
settings. The overlay is an auditable identity registry; the application computes the
same deterministic projection from authorized source records. Rollback deactivates
only that registry release, preserving all originals and the application projection.
To roll back the application projection itself, revert the code deployment.
After a successful rollback, `--apply` on the same audit directory can reactivate
that exact overlay: it rechecks source evidence and all stored assignments first.

## Candidate review

```powershell
.venv/Scripts/python.exe -m mes_knowledge.graph.alignment_audit --candidates data/graph-alignment-audit
```

Uses the existing pinned multilingual E5 model. Same-scope, same-release, same-type
embedding matches are bounded review candidates only. No similarity edges or merges
are created. `--semantic-review` additionally requests an advisory review, only when
`MES_GRAPH_SEMANTIC_REVIEW_ENABLED=true` and the existing application's `AI_API_KEY`
provider is available. `AI_BASE_URL` and `AI_MODEL` use the application's configured
values/defaults. Missing credentials, timeouts or invalid model responses fail closed.
Even a model answer of `same` never authorizes a merge; explicit curated aliases and
source evidence are required. Candidate/model review output is stored only in the
ignored audit directory and never enters claim evidence.

## 2026-11-27 local inventory

Audit `data/graph-alignment-20261127` contains public 1,095 nodes/1,112 relationships
(8 historical graph releases) and private 169 nodes/690 relationships. Private upload
storage has one completed `P02-Mura.pdf`, 82 chunks, 86 extracted entities and 176
evidenced relations; its entities were present. There were no duplicate normalized
names within any existing release/job. Eighteen private mentions were eligible for
confirmed catalog/known-concept identities; the others remained unresolved. Public
Neo4j stayed read-only. The current single upload cannot demonstrate cross-upload
connectivity by itself; regression fixtures verify two documents with confirmed
multilingual aliases connect through a shared node while retaining both citations.

The private overlay `af1c1db087e448b39013a62925adbd13` was applied, rolled back, and
reactivated successfully. All original 169 nodes and 690 relationships were compared
with the backup after each step and were unchanged. The active overlay adds one
release, 18 assignments and 36 registry relationships. Proofs are saved alongside
the backups as `verification-active.json`, `verification-rollback.json`, and
`verification-reactivated.json`. Local E5 generated 32 review candidates; none was
merged or added as a relation, and no LLM request was made.
