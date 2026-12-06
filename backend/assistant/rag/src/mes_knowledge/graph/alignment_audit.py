"""Read-only inventory + backup; optional additive private alignment overlay.

Run python -m mes_knowledge.graph.alignment_audit --help. No original graph
nodes, edges, properties, release pointers, credentials or access modes change.
"""
import argparse
import hashlib
import json
import os
import sqlite3
import uuid
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

from dotenv import dotenv_values
from neo4j import GraphDatabase, READ_ACCESS

from ..config import RAG_ROOT
from ..indexing import atomic_json
from ..ingestion.evidence import annotate_identity
from .alignment import SemanticReview, literal_mention, normalize_name, similarity_candidates


def connect(kind):
    filename = '.env.ingestion.local' if kind == 'private' else '.env.neo4j.local'
    prefix = 'MES_INGEST_GRAPH_' if kind == 'private' else 'MES_GRAPH_'
    values = dotenv_values(RAG_ROOT.parent / 'deploy' / filename, interpolate=False)
    return GraphDatabase.driver(values[prefix+'URI'], auth=(values.get(prefix+'USER', 'neo4j'), values[prefix+'PASSWORD']),
                                connection_timeout=5, max_transaction_retry_time=0)


def snapshot(driver):
    # One transaction supplies a consistent evidence snapshot; running writers
    # must be quiescent for migration. Apply checks original rows again in-tx.
    with driver.session(database='neo4j', default_access_mode=READ_ACCESS) as session:
        with session.begin_transaction(timeout=60) as tx:
            nodes = tx.run('MATCH (n) RETURN elementId(n) AS id,labels(n) AS labels,properties(n) AS properties').data()
            relationships = tx.run('MATCH (a)-[r]->(b) RETURN elementId(a) AS source,elementId(b) AS target,'
                                   'elementId(r) AS id,type(r) AS type,properties(r) AS properties').data()
    return {'nodes': nodes, 'relationships': relationships}


def plan_private(backup):
    nodes = {node['id']: node for node in backup['nodes']}
    links = {}
    for edge in backup['relationships']:
        if edge['type'] == 'MENTIONED_IN':
            links.setdefault(edge['source'], []).append(edge['target'])
    assignments = []
    for node in nodes.values():
        if 'UploadEntity' not in node['labels']:
            continue
        entity = node['properties']
        evidence = [nodes[ref]['properties'] for ref in links.get(node['id'], []) if ref in nodes and
                    'UploadChunk' in nodes[ref]['labels'] and nodes[ref]['properties'].get('jobId') == entity.get('jobId')]
        # Existing mentions must still be literal in their authorized chunks.
        valid = [chunk['id'] for chunk in evidence if literal_mention(entity.get('name', ''), chunk.get('text', ''))]
        if not valid:
            continue
        annotated = annotate_identity({**entity, 'chunkIds': sorted(valid)})
        if annotated['alignmentStatus'] == 'EXACT_NORMALIZED':
            assignments.append({k: annotated[k] for k in ('id', 'jobId', 'name', 'canonicalId', 'entityKind',
                                'alignmentScope', 'alignmentStatus', 'sourceEntityIds', 'chunkIds')})
    return sorted(assignments, key=lambda row: (row['jobId'], row['id']))


def audit(output):
    output.mkdir(parents=True, exist_ok=False)
    report = {'created_at': datetime.now(timezone.utc).isoformat(), 'backups': {}, 'scope': 'read-only'}
    for kind in ('public', 'private'):
        with connect(kind) as driver:
            data = snapshot(driver)
        path = output / (kind + '-snapshot.json')
        atomic_json(path, data)
        checksum = hashlib.sha256(path.read_bytes()).hexdigest()
        labels = Counter(label for node in data['nodes'] for label in node['labels'])
        duplicate_keys = Counter((node['properties'].get('graph_release', node['properties'].get('jobId', '')),
                                  node['properties'].get('kind', 'UploadEntity'), normalize_name(node['properties'].get('name', '')))
                                 for node in data['nodes'] if 'Entity' in node['labels'] or 'UploadEntity' in node['labels'])
        report['backups'][kind] = {'file': path.name, 'sha256': checksum, 'nodes': len(data['nodes']),
                                  'relationships': len(data['relationships']), 'labels': dict(labels),
                                  'duplicate_name_groups_within_partition': sum(count > 1 for count in duplicate_keys.values())}
        if kind == 'private':
            assignments = plan_private(data)
            atomic_json(output / 'private-plan.json', {'schema_version': 1, 'assignments': assignments,
                        'snapshot_sha256': checksum, 'review_required': True})
            report['confirmed_assignments'] = len(assignments)
            report['canonical_groups'] = len({row['canonicalId'] for row in assignments})
    database = RAG_ROOT / 'data/private-ingestion/uploads.sqlite3'
    if database.exists():
        with sqlite3.connect(database.resolve().as_uri()+'?mode=ro', uri=True) as source:
            with sqlite3.connect(output / 'uploads.sqlite3') as target:
                source.backup(target)
    active = RAG_ROOT / 'data/graph-active.json'
    if active.exists():
        (output / 'graph-active.json').write_bytes(active.read_bytes())
    atomic_json(output / 'report.json', report)
    # The rollback invocation is materialized before any mutation.
    (output / 'ROLLBACK.txt').write_text('python -m mes_knowledge.graph.alignment_audit --rollback "' + str(output) + '"\n', encoding='utf-8')
    return report


