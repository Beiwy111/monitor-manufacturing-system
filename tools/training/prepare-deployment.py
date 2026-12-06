"""Create a public build context and env-only training config; never package local secrets."""
import argparse,json,shutil,xml.etree.ElementTree as ET
from pathlib import Path
import yaml
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130'
    build=a.stage/'deployment';resources=build/'resources';resources.mkdir(parents=True,exist_ok=True)
    for source in (root/'backend/src/main/resources').iterdir():
        if source.name.startswith('application'):continue
        if source.is_dir():shutil.copytree(source,resources/source.name,dirs_exist_ok=True)
        else:shutil.copy2(source,resources/source.name)
    data=yaml.safe_load((root/'backend/src/main/resources/application.yaml').read_text(encoding='utf8'))
    data['spring'].pop('config',None)
    data['spring']['datasource']={'url':'${MYSQL_PRIMARY_URL}','username':'${MYSQL_APP_USER}','password':'${MYSQL_APP_PASSWORD}'}
    data['spring']['data']['redis'].update(host='${REDIS_HOST}',port='${REDIS_PORT:6379}',database=0)
    data['auth']['jwt-secret']='${MES_JWT_SECRET}'
    data['file']={'upload':{'path':'/var/lib/mes/uploads/'}}
    data['server']={'port':8088,'tomcat':{'threads':{'max':64,'min-spare':4}},'error':{'include-message':'never'}}
    data['mybatis']['configuration']['log-impl']='org.apache.ibatis.logging.nologging.NoLoggingImpl'
    data['deepseek']['api-key']='${DEEPSEEK_API_KEY:}';data['deepseek-finance']['enabled']=False;data['qwen']['enabled']=False;data['ai']['api-key']='${AI_API_KEY:}'
    data['yolo'].update(enabled=False,mock=False,**{'base-url':'http://yolo-optional:8000','project-dir':'/var/lib/mes/yolo'})
    data['mes']={'demo':{'enabled':False},'face':{'enabled':False},'instance-id':'${MES_INSTANCE_ID}','runtime':{'persistence-enabled':True},'training':{'enabled':True,'service-secret':'${MES_SERVICE_SECRET}',
        'cluster':{'enabled':True},'acceptance':{'enabled':'${TRAINING_ACCEPTANCE_ENABLED:false}'},'events':{'enabled':True},'exports':{'enabled':True},'metrics':{'enabled':True},'realtime':{'enabled':True,'allowed-origin':'http://127.0.0.1:28090'},
        'notifications':{'enabled':True,'url':'http://notification-service:8092'},'rabbit':{'host':'rabbitmq','port':5672,'username':'${RABBITMQ_USER}','password':'${RABBITMQ_PASSWORD}'},
        'cache':{'enabled':True,'host':'memcached','port':11211},'integration':{'enabled':True,'rmi-host':'integration-service','registry-port':2199,'soap-url':'http://integration-service:28095/soap'},
        'datasource':{'enabled':True,'replica-url':'jdbc:mysql://mysql-replica:3306/mes_training?serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&connectTimeout=800&socketTimeout=1200','replica-user':'mes_training_read','replica-password':'${MYSQL_READ_PASSWORD}'}}}
    data['assistant']={'workbench-url':'http://assistant-gateway:28083'}
    data['mes']['training']['graph']={'enabled':'${TRAINING_GRAPH_ENABLED:false}','url':'http://neo4j:7474','password':'${NEO4J_TRAINING_PASSWORD:}'}
    data['assistant']['v2']={'graph-export':{'enabled':'${TRAINING_GRAPH_ENABLED:false}','bearer-key':'${TRAINING_GRAPH_EXPORT_KEY:}','allowed-order-ids':'${TRAINING_GRAPH_ORDER_IDS:}'}}
    (resources/'application.yaml').write_text(yaml.safe_dump(data,allow_unicode=True,sort_keys=False),encoding='utf8')
    ET.register_namespace('','http://maven.apache.org/POM/4.0.0');ns={'m':'http://maven.apache.org/POM/4.0.0'};tree=ET.parse(a.stage/'checks/pom.xml');b=tree.getroot().find('m:build',ns)
    b.find('m:directory',ns).text=str(build/'target').replace('\\','/')
    resource=b.find('m:resources/m:resource/m:directory',ns);resource.text=str(resources).replace('\\','/')
    tree.write(build/'pom.xml',encoding='utf-8',xml_declaration=True)
    env=(a.stage/'stack.env').read_text(encoding='utf8');values={'MYSQL_APP_PASSWORD':c['appPassword'],'MYSQL_READ_PASSWORD':c['readPassword'],'MES_JWT_SECRET':c['jwtSecret'],'TRAINING_ACCEPTANCE_ENABLED':'true','TRAINING_CONFIG_DIR':str(a.stage).replace('\\','/')}
    # No secrets in source or build context: only the external deployment env receives them.
    existing={line.split('=',1)[0] for line in env.splitlines() if '=' in line}
    with (a.stage/'stack.env').open('a',encoding='utf8') as f:
        for k,v in values.items():
            if k not in existing:f.write(k+'='+v+'\n')
    if not (a.stage/'nginx-active.conf').exists():shutil.copy2(root/'backend/deploy/training/nginx/round-robin.conf',a.stage/'nginx-active.conf')
    print(json.dumps({'publicResourcesPrepared':True,'localProfilesExcluded':True,'privateEnvExternal':True}))
if __name__=='__main__':main()
