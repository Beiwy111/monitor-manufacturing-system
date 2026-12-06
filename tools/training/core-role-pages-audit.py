"""Native role-page acceptance against the guarded, isolated MES copy only.

No original app, helper or database receives writes. Artifacts and screenshots
are external; --resume keeps the last completed handoff rather than reseeding.
"""
import argparse
import csv
import importlib.util
import json
from pathlib import Path
import time
from decimal import Decimal
import pymysql
from playwright.sync_api import sync_playwright, expect


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--config', type=Path, required=True)
    ap.add_argument('--accounts', type=Path, required=True)
    ap.add_argument('--output', type=Path, required=True)
    ap.add_argument('--resume', action='store_true')
    ap.add_argument('--sql-log', type=Path)
    ap.add_argument('--base-url',default='http://127.0.0.1:25173',choices=['http://127.0.0.1:25173','http://127.0.0.1:28090'])
    args = ap.parse_args(); args.output.mkdir(parents=True, exist_ok=True)
    spec = importlib.util.spec_from_file_location('migration', Path(__file__).with_name('core-runtime-migration.py'))
    migration = importlib.util.module_from_spec(spec); spec.loader.exec_module(migration)
    db = migration.connect_audit(json.loads(args.config.read_text(encoding='utf-8-sig')))
    db.autocommit(True); q = db.cursor(pymysql.cursors.DictCursor)
    admin = next(r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig')) if r['username'] == 'admin')
    path = args.output/'roles.json'
    report = json.loads(path.read_text(encoding='utf8')) if args.resume else {'stages': [], 'requests': [], 'pageErrors': [], 'databaseWrites': 'restricted audit copy only'}
    def save(): path.write_text(json.dumps(report, ensure_ascii=False, indent=2, default=str), encoding='utf8')
    def rows(sql, params=()): q.execute(sql, params); return q.fetchall()
    def copy(table, row, pk):
        row = dict(row); row.pop(pk, None)
        q.execute('INSERT INTO `'+table+'` ('+','.join('`'+k+'`' for k in row)+') VALUES ('+','.join(['%s']*len(row))+')', list(row.values()))
        return q.lastrowid
    if not args.resume:
        q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE status IN ('ASSIGNED','ACCEPTED','PRODUCING','RUNNING','QC_PENDING')")
        q.execute("UPDATE work_order SET status='CANCELLED' WHERE status NOT IN ('COMPLETED','CANCELLED')")
        q.execute("UPDATE production_plan SET plan_status='COMPLETED'")
        q.execute("UPDATE equipment SET status='IDLE'")
        h = rows("SELECT password_hash FROM user WHERE username='admin'")[0]['password_hash']
        users = ['li_planner','li_manager','li_operator','huang_operator','yang_operator','zhao_operator','wang_operator','gu_operator','sun_operator','han_operator','chen_qc','zhou_warehouse']
        for user in users: q.execute('UPDATE user SET password_hash=%s,status=1 WHERE username=%s',(h,user))
        q.execute('UPDATE inventory SET quantity_on_hand=IF(material_id=7,0,100000),quantity_reserved=0,quantity_available=IF(material_id=7,0,100000)')
        order = rows('SELECT * FROM customer_order ORDER BY order_id LIMIT 1')[0]
        source_id = order['order_id']; number = 'COGATE'+str(time.time_ns())
        oid = copy('customer_order', {**order, 'order_no':number, 'audit_status':'PLAN_PENDING', 'required_delivery_date':'2027-03-01'}, 'order_id')
        item = rows('SELECT * FROM customer_order_item WHERE order_id=%s LIMIT 1',(source_id,))[0]
        copy('customer_order_item', {**item,'order_id':oid,'material_id':7,'quantity':Decimal(10)}, 'order_item_id')
        report.update(orderNo=number, orderId=oid, operatorIndex=0);save()
    def completed(name):return any(s['name']==name for s in report['stages'])
    def record(name, page, started):
        page.screenshot(path=str(args.output/(name+'.png')), full_page=True)
        report['stages'].append({'name':name,'url':page.url,'seconds':round(time.monotonic()-started,3),'completedAt':time.time()});save()
    def mes_action(name):
        return lambda r:r.request.method=='POST' and (('/api/mes/action' in r.url and (r.request.post_data_json or {}).get('action')==name) or (name=='confirmSmartDispatch' and '/mes/manager/smart-dispatch/confirm' in r.url))
    def action_click(page, name, button):
        started=time.monotonic();offset=args.sql_log.stat().st_size if args.sql_log else None
        with page.expect_response(mes_action(name), timeout=90000) as hit: button.click()
        data = hit.value.json(); assert data.get('code') in (0,200,'200'), data
        entry={'action':name,'code':data.get('code'),'ms':round((time.monotonic()-started)*1000,2),'completedAt':time.time()}
        if args.sql_log:
            with args.sql_log.open('rb') as log:log.seek(offset);chunk=log.read()
            entry['sqlLogCount']=chunk.count(b'==>  Preparing:')+chunk.count(b'Executing prepared SQL statement')+chunk.count(b'Executing SQL query')
            entry['sqlScope']='whole instance during browser action, includes background polling'
        report.setdefault('actions',[]).append(entry)
        page.wait_for_timeout(350); return data.get('data')
    def handoff(name):
        if report['stages']:
            previous=report['stages'][-1]
            report.setdefault('handoffs',[]).append({'from':previous['name'],'to':name,'seconds':round(time.time()-previous['completedAt'],3),'measurement':'previous page completed to next role logged in and target visible; includes login/navigation'})
    with sync_playwright() as pw:
        browser = pw.chromium.launch(headless=True)
        context = None; page = None
        def login(user, route):
            nonlocal context, page
            if context: context.close()
            context = browser.new_context(viewport={'width':1800,'height':1100},reduced_motion='reduce')
            page = context.new_page();page.set_default_timeout(20000)
            page.on('pageerror',lambda error:report['pageErrors'].append(str(error)))
            def response(r):
                if '/api/' not in r.url:return
                e={'user':user,'path':r.url.split('/api/',1)[1].split('?')[0],'method':r.request.method,'http':r.status}
                if r.request.method=='POST':
                    try:e['action']=(r.request.post_data_json or {}).get('action')
                    except Exception:pass
                report['requests'].append(e)
            page.on('response',response)
            page.goto(args.base_url+'/login',wait_until='domcontentloaded')
            page.get_by_placeholder('用户名',exact=True).fill(user);page.get_by_placeholder('密码',exact=True).fill(admin['password'])
            page.locator('button[type=submit]').click()
            page.wait_for_function("!!sessionStorage.getItem('token') && !location.pathname.includes('login')")
            page.goto(args.base_url+route,wait_until='networkidle');return page
        try:
            if not completed('planner'):
                started=time.monotonic();p=login('li_planner','/production/plan')
                p.get_by_placeholder('订单号/型号',exact=True).fill(report['orderNo'])
                p.locator('.el-table__row').filter(has_text=report['orderNo']).get_by_role('button',name='手动排产',exact=True).click()
                dialog=p.get_by_role('dialog',name='手动排产',exact=True)
                expect(dialog.get_by_role('spinbutton').first).to_be_visible()
                with p.expect_response(mes_action('loadManualPlanWizard')):
                    dialog.get_by_role('spinbutton').first.fill('10');dialog.get_by_role('spinbutton').first.press('Tab')
                for _ in range(3):dialog.get_by_role('button',name='下一步',exact=True).click()
                dialog.locator('label.el-radio').filter(has_text='提交主管').click()
                data=action_click(p,'saveProductionPlan',dialog.get_by_role('button',name='确认保存',exact=True))
                plans=rows('SELECT plan_id,plan_no,plan_status FROM production_plan WHERE source_order_id=%s',(report['orderId'],))
                assert len(plans)==1 and plans[0]['plan_status']=='SUBMITTED',plans
                report.update(plan=plans[0]['plan_no'],planId=plans[0]['plan_id']);record('planner',p,started)
            if not completed('manager'):
                started=time.monotonic();p=login('li_manager','/production/dispatch')
                expect(p.get_by_role('button',name='一键派工',exact=True)).to_be_visible();handoff('manager')
                existing=rows('SELECT work_order_id FROM work_order WHERE plan_id=%s',(report['planId'],))
                if not existing:
                    p.get_by_role('button',name='一键派工',exact=True).click()
                    confirm=p.get_by_role('dialog').get_by_role('button',name='确认派工',exact=True)
                    expect(confirm).to_be_enabled(timeout=90000);confirm.click()
                    box=p.locator('.el-message-box');expect(box).to_be_visible()
                    action_click(p,'confirmSmartDispatch',box.locator('button.el-button--primary'))
                wo=rows('SELECT work_order_id,work_order_no FROM work_order WHERE plan_id=%s',(report['planId'],))
                assert len(wo)==1,wo;report.update(workOrderId=wo[0]['work_order_id'],workOrder=wo[0]['work_order_no'])
                ds=rows('SELECT d.dispatch_no,u.username,p.step_name FROM dispatch_task d JOIN user u ON u.user_id=d.operator_id JOIN process_step p ON p.step_id=d.step_id WHERE d.work_order_id=%s ORDER BY p.step_no,d.dispatch_id',(report['workOrderId'],))
                assert len(ds)==8,ds;report['dispatches']=ds;record('manager',p,started)
            for i,task in enumerate(report['dispatches']):
                name='operator-'+str(i+1)
                if completed(name):continue
                started=time.monotonic();p=login(task['username'],'/production/my-dispatch')
                row=p.locator('.el-table__row').filter(has_text=task['dispatch_no'])
                expect(row).to_be_visible();handoff(name)
                state=rows('SELECT status FROM dispatch_task WHERE dispatch_no=%s',(task['dispatch_no'],))[0]['status']
                if state=='ASSIGNED':action_click(p,'acceptDispatch',row.get_by_role('button',name='接收',exact=True));state='ACCEPTED'
                if state=='ACCEPTED':
                    row.get_by_role('button',name='仓库领料',exact=True).click()
                    dialog=p.get_by_role('dialog',name='生产领料（开工前需领齐物料）',exact=True)
                    pick=dialog.get_by_role('button',name='一键领料',exact=True)
                    expect(dialog.locator('.el-table')).to_be_visible();p.wait_for_timeout(400)
                    if pick.count():action_click(p,'pickAllMaterials',pick)
                    start=dialog.get_by_role('button',name='开始生产',exact=True)
                    expect(start).to_be_visible();action_click(p,'startDispatch',start)
                row.get_by_role('button',name='去报工',exact=True).click();p.wait_for_load_state('networkidle')
                expect(p.locator('.op-station-card.is-mine')).to_be_visible(timeout=20000);p.locator('.op-station-card.is-mine').click()
                expect(p.locator('.opwb__form')).to_be_visible()
                p.locator('.opwb__form').get_by_role('spinbutton').fill('10')
                action_click(p,'submitReport',p.get_by_role('button',name='提交报工',exact=True))
                status=rows('SELECT status,completed_quantity FROM dispatch_task WHERE dispatch_no=%s',(task['dispatch_no'],))[0]
                assert status['completed_quantity']==10,status;record(name,p,started)
            if not completed('quality'):
                started=time.monotonic();p=login('chen_qc','/quality/fp/inspection')
                if p.locator('.qc-cat-card--fp').count():p.locator('.qc-cat-card--fp').click()
                card=p.locator('.qc-order-card').filter(has_text=report['workOrder']);expect(card).to_be_visible();handoff('quality');card.click()
                p.get_by_role('button',name='开始质检 →',exact=True).click()
                expect(p.locator('.qc5__matrix')).to_be_visible()
                p.get_by_role('spinbutton').first.fill('10');p.get_by_role('spinbutton').first.press('Tab')
                p.get_by_role('button',name='下一步：统计与报告',exact=True).click()
                p.locator('.el-message-box').get_by_role('button',name='下一步',exact=True).click()
                accept=p.get_by_role('button',name='本批产品合格',exact=True);expect(accept).to_be_visible(timeout=90000)
                accept.click();box=p.locator('.el-message-box');expect(box).to_be_visible()
                with p.expect_response(lambda r:'/quality/inspection/pass' in r.url,timeout=90000) as hit:box.locator('button.el-button--primary').click()
                data=hit.value.json();assert data.get('code') in (0,200,'200'),data
                qi=rows('SELECT inspection_id,inspection_no,inspection_status,qualified_quantity FROM quality_inspection WHERE work_order_id=%s',(report['workOrderId'],))
                assert len(qi)==1 and qi[0]['inspection_status']=='PASSED' and qi[0]['qualified_quantity']==10,qi
                report['inspection']=qi[0];record('quality',p,started)
            if not completed('warehouse'):
                started=time.monotonic();p=login('zhou_warehouse','/warehouse/inbound-hub?tab=finished')
                row=p.locator('.el-table__row').filter(has_text=report['workOrder']);expect(row).to_be_visible();handoff('warehouse');row.click()
                p.locator('.inbound-slot .el-select').click();option=p.locator('.el-select-dropdown__item:visible').first;expect(option).to_be_visible();option.click()
                action_click(p,'confirmInbound',p.get_by_role('button',name='确认入库',exact=True))
                ledger=rows("SELECT transaction_no,quantity FROM inventory_transaction WHERE related_work_order_id=%s AND transaction_type='PRODUCT_IN'",(report['workOrderId'],))
                assert len(ledger)==1 and ledger[0]['quantity']==10,ledger;report['receipt']=ledger;record('warehouse',p,started)
            report['finalWorkOrder']=rows('SELECT status,planned_quantity,completed_quantity,qualified_quantity FROM work_order WHERE work_order_id=%s',(report['workOrderId'],))[0]
            assert report['finalWorkOrder']['completed_quantity']==10 and report['finalWorkOrder']['qualified_quantity']==10
            report['success']=not report['pageErrors'];report.pop('error',None)
        except Exception as error:
            report['success']=False;report['error']=str(error)
            if page:page.screenshot(path=str(args.output/'failure.png'),full_page=True);(args.output/'failure.txt').write_text(page.locator('body').inner_text(),encoding='utf8')
        finally:
            if context:context.close()
            browser.close();db.close();save()
    print(json.dumps({'success':report.get('success'),'stages':len(report['stages']),'error':report.get('error')},ensure_ascii=False))
    return 0 if report.get('success') else 1

if __name__=='__main__':raise SystemExit(main())
