"""Bounded JMeter baseline for five roles on the isolated audit application."""
import argparse
import csv
import hashlib
import importlib.util
import json
import math
import os
from pathlib import Path
import subprocess
import time
import urllib.request
import xml.etree.ElementTree as ET
import psutil

HERE=Path(__file__).resolve().parent
PLAN=HERE.parents[0]/'performance/jmeter/core-read-baseline.jmx'
ROLES={'planner':'li_planner','manager':'li_manager','operator':'li_operator',
       'quality':'chen_qc','warehouse':'zhou_warehouse'}


def load_guard():
    spec=importlib.util.spec_from_file_location('core_migration',HERE/'core-runtime-migration.py')
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
    return module.connect_audit


def call(path,token=None,body=None):
    headers={'Content-Type':'application/json'}
    if token:headers['Authorization']='Bearer '+token
    req=urllib.request.Request('http://127.0.0.1:28088'+path,headers=headers,
        data=json.dumps(body,ensure_ascii=False).encode() if body is not None else None)
    start=time.perf_counter()
    with urllib.request.urlopen(req,timeout=120) as response:data=json.load(response)
    assert data.get('code')==200, 'Business request failed: '+path
    return data['data'],round((time.perf_counter()-start)*1000,2)


def db_fingerprint(db):
    """Logical rows, stable ordering, all tables; login sessions live only in audit Redis."""
    with db.cursor() as q:
        q.execute('SHOW TABLES');tables=[r[0] for r in q.fetchall()]
        digests={}
        for table in tables:
            if not table.replace('_','').isalnum():raise ValueError('Unexpected table name')
            q.execute('SELECT * FROM `'+table+'`')
            rows=sorted(json.dumps(r,default=str,ensure_ascii=False,separators=(',',':')) for r in q.fetchall())
            digests[table]={'count':len(rows),'sha256':hashlib.sha256('\n'.join(rows).encode()).hexdigest()}
    db.rollback()
    return digests


def validate_http_target(config):
    owner=next((c.pid for c in psutil.net_connections(kind='tcp') if c.status==psutil.CONN_LISTEN and c.laddr.port==28088),None)
    if not owner:raise RuntimeError('Isolated application is not running')
    process=psutil.Process(owner)
    command=process.cmdline()
    if ('CoreFlowAuditMain' not in command or '--server.port=28088' not in command
            or '--mes.runtime.persistence-enabled=true' not in command):
        raise RuntimeError('Unexpected server on audit port; no requests sent')
    env=process.environ()
    url=env.get('SPRING_DATASOURCE_URL','')
    expected='jdbc:mysql://127.0.0.1:3306/'+config['database']+'?'
    if (not url.startswith(expected) or env.get('SPRING_DATASOURCE_USERNAME')!=config['username']
            or env.get('SPRING_DATA_REDIS_PORT')!='26379'):
        raise RuntimeError('Audit process datasource or Redis differs from the restricted config')
    return process


def summarize(rows):
    groups={}
    for row in rows:groups.setdefault(row['label'],[]).append(row)
    def stats(items):
        values=sorted(float(r['elapsed']) for r in items)
        return {'samples':len(items),'errors':sum(r['success'].lower()!='true' for r in items),
                'meanMs':round(sum(values)/len(values),2),
                **{f'p{p}Ms':values[max(0,math.ceil(len(values)*p/100)-1)] for p in (50,95,99)}}
    result=stats(rows)
    window=(max(float(r['timeStamp'])+float(r['elapsed']) for r in rows)-min(float(r['timeStamp']) for r in rows))/1000
    result.update(measuredWindowSeconds=round(window,3),requestsPerSecond=round(len(rows)/window,2),
                  endpoints={label:stats(items) for label,items in groups.items()})
    return result


def sql_counts(log):
    mybatis=log.count(b'==>  Preparing:')
    jdbc=sum(log.count(marker) for marker in (b'Executing SQL query [',b'Executing prepared SQL statement [',b'Executing SQL update [',b'Executing SQL statement ['))
    return {'myBatisPreparingCount':mybatis,'jdbcExecutionCount':jdbc,'sqlStatementLogCount':mybatis+jdbc}


