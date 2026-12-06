"""Provision only an EMPTY replica owned by the isolated training project."""
import argparse,json,subprocess,time
from pathlib import Path

def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--resume-bootstrap',action='store_true');a=p.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((a.stage/'stack-private.json').read_text(encoding='utf8'));assert cfg['project']=='mes-training-20261130' and cfg['database']=='mes_training'
    base=['docker','compose','--env-file',str(a.stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')]
    def sql(service,text):
        r=subprocess.run(base+['exec','-T',service,'sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N -B'],input=text.encode(),capture_output=True,timeout=60)
        if r.returncode:
            (a.stage/'checks/replication-errors.private.log').write_bytes(r.stderr);raise RuntimeError('Training SQL failed; private error log recorded')
        return r.stdout.decode()
    if len(cfg['replicationPassword'])>32:
        cfg['replicationPassword']=cfg['replicationPassword'][:32]
        (a.stage/'stack-private.json').write_text(json.dumps(cfg,indent=2),encoding='utf8')
    sql('mysql-primary',"SET sql_log_bin=0; ALTER USER 'mes_training_replication'@'%' IDENTIFIED BY '"+cfg['replicationPassword']+"';")
    tables=sql('mysql-replica',"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema IN ('mes_training','mes_notifications');").strip()
    checkpoint=a.stage/'checks/replica-bootstrap-restored.json'
    if a.resume_bootstrap:
        assert checkpoint.exists() and tables!='0','Only a recorded completed bootstrap may resume'
        assert not sql('mysql-replica','SHOW REPLICA STATUS;').strip(),'Existing replication channel: inspect it instead of resetting'
    else:assert tables=='0','Replica already contains training data: no automatic overwrite'
    sql('mysql-primary',"GRANT REPLICATION CLIENT ON *.* TO 'mes_training_read'@'%';")
    dump=a.stage/'checks/replication-bootstrap.private.sql'
    if not a.resume_bootstrap:
        with dump.open('wb') as f:
            r=subprocess.run(base+['exec','-T','mysql-primary','sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -uroot --single-transaction --source-data=2 --set-gtid-purged=ON --databases mes_training mes_notifications'],stdout=f,stderr=subprocess.PIPE,timeout=120)
        if r.returncode:raise RuntimeError('Training primary snapshot failed')
        sql('mysql-replica','SET GLOBAL super_read_only=OFF; SET GLOBAL read_only=OFF;')
        sql('mysql-replica',dump.read_text(encoding='utf8'))
        checkpoint.write_text(json.dumps({'restored':True,'tables':sql('mysql-replica',"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema IN ('mes_training','mes_notifications');").strip()}),encoding='utf8')
    password=cfg['readPassword'];replication=cfg['replicationPassword'];assert all(c.isalnum() or c in '_-' for c in password+replication)
    sql('mysql-replica',f"SET sql_log_bin=0; CREATE USER IF NOT EXISTS 'mes_training_read'@'%' IDENTIFIED BY '{password}'; GRANT SELECT,SHOW VIEW ON mes_training.* TO 'mes_training_read'@'%'; GRANT REPLICATION CLIENT ON *.* TO 'mes_training_read'@'%'; CHANGE REPLICATION SOURCE TO SOURCE_HOST='mysql-primary',SOURCE_USER='mes_training_replication',SOURCE_PASSWORD='{replication}',SOURCE_AUTO_POSITION=1,GET_SOURCE_PUBLIC_KEY=1; START REPLICA; SET GLOBAL read_only=ON; SET GLOBAL super_read_only=ON;")
    for _ in range(40):
        import pymysql
        with pymysql.connect(host='127.0.0.1',port=23307,user='mes_training_read',password=cfg['readPassword'],cursorclass=pymysql.cursors.DictCursor) as db:
            with db.cursor() as q:q.execute('SHOW REPLICA STATUS');values=q.fetchone() or {}
        if values.get('Replica_IO_Running')=='Yes' and values.get('Replica_SQL_Running')=='Yes' and values.get('Seconds_Behind_Source')==0:break
        time.sleep(.5)
    report={k:values.get(k) for k in ('Replica_IO_Running','Replica_SQL_Running','Seconds_Behind_Source','Source_Server_Id','Last_IO_Errno','Last_SQL_Errno')};report['success']=report['Replica_IO_Running']==report['Replica_SQL_Running']=='Yes' and report['Seconds_Behind_Source']==0;report['replicaServerId']=sql('mysql-replica','SELECT @@server_id;').strip()
    (a.stage/'checks/task6-replication.json').write_text(json.dumps(report,indent=2),encoding='utf8');print(json.dumps(report));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
