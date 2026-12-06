export function validUploadHit(hit) {
  return hit?.authority_type === 'PRIVATE_UPLOAD' && hit.scope === 'USER_UPLOADS' &&
    Number.isSafeInteger(hit.owner_id) && hit.owner_id > 0 &&
    /^[a-f0-9]{32}$/.test(hit.document_id) && hit.release_id === hit.document_id &&
    /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/.test(hit.chunk_id) && /^[a-f0-9]{64}$/.test(hit.document_version) &&
    hit.evidence_ref === `upload:${hit.document_id}:${hit.chunk_id}:${hit.document_version}` &&
    typeof hit.index_revision === 'string' && !!hit.index_revision && typeof hit.title === 'string' && !!hit.title &&
    typeof hit.text === 'string' && !!hit.text && typeof hit.location === 'string' && !!hit.location && !hit.source_url
}

export function validUploadPath(path, refs) {
  return path.authority_type === 'PRIVATE_UPLOAD' && path.scope === 'USER_UPLOADS' && path.review_status === 'UNREVIEWED' &&
    path.graph_release_id === path.document_id && !!path.claim_id && typeof path.quote === 'string' && !!path.quote &&
    !!path.subject_name && !!path.object_name && path.quote.includes(path.subject_name) && path.quote.includes(path.object_name) &&
    Array.isArray(path.evidence_refs) && path.evidence_refs.length > 0 && path.evidence_refs.every(ref => {
      const hit = refs.get(ref)
      return validUploadHit(hit) && hit.document_id === path.document_id && hit.document_version === path.document_version && hit.text.includes(path.quote)
        && path.owner_id === hit.owner_id
    })
}
