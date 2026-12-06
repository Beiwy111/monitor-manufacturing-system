import json
import uuid
from types import SimpleNamespace

import numpy as np
import pytest
from fastapi.testclient import TestClient
from qdrant_client import QdrantClient, models

from mes_knowledge.api import create_app
from mes_knowledge.catalog import CatalogChanged
from mes_knowledge.ingestion.indexes import COLLECTION, PrivateIndexes
from mes_knowledge.ingestion.jobs import IngestionJobs
from mes_knowledge.retrieval import KnowledgeStore, Unavailable
from mes_knowledge.semantic_space import SemanticSpace, project

RELEASE = 'a'*32
JOB = 'b'*32
SIGNATURE = 'c'*64
PUBLIC_KEY, PRIVATE_KEY = 'public-semantic-test-key-123456', 'private-semantic-test-key-123456'


@pytest.fixture
def fixture(tmp_path):
    vector = QdrantClient(':memory:')
    embedding = SimpleNamespace(signature=SIGNATURE, dimension=3)
    manifest = {'release_id': RELEASE, 'embedding_signature': SIGNATURE, 'collection': 'public', 'point_count': 3,
                'documents': [{'id': 'P01', 'sha256': 'd'*64, 'title': 'Real document'}]}
    (tmp_path/'active.json').write_text(json.dumps(manifest), encoding='utf-8')
    for collection in ('public', COLLECTION):
        vector.create_collection(collection, vectors_config=models.VectorParams(size=3, distance=models.Distance.COSINE))
    points = []
    for index, values in enumerate(([1., 0., 0.], [0., 1., 0.], [0., 0., 1.])):
        points.append(models.PointStruct(id=str(uuid.uuid5(uuid.NAMESPACE_URL, str(index))), vector=values,
            payload={'document_id': 'P01', 'document_version': 'd'*64, 'chunk_id': 'c'+str(index), 'title': 'Real document',
                     'release_id': RELEASE, 'visibility': 'PUBLIC', 'knowledge_domain': 'display_reference',
                     'review_status': 'REFERENCE_ALLOWED', 'authority_type': 'PUBLIC_RESEARCH'}))
    vector.upsert('public', points)
    ingestion = IngestionJobs(tmp_path/'private', embedding, PrivateIndexes(vector, None))
    state = {'id': JOB, 'filename': 'Private fixture.pdf', 'status': 'completed'}
    details = {'embeddingSignature': SIGNATURE, 'chunks': [{'id': 'u1', 'text': 'Original chunk'}]}
    with ingestion.connect() as db:
        db.execute('INSERT INTO jobs(id,status,state,details,source) VALUES(?,?,?,?,?)',
                   (JOB, 'completed', json.dumps(state), json.dumps(details), b'original'))
    vector.upsert(COLLECTION, [models.PointStruct(id=str(uuid.uuid4()), vector=[1., 1., 0.],
        payload={'jobId': JOB, 'chunkId': 'u1', 'filename': state['filename'], 'text': 'Original chunk'})])
    store = KnowledgeStore(tmp_path, vector, embedding)
    yield store, ingestion, vector, points
    vector.close()


def test_real_vectors_project_deterministically_and_cache_never_contains_raw_vectors(fixture):
    store, ingestion, _, _ = fixture
    engine = SemanticSpace(store, ingestion)
    first = engine.get('all')
    second = engine.get('all')
    assert first['status'] == 'READY' and first['total'] == 4
    assert first['cacheHit'] is False and second['cacheHit'] is True
    assert first['points'] == second['points'] and first['revision'] == second['revision']
    assert {point['id'] for point in first['points']} == {
        *(f'chunk:{RELEASE}:P01:c{i}' for i in range(3)), json.dumps(['chunk', JOB, 'u1'], separators=(',', ':'))}
    assert all(set(point) == {'id', 'position', 'clusterId'} and len(point['position']) == 3 for point in first['points'])
    assert sum(first['explainedVariance']) <= 1.000001
    assert len(first['landscape']['heights']) == 64*64 and max(first['landscape']['heights']) == 1
    assert sum(cluster['count'] for cluster in first['clusters']) == 4
    assert all('vector' not in point for value in engine.cache.values() for point in value['points'])


def test_topics_are_extractive_with_actual_documents_and_representative_ids():
    rows = [{'id': f'c{i}', 'label': 'page:5', 'documentId': 'doc-a' if i < 9 else 'doc-b',
             'text': 'Mura defect detection uses contrast features. Surface inspection measures display uniformity.',
             'location': 'page:5', 'vector': [1, i / 50, .1]} for i in range(18)]
    result = project(rows)
    topic = result['clusters'][0]
    assert topic['label'] != 'page:5' and 'mura' in topic['label'].lower()
    assert topic['documentCount'] == 2
    assert {doc['id'] for doc in topic['documents']} == {'doc-a', 'doc-b'}
    assert topic['summaryKind'] == 'EXTRACTIVE'
    assert topic['summary'] in rows[0]['text']
    assert set(topic['representativeChunkIds']) <= {row['id'] for row in rows}
    assert all(item['excerpt'] in rows[0]['text'] for item in topic['representatives'])
    assert result == project(list(reversed(rows)))