def apply(output):
    plan = json.loads((output / 'private-plan.json').read_text(encoding='utf-8'))
    backup = output / 'private-snapshot.json'
    if hashlib.sha256(backup.read_bytes()).hexdigest() != plan['snapshot_sha256']:
        raise ValueError('Backup checksum mismatch')
    # Recompute the plan from evidence; an edited plan cannot introduce aliases.
    assignments = plan_private(json.loads(backup.read_text(encoding='utf-8')))
    if assignments != plan['assignments']:
        raise ValueError('Plan differs from grounded snapshot')
    receipt = output / 'overlay.json'
    prior = json.loads(receipt.read_text(encoding='utf-8')) if receipt.exists() else None
    if prior and prior['status'] != 'ROLLED_BACK':
        raise ValueError('This audit already has an active or incomplete overlay receipt')
    release = prior['release_id'] if prior else uuid.uuid4().hex
    atomic_json(receipt, {'release_id': release, 'status': 'PREPARED', 'assignments': len(assignments)})
    with connect('private') as driver:
        with driver.session(database='neo4j') as session:
            with session.begin_transaction(timeout=60) as tx:
                # Refuse concurrent deletion/replacement or evidence changes.
                for row in assignments:
                    found = tx.run('MATCH (e:UploadEntity {id:$id,jobId:$job,name:$name})-[:MENTIONED_IN]->'
                                   '(c:UploadChunk {jobId:$job}) WHERE c.id IN $chunks '
                                   'RETURN c.id AS id,c.text AS text', id=row['id'], job=row['jobId'], name=row['name'], chunks=row['chunkIds']).data()
                    if {value['id'] for value in found if literal_mention(row['name'], value['text'])} != set(row['chunkIds']):
                        raise ValueError('Source evidence changed since backup')
                if prior:
                    existing = tx.run('MATCH (r:EntityAlignmentRelease {id:$release,status:"ROLLED_BACK"})'
                                      '-[:HAS_ASSIGNMENT]->(a:EntityAlignmentAssignment)-[:ALIGNS_SOURCE]->'
                                      '(e:UploadEntity) WHERE a.id=e.id AND a.jobId=e.jobId RETURN properties(a) AS props',
                                      release=release).data()
                    if sorted((row['props'] for row in existing), key=lambda row: (row['jobId'], row['id'])) != assignments:
                        raise ValueError('Rolled-back overlay has changed; refusing reactivation')
                    tx.run('MATCH (r:EntityAlignmentRelease {id:$release,status:"ROLLED_BACK"}) SET r.status="ACTIVE"',
                           release=release).consume()
                else:
                    tx.run('CREATE (:EntityAlignmentRelease {id:$release,status:"ACTIVE",scope:"admin_uploads",'
                           'snapshotSha256:$checksum})', release=release, checksum=plan['snapshot_sha256']).consume()
                    for row in assignments:
                        tx.run('MATCH (e:UploadEntity {id:$id,jobId:$job}), (r:EntityAlignmentRelease {id:$release}) '
                               'CREATE (a:EntityAlignmentAssignment) SET a += $props '
                               'CREATE (r)-[:HAS_ASSIGNMENT]->(a)-[:ALIGNS_SOURCE]->(e)',
                               id=row['id'], job=row['jobId'], release=release, props=row).consume()
                tx.commit()
    atomic_json(receipt, {'release_id': release, 'status': 'ACTIVE', 'assignments': len(assignments)})
    return {'release_id': release, 'status': 'ACTIVE', 'assignments': len(assignments), 'original_nodes_modified': 0}


def rollback(output):
    receipt = json.loads((output / 'overlay.json').read_text(encoding='utf-8'))
    with connect('private') as driver:
        with driver.session(database='neo4j') as session:
            result = session.run('MATCH (r:EntityAlignmentRelease {id:$id,scope:"admin_uploads"}) '
                                'SET r.status="ROLLED_BACK" RETURN r.id AS id', id=receipt['release_id']).data()
    atomic_json(output / 'overlay.json', {**receipt, 'status': 'ROLLED_BACK'})
    return {'status': 'ROLLED_BACK', 'releases': len(result), 'original_nodes_modified': 0}


def candidates(output, model_dir, review=False):
    """Offline local embeddings, then explicitly enabled optional provider review."""
    from ..embedding import E5Embedding
    plan = json.loads((output / 'private-plan.json').read_text(encoding='utf-8'))
    entities = [{**row, 'kind': row['entityKind'], 'canonical_id': row['canonicalId'],
                 'alignment_scope': row['alignmentScope'], 'alignment_release': plan['snapshot_sha256']}
                for row in plan['assignments']]
    embedding = E5Embedding(model_dir)
    rows = similarity_candidates(entities, embedding)
    if review:
        adapter = SemanticReview.configured(os.environ)
        by_id = {entity['id']: entity for entity in entities}
        for row in rows[:10]:
            row['semantic_review'] = adapter.review(by_id[row['left_id']], by_id[row['right_id']])
    result = {'embedding_signature': embedding.signature, 'status': 'REVIEW_REQUIRED',
              'merge_authorized': False, 'candidates': rows}
    atomic_json(output / 'candidates.json', result)
    return {'candidates': len(rows), 'merge_authorized': False, 'model_review_requested': review}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument('--audit', type=Path, help='New backup directory (read-only DB operations)')
    group.add_argument('--apply', type=Path, help='Audited directory; append a versioned private identity overlay')
    group.add_argument('--rollback', type=Path, help='Audited directory; deactivate only its identity overlay')
    group.add_argument('--candidates', type=Path, help='Audited directory; compute local embedding review candidates only')
    parser.add_argument('--model-dir', type=Path, default=RAG_ROOT / 'data/model')
    parser.add_argument('--semantic-review', action='store_true', help='Review up to 10 candidates using explicitly enabled existing AI_* provider')
    args = parser.parse_args()
    result = (audit(args.audit) if args.audit else apply(args.apply) if args.apply else
              rollback(args.rollback) if args.rollback else candidates(args.candidates, args.model_dir, args.semantic_review))
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
