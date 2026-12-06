"""Read-only, authorized semantic projections. Raw vectors never leave this module.

PCA/K-means/KDE are display statistics, not retrieval scores or graph relations.
Every request re-reads authorized vectors before consulting the bounded cache.
"""
import copy
import hashlib
import json
import re
import threading
from collections import Counter, OrderedDict

import numpy as np

from .catalog import CatalogChanged
from .ingestion.indexes import COLLECTION, job_filter
from .retrieval import Busy, Unavailable

VERSION = 'pca3-kmeans-cv-kde-topics-v2'
MAX_POINTS = 5000
GRID_SIZE = 64
LIMITATIONS = [
    'PCA is a lossy display projection; retrieval continues to use the original high-dimensional embeddings.',
    'Clusters are deterministic statistical groups, not verified entity relations or domain classifications.',
    'Landscape height is relative Gaussian kernel density in the first two PCA axes, not knowledge quality.',
    'No query coordinate is inferred or fabricated; only actual retrieved chunk IDs may be highlighted.',
]

STOP_WORDS = set('the and for with from that this these those into using used use based method methods results result figure fig table study paper proposed analysis approach which are was were has have been can also not our their than between such all each through more both other show shows shown however while respectively et al references journal vol pp doi http https www com page pdf of in on to as an at by is be or it we a new'.split())
STOP_WORDS.update('uses best same different number values obtained shown following respectively after before time size set 的 了 和 是 在 对 与 及 为 中 将 等 进行 通过 基于 本文 方法 研究 结果 可以 一个 这个 以及 其中 同一 台数 参考 不同 需要 应该 使用'.split())


def topic_terms(text):
    """Literal source phrases; these are keywords, never asserted graph entities."""
    phrases = Counter()
    for sentence in re.split(r'[.!?;。！？；\n]', text):
        words = re.findall(r'[a-zA-Z][a-zA-Z-]*|[\u4e00-\u9fff]+', sentence.lower())
        if any(re.search(r'[\u4e00-\u9fff]', word) for word in words):
            import jieba
            jieba.setLogLevel(40)
            words = [part for word in words for part in (jieba.lcut(word) if re.search(r'[\u4e00-\u9fff]', word) else [word])]
        for i, word in enumerate(words):
            if word in STOP_WORDS or len(word) < 2:
                continue
            phrases[word] += 1
            if i + 1 < len(words) and words[i+1] not in STOP_WORDS and len(words[i+1]) >= 2:
                phrases[word + (' ' if word.isascii() else '') + words[i+1]] += 1
                if word.isascii() and i + 2 < len(words) and words[i+2] not in STOP_WORDS and len(words[i+2]) >= 2:
                    phrases[' '.join(words[i:i+3])] += 1
    return phrases


def extract_excerpt(text, keywords):
    candidates = []
    for sentence in re.split(r'(?<=[.!?。！？])\s+', text):
        lines = sentence.strip().splitlines()
        while len(lines) > 1 and not re.search(r'[\u4e00-\u9fff]{4}', lines[0]) and len(re.findall(r'[a-zA-Z]{3,}', lines[0])) < 4:
            lines.pop(0)
        candidate = '\n'.join(lines).strip()
        if len(candidate) >= 30 and not re.search(r'https?://|copyright|correspondence|creativecommons', candidate, re.I):
            score = sum(term in candidate.lower() for term in keywords)
            candidates.append((score, candidate))
    return (max(candidates, key=lambda item: item[0])[1] if candidates else text.strip())[:280]


