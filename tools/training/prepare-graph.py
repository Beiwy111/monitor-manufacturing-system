"""Private credentials and explicit sample scope for the existing business-graph implementation."""
import argparse,json,secrets
from pathlib import Path
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--order-id',type=int);a=p.parse_args();c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130'
    for key in ['neo4jPassword','graphExportKey']:c.setdefault(key,secrets.token_hex(32))
    (a.stage/'stack-private.json').write_text(json.dumps(c,indent=2),encoding='utf8');env=dict(line.split('=',1) for line in (a.stage/'stack.env').read_text().splitlines() if '=' in line);env.update(NEO4J_TRAINING_PASSWORD=c['neo4jPassword'],TRAINING_GRAPH_EXPORT_KEY=c['graphExportKey']);env.setdefault('TRAINING_GRAPH_ENABLED','false');env.setdefault('TRAINING_GRAPH_ORDER_IDS','')
    if a.order_id is not None:
        assert 0<a.order_id<2**63;env.update(TRAINING_GRAPH_ENABLED='true',TRAINING_GRAPH_ORDER_IDS=str(a.order_id))
    (a.stage/'stack.env').write_text(''.join(k+'='+v+'\n' for k,v in env.items()),encoding='utf8');print(json.dumps({'privateGraphConfigured':True,'enabled':env['TRAINING_GRAPH_ENABLED']=='true','explicitSampleScope':bool(env['TRAINING_GRAPH_ORDER_IDS'])}))
if __name__=='__main__':main()