def serial_profiles(args,tokens,db,output):
    samples=[]
    for sampler in ET.parse(PLAN).iter('HTTPSamplerProxy'):
        props={p.get('name'):p.text for p in sampler}
        label=sampler.get('testname');path=props['HTTPSampler.path']
        role=('planner' if label.startswith(('Planner','Shared')) else label.split()[0].lower())
        for repeat in range(5):
            offset=args.sql_log.stat().st_size;start=time.perf_counter()
            req=urllib.request.Request('http://127.0.0.1:28088'+path,headers={'Authorization':'Bearer '+tokens[role]})
            with urllib.request.urlopen(req,timeout=120) as response:body=json.load(response)
            assert isinstance(body,list) or body.get('code')==200
            elapsed=round((time.perf_counter()-start)*1000,2)
            with args.sql_log.open('rb') as log:log.seek(offset);counts=sql_counts(log.read())
            samples.append({'label':label,'role':role,'path':path,'repeat':repeat+1,'ms':elapsed,**counts})
    with db.cursor() as q:
        q.execute("SELECT order_no FROM customer_order WHERE audit_status IN ('APPROVED','PLAN_PENDING') ORDER BY order_id DESC LIMIT 1")
        order=q.fetchone()[0]
    for repeat in range(5):
        offset=args.sql_log.stat().st_size
        value,elapsed=call('/mes/planner/schemes/compare',tokens['planner'],
            {'orderId':order,'planStart':'2026-12-01','planEnd':'2026-12-15','plannedQty':10})
        assert len(value['schemes'])==3 and value['plannedQty']==10
        with args.sql_log.open('rb') as log:log.seek(offset);counts=sql_counts(log.read())
        samples.append({'label':'Planner Scheme Comparison','role':'planner','path':'/mes/planner/schemes/compare',
            'repeat':repeat+1,'ms':elapsed,**counts,'schemes':3,'plannedQty':10})
    report={'samples':samples,'scope':'Five serial samples per page-data endpoint and offline three-scheme calculation; not browser rendering or external model latency',
        'sqlScope':'MyBatis Preparing + JdbcTemplate actual query/statement execution DEBUG log events; excludes transaction control and connection setup', 'cacheTtlSeconds':30}
    (output/'serial-profiles.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    return report


def stage(args,properties,root,name,threads,duration,negative=False):
    out=root/name;out.mkdir()
    jar=Path(os.environ.get('JMETER_HOME',r'D:/soft/apache-jmeter-5.6.3'))/'bin/ApacheJMeter.jar'
    java=Path(os.environ.get('JAVA_HOME',r'D:/JDK17'))/'bin/java.exe'
    command=[str(java),'-Xms128m','-Xmx512m','-jar',str(jar),'-n','-t',str(PLAN),'-q',str(properties),
             f'-Jthreads={threads}',f'-Jduration={duration}','-Jramp=1','-Jloops=-1','-Jthink_ms=100',
             '-Jjmeter.save.saveservice.response_data=false','-Jjmeter.save.saveservice.samplerData=false',
             '-Jjmeter.save.saveservice.assertion_results_failure_message=true',
             '-l',str(out/'samples.jtl'),'-j',str(out/'jmeter.log')]
    if negative:command+=['-Jforce_assertion_failure=true','-Jloops=1']
    app=validate_http_target(json.loads(args.config.read_text(encoding='utf-8-sig')))
    app.cpu_percent();psutil.cpu_percent()
    start=time.time();log_start=args.sql_log.stat().st_size
    with (out/'console.log').open('w',encoding='utf-8') as console, (out/'resources.csv').open('w',newline='',encoding='utf-8') as resource:
        writer=csv.DictWriter(resource,fieldnames=['timestamp','systemCpuPercent','appCpuPercentOneCore','appRssMB','availableMemoryMB'])
        writer.writeheader();process=subprocess.Popen(command,stdout=console,stderr=subprocess.STDOUT)
        while process.poll() is None:
            writer.writerow({'timestamp':time.time(),'systemCpuPercent':psutil.cpu_percent(),
                'appCpuPercentOneCore':app.cpu_percent(),'appRssMB':round(app.memory_info().rss/1048576,2),
                'availableMemoryMB':round(psutil.virtual_memory().available/1048576,2)})
            resource.flush()
            if time.time()-start>duration+90:
                process.terminate();raise RuntimeError('JMeter deadline exceeded')
            time.sleep(1)
    if process.returncode:raise RuntimeError('JMeter failed; inspect isolated console log')
    rows=list(csv.DictReader((out/'samples.jtl').open(encoding='utf-8-sig')))
    if not rows:raise RuntimeError('JMeter produced no samples')
    result=summarize(rows)
    with args.sql_log.open('rb') as log:log.seek(log_start);sql=log.read()
    result.update(name=name,threads=threads,durationSeconds=duration,thinkMs=100,
        **sql_counts(sql),
        sqlCountScope='MyBatis Preparing + JdbcTemplate execution DEBUG log events; overlapping concurrent requests not attributed individually; excludes transaction control/connection setup',
        negativeControl=negative)
    if negative:
        assert result['errors']==len(rows) and all('Injected baseline assertion failure' in r.get('failureMessage','') for r in rows)
    else:
        assert result['errors']==0, 'Baseline has business/HTTP failures'
        assert len(result['endpoints'])==11, 'Missing role endpoint coverage'
    (out/'summary.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps({k:result[k] for k in ('name','samples','errors','p95Ms','requestsPerSecond')},ensure_ascii=False),flush=True)
    return result


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--config',type=Path,required=True)
    parser.add_argument('--accounts',type=Path,required=True)
    parser.add_argument('--output',type=Path,required=True)
    parser.add_argument('--sql-log',type=Path,required=True)
    parser.add_argument('--duration',type=int,default=30)
    args=parser.parse_args()
    if not 10<=args.duration<=60:raise ValueError('Baseline duration must be bounded to 10..60 seconds')
    repo=HERE.parents[1]
    output=args.output.resolve()
    if output.is_relative_to(repo):raise ValueError('Results and private session properties must be outside the repository')
    output.mkdir(parents=True,exist_ok=False)
    config=json.loads(args.config.read_text(encoding='utf-8-sig'));db=load_guard()(config)
    try:
        validate_http_target(config) # Must precede login and any snapshot recovery side effects.
        accounts={r['username']:r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig'))}
        tokens={}
        for role,user in ROLES.items():
            session,_=call('/auth/login',body={'username':user,'password':accounts.get(user,accounts['admin'])['password']})
            tokens[role]=session['token']
            identity,_=call('/auth/userInfo',tokens[role])
            assert identity['username']==user
            assert identity['roleCode'].upper()=={'quality':'QC'}.get(role,role.upper())
        properties=output/'sessions.local.properties'
        properties.write_text('\n'.join('token_'+role+'='+token for role,token in tokens.items()),encoding='utf-8')
        # Prime cache recovery before freezing the logical read-only dataset.
        call('/mes/snapshot',tokens['planner']);call('/mes/dashboard/snapshot',tokens['manager'])
        stages=[stage(args,properties,output,'assertion-negative',1,10,True),
                stage(args,properties,output,'warmup',1,10)]
        before=db_fingerprint(db)
        profiles=serial_profiles(args,tokens,db,output)
        for threads in (1,5,10):
            for repeat in (1,2):stages.append(stage(args,properties,output,f'users-{threads:02}-run-{repeat}',threads,args.duration))
        after=db_fingerprint(db)
        report={'database':config['database'],'httpPort':28088,'redisPort':26379,
            'dataBefore':before,'dataAfter':after,'readWorkloadDatabaseUnchanged':before==after,
            'jmxSha256':hashlib.sha256(PLAN.read_bytes()).hexdigest(),
            'logicalCpuCount':psutil.cpu_count(),'memoryBytes':psutil.virtual_memory().total,
            'persistenceEnabled':True,'cacheTtlSeconds':30,'warmupSeconds':10,
            'roles':ROLES,'stages':stages,'success':before==after}
        report['serialProfileCount']=len(profiles['samples'])
        (output/'baseline.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
        assert report['success'], 'Read workload changed business data; inspect fingerprints'
        print('Five-role baseline complete; database unchanged',flush=True)
    finally:db.close()


if __name__=='__main__':main()
