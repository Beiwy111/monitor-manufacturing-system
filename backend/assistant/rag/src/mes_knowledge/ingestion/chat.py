"""Chat evidence is always rehydrated from published SQLite sources, never index payload text."""
import hashlib
import json
import re

from .indexes import COLLECTION, job_filter


def snapshot(jobs, job_id):
    with jobs.connect() as db:
        row = db.execute("SELECT state,details,source,owner_id FROM jobs WHERE id=? AND status='completed' AND owner_id=?", (job_id,getattr(jobs,'owner_id',1))).fetchone()
    if not row:
        return None
    state, details = json.loads(row['state']), json.loads(row['details'])
    state['ownerId'] = row['owner_id']
    return state, {c['id']: c for c in details.get('chunks', [])}, hashlib.sha256(row['source']).hexdigest()


def hit_from(job_id, snapshot_value, chunk_id, source):
    state, chunks, version = snapshot_value
    chunk = chunks.get(chunk_id)
    if not chunk:
        return None
    page = re.fullmatch(r'page:(\d+)', chunk['location'])
    page = int(page[1]) if page else 1
    return dict(document_id=job_id, document_version=version, release_id=job_id, chunk_id=chunk_id,
                evidence_ref=f'upload:{job_id}:{chunk_id}:{version}', title=state['filename'],
                text=chunk['text'], location=chunk['location'], location_type='document',
                page_start=page, page_end=page, authority_type='PRIVATE_UPLOAD', scope='USER_UPLOADS', owner_id=state['ownerId'],
                retrieval_source=source, index_revision=state['updatedAt'])


def validate(jobs, evidence):
    for item in evidence:
        match = re.fullmatch(r'upload:([a-f0-9]{32}):([a-f0-9-]{36}):([a-f0-9]{64})', item['evidence_ref'])
        if not match:
            return {'valid': False}
        job_id, chunk_id, version = match.groups()
        current = snapshot(jobs, job_id)
        if not current or current[0]['updatedAt'] != item['index_revision'] or current[2] != version or chunk_id not in current[1]:
            return {'valid': False}
    return {'valid': True}


