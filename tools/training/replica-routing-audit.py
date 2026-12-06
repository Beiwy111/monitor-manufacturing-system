"""Real SQL-thread lag, replica outage, server_id and privilege evidence."""
import argparse,csv,json,subprocess,time,urllib.request
from pathlib import Path
import pymysql
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130'
    account=next(r for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');token=None;report={'cases':[]};base=['docker','compose','--env-file',str(a.stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')]
    def sql(service,text):
        r=subprocess.run(base+['exec','-T',service,'sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N -B'],input=text.encode(),capture_output=True,timeout=15)
        assert r.returncode==0,'Isolated SQL control failed';return r.stdout.decode().strip()
    def call(path,body=None,primary=False):
        h={'Content-Type':'application/json',**({'Authorization':'Bearer '+token} if token else {}),**({'X-MES-Primary':'true'} if primary else {})};r=urllib.request.Request('http://127.0.0.1:28088'+path,data=json.dumps(body).encode() if body is not None else None,headers=h);return json.load(urllib.request.urlopen(r,timeout=8))
    try:
        for _ in range(40):
            try:token=call('/auth/login',{'username':'admin','password':account['password']})['data']['token'];break
            except Exception:time.sleep(.5)
        assert token
        for kind in ['production','quality','inventory']:
            r=call('/training/history/'+kind);assert r.get('code')==200,r;assert r['data']['serverId']==102,r
        assert call('/training/history/production',primary=True)['data']['serverId']==101
        report['cases'].append({'case':'three authorized historical reads server102; forced fresh reads server101','passed':True})
        sql('mysql-replica','STOP REPLICA SQL_THREAD;')
        sql('mysql-primary',"UPDATE mes_training.mes_reference_revision SET revision=revision+1 WHERE ref_key='production-reference';")
        r=call('/training/history/production');assert r['data']['serverId']==101,r
        report['cases'].append({'case':'SQL thread paused while primary advances: GTID fence falls back to101','passed':True})
        sql('mysql-replica','START REPLICA SQL_THREAD;')
        for _ in range(30):
            if call('/training/history/production')['data']['serverId']==102:break
            time.sleep(.3)
        else:raise AssertionError('Replica did not catch up')
        subprocess.run(base+['stop','mysql-replica'],check=True,capture_output=True,timeout=30);started=time.monotonic();r=call('/training/history/inventory');assert r['data']['serverId']==101
        report['cases'].append({'case':'actual replica container outage returns primary data','elapsedMs':round((time.monotonic()-started)*1000,2),'passed':True})
        subprocess.run(base+['start','mysql-replica'],check=True,capture_output=True,timeout=30)
        for _ in range(60):
            if call('/training/history/production')['data']['serverId']==102:break
            time.sleep(.4)
        else:raise AssertionError('Replica unavailable after recovery')
        db=pymysql.connect(host='127.0.0.1',port=23307,user='mes_training_read',password=c['readPassword'],database='mes_training')
        try:db.cursor().execute('UPDATE mes_reference_revision SET revision=revision');raise AssertionError('Read-only user wrote data')
        except pymysql.err.OperationalError as e:assert e.args[0] in (1142,1290)
        db.close();report['cases'].append({'case':'replica recovers and SQL write privilege rejected','passed':True})
        with pymysql.connect(host='127.0.0.1',port=23307,user='mes_training_read',password=c['readPassword'],cursorclass=pymysql.cursors.DictCursor) as db:
            q=db.cursor();q.execute('SHOW REPLICA STATUS');r=q.fetchone();report['replication']={k:r.get(k) for k in ['Replica_IO_Running','Replica_SQL_Running','Seconds_Behind_Source','Source_Server_Id','Last_IO_Errno','Last_SQL_Errno']}
    except Exception as e:report['error']=str(e)
    finally:
        subprocess.run(base+['start','mysql-replica'],capture_output=True,timeout=30)
        try:sql('mysql-replica','START REPLICA SQL_THREAD;')
        except Exception:pass
        report['success']='error' not in report and len(report['cases'])==4;(a.stage/'checks/task6-live.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps(report,ensure_ascii=False));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