def topic_metadata(records, indices, matrix, center, term_counts, global_counts):
    selected = [records[int(index)] for index in indices]
    counts = Counter()
    for index in indices:
        counts.update(term_counts[int(index)])
    # Within-group occurrence plus corpus specificity, favoring literal multiword phrases.
    ranked = sorted(counts, key=lambda term:
        -counts[term]**.75 * np.log(1 + len(records) / max(1, global_counts[term])) *
        (1 + 1.4*term.count(' ') if term.isascii() else min(2, len(term)/2)))
    keywords = []
    for term in ranked:
        if any(term in existing or existing in term for existing in keywords):
            continue
        keywords.append(term)
        if len(keywords) == 6:
            break
    docs = {}
    for row in selected:
        identifier = row.get('documentId', row['label'])
        doc = docs.setdefault(identifier, {'id': identifier, 'label': row['label'], 'chunkIds': []})
        doc['chunkIds'].append(row['id'])
    documents = sorted(({**doc, 'count': len(doc['chunkIds'])} for doc in docs.values()), key=lambda doc: (-doc['count'], doc['id']))
    order = sorted(indices, key=lambda index: (float(np.sum((matrix[index]-center)**2)), records[index]['id']))
    chosen, seen_docs = [], set()
    for index in order:
        row = records[index]
        doc = row.get('documentId', row['label'])
        if doc not in seen_docs:
            chosen.append(index); seen_docs.add(doc)
        if len(chosen) == 3:
            break
    for index in order:
        if len(chosen) >= 3:
            break
        if index not in chosen:
            chosen.append(index)
    representatives = [{'id': records[i]['id'], 'documentId': records[i].get('documentId', records[i]['label']),
                        'label': records[i]['label'], 'location': records[i].get('location', ''),
                        'excerpt': extract_excerpt(records[i].get('text', ''), keywords)} for i in chosen]
    excerpt = representatives[0]['excerpt'] if representatives else ''
    sentences = re.split(r'(?<=[.!?。！？])\s+', excerpt)
    summary = next((sentence for sentence in sentences if len(sentence) >= 30), excerpt)[:240]
    fallback = next((doc['label'] for doc in documents if not re.fullmatch(r'page[:\s]*\d+', doc['label'], re.I)), '来源文本不足')
    return {'label': ' · '.join(keywords[:2]) if keywords else fallback[:80], 'keywords': keywords,
            'summary': summary, 'summaryKind': 'EXTRACTIVE', 'summaryChunkId': representatives[0]['id'] if representatives else None,
            'documents': documents, 'documentCount': len(documents), 'representatives': representatives,
            'representativeChunkIds': [row['id'] for row in representatives]}


def density_landscape(xy, labels, groups, names):
    """Bounded leave-one-out bandwidth selection; no coordinates or peaks are added."""
    xy = np.asarray(xy, dtype=float)
    spread = np.ptp(xy, axis=0)
    # A collapsed axis gets a plotting extent only; all sample positions stay exact.
    fallback = max(float(spread.max()), 1e-6)
    extent = np.where(spread > 1e-12, spread, fallback)
    minimum, maximum = xy.min(axis=0)-extent*.12, xy.max(axis=0)+extent*.12
    step = (maximum-minimum)/(GRID_SIZE-1)
    baseline = np.maximum(np.std(xy, axis=0)*len(xy)**(-1/6), step*.8)
    sample = np.unique(xy, axis=0)
    if len(sample) > 512:
        sample = sample[np.linspace(0, len(sample)-1, 512, dtype=int)]
    factors, scores = [.6, .8, 1., 1.25], []
    if len(sample) >= 8:
        delta = sample[:, None, :]-sample[None, :, :]
        for factor in factors:
            width = np.maximum(baseline*factor, step*.8)
            kernels = np.exp(-.5*np.sum((delta/width)**2, axis=2))
            np.fill_diagonal(kernels, 0)
            likelihood = kernels.sum(axis=1)/((len(sample)-1)*2*np.pi*np.prod(width))
            scores.append(float(np.log(np.maximum(likelihood, 1e-300)).mean()))
        factor = factors[int(np.argmax(scores))]
    else:
        factor = 1.
    bandwidth = np.maximum(baseline*factor, step*.8)
    xx, yy = np.meshgrid(np.linspace(minimum[0], maximum[0], GRID_SIZE), np.linspace(minimum[1], maximum[1], GRID_SIZE))
    grid = np.column_stack([xx.ravel(), yy.ravel()])
    densities = []
    for group in groups:
        density = np.zeros(len(grid))
        points = xy[labels == group]
        for offset in range(0, len(points), 128):
            delta = (grid[:, None, :]-points[None, offset:offset+128, :])/bandwidth
            density += np.exp(-.5*np.sum(delta*delta, axis=2)).sum(axis=1)
        densities.append(density)
    densities = np.asarray(densities)
    absolute = densities.sum(axis=0)/(len(xy)*2*np.pi*np.prod(bandwidth))
    height = absolute/max(float(absolute.max()), 1e-300)
    surface = height.reshape(GRID_SIZE, GRID_SIZE)
    core = surface[1:-1, 1:-1]
    peaks = core > .05
    for dy in range(3):
        for dx in range(3):
            if dy != 1 or dx != 1:
                peaks &= core >= surface[dy:dy+GRID_SIZE-2, dx:dx+GRID_SIZE-2]
    return {'size': GRID_SIZE, 'bounds': [float(minimum[0]), float(maximum[0]), float(minimum[1]), float(maximum[1])],
            'heights': height.round(8).tolist(), 'clusterIds': [names[groups[index]] for index in np.argmax(densities, axis=0)],
            'method': 'GAUSSIAN_KDE_CV', 'normalization': 'LINEAR_RELATIVE_MAX', 'bandwidth': bandwidth.tolist(),
            'bandwidthFactor': factor, 'peakCount': int(peaks.sum()), 'sampleCount': len(xy),
            'contourLevels': [.1, .2, .3, .4, .5, .6, .7, .8, .9]}


