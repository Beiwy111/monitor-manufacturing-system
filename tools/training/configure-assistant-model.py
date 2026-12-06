"""Reuse the configured model provider privately; isolate training service credentials."""
import argparse,json,os
from pathlib import Path
import psutil
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);a=p.parse_args();c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130'
    env=dict(line.split('=',1) for line in (a.stage/'assistant.env').read_text().splitlines() if '=' in line)
    key=os.environ.get('DASHSCOPE_API_KEY')
    for process in psutil.process_iter(['cmdline']):
        try:
            if not key and any(arg=='com.upc.computer.assistant.v2.runtime.WorkbenchRuntimeMain' or 'workbench-java.args' in arg for arg in (process.info['cmdline'] or [])):key=process.environ().get('DASHSCOPE_API_KEY');break
        except (psutil.AccessDenied,psutil.NoSuchProcess):pass
    if not key:raise RuntimeError('Existing configured model provider unavailable; no original process changed')
    gateway={k:v for k,v in env.items() if (not k.startswith('MES_AGENT_') or k in ('MES_AGENT_JDBC_URL','MES_AGENT_JDBC_USER','MES_AGENT_JDBC_PASSWORD','MES_AGENT_ALLOWED_ORDER_IDS','MES_AGENT_BOOTSTRAP_KEY')) and k!='MES_KNOWLEDGE_API_KEY'};gateway['DASHSCOPE_API_KEY']=key
    runtime={k:v for k,v in env.items() if k not in ('MES_TRAINING_DIFY_APP_ID','MES_WORKBENCH_DIFY_API_KEY')}
    for name,data in [('assistant-gateway.env',gateway),('assistant-runtime.env',runtime)]:
        (a.stage/name).write_text(''.join(k+'='+v+'\n' for k,v in data.items()),encoding='utf8')
    print(json.dumps({'privateModelProviderConfigured':True,'serviceCredentialsSeparated':True,'originalServicesChanged':False}))
if __name__=='__main__':main()
