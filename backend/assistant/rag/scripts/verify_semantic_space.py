"""Export actual read-only semantic endpoint responses for renderer verification.

Run from rag with PYTHONPATH=src. Does not mutate vectors, graphs, jobs or sources.
"""
import json
import sqlite3
import time
from contextlib import contextmanager
from pathlib import Path
from types import SimpleNamespace

from dotenv import dotenv_values
from fastapi.testclient import TestClient

from mes_knowledge.api import create_app
from mes_knowledge.cli import open_store, settings_from_file
from mes_knowledge.config import RAG_ROOT


def main():
    settings = settings_from_file(RAG_ROOT.parent/'deploy/.env.knowledge.local')
    private = dotenv_values(RAG_ROOT.parent/'deploy/.env.ingestion.local', interpolate=False)
    store = open_store(settings)
    directory = settings.data_dir/'semantic-space-verification'
    directory.mkdir(exist_ok=True)

    @contextmanager
    def connect():
        database = sqlite3.connect((settings.data_dir/'private-ingestion/uploads.sqlite3').resolve().as_uri()+'?mode=ro', uri=True)
        try:
            yield database
        finally:
            database.close()

    ingestion = SimpleNamespace(connect=connect, indexes=SimpleNamespace(vector=store.client), embedding=store.embedding)
    app = create_app(store, settings.api_key.get_secret_value(), ingestion=ingestion,
                     ingestion_key=private['MES_KNOWLEDGE_INGESTION_API_KEY'])
    # No lifespan context: this verification must not start or mutate the upload queue.
    client = TestClient(app)
    report = {}
    try:
        for scope in ('public', 'uploads', 'all'):
            key = settings.api_key.get_secret_value() if scope == 'public' else private['MES_KNOWLEDGE_INGESTION_API_KEY']
            start = time.perf_counter()
            response = client.get('/internal/knowledge/space', params={'scope': scope}, headers={'Authorization': 'Bearer '+key})
            if response.status_code != 200:
                raise RuntimeError('Actual semantic endpoint failed: '+scope+' '+str(response.status_code))
            result = response.json()
            (directory/('semantic-space-'+scope+'.json')).write_text(json.dumps(result, ensure_ascii=False), encoding='utf-8')
            cached = client.get('/internal/knowledge/space', params={'scope': scope}, headers={'Authorization': 'Bearer '+key})
            assert cached.status_code == 200 and cached.json()['cacheHit'] and cached.json()['points'] == result['points']
            report[scope] = {'status': result['status'], 'total': result['total'], 'clusters': len(result['clusters']),
                             'revision': result['revision'], 'cacheHitVerified': True,
                             'elapsedSecondsIncludingCacheCheck': round(time.perf_counter()-start, 3),
                             'explainedVariance': result['explainedVariance']}
        assert report['all']['total'] == report['public']['total']+report['uploads']['total']
        (directory/'verification.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
        print(json.dumps(report, indent=2))
    finally:
        client.close(); store.client.close()


if __name__ == '__main__':
    main()
