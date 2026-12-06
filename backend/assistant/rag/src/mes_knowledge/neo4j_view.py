"""Bounded, read-only Neo4j snapshots. No client-supplied Cypher or credentials."""
import hashlib
import json
import threading

from neo4j import READ_ACCESS
from .catalog import CatalogChanged
from .graph.search import GraphSearch
from .retrieval import Busy

NODE_LIMIT, EDGE_LIMIT = 2000, 5000
PROPERTY_KEYS = set(('id key name title text quote statement relation kind page location metadata '
                     'jobId chunkId chunk_id document_id document_version graph_release vector_release '
                     'reviewStatus review_status extractionMethod canonicalId canonical_id entityKind '
                     'alignmentStatus alignment_status aliases source_url authority_type scope').split())


def safe_properties(properties):
    result = {}
    for key, value in properties.items():
        if key not in PROPERTY_KEYS or value is None:
            continue
        if isinstance(value, str):
            cap = 1500 if key in {'text','quote','statement','metadata'} else 500
            result[key] = value[:cap]
            if len(value) > cap:
                result[key+'Truncated'] = True
        elif isinstance(value, (bool, int, float)):
            result[key] = value
        elif isinstance(value, list) and all(isinstance(item, str) for item in value):
            result[key] = [item[:200] for item in value[:30]]
    return result


def upload_ids(actor, document_id):
    ids = sorted(row['id'] for row in actor.list() if row['status'] == 'completed')
    if document_id is not None:
        if document_id not in ids:
            raise LookupError('Completed owned upload unavailable')
        return [document_id]
    return ids


def graph_response(scope, documents, nodes, edges, counts):
    nodes = [{**node, 'properties':safe_properties(node['properties'])} for node in nodes[:NODE_LIMIT]]
    visible = {node['id'] for node in nodes}
    edges = [{**edge, 'properties':safe_properties(edge['properties'])} for edge in edges[:EDGE_LIMIT]
             if edge['source'] in visible and edge['target'] in visible]
    body = {'source':'neo4j','scope':scope,'status':'READY' if nodes else 'EMPTY',
            'documents':documents,'nodes':nodes,'edges':edges,'counts':counts,
            'truncated':counts['nodes']>len(nodes) or counts['edges']>len(edges),
            'limits':{'nodes':NODE_LIMIT,'edges':EDGE_LIMIT}}
    body['revision'] = hashlib.sha256(json.dumps(body,sort_keys=True,ensure_ascii=False).encode()).hexdigest()
    return body


class Neo4jView:
    def __init__(self, store, graph, ingestion):
        self.store, self.graph, self.ingestion = store, graph, ingestion
        self.slots = threading.BoundedSemaphore(2)

    def get(self, scope, document_id=None, owner=None):
        if scope not in {'public','uploads'}:
            raise ValueError('Invalid graph scope')
        if not self.slots.acquire(blocking=False):
            raise Busy('Graph snapshot busy')
        try:
            return self._get(scope, document_id, owner)
        finally:
            self.slots.release()

    def _get(self, scope, document_id, owner):
        if scope == 'uploads':
            if not isinstance(owner,int) or isinstance(owner,bool) or owner <= 0:
                raise ValueError('Authenticated owner required')
            if self.ingestion is None:
                raise RuntimeError('Upload service unavailable')
            actor = self.ingestion.scoped(owner)
            all_ids = upload_ids(actor, None)
            ids = upload_ids(actor, document_id)
            driver = self.ingestion.indexes.graph
            params = {'ids':ids,'all_ids':all_ids}
            condition = lambda name: f'{name}:UploadNode AND {name}.jobId IN $ids'
            document_query = ('MATCH (d:UploadDocument) WHERE d.jobId IN $all_ids '
                              'RETURN d.jobId AS id,d.name AS title ORDER BY title LIMIT 2000')
            def recheck():
                if upload_ids(actor, None) != all_ids:
                    raise CatalogChanged('Upload ownership/publication changed')
        else:
            manifest = self.store.active()
            release = GraphSearch(self.store,self.graph).manifest(manifest['release_id'])['graph_release_id']
            allowed = sorted(doc['id'] for doc in manifest['documents'] if doc['id'] not in self.store.withdrawn())
            if document_id is not None and document_id not in allowed:
                raise LookupError('Published public document unavailable')
            params = {'release':release,'ids':[document_id] if document_id else allowed,'all_ids':allowed}
            driver = self.graph.driver
            condition = lambda name: (f'{name}:GraphNode AND {name}.graph_release=$release AND '
                f'({name}.document_id IN $ids OR ({name}:Entity AND EXISTS {{ '
                f'MATCH ({name})-[:SUBJECT_OF|OBJECT]-(claim:Claim) '
                'WHERE claim.graph_release=$release AND claim.document_id IN $ids }))')
            document_query = ('MATCH (d:Document {graph_release:$release}) WHERE d.document_id IN $all_ids '
                              'RETURN d.document_id AS id,d.title AS title ORDER BY title LIMIT 2000')
            def recheck():
                now = self.store.active()
                if (now['release_id'] != manifest['release_id'] or
                    sorted(doc['id'] for doc in now['documents'] if doc['id'] not in self.store.withdrawn()) != allowed or
                    GraphSearch(self.store,self.graph).manifest(now['release_id'])['graph_release_id'] != release):
                    raise CatalogChanged('Public graph changed')
        if driver is None:
            raise RuntimeError('Neo4j unavailable')
        with driver.session(database='neo4j', default_access_mode=READ_ACCESS) as session:
            with session.begin_transaction(timeout=15) as tx:
                documents = tx.run(document_query, **params).data()
                # The list uses all authorized documents even when the canvas selects one.
                node_count = tx.run(f'MATCH (n) WHERE {condition("n")} RETURN count(n) AS total', **params).single()['total']
                edge_count = tx.run(f'MATCH (a)-[r]->(b) WHERE {condition("a")} AND {condition("b")} '
                                    'RETURN count(r) AS total', **params).single()['total']
                nodes = tx.run(f'MATCH (n) WHERE {condition("n")} '
                    'RETURN elementId(n) AS id,labels(n) AS labels,properties(n) AS properties '
                    'ORDER BY CASE WHEN n:Document OR n:UploadDocument THEN 0 '
                    'WHEN n:Entity OR n:UploadEntity THEN 1 ELSE 2 END,elementId(n) LIMIT $cap',
                    cap=NODE_LIMIT, **params).data()
                edges = tx.run('MATCH (a)-[r]->(b) WHERE elementId(a) IN $visible AND elementId(b) IN $visible '
                    'RETURN elementId(r) AS id,elementId(a) AS source,elementId(b) AS target,type(r) AS type,properties(r) AS properties '
                    'ORDER BY elementId(r) LIMIT $cap', visible=[node['id'] for node in nodes],cap=EDGE_LIMIT).data()
        recheck()
        return graph_response(scope,documents,nodes,edges,{'nodes':node_count,'edges':edge_count,
            'documents':1 if document_id else len(documents)})