def query(jobs, question, mode, limit):
    result = dict(status='NO_MATCHES', scope='USER_UPLOADS', owner_id=getattr(jobs,'owner_id',1), authority_type='PRIVATE_UPLOAD',
                  requested_mode=mode, mode_used='vector', graph_status='NOT_REQUESTED' if mode == 'vector' else 'NO_MATCHES',
                  hits=[], graph_paths=[], limitations=['上传资料及自动抽取关系未经审批，不能代替厂内批准的 SOP。'], missing_information=[])
    with jobs.connect() as db:
        published = [(r['id'], json.loads(r['state'])['filename']) for r in
                     db.execute("SELECT id,state FROM jobs WHERE status='completed' AND owner_id=?", (getattr(jobs,'owner_id',1),))]
    named = [job_id for job_id, name in published if name.casefold() in question.casefold()]
    if named:
        ids = named
    elif re.search(r'\.(?:pdf|docx?|pptx?|xlsx?|csv|txt|md|markdown|html?|jpe?g|png)(?![a-z0-9])', question, re.I):
        # A named file that was deleted or never published cannot silently select another document.
        result['missing_information'].append('REQUESTED_UPLOAD_NOT_PUBLISHED')
        return result
    else:
        ids = [job_id for job_id, _ in published]
    if not ids:
        return result
    points = jobs.indexes.vector.query_points(COLLECTION, query=jobs.embedding.query(question),
                                             query_filter=job_filter(ids), limit=limit, with_payload=True).points
    snapshots, vectors = {}, []
    for point in points:
        job_id, chunk_id = point.payload.get('jobId'), point.payload.get('chunkId')
        if job_id not in ids:
            continue
        if job_id not in snapshots:
            snapshots[job_id] = snapshot(jobs, job_id)
        if snapshots[job_id]:
            hit = hit_from(job_id, snapshots[job_id], chunk_id, 'vector')
            # A stale vector generation must never be attached to a newer source chunk.
            if hit and hit['text'] == point.payload.get('text'):
                hit['score'] = float(point.score)
                vectors.append(hit)
    hits = {h['evidence_ref']: h for h in vectors[:max(1, limit // 2)]} if mode == 'graph_assisted' else {h['evidence_ref']: h for h in vectors}
    paths, seen = [], set()
    if mode == 'graph_assisted' and hits:
        try:
            with jobs.indexes.graph.session(database='neo4j') as session:
                seeds = [h['chunk_id'] for h in hits.values()]
                for hop in (1, 2):
                    rows = session.run(
                        'UNWIND $seeds AS seed MATCH (c:UploadChunk {id:seed})<-[:MENTIONED_IN]-(e:UploadEntity) '
                        'MATCH (a:UploadEntity)-[r:EVIDENCED_RELATION]->(b:UploadEntity) '
                        'WHERE (a=e OR b=e) AND a.jobId=c.jobId AND b.jobId=c.jobId AND c.jobId IN $jobs '
                        'RETURN DISTINCT a.jobId AS jobId,a.id AS source,a.name AS source_name,'
                        'b.id AS target,b.name AS target_name,r.kind AS type,r.quote AS quote,r.chunkId AS chunkId,'
                        'r.extractionMethod AS extractionMethod, '
                        '(CASE WHEN r.kind = "CO_OCCURS" THEN 0 ELSE 10 END + '
                        'CASE WHEN toLower($question) CONTAINS toLower(a.name) THEN 3 ELSE 0 END + '
                        'CASE WHEN toLower($question) CONTAINS toLower(b.name) THEN 3 ELSE 0 END) AS relevance '
                        'ORDER BY relevance DESC LIMIT 32', seeds=seeds, jobs=list(snapshots), question=question).data()
                    rows.sort(key=lambda r: (r.get('type') != 'CO_OCCURS', sum(
                        bool(r.get(k)) and r[k].casefold() in question.casefold() for k in ('source_name', 'target_name'))), reverse=True)
                    next_seeds = []
                    for row in rows:
                        job_id = row.get('jobId')
                        if job_id not in snapshots or not snapshots[job_id]:
                            continue
                        hit = hit_from(job_id, snapshots[job_id], row.get('chunkId'), 'graph')
                        quote = row.get('quote', '')
                        seed_text = ' '.join(snapshots[job_id][1][cid]['text'] for cid in seeds if cid in snapshots[job_id][1])
                        if not hit or not quote or quote not in hit['text'] or any(
                                not row.get(key) or row[key] not in quote for key in ('source_name', 'target_name')):
                            continue
                        if not any(row[key] in seed_text for key in ('source_name', 'target_name')):
                            continue
                        claim = hashlib.sha256(json.dumps([job_id, row['source'], row['target'], row['type'], hit['chunk_id'], quote]).encode()).hexdigest()
                        if claim in seen or len(paths) >= 8 or (hit['evidence_ref'] not in hits and len(hits) >= limit):
                            continue
                        seen.add(claim)
                        hits.setdefault(hit['evidence_ref'], hit)
                        paths.append(dict(claim_id=claim, graph_release_id=job_id, document_id=job_id,
                            document_version=hit['document_version'], subject_id=row['source'], subject_name=row['source_name'],
                            object_id=row['target'], object_name=row['target_name'], relation=row['type'], quote=quote,
                            evidence_refs=[hit['evidence_ref']], hops=hop, authority_type='PRIVATE_UPLOAD', scope='USER_UPLOADS', owner_id=hit['owner_id'],
                            review_status='UNREVIEWED', extraction_method=row.get('extractionMethod', ''), location=hit['location']))
                        next_seeds.append(hit['chunk_id'])
                    if not next_seeds:
                        break
                    seeds = next_seeds
            result['graph_status'] = 'MATCHES' if paths else 'NO_MATCHES'
        except Exception:
            paths = []
            hits = {h['evidence_ref']: h for h in vectors}
            result['graph_status'] = 'UNAVAILABLE_OR_STALE'
            result['limitations'].append('上传文档图谱暂不可用，本次仅使用文档向量检索。')
    for hit in vectors:
        if len(hits) < limit:
            hits.setdefault(hit['evidence_ref'], hit)
    # Recheck publication after external I/O; delete/retry is immediately authoritative.
    hits = {ref: hit for ref, hit in hits.items() if validate(jobs, [hit])['valid']}
    paths = [p for p in paths if all(ref in hits for ref in p['evidence_refs'])]
    result.update(hits=list(hits.values()), graph_paths=paths, status='MATCHES' if hits else 'NO_MATCHES',
                  mode_used='graph_assisted' if paths else 'vector')
    if not paths and result['graph_status'] == 'MATCHES':
        result['graph_status'] = 'NO_MATCHES'
    return result
