"""Real MySQL stale-preview and locking checks; guarded audit copy only."""
import argparse, concurrent.futures, csv, importlib.util, json, time, urllib.request, urllib.error
from pathlib import Path
import pymysql
from threading import Barrier

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--config',type=Path,required=True);ap.add_argument('--accounts',type=Path,required=True);ap.add_argument('--output',type=Path,required=True)
    args=ap.parse_args();cfg=json.loads(args.config.read_text(encoding='utf-8-sig'))
    spec=importlib.util.spec_from_file_location('migration',Path(__file__).with_name('core-runtime-migration.py'));migration=importlib.util.module_from_spec(spec);spec.loader.exec_module(migration)
    db=migration.connect_audit(cfg);db.autocommit(True);q=db.cursor(pymysql.cursors.DictCursor)
    admin=next(r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');tokens={};report={'cases':[],'database':cfg['database']}
    def call(user,path,body=None):
        req=urllib.request.Request('http://127.0.0.1:28088'+path,data=json.dumps(body).encode() if body is not None else None,headers={'Content-Type':'application/json',**({'Authorization':'Bearer '+tokens[user]} if user in tokens else {})})
        try:r=urllib.request.urlopen(req,timeout=40)
        except urllib.error.HTTPError as e:r=e
        return json.load(r)
    def action(user,name,**payload):return call(user,'/mes/action',{'action':name,'operator':user,'payload':payload})
    def ok(r):return r.get('code') in (0,200,'200')
    def rows(sql,params=()):q.execute(sql,params);return q.fetchall()
    def copy(table,row,pk):
        row=dict(row);row.pop(pk,None);q.execute('INSERT INTO `'+table+'` ('+','.join('`'+k+'`' for k in row)+') VALUES ('+','.join(['%s']*len(row))+')',list(row.values()));return q.lastrowid
    try:
        h=rows("SELECT password_hash FROM user WHERE username='admin'")[0]['password_hash']
        for user in ('li_planner','li_manager','li_operator','zhou_warehouse'):
            q.execute('UPDATE user SET password_hash=%s,status=1 WHERE username=%s',(h,user));r=call(user,'/auth/login',{'username':user,'password':admin['password']});assert ok(r);tokens[user]=r['data']['token']
        q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE status IN ('ASSIGNED','ACCEPTED','PRODUCING','RUNNING','QC_PENDING')")
        q.execute("UPDATE equipment SET status='IDLE'");q.execute("UPDATE user SET status=1 WHERE username='li_operator'")
        pt=rows('SELECT * FROM production_plan ORDER BY plan_id LIMIT 1')[0];pn='PP-VERSION-'+str(time.time_ns());pid=copy('production_plan',{**pt,'plan_no':pn,'plan_status':'EXECUTING'},'plan_id')
        wt=rows('SELECT * FROM work_order ORDER BY work_order_id LIMIT 1')[0]
        wid=copy('work_order',{**wt,'plan_id':pid,'plan_item_id':None,'work_order_no':'WO-VERSION-'+str(time.time_ns()),'status':'RELEASED','planned_quantity':10,'completed_quantity':0,'qualified_quantity':0,'unqualified_quantity':0},'work_order_id')
        code=rows("SELECT equipment_code FROM equipment WHERE equipment_type='主板线' ORDER BY equipment_id LIMIT 1")[0]['equipment_code']
        recommendations=[{'processStep':'主板装配','recommendedOperator':'li_operator','equipmentCode':code,'planQty':10}]
        def preview():
            r=call('li_manager','/mes/manager/smart-dispatch/preview?planId='+pn);assert ok(r),r;return r['data']['reviewVersion']
        def confirm(version):return action('li_manager','confirmSmartDispatch',planId=pn,recommendations=recommendations,reviewVersion=version)
        def count():return rows('SELECT COUNT(*) AS qty FROM dispatch_task WHERE work_order_id=%s',(wid,))[0]['qty']
        for label,sql in [('inventory','UPDATE inventory SET quantity_reserved=quantity_reserved+1 WHERE inventory_id=(SELECT id FROM (SELECT MIN(inventory_id) id FROM inventory) x)'),('route','UPDATE process_step SET standard_work_hours=standard_work_hours+0.01 WHERE step_id=(SELECT id FROM (SELECT MIN(step_id) id FROM process_step) x)'),('role','UPDATE role SET role_name=CONCAT(role_name,\' audit\') WHERE role_code=\'OPERATOR\'')]:
            version=preview();q.execute(sql);r=confirm(version);assert r.get('code')==409 and count()==0,r
            report['cases'].append({'case':'stale '+label,'code':r['code'],'rowsCreated':0,'passed':True})
        order=rows('SELECT order_no FROM customer_order ORDER BY order_id LIMIT 1')[0]['order_no']
        for name in ('createPlan','agentCreatePlan','generateSmartPlans'):
            r=action('li_planner',name,orderId=order,reviewVersion='CV1-'+'0'*64);assert r.get('code')==409,r
            report['cases'].append({'case':'legacy '+name+' rejects obsolete version','code':r['code'],'passed':True})
        version=preview();blocker=migration.connect_audit(cfg);b=blocker.cursor()
        b.execute("SELECT user_id FROM user WHERE username='li_operator' FOR UPDATE")
        try:
            with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
                pending=pool.submit(confirm,version);observed=False;end=time.monotonic()+15
                while time.monotonic()<end and not pending.done():
                    processes=rows('SHOW FULL PROCESSLIST')
                    if any('FOR UPDATE' in (r.get('Info') or '').upper() and 'USER' in (r.get('Info') or '').upper() and r.get('Id')!=blocker.thread_id() for r in processes):observed=True;break
                    time.sleep(.05)
                assert observed,'No actual waiting user lock observed'
                b.execute("UPDATE user SET status=0 WHERE username='li_operator'");blocker.commit();r=pending.result()
                assert r.get('code')==409 and count()==0,r
                report['cases'].append({'case':'disable operator while confirmation waits under RR','waitingLockObserved':True,'code':r['code'],'rowsCreated':0,'passed':True})
        finally:blocker.rollback();blocker.close();q.execute("UPDATE user SET status=1 WHERE username='li_operator'")
        # Copy races use the same order lock as ordinary saves, before RR reads.
        ot=rows('SELECT * FROM customer_order ORDER BY order_id LIMIT 1')[0];oid=copy('customer_order',{**ot,'order_no':'CO-COPY-'+str(time.time_ns()),'audit_status':'PLAN_PENDING'},'order_id')
        item=rows('SELECT * FROM customer_order_item WHERE order_id=%s LIMIT 1',(ot['order_id'],))[0];copy('customer_order_item',{**item,'order_id':oid,'material_id':7,'quantity':10},'order_item_id')
        source_no='PP-COPY-'+str(time.time_ns());source_id=copy('production_plan',{**pt,'source_order_id':oid,'plan_no':source_no,'plan_status':'DRAFT'},'plan_id')
        pi=rows('SELECT * FROM production_plan_item ORDER BY plan_item_id LIMIT 1')[0];copy('production_plan_item',{**pi,'plan_id':source_id,'material_id':7,'planned_quantity':10},'plan_item_id')
        barrier=Barrier(2)
        def copy_request(_):
            barrier.wait(timeout=10)
            return action('li_planner','copyProductionPlan',planId=source_no)
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:attempts=list(pool.map(copy_request,range(2)))
        assert sum(ok(r) for r in attempts)==1,attempts
        assert sorted(r.get('code') for r in attempts)==[200,409],attempts
        assert rows('SELECT COUNT(*) AS qty FROM production_plan WHERE source_order_id=%s',(oid,))[0]['qty']==2
        report['cases'].append({'case':'same-order concurrent copy saves once','codes':[r.get('code') for r in attempts],'newPlans':1,'passed':True})
        for user,name,payload in [('anonymous','createPlan',{'orderId':order}),('li_operator','saveProductionPlan',{'orderId':order}),('zhou_warehouse','qualityPass',{})]:
            if name=='qualityPass':r=call(user,'/quality/inspection/pass',{'inspectionId':1,'qualifiedQuantity':1})
            else:r=action(user,name,**payload)
            expected=401 if user=='anonymous' else 403;assert r.get('code')==expected,r
            report['cases'].append({'case':user+' blocked from '+name,'code':r['code'],'passed':True})
        report['success']=True
    except Exception as e:report['success']=False;report['error']=str(e)
    finally:db.close();args.output.write_text(json.dumps(report,ensure_ascii=False,indent=2,default=str),encoding='utf8')
    print(json.dumps({'success':report.get('success'),'cases':len(report['cases']),'error':report.get('error')},ensure_ascii=False));return 0 if report.get('success') else 1
if __name__=='__main__':raise SystemExit(main())