def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True, ensure_ascii=False, separators=(',', ':')).encode()).hexdigest()


def project(records):
    """Deterministic projection of already authorized vectors, with no random seed."""
    records = sorted(records, key=lambda row: row['id'])
    matrix = np.asarray([row['vector'] for row in records], dtype=np.float64)
    if matrix.ndim != 2 or not 1 <= matrix.shape[1] <= 4096 or not np.isfinite(matrix).all():
        raise Unavailable('Invalid stored embedding')
    norms = np.linalg.norm(matrix, axis=1)
    if np.any(norms < 1e-12):
        raise Unavailable('Zero embedding cannot define semantic geometry')
    matrix = matrix / norms[:, None]
    centered = matrix - matrix.mean(axis=0)
    _, singular, axes = np.linalg.svd(centered, full_matrices=False)
    # Remove SVD sign ambiguity without inventing a spatial offset.
    axes *= np.where(axes[np.arange(len(axes)), np.argmax(np.abs(axes), axis=1)] < 0, -1, 1)[:, None]
    components = min(3, len(axes))
    positions = np.zeros((len(records), 3))
    positions[:, :components] = centered @ axes[:components].T
    variance = np.zeros(3)
    total_variance = float(np.square(singular).sum())
    if total_variance > 1e-20:
        variance[:components] = np.square(singular[:components]) / total_variance
    # Cluster in normalized original embedding space, not projection distance.
    k = min(8, max(1, round(np.sqrt(len(records) / 18))))
    chosen = [int(np.argmax(np.sum(np.square(matrix-matrix.mean(axis=0)), axis=1)))]
    for _ in range(1, k):
        distances = np.min(np.sum(np.square(matrix[:, None, :]-matrix[chosen][None, :, :]), axis=2), axis=1)
        if float(distances.max()) < 1e-12:
            break
        chosen.append(int(np.argmax(distances)))
    centers = matrix[chosen].copy()
    labels = np.zeros(len(records), dtype=int)
    for _ in range(30):
        next_labels = np.argmin(np.sum(np.square(matrix[:, None, :]-centers[None, :, :]), axis=2), axis=1)
        next_centers = np.asarray([matrix[next_labels == index].mean(axis=0) if np.any(next_labels == index) else centers[index]
                                   for index in range(len(centers))])
        converged = np.array_equal(labels, next_labels) and np.allclose(centers, next_centers, rtol=0, atol=1e-8)
        labels, centers = next_labels, next_centers
        if converged:
            break
    # Canonical cluster numbering follows source IDs, independent of backend scroll order.
    groups = sorted(set(labels.tolist()), key=lambda index: min(records[i]['id'] for i in np.flatnonzero(labels == index)))
    names = {group: 'cluster-' + str(index+1) for index, group in enumerate(groups)}
    term_counts = [topic_terms(row.get('text', '') or row['label']) for row in records]
    global_counts = Counter()
    for terms in term_counts:
        global_counts.update(terms.keys())
    clusters = []
    for group in groups:
        indices = np.flatnonzero(labels == group)
        metadata = topic_metadata(records, indices, matrix, centers[group], term_counts, global_counts)
        clusters.append({**metadata, 'id': names[group], 'count': len(indices),
                         'centroid': positions[indices].mean(axis=0).round(8).tolist()})
    landscape = density_landscape(positions[:, :2], labels, groups, names)
    return {'status': 'READY', 'method': 'PCA', 'dimensions': 3, 'total': len(records),
            'points': [{'id': row['id'], 'position': positions[i].round(8).tolist(), 'clusterId': names[labels[i]]}
                       for i, row in enumerate(records)], 'clusters': clusters,
            'landscape': landscape,
            'explainedVariance': variance.round(8).tolist(), 'limitations': list(LIMITATIONS)}


