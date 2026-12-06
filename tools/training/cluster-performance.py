"""Identical JMeter workload on one node versus RR, with business-data hash checks."""
import argparse,csv,hashlib,importlib.util,json,os,subprocess,time,xml.etree.ElementTree as ET,urllib.request
from pathlib import Path
import pymysql
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);p.add_argument('--label',default='task9');a=p.parse_args();root=Path(__file__).resolve().parents[2];c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130'
    target=a.stage/'checks'/(a.label+'-performance');target.mkdir(exist_ok=True);module=importlib.util.spec_from_file_location('baseline',root/'tools/training/core-performance-baseline.py');baseline=importlib.util.module_from_spec(module);module.loader.exec_module(baseline)
    names={'planner':'li_planner','manager':'li_manager','operator':'li_operator','quality':'chen_qc','warehouse':'zhou_warehouse'};accounts={r['username']:r for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig'))};password=accounts['admin']['password'];properties=target/'sessions.private.properties'
    # Guard actual training Docker labels, not merely a port number.
    info=json.loads(subprocess.check_output(['docker','inspect','mes-training-20261130-mes-a-1'],text=True))[0];assert info['Config']['Labels']['com.docker.compose.project']==c['project']
    tokens={}
    for role,user in names.items():
        req=urllib.request.Request('http://127.0.0.1:28088/auth/login',data=json.dumps({'username':user,'password':accounts.get(user,{'password':password})['password']}).encode(),headers={'Content-Type':'application/json'});r=json.load(urllib.request.urlopen(req,timeout=10));assert r['code']==200;tokens['token_'+role]=r['data']['token']
    properties.write_text(''.join(k+'='+v+'\n' for k,v in tokens.items()),encoding='utf8')
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_read',password=c['readPassword'],database='mes_training',autocommit=True)
    tables=['customer_order','customer_order_item','production_plan','work_order','dispatch_task','work_report','quality_inspection','quality_inspection_item','inventory','inventory_transaction','mes_core_runtime_state','operation_log']
    def fingerprint():
        result={};q=db.cursor()
        for table in tables:
            q.execute('SELECT * FROM `'+table+'`');rows=sorted(json.dumps(r,default=str,ensure_ascii=False) for r in q.fetchall());result[table]={'rows':len(rows),'sha256':hashlib.sha256('\n'.join(rows).encode()).hexdigest()}
        return result
    before=fingerprint();summaries=[];java=Path(os.environ.get('JAVA_HOME','D:/JDK17'))/'bin/java.exe';jar=Path(os.environ.get('JMETER_HOME','D:/soft/apache-jmeter-5.6.3'))/'bin/ApacheJMeter.jar';assert java.exists() and jar.exists()
    for mode,port,prefix in [('single',28088,''),('round-robin',28090,'/api')]:
        tree=ET.parse(root/'tools/performance/jmeter/core-read-baseline.jmx')
        for sampler in tree.iter('HTTPSamplerProxy'):
            sampler.find("stringProp[@name='HTTPSampler.port']").text=str(port);path=sampler.find("stringProp[@name='HTTPSampler.path']");path.text=prefix+path.text
        plan=target/(mode+'.jmx');tree.write(plan,encoding='utf-8',xml_declaration=True)
        for users in (1,5,10):
            out=target/(mode+'-'+str(users));out.mkdir(exist_ok=False)
            command=[str(java),'-Xms128m','-Xmx512m','-jar',str(jar),'-n','-t',str(plan),'-q',str(properties),f'-Jthreads={users}','-Jduration=10','-Jramp=1','-Jloops=-1','-Jthink_ms=100','-Jjmeter.save.saveservice.response_data=false','-Jjmeter.save.saveservice.samplerData=false','-Jjmeter.save.saveservice.assertion_results_failure_message=true','-l',str(out/'samples.jtl'),'-j',str(out/'jmeter.log')]
            with (out/'console.log').open('wb') as log:r=subprocess.run(command,stdout=log,stderr=log,timeout=50)
            assert r.returncode==0,'JMeter failed';rows=list(csv.DictReader((out/'samples.jtl').open(encoding='utf-8-sig')));summary=baseline.summarize(rows);summary.update(mode=mode,users=users,durationSeconds=10,thinkMs=100);assert summary['errors']==0 and len(summary['endpoints'])==11,summary;summaries.append(summary);print(json.dumps({k:summary[k] for k in ['mode','users','samples','errors','p95Ms','requestsPerSecond']}),flush=True)
    after=fingerprint();report={'businessDataUnchanged':before==after,'before':before,'after':after,'runs':summaries,'scope':'same Docker VM, shared data and cache, same 11-role-endpoint mix; no model calls; compares one MES node with two RR nodes'};assert report['businessDataUnchanged'];(target/'report.json').write_text(json.dumps(report,indent=2),encoding='utf8');db.close()
if __name__=='__main__':main()
