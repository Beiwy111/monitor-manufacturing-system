"""Read-only PCA/KDE versus UMAP experiment; raw vectors never go to disk.

Production has no UMAP dependency. Run in an isolated environment with umap-learn
and access to the existing rag dependencies. Reports live under ignored data/.
"""
import argparse
import json
import sqlite3
import time
from contextlib import contextmanager
from types import SimpleNamespace

import numpy as np

from mes_knowledge.cli import open_store, settings_from_file
from mes_knowledge.config import RAG_ROOT
from mes_knowledge.semantic_space import SemanticSpace, density_landscape, project


def neighbors(values, k=10):
    distances = np.sum((values[:, None, :]-values[None, :, :])**2, axis=2)
    np.fill_diagonal(distances, np.inf)
    return np.argsort(distances, axis=1)[:, :min(k, len(values)-1)]


def overlap(original, projected):
    return float(np.mean([len(set(a) & set(b))/len(a) for a, b in zip(original, projected)]))


def peak_count(heights):
    core = heights[1:-1, 1:-1]
    peaks = core > .05
    for dy in range(3):
        for dx in range(3):
            if dx != 1 or dy != 1:
                peaks &= core >= heights[dy:dy+len(core), dx:dx+len(core)]
    return int(peaks.sum())


def previous_density(xy):
    minimum, maximum = xy.min(axis=0), xy.max(axis=0)
    pad = np.maximum((maximum-minimum)*.12, .05)
    minimum, maximum = minimum-pad, maximum+pad
    xx, yy = np.meshgrid(np.linspace(minimum[0], maximum[0], 32), np.linspace(minimum[1], maximum[1], 32))
    bandwidth = max(float(np.mean(np.std(xy, axis=0))) * len(xy)**(-1/6), .025)
    grid = np.column_stack([xx.ravel(), yy.ravel()])
    densities = np.exp(-np.sum((grid[:, None, :]-xy[None, :, :])**2, axis=2)/(2*bandwidth**2)).sum(axis=1)
    heights = (densities/densities.max()).reshape(32, 32)
    return {'size': 32, 'bandwidth': bandwidth, 'peakCount': peak_count(heights)}, heights


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--umap', action='store_true')
    args = parser.parse_args()
    settings = settings_from_file(RAG_ROOT.parent/'deploy/.env.knowledge.local')
    store = open_store(settings)

    @contextmanager
    def connect():
        database = sqlite3.connect((settings.data_dir/'private-ingestion/uploads.sqlite3').resolve().as_uri()+'?mode=ro', uri=True)
        try:
            yield database
        finally:
            database.close()

    ingestion = SimpleNamespace(connect=connect, indexes=SimpleNamespace(vector=store.client), embedding=store.embedding)
    engine = SemanticSpace(store, ingestion)
    try:
        rows, _, _, error = engine._records('all', engine._state('all', None, None))
        if error or len(rows) < 12:
            raise RuntimeError('Comparable authorized vectors unavailable')
        matrix = np.asarray([row['vector'] for row in rows], dtype=np.float64)
        matrix /= np.linalg.norm(matrix, axis=1)[:, None]
        original = neighbors(matrix)
        start = time.perf_counter()
        result = project(rows)
        elapsed = time.perf_counter()-start
        xy = np.asarray([point['position'][:2] for point in result['points']])
        previous, old_heights = previous_density(xy)
        landscape = result['landscape']
        report = {'actualVectorCount': len(rows), 'dimension': matrix.shape[1], 'scope': 'all',
                  'original': previous, 'pca': {'elapsedSeconds': round(elapsed, 3),
                    'explainedVariance2D': sum(result['explainedVariance'][:2]),
                    'neighborRecall10': overlap(original, neighbors(xy)),
                    **{key: landscape[key] for key in ('size', 'bandwidth', 'bandwidthFactor', 'peakCount')}},
                  'topics': [{key: cluster[key] for key in ('label', 'count', 'documentCount', 'keywords')} for cluster in result['clusters']]}
        panels = [('Previous PCA / KDE 32', old_heights), ('PCA / CV KDE 64', np.asarray(landscape['heights']).reshape(64, 64))]
        if args.umap:
            import umap
            start = time.perf_counter()
            nonlinear = umap.UMAP(n_neighbors=15, min_dist=.15, n_components=2, metric='cosine', random_state=42,
                                  n_jobs=1).fit_transform(matrix)
            terrain = density_landscape(nonlinear, np.zeros(len(rows), dtype=int), [0], {0: 'all'})
            report['umap'] = {'version': umap.__version__, 'nNeighbors': 15, 'minDist': .15, 'seed': 42,
                              'elapsedSeconds': round(time.perf_counter()-start, 3),
                              'neighborRecall10': overlap(original, neighbors(nonlinear)),
                              'peakCount': terrain['peakCount'],
                              'limitation': 'UMAP distances and density are distorted; the apparent peaks are not additional evidence.'}
            panels.append(('UMAP / CV KDE 64', np.asarray(terrain['heights']).reshape(64, 64)))
        directory = settings.data_dir/'semantic-space-verification'
        directory.mkdir(exist_ok=True)
        (directory/'terrain-projection-comparison.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
        from PIL import Image, ImageDraw
        image = Image.new('RGB', (360*len(panels), 400), 'white')
        draw = ImageDraw.Draw(image)
        stops = np.array([[237, 246, 251], [140, 210, 219], [39, 159, 156], [70, 104, 192], [89, 63, 156]])
        for index, (title, heights) in enumerate(panels):
            scaled = np.clip(heights*4, 0, 4)
            low = np.minimum(scaled.astype(int), 3)
            colors = stops[low]*(1-(scaled-low)[..., None])+stops[low+1]*(scaled-low)[..., None]
            tile = Image.fromarray(colors.astype('uint8')).resize((330, 330), Image.Resampling.BILINEAR)
            image.paste(tile, (index*360+15, 45))
            draw.text((index*360+15, 15), title, fill='#17324d')
        image.save(directory/'terrain-projection-comparison.png')
        print(json.dumps(report, ensure_ascii=True, indent=2))
    finally:
        store.client.close()


if __name__ == '__main__':
    main()
