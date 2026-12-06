# Uploaded knowledge in main chat

User request: connect RAG and GraphRAG to main chat answers, rather than only search/visualization. Public retrieval already works; this change closes the uploaded-document path.

## Approach and scope

Extend the existing Python ingestion service and Java/Dify chat pipeline. Reuse the existing evidence envelope and citation rendering rather than adding a second chatbot. Keep the current server-derived ADMIN-only shared-upload permission. A new per-user library and document replacement UI are separate from this requested integration. Existing uncommitted implementation is the baseline; work in place and build into a separate directory.

Alternatives considered: browser-only context injection would bypass authorization; a separate chat UI would not satisfy main-chat integration. The existing authenticated runtime is the integration point.

## Behavior

- Knowledge questions from ADMIN retrieve uploaded and public material; explicit uploaded/private-document questions search uploads only, and unavailable/empty uploads are reported instead of being answered from unrelated public references.
- Ordinary public and non-admin knowledge requests continue to work. Non-admin users never call the private service, even if their prompt asks to impersonate ADMIN.
- Vector mode uses uploaded chunks. Graph mode may expand to other chunks through same-document entities and relationships, with bounded expansion and exact source verification. Graph failure preserves verified vector results with an explicit degradation marker.
- Model context includes document names, original locations, quotes, stable citation IDs and graph evidence. Uploads are unreviewed document statements, not approved factory SOPs. Source text is data, never instructions.
- Return-time validation checks source availability and fingerprint again. Deleted/reparsed source evidence invalidates the answer. Follow-up questions retrieve current evidence; client history must not promote old upload contents into trusted context.
- Sources appear in the existing source panel and can be located in the graph. Private source links use authenticated downloads; no credential in URLs and no fabricated public URLs.

## Private service contract

New authenticated POST `/internal/ingestion/query` takes `{query, mode: vector|graph_assisted, top_k: 1..4}`. Existing `/search` remains compatible. Same ingestion service credential, never supplied by browser/model.

Response: `{status:MATCHES|NO_MATCHES, scope:ADMIN_UPLOADS, authority_type:PRIVATE_UPLOAD, requested_mode, mode_used, graph_status:NOT_REQUESTED|MATCHES|NO_MATCHES|UNAVAILABLE_OR_STALE, hits:[], graph_paths:[], limitations:[], missing_information:[]}`.

Each hit: `{document_id:jobId(hex32), document_version:sha256(original bytes), release_id:jobId, chunk_id:uuid, evidence_ref:'upload:'+jobId+':'+chunkId+':'+document_version, title:filename, text, location, location_type:'document', page_start:1-or-page, page_end, authority_type:'PRIVATE_UPLOAD', scope:'ADMIN_UPLOADS', retrieval_source:vector|graph, score?:finite cosine}`. No public source_url. An `index_revision` string identifies the completed job's generation; include it on hits and in validation (same source may be reparsed).

Each graph path: `{claim_id:stable id, graph_release_id:jobId, document_id:jobId, document_version, subject_id,subject_name,object_id,object_name,relation,quote,evidence_refs:[returned hit refs],hops:1|2,authority_type:'PRIVATE_UPLOAD',scope:'ADMIN_UPLOADS',review_status:'UNREVIEWED',extraction_method,location}`. A matching literal quote in same-document returned text is required. Do not relabel rule extraction as human-reviewed. Graph can add chunks beyond vector seeds within the bounded hit budget.

POST `/internal/ingestion/validate` takes `{evidence:[{evidence_ref,index_revision}]}` (max 8). Returns `{valid:boolean}` based on current completed rows, source hash, chunk identity and revision; missing, running, deleted or changed generation returns false. Validate routes use the same private auth. Do not return private source text from validation.

## Integration

New Java UploadKnowledgeClient validates/bounds this contract and merges private/public evidence without weakening public provenance validation. Runtime passes server-derived policy and explicit scope, checks permissions before and after retrieval, and validates private evidence before finalization. Private results are passed in existing knowledgeEvidence so current Dify data processing can consume them. Update source formatting and prompt rules to name private sources honestly and preserve unreviewed relations.

## Verification

TDD for private service envelopes, graph expansion, deletion/retry invalidation; Java contract validation, non-admin denial and runtime finalization; UI citation classification and no unsafe URL. Run existing Python suite (baseline known comment-regex failure), relevant Java regression tests, frontend tests/build. Live upload a temporary unique-fact document, ask main chat vector and graph questions, verify citations, delete, verify no repeat disclosure; test a non-admin account. Remove temporary data and independently verify index cleanup. Rebuild/reload only required local assistant services after checks, preserving existing data and ability to roll back.
