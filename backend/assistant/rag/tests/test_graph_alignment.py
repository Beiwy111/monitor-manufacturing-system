import copy

import pytest

from mes_knowledge.graph.alignment import SemanticReview, align_entities, canonical_id, normalize_name, similarity_candidates
from mes_knowledge.ingestion.evidence import annotate_identity, extract_entities


def aligned(rows, scope='public:test'):
    return align_entities(rows, scope=scope, release_id='release-1')


def test_exact_names_and_declared_multilingual_aliases_preserve_source_ids():
    source = [{'id': 'a', 'name': 'Mura缺陷', 'kind': 'DefectConcept', 'aliases': ['Mura', '云斑']},
              {'id': 'b', 'name': 'Ｍｕｒａ', 'kind': 'DefectConcept', 'aliases': []},
              {'id': 'c', 'name': '云斑', 'kind': 'DefectConcept', 'aliases': []}]
    before = copy.deepcopy(source)
    result = aligned(source)
    assert len({row['canonical_id'] for row in result}) == 1
    assert all(row['source_entity_ids'] == ['a', 'b', 'c'] for row in result)
    assert source == before
    assert normalize_name('  ＹＯＬＯ‑ＤＥＩ  ') == 'yolo-dei'
    assert canonical_id('public:test', 'Method', 'PGC') == canonical_id('public:test', 'Method', 'pgc')


def test_ambiguous_aliases_types_and_partitions_do_not_merge():
    source = [{'id': 'a', 'name': 'Alpha', 'kind': 'Method', 'aliases': ['shared']},
              {'id': 'b', 'name': 'Beta', 'kind': 'Method', 'aliases': ['shared']},
              {'id': 'c', 'name': 'shared', 'kind': 'Method', 'aliases': []}]
    result = aligned(source)
    assert result[2]['alignment_status'] == 'AMBIGUOUS' and 'canonical_id' not in result[2]
    conflict = aligned([{'id': 'a', 'name': 'Gamma', 'kind': 'Method'},
                        {'id': 'b', 'name': 'Gamma', 'kind': 'DefectConcept'}])
    assert all('canonical_id' not in row for row in conflict)
    for field, value in [('scope', 'private'), ('release_id', 'release-2')]:
        with pytest.raises(ValueError):
            aligned([{**source[0], field: value}])
    assert canonical_id('public:test', 'Method', 'Alpha') != canonical_id('private', 'Method', 'Alpha')


def test_embedding_and_model_decisions_never_authorize_merging():
    class Embedding:
        def documents(self, names):
            return [[1, 0] for _ in names]
    entities = aligned([{'id': 'a', 'name': 'Gamma', 'kind': 'Method'},
                        {'id': 'b', 'name': 'Gamma correction', 'kind': 'Method'}])
    candidates = similarity_candidates(entities, Embedding())
    assert len(candidates) == 1 and candidates[0]['status'] == 'REVIEW_REQUIRED'
    assert entities[0]['canonical_id'] != entities[1]['canonical_id']
    assert SemanticReview().review(*entities)['review_status'] == 'DISABLED_OR_UNAVAILABLE'
    class Response:
        def raise_for_status(self): pass
        def json(self): return {'choices': [{'message': {'content': '{"decision":"same"}'}}]}
    class Client:
        def post(self, *args, **kwargs): return Response()
    review = SemanticReview('http://localhost/v1', 'local-secret', 'model', enabled=True, client=Client()).review(*entities)
    assert review['decision'] == 'same' and review['merge_authorized'] is False
    entities[1]['alignment_scope'] = 'private'
    assert similarity_candidates(entities, Embedding()) == []


def test_grounded_upload_mentions_share_catalog_identity_across_jobs_only():
    left, _ = extract_entities('a'*32, [{'id': 'c1', 'text': 'Mura uses PGC.'}])
    right, _ = extract_entities('b'*32, [{'id': 'c2', 'text': '云斑使用分段伽马。'}])
    mura = next(row for row in left if row['name'] == 'Mura')
    cloud = next(row for row in right if row['name'] == '云斑')
    assert mura['canonicalId'] == cloud['canonicalId']
    assert mura['id'] != cloud['id'] and mura['chunkIds'] == ['c1'] and cloud['chunkIds'] == ['c2']
    unknown = annotate_identity({'id': 'asset1', 'name': 'A-17', 'chunkIds': ['c1']})
    assert 'canonicalId' not in unknown and unknown['alignmentStatus'] == 'UNRESOLVED_KIND'
    assert mura['canonicalId'] != canonical_id('public:display_reference', 'DefectConcept', 'Mura缺陷')


def test_alias_root_traversal_requires_confirmed_scoped_identity_and_keeps_provenance():
    from mes_knowledge.graph.search import GraphSearch
    canonical = canonical_id('public:display_reference', 'Method', 'Alpha')
    path = {'claim_id': 'C1', 'subject_id': 'SOURCE_B', 'object_id': 'DEFECT', 'graph_release_id': 'release-1',
            'subject_canonical_id': canonical, 'subject_alignment_status': 'EXACT_NORMALIZED',
            'subject_alignment_scope': 'public:display_reference', 'subject_source_entity_ids': ['SOURCE_A', 'SOURCE_B'],
            'evidence_refs': ['original:chunk1']}
    found = GraphSearch.rooted([path], ['SOURCE_A'])
    assert len(found) == 1 and found[0]['subject_id'] == 'SOURCE_B'
    assert found[0]['evidence_refs'] == ['original:chunk1']
    for change in [{'subject_alignment_status': 'REVIEW_REQUIRED'}, {'subject_alignment_scope': 'private'},
                   {'subject_canonical_id': 'invalid'}]:
        assert GraphSearch.rooted([{**path, **change}], ['SOURCE_A']) == []


def test_overlay_plan_uses_literal_same_job_evidence_only():
    from mes_knowledge.graph.alignment_audit import plan_private
    snapshot = {'nodes': [
        {'id': 'e1', 'labels': ['UploadEntity'], 'properties': {'id': 'source1', 'name': 'Mura', 'jobId': 'job1'}},
        {'id': 'c1', 'labels': ['UploadChunk'], 'properties': {'id': 'chunk1', 'text': 'Mura defect', 'jobId': 'job1'}},
        {'id': 'c2', 'labels': ['UploadChunk'], 'properties': {'id': 'chunk2', 'text': 'Mura defect', 'jobId': 'job2'}},
        {'id': 'c3', 'labels': ['UploadChunk'], 'properties': {'id': 'chunk3', 'text': 'Murata', 'jobId': 'job1'}}],
        'relationships': [{'source': 'e1', 'target': chunk, 'type': 'MENTIONED_IN'} for chunk in ('c1', 'c2', 'c3')]}
    plan = plan_private(snapshot)
    assert len(plan) == 1 and plan[0]['chunkIds'] == ['chunk1']
    assert plan[0]['sourceEntityIds'] == ['source1']
