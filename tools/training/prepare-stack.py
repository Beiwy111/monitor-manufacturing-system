"""Provision private input files for a NEW training Compose project, never original services."""
import argparse, json, os, re, secrets, subprocess
from pathlib import Path
import yaml

def portable_dump(text):
    # MySQL 8.0 mysqldump wraps trigger bodies in executable comments. 8.4's
    # client splits a single SIGNAL body at its trailing semicolon inside that
    # comment. Keep the exact body, remove only the dump wrappers/terminator.
    pattern=r'/\*!50003 CREATE\*/ /\*!50017 (DEFINER=.*?)\*/ /\*!50003 (TRIGGER .*?) \*/;;'
    return re.sub(pattern,lambda m:'CREATE '+m[1].strip()+' '+m[2].rstrip().removesuffix(';')+';;',text)

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--stage',type=Path,required=True);args=parser.parse_args()
    root=Path(__file__).resolve().parents[2];stage=args.stage.resolve()
    if root==stage or root in stage.parents:raise ValueError('Private data must stay outside the repository')
    stage.mkdir(exist_ok=True,parents=True);config=stage/'stack-private.json'
    if config.exists():raise ValueError('Private stack already initialized; refusing to overwrite secrets or data')
    for kind in ('container','volume'):
        existing=subprocess.run(['docker',kind,'ls','-q','--filter','label=com.docker.compose.project=mes-training-20261130'],capture_output=True,timeout=15)
        if existing.returncode or existing.stdout.strip():raise ValueError('Training project already exists or Docker unavailable; use its recorded private stage, never create conflicting credentials')
    p=root/'backend/src/main/resources';ds=yaml.safe_load((p/'application.yaml').read_text(encoding='utf-8-sig'))['spring']['datasource'];ds.update(yaml.safe_load((p/'application-local.yaml').read_text(encoding='utf-8-sig'))['spring']['datasource'])
    def resolve(value):return re.sub(r'\$\{([^}:]+):([^}]*)\}',lambda m:os.environ.get(m[1],m[2]),value)
    original=stage/'original-business-before.sql';env=os.environ.copy();env['MYSQL_PWD']=resolve(ds['password'])
    with original.open('wb') as output:
        p=subprocess.run([r'D:/MySQL/MySQL Server 8.0/bin/mysqldump.exe','--host=127.0.0.1','--user='+resolve(ds['username']),'--single-transaction','--skip-lock-tables','--no-tablespaces','--set-gtid-purged=OFF','--default-character-set=utf8mb4','display_manufacturing'],stdout=output,stderr=subprocess.PIPE,env=env)
    assert p.returncode==0,'Read-only source backup failed'
    runtime=subprocess.check_output(['redis-cli','--raw','GET','mes:runtime:state']).rstrip(b'\r\n');json.loads(runtime)
    (stage/'redis-runtime-before.json').write_bytes(runtime)
    cfg={'project':'mes-training-20261130','database':'mes_training','dataDir':str(stage/'data')}
    for name in ['primaryRootPassword','replicaRootPassword','appPassword','readPassword','notificationPassword','replicationPassword','rabbitPassword','serviceSecret','jwtSecret','neo4jPassword','graphExportKey']:cfg[name]=secrets.token_hex(16 if name=='replicationPassword' else 32)
    cfg['rabbitUser']='mes_training';config.write_text(json.dumps(cfg,indent=2),encoding='utf8')
    data=stage/'data';init=data/'init';init.mkdir(parents=True)
    dump=portable_dump(original.read_text(encoding='utf8').replace('`display_manufacturing`.','`mes_training`.'))
    (init/'10-core-copy.sql').write_text('CREATE DATABASE IF NOT EXISTS mes_training CHARACTER SET utf8mb4;\nUSE mes_training;\n'+dump,encoding='utf8')
    grants=f"""CREATE DATABASE IF NOT EXISTS mes_notifications CHARACTER SET utf8mb4;
CREATE USER 'mes_training_app'@'%' IDENTIFIED BY '{cfg['appPassword']}';
GRANT SELECT,INSERT,UPDATE,DELETE ON mes_training.* TO 'mes_training_app'@'%';
CREATE USER 'mes_training_read'@'%' IDENTIFIED BY '{cfg['readPassword']}';
GRANT SELECT,SHOW VIEW ON mes_training.* TO 'mes_training_read'@'%';
CREATE USER 'mes_training_notification'@'%' IDENTIFIED BY '{cfg['notificationPassword']}';
GRANT SELECT,INSERT,UPDATE,DELETE ON mes_notifications.* TO 'mes_training_notification'@'%';
CREATE USER 'mes_training_replication'@'%' IDENTIFIED BY '{cfg['replicationPassword']}';
GRANT REPLICATION SLAVE ON *.* TO 'mes_training_replication'@'%';
"""
    (init/'20-training-users.sql').write_text(grants,encoding='utf8')
    runtime_sql=(root/'sql/training/003_core_task_persistence.sql').read_text(encoding='utf8')
    # JSON bytes encoded as hex: no shell interpolation or SQL string escaping.
    (init/'30-runtime-copy.sql').write_text('USE mes_training;\n'+runtime_sql+"\nINSERT INTO mes_core_runtime_state(state_key,state_version,state_json) VALUES ('core',0,CONVERT(0x"+runtime.hex()+" USING utf8mb4));\n",encoding='utf8')
    values={'TRAINING_PROJECT':cfg['project'],'TRAINING_CONFIG_DIR':str(stage).replace('\\','/'),'TRAINING_DATA_DIR':str(data).replace('\\','/'),'MYSQL_PRIMARY_ROOT_PASSWORD':cfg['primaryRootPassword'],'MYSQL_REPLICA_ROOT_PASSWORD':cfg['replicaRootPassword'],'MYSQL_APP_PASSWORD':cfg['appPassword'],'MYSQL_READ_PASSWORD':cfg['readPassword'],'MES_JWT_SECRET':cfg['jwtSecret'],'RABBITMQ_USER':cfg['rabbitUser'],'RABBITMQ_PASSWORD':cfg['rabbitPassword'],'NOTIFICATION_DB_PASSWORD':cfg['notificationPassword'],'MES_SERVICE_SECRET':cfg['serviceSecret']}
    values.update(NEO4J_TRAINING_PASSWORD=cfg['neo4jPassword'],TRAINING_GRAPH_EXPORT_KEY=cfg['graphExportKey'],TRAINING_GRAPH_ENABLED='false',TRAINING_GRAPH_ORDER_IDS='')
    (stage/'stack.env').write_text('\n'.join(k+'='+v for k,v in values.items())+'\n',encoding='utf8')
    print(json.dumps({'privateInputsPrepared':True,'project':cfg['project'],'database':'mes_training','originalDataCopiedReadOnly':True}))

if __name__=='__main__':main()