class SemanticSpace:
    def __init__(self, store, ingestion=None):
        self.store, self.ingestion = store, ingestion
        self.cache = OrderedDict()
        self.slot = threading.BoundedSemaphore(1)

    def _state(self, scope, release_id, job_id, owner_id=1):
        manifest, withdrawn, jobs = None, [], {}
        if scope in ('public', 'all'):
            manifest = self.store.active()
            if release_id is not None and manifest['release_id'] != release_id:
                raise CatalogChanged()
            withdrawn = sorted(self.store.withdrawn())
        if scope in ('uploads', 'all'):
            if self.ingestion is None or self.ingestion.indexes.vector is None:
                raise Unavailable('Private semantic space unavailable')
            # Read current authorization membership and evidence from durable jobs,
            # never from Qdrant payloads supplied by the caller.
            with self.ingestion.connect() as db:
                rows = db.execute("SELECT id,state,details FROM jobs WHERE status='completed' AND owner_id=? ORDER BY id", (owner_id,)).fetchall()
            for identifier, state, details in rows:
                if job_id is not None and identifier != job_id:
                    continue
                value, detail = json.loads(state), json.loads(details)
                jobs[identifier] = {'state': value, 'chunks': detail.get('chunks', []),
                                    'embedding_signature': detail.get('embeddingSignature')}
            if job_id is not None and job_id not in jobs:
                raise LookupError('Completed upload unavailable')
        return {'manifest': manifest, 'withdrawn': withdrawn, 'jobs': jobs,
                'public_model': getattr(self.store.embedding, 'signature', None) if manifest else None,
                'private_model': getattr(self.ingestion.embedding, 'signature', None) if jobs else None}

    @staticmethod
    def _scroll(client, collection, selection):
        cursor, count = None, 0
        while True:
            rows, cursor = client.scroll(collection, scroll_filter=selection, offset=cursor, limit=256,
                                         with_payload=True, with_vectors=True)
            for row in rows:
                count += 1
                if count > MAX_POINTS:
                    raise Unavailable('Semantic space exceeds bounded local projection budget')
                yield row
            if cursor is None:
                break

    def _records(self, scope, state):
        records, signatures, limitations = [], set(), []
        expected_dimensions = set()
        manifest = state['manifest']
        if manifest:
            signatures.add(manifest['embedding_signature'])
            expected_dimensions.add(self.store.embedding.dimension)
            docs = {doc['id']: doc for doc in manifest['documents'] if doc['id'] not in state['withdrawn'] and
                    doc.get('source_type', 'PUBLIC_RESEARCH') in ('PUBLIC_RESEARCH', 'PUBLIC_MANUAL', 'PUBLIC_STANDARD')}
            for row in self._scroll(self.store.client, manifest['collection'], self.store._filter(manifest)):
                p = row.payload
                doc = docs.get(p.get('document_id'))
                if doc is None:
                    continue
                if (p.get('document_version') != doc['sha256'] or p.get('release_id') != manifest['release_id'] or
                        p.get('visibility') != 'PUBLIC' or p.get('review_status') != 'REFERENCE_ALLOWED' or
                        p.get('knowledge_domain') != 'display_reference' or
                        p.get('authority_type') != doc.get('source_type', 'PUBLIC_RESEARCH')):
                    raise Unavailable('Public vector provenance mismatch')
                records.append({'id': f"chunk:{manifest['release_id']}:{p['document_id']}:{p['chunk_id']}",
                                'label': str(doc.get('title') or p.get('title') or p['document_id']),
                                'documentId': f"doc:{p['document_id']}:{p['document_version']}",
                                'text': str(p.get('text', '')), 'location': 'page:'+str(p.get('page_start', '')),
                                'vector': row.vector})
            if len(docs) == len(manifest['documents']) and len(records) != manifest['point_count']:
                raise Unavailable('Public vectors are incomplete')
        jobs = state['jobs']
        if jobs:
            if not state['private_model']:
                raise Unavailable('Upload embedding model unavailable')
            signatures.add(state['private_model'])
            expected_dimensions.add(self.ingestion.embedding.dimension)
            expected = {(job, chunk['id']): chunk for job, item in jobs.items() for chunk in item['chunks']}
            for item in jobs.values():
                if item['embedding_signature']:
                    signatures.add(item['embedding_signature'])
                else:
                    limitations.append('Legacy upload vectors are bound to the fixed pinned E5 collection; per-job historical model receipts are unavailable.')
            found = set()
            for row in self._scroll(self.ingestion.indexes.vector, COLLECTION, job_filter(sorted(jobs))):
                p = row.payload
                key = p.get('jobId'), p.get('chunkId')
                if key not in expected or key in found or p.get('text') != expected[key]['text']:
                    raise Unavailable('Upload vector provenance mismatch')
                if p.get('embeddingSignature'):
                    signatures.add(p['embeddingSignature'])
                found.add(key)
                records.append({'id': json.dumps(['chunk', *key], ensure_ascii=False, separators=(',', ':')),
                                'label': jobs[key[0]]['state']['filename'],
                                'documentId': json.dumps(['doc', key[0]], separators=(',', ':')),
                                'text': expected[key]['text'], 'location': str(expected[key].get('location', '')),
                                'vector': row.vector})
            if found != set(expected):
                raise Unavailable('Upload vectors are incomplete')
        if len(records) > MAX_POINTS or len({row['id'] for row in records}) != len(records):
            raise Unavailable('Invalid semantic projection budget or duplicated chunks')
        dimensions = {len(row['vector']) for row in records if isinstance(row['vector'], list)}
        if (any(not isinstance(row['vector'], list) for row in records) or len(dimensions) > 1 or len(signatures) > 1 or
                (records and dimensions != expected_dimensions)):
            return [], sorted(signatures), ['Embedding models or dimensions differ; separate corpus projections are required.'], 'MODEL_MISMATCH'
        return sorted(records, key=lambda row: row['id']), sorted(signatures), sorted(set(limitations)), None

    def get(self, scope='public', release_id=None, job_id=None, owner_id=1):
        if scope not in ('public', 'uploads', 'all') or (job_id and scope == 'public') or (release_id and scope == 'uploads'):
            raise ValueError('Invalid semantic scope')
        if any(value is not None and not re.fullmatch(r'[a-f0-9]{32}', value) for value in (release_id, job_id)):
            raise ValueError('Invalid semantic publication or job ID')
        if not self.slot.acquire(blocking=False):
            raise Busy('Semantic projection busy')
        try:
            state = self._state(scope, release_id, job_id, owner_id)
            records, signatures, limitations, degraded = self._records(scope, state)
            # Include actual float64 bytes so vector updates cannot serve stale PCA.
            fingerprint = hashlib.sha256(digest([VERSION, scope, owner_id if scope != 'public' else None, release_id, job_id, state, signatures, degraded]).encode())
            for row in records:
                vector = np.asarray(row['vector'], dtype='<f8')
                if vector.ndim != 1 or not np.isfinite(vector).all():
                    raise Unavailable('Invalid embedding values')
                fingerprint.update(digest({key: value for key, value in row.items() if key != 'vector'}).encode())
                fingerprint.update(vector.tobytes())
            revision = fingerprint.hexdigest()
            cached = revision in self.cache
            if cached:
                result = copy.deepcopy(self.cache[revision]); self.cache.move_to_end(revision)
            else:
                result = project(records) if records else {'status': degraded or 'EMPTY', 'method': 'PCA', 'dimensions': 3,
                    'total': 0, 'points': [], 'clusters': [], 'landscape': {'size': 0, 'bounds': [], 'heights': [], 'clusterIds': []},
                    'explainedVariance': [0, 0, 0], 'limitations': list(LIMITATIONS)}
                result.update(revision=revision)
                result['limitations'].extend(limitations)
            if digest(state) != digest(self._state(scope, release_id, job_id, owner_id)):
                raise CatalogChanged()
            # Cache contains authorized metadata and bounded source excerpts, never vectors.
            self.cache[revision] = copy.deepcopy(result)
            while len(self.cache) > 8:
                self.cache.popitem(last=False)
            return {**result, 'cacheHit': cached}
        finally:
            self.slot.release()