def test_density_bandwidth_scales_with_geometry_without_absolute_blurring_floor():
    from mes_knowledge.semantic_space import density_landscape
    xy = np.asarray([[i / 100, j / 100] for i in range(5) for j in range(5)] +
                    [[1 + i / 100, j / 100] for i in range(5) for j in range(5)])
    labels = np.asarray([0]*25 + [1]*25)
    first = density_landscape(xy, labels, [0, 1], {0: 'a', 1: 'b'})
    smaller = density_landscape(xy * .001, labels, [0, 1], {0: 'a', 1: 'b'})
    assert np.allclose(first['heights'], smaller['heights'], atol=1e-7)
    assert first['method'] == 'GAUSSIAN_KDE_CV'
    assert first['normalization'] == 'LINEAR_RELATIVE_MAX'
    assert first['peakCount'] >= 2
    assert np.isfinite(first['bandwidth']).all()


def test_topic_phrases_do_not_join_across_short_stopwords():
    from mes_knowledge.semantic_space import topic_terms
    terms = topic_terms('Particle at time. Mura in the display. Particle swarm optimization.')
    assert 'particle time' not in terms and 'mura display' not in terms
    assert 'particle swarm optimization' in terms


def test_private_projection_cache_never_reuses_another_owners_points(fixture):
    store, ingestion, vector, points = fixture
    engine = SemanticSpace(store, ingestion)
    first = engine.get('uploads', owner_id=1)
    assert first['total'] > 0
    second = engine.get('uploads', owner_id=2)
    assert second['total'] == 0 and second['points'] == [] and second['clusters'] == []
    assert second['revision'] != first['revision']
    assert engine.get('uploads', owner_id=1)['points'] == first['points']
    combined = engine.get('all', owner_id=2)
    assert combined['total'] == 3 and all(p['id'].startswith('chunk:') for p in combined['points'])


def test_cache_revalidates_vector_content_deleted_jobs_and_public_withdrawals(fixture):
    store, ingestion, vector, points = fixture
    engine = SemanticSpace(store, ingestion)
    first = engine.get('all')
    points[0].vector = [1., 1., 1.]
    vector.upsert('public', [points[0]])
    changed = engine.get('all')
    assert changed['revision'] != first['revision'] and changed['cacheHit'] is False
    with ingestion.connect() as db:
        db.execute('DELETE FROM jobs WHERE id=?', (JOB,))
    deleted = engine.get('all')
    assert deleted['total'] == 3 and all(point['id'].startswith('chunk:') for point in deleted['points'])
    with pytest.raises(LookupError):
        engine.get('uploads', job_id=JOB)
    (store.data_dir/'withdrawn.json').write_text('["P01"]', encoding='utf-8')
    assert engine.get('public')['status'] == 'EMPTY'


def test_authorization_change_during_computation_discards_result(fixture, monkeypatch):
    import mes_knowledge.semantic_space as module
    store, ingestion, _, _ = fixture
    def changed(records):
        result = project(records)
        with ingestion.connect() as db:
            db.execute("UPDATE jobs SET status='failed' WHERE id=?", (JOB,))
        return result
    monkeypatch.setattr(module, 'project', changed)
    engine = SemanticSpace(store, ingestion)
    with pytest.raises(CatalogChanged):
        engine.get('all')
    assert not engine.cache


def test_models_do_not_mix_and_source_text_mismatch_fails_closed(fixture):
    store, ingestion, vector, _ = fixture
    ingestion.embedding = SimpleNamespace(signature='e'*64, dimension=3)
    response = SemanticSpace(store, ingestion).get('all')
    assert response['status'] == 'MODEL_MISMATCH' and response['points'] == []
    ingestion.embedding = store.embedding
    rows, _ = vector.scroll(COLLECTION)
    vector.set_payload(COLLECTION, {'text': 'unrelated replacement'}, [rows[0].id])
    with pytest.raises(Unavailable):
        SemanticSpace(store, ingestion).get('uploads')


def test_degenerate_vectors_have_no_fabricated_scatter():
    rows = [{'id': str(i), 'label': 'Same source', 'vector': [1, 0, 0]} for i in range(4)]
    result = project(rows)
    assert all(point['position'] == [0, 0, 0] for point in result['points'])
    assert result['explainedVariance'] == [0, 0, 0] and len(result['clusters']) == 1
    assert result['landscape']['peakCount'] == 1
    assert project(list(reversed(rows))) == result
    for bad in ([0, 0, 0], [float('nan'), 1, 2]):
        with pytest.raises(Unavailable):
            project([{'id': 'bad', 'label': 'bad', 'vector': bad}])


def test_internal_endpoint_auth_malformed_scope_and_stale_release(fixture):
    store, ingestion, _, _ = fixture
    client = TestClient(create_app(store, PUBLIC_KEY, ingestion=ingestion, ingestion_key=PRIVATE_KEY))
    path = '/internal/knowledge/space'
    public = {'Authorization': 'Bearer '+PUBLIC_KEY}
    private = {'Authorization': 'Bearer '+PRIVATE_KEY, 'X-Knowledge-Owner':'1'}
    assert client.get(path).status_code == 401
    assert client.get(path+'?scope=uploads', headers=public).status_code == 401
    assert client.get(path+'?scope=all', headers=public).status_code == 401
    assert client.get(path, headers=private).status_code == 401
    for params in ('scope=unknown', 'job_id=../secret', 'collection=private', 'scope=public&job_id='+JOB):
        assert client.get(path+'?'+params, headers=public).status_code == 422
    assert client.get(path+'?scope=public&scope=all', headers=private).status_code == 422
    assert client.get(path+'?release_id='+'f'*32, headers=public).status_code == 409
    assert client.get(path+'?scope=uploads&job_id='+'f'*32, headers=private).status_code == 404
    assert client.get(path, headers=public).json()['total'] == 3
    combined = client.get(path+'?scope=all', headers=private)
    assert combined.status_code == 200 and combined.json()['total'] == 4
