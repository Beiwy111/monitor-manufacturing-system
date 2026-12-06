"""Clone the explicitly mapped local Dify apps; never update an original app/workflow/key."""
import json,sys

def container_main():
    sys.path.insert(0,'/app/api')
    from gevent import monkey
    monkey.patch_all()
    import uuid,hashlib
    from sqlalchemy import select,inspect
    from sqlalchemy.orm import Session
    from app_factory import create_app
    from extensions.ext_database import db
    from models.model import App,ApiToken
    from models.workflow import Workflow
    from models.tools import WorkflowToolProvider
    from graphon.variables import SecretVariable
    payload=json.load(sys.stdin);assert payload['project']=='mes-training-20261130'
    _,app=create_app()
    with app.app_context(),app.test_request_context('/'),Session(db.engine,expire_on_commit=False) as session:
        originals=[];apps={};providers={};mapping={};records={}
        def values(obj):return {p.key:getattr(obj,p.key) for p in inspect(type(obj)).column_attrs}
        def digest(obj):return hashlib.sha256(json.dumps(values(obj),sort_keys=True,default=str).encode()).hexdigest()
        def copy(obj):
            result=type(obj).__mapper__.class_manager.new_instance()
            for key,value in values(obj).items():setattr(result,key,value)
            result.id=str(uuid.uuid4());session.add(result);return result
        def remember(obj):originals.append((type(obj),obj.id,digest(obj)))
        for role,expected in payload['apps'].items():
            old=session.get(App,expected['app_id']);assert old and old.name==expected['name'] and old.name.endswith('（第五阶段）');remember(old)
            assert session.scalar(select(App).where(App.tenant_id==old.tenant_id,App.name=='MES实训20261130 '+role)) is None,'Training apps already exist: use recorded bindings'
            new=copy(old);new.name='MES实训20261130 '+role;new.enable_site=False;new.is_public=False;new.is_universal=False;new.workflow_id=None;apps[role]=(old,new);mapping[old.id]=new.id;records[role]={'app_id':new.id,'name':new.name}
            provider=session.scalar(select(WorkflowToolProvider).where(WorkflowToolProvider.app_id==old.id))
            if provider:
                remember(provider);created=copy(provider);created.app_id=new.id;created.name=provider.name+'_training_20261130';created.label=provider.label+'（实训）';providers[role]=created;mapping[provider.id]=created.id;mapping[provider.name]=created.name;records[role]['tool_id']=created.id
        session.flush()
        for role,(old,new) in apps.items():
            versions=session.scalars(select(Workflow).where(Workflow.app_id==old.id,((Workflow.id==old.workflow_id)|(Workflow.version=='draft')))).all()
            assert versions and old.workflow_id
            for source in versions:
                remember(source);target=copy(source);target.app_id=new.id
                graph=source.graph
                for before,after in mapping.items():graph=graph.replace(before,after)
                graph=graph.replace('host.docker.internal:18082','host.docker.internal:28082').replace('host.docker.internal:18081','host.docker.internal:28081')
                assert 'host.docker.internal:18082' not in graph and 'host.docker.internal:18081' not in graph
                target.graph=graph;target._environment_variables='{}';target.environment_variables=[SecretVariable(id=str(uuid.uuid4()),name='ROLE_API_KEY',value=payload['keys'][role],selector=['env','ROLE_API_KEY'])]
                if source.id==old.workflow_id:new.workflow_id=target.id
            token=ApiToken(type='app',token=ApiToken.generate_api_key('app-',32,session=session),app_id=new.id,tenant_id=new.tenant_id);session.add(token);records[role]['api_key']=token.token
        session.flush()
        for cls,identifier,expected in originals:
            obj=session.get(cls,identifier);session.refresh(obj);assert digest(obj)==expected,'Original Dify data changed: rollback'
        session.commit()
        print('TRAINING_RESULT:'+json.dumps({'project':payload['project'],'apps':records,'originalRowsPreserved':len(originals)}))

def local_main():
    import argparse,secrets,subprocess
    from pathlib import Path
    import pymysql
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((a.stage/'stack-private.json').read_text());assert cfg['project']=='mes-training-20261130';target=a.stage/'assistant-bindings.private.json';assert not target.exists(),'Use existing training bindings'
    binding=json.loads((root/'backend/assistant/agents/bindings.stage5.local.json').read_text(encoding='utf8'));keys={role:secrets.token_hex(24) for role in ['BOOTSTRAP',*binding['apps']]}
    payload={'project':cfg['project'],'apps':binding['apps'],'keys':keys};subprocess.run(['docker','cp',str(Path(__file__).resolve()),'mes-dify-local-api-1:/tmp/clone-mes-training-apps.py'],check=True,capture_output=True)
    r=subprocess.run(['docker','exec','-i','mes-dify-local-api-1','python','/tmp/clone-mes-training-apps.py','--container'],input=json.dumps(payload).encode(),capture_output=True,timeout=150)
    lines=[line for line in r.stdout.decode(errors='replace').splitlines() if line.startswith('TRAINING_RESULT:')]
    if r.returncode or not lines:
        error=r.stderr.decode(errors='replace')
        for value in keys.values():error=error.replace(value,'[redacted]')
        (a.stage/'checks/dify-clone-errors.log').write_text(error,encoding='utf8');raise RuntimeError('Scoped Dify clone failed; diagnostics saved')
    result=json.loads(lines[-1].split(':',1)[1]);result['keys']=keys;target.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf8')
    with pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_read',password=cfg['readPassword'],database='mes_training') as db:
        q=db.cursor();q.execute('SELECT order_id FROM customer_order ORDER BY order_id');orders=','.join(str(row[0]) for row in q.fetchall())
    env={'MES_TRAINING_PROJECT':cfg['project'],'MES_AGENT_JDBC_URL':'jdbc:mysql://mysql-primary:3306/mes_training?serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true','MES_AGENT_JDBC_USER':'mes_training_read','MES_AGENT_JDBC_PASSWORD':cfg['readPassword'],'MES_AGENT_ALLOWED_ORDER_IDS':orders,'MES_TRAINING_DIFY_APP_ID':result['apps']['SUP']['app_id'],'MES_WORKBENCH_DIFY_API_KEY':result['apps']['SUP']['api_key'],'MES_KNOWLEDGE_API_KEY':keys['KNOWLEDGE'],'MES_TRAINING_DATA_ROOT':'/var/lib/mes/assistant'}
    env.update({'MES_AGENT_'+role+'_KEY':value for role,value in keys.items() if role!='KNOWLEDGE'})
    (a.stage/'assistant.env').write_text(''.join(k+'='+v+'\n' for k,v in env.items()),encoding='utf8')
    print(json.dumps({'trainingApps':len(result['apps']),'originalRowsPreserved':result['originalRowsPreserved'],'privateBindingsExternal':True}))
if __name__=='__main__':
    if '--container' in sys.argv:container_main()
    else:local_main()
