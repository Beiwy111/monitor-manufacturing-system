"""Check live transactional resource claims only on the dedicated MES audit instance."""
import argparse
import concurrent.futures
import csv
import json
import pathlib
import re
import sys
import threading
import time
import urllib.error
import urllib.request
from decimal import Decimal
import pymysql


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--config', type=pathlib.Path, required=True)
    parser.add_argument('--accounts', type=pathlib.Path, required=True)
    parser.add_argument('--output', type=pathlib.Path, required=True)
    args = parser.parse_args()
    config = json.loads(args.config.read_text(encoding='utf-8-sig'))
    assert re.fullmatch(r'mes_core_audit_\d{6}', config['database'])
    assert config['username'].startswith('mes_core_')
    assert (config['mysqlPort'], config['httpPort'], config['redisPort']) == (3306, 28088, 26379)
    db = pymysql.connect(host='127.0.0.1', user=config['username'], password=config['password'],
                         database=config['database'], charset='utf8mb4', autocommit=True,
                         cursorclass=pymysql.cursors.DictCursor)
    q = db.cursor(); q.execute('SELECT DATABASE() AS db'); assert q.fetchone()['db'] == config['database']
    q.execute('SHOW GRANTS'); assert not re.search(r'GRANT (?!USAGE)[^;]*ON \*\.\*', str(q.fetchall()))
    account = next(row for row in csv.DictReader(args.accounts.open(encoding='utf-8-sig')) if row['username'] == 'admin')
    tokens = {}
    result = {'database': config['database'], 'cases': [], 'requests': []}
    q.execute('SELECT @@global.transaction_isolation AS globalIsolation, @@transaction_isolation AS sessionIsolation, @@foreign_key_checks AS foreignKeyChecks')
    result['databaseSettings'] = q.fetchone()
    q.execute('SHOW CREATE TABLE dispatch_task')
    result['databaseSettings']['dispatchForeignKeys'] = q.fetchone()['Create Table'].count('FOREIGN KEY')

    def call(user, path, body=None):
        headers = {'Content-Type': 'application/json'}
        if user in tokens: headers['Authorization'] = 'Bearer ' + tokens[user]
        req = urllib.request.Request('http://127.0.0.1:28088' + path, headers=headers,
                                     data=json.dumps(body, ensure_ascii=False).encode() if body is not None else None)
        try: response = urllib.request.urlopen(req, timeout=30)
        except urllib.error.HTTPError as error: response = error
        data = json.load(response)
        if path != '/auth/login': result['requests'].append({'user': user, 'action': (body or {}).get('action'), 'code': data.get('code'), 'message': data.get('msg', data.get('message'))})
        return data

    def action(user, name, dispatch, **fields):
        return call(user, '/mes/action', {'action': name, 'operator': user, 'roleKey': 'operator', 'payload': {'dispatchId': dispatch, **fields}})

    def success(value): return value.get('code') in (0,200,'200')
    def rows(sql, params=()): q.execute(sql, params); return q.fetchall()
    def insert_copy(table, row, primary_key):
        row = dict(row); row.pop(primary_key, None)
        q.execute('INSERT INTO `' + table + '` (' + ','.join('`'+k+'`' for k in row) + ') VALUES (' + ','.join(['%s']*len(row)) + ')', list(row.values()))
        return q.lastrowid

    try:
        q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE status IN ('ASSIGNED','ACCEPTED','PRODUCING','RUNNING','QC_PENDING')")
        q.execute("UPDATE equipment SET status='IDLE'")
        q.execute("SELECT password_hash FROM user WHERE username='admin'"); password_hash = q.fetchone()['password_hash']
        users = {}
        for user in ['li_operator','wu_operator','li_manager']:
            q.execute('UPDATE user SET password_hash=%s,status=1 WHERE username=%s', (password_hash,user))
            users[user] = rows('SELECT user_id FROM user WHERE username=%s',(user,))[0]['user_id']
            login = call(user, '/auth/login', {'username': user, 'password': account['password']})
            assert success(login); tokens[user] = login['data']['token']
        machines = [row['equipment_id'] for row in rows("SELECT equipment_id FROM equipment WHERE equipment_type='主板线' ORDER BY equipment_id LIMIT 2")]
        assert len(machines) == 2, 'Audit fixture needs two motherboard machines'
        template = rows('SELECT * FROM work_order ORDER BY work_order_id LIMIT 1')[0]
        step = rows("SELECT step_id FROM process_step WHERE step_name='主板装配' ORDER BY step_id LIMIT 1")[0]['step_id']
        work_orders = []
        for number in range(2):
            work_orders.append(insert_copy('work_order', {**template, 'work_order_no': 'WO-CLAIM-'+str(time.time_ns()),
                'planned_quantity': Decimal(10), 'completed_quantity': Decimal(0), 'qualified_quantity': Decimal(0),
                'unqualified_quantity': Decimal(0), 'actual_start_time': None, 'actual_end_time': None, 'status': 'RELEASED'}, 'work_order_id'))
        result['fixtureWorkOrders'] = work_orders

        def fixture(same_user=False, same_machine=False):
            q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE status IN ('ASSIGNED','ACCEPTED','PRODUCING','RUNNING')")
            q.execute("UPDATE equipment SET status='IDLE'")
            q.execute("UPDATE work_order SET status='RELEASED' WHERE work_order_id IN (%s,%s)", work_orders)
            tasks = []
            for number in range(2):
                user = 'li_operator' if same_user or number == 0 else 'wu_operator'
                dispatch = 'DT-CLAIM-'+str(time.time_ns())
                machine = machines[0] if same_machine or number == 0 else machines[1]
                q.execute("INSERT INTO dispatch_task(dispatch_no,work_order_id,step_id,operator_id,equipment_id,assigned_quantity,accepted_quantity,completed_quantity,status,created_at,updated_at) VALUES(%s,%s,%s,%s,%s,10,0,0,'ASSIGNED',NOW(),NOW())", (dispatch,work_orders[number],step,users[user],machine))
                tasks.append((user,dispatch))
            return tasks

        def race(tasks, name='acceptDispatch', extra=None):
            barrier = threading.Barrier(2)
            def run(task):
                barrier.wait(timeout=10)
                return action(task[0], name, task[1], **(extra or {}))
            with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool: return list(pool.map(run,tasks))

        for name, same_user, same_machine, expected in [('same operator',True,False,1),('same equipment',False,True,1),('independent resources',False,False,2)]:
            tasks = fixture(same_user,same_machine)
            responses = race(tasks)
            assert sum(success(value) for value in responses) == expected, responses
            active = rows("SELECT COUNT(*) AS qty FROM dispatch_task WHERE work_order_id IN (%s,%s) AND status='ACCEPTED'",work_orders)[0]['qty']
            assert active == expected
            for value in responses:
                if not success(value): assert any(word in str(value) for word in ['进行中','占用','设备']), value
            result['cases'].append({'case':name,'requests':2,'accepted':active,'passed':True})

        tasks = fixture(True,False)
        first = action(tasks[0][0],'acceptDispatch',tasks[0][1])
        assert success(first)
        blocked = action(tasks[1][0],'acceptDispatch',tasks[1][1]); assert not success(blocked)
        q.execute("UPDATE dispatch_task SET status='COMPLETED' WHERE dispatch_no=%s",(tasks[0][1],))
        assert success(action(tasks[1][0],'acceptDispatch',tasks[1][1]))
        result['cases'].append({'case':'completion releases operator for next queued assignment','passed':True})

        tasks = fixture(True,False)
        q.execute("UPDATE dispatch_task SET status='PRODUCING' WHERE dispatch_no=%s",(tasks[0][1],))
        q.execute("UPDATE work_order SET status='CANCELLED' WHERE work_order_id=%s",(work_orders[0],))
        assert success(action(tasks[1][0],'acceptDispatch',tasks[1][1]))
        result['cases'].append({'case':'cancelled work order does not retain resource occupancy','passed':True})

        tasks = fixture(False,False)
        q.execute("UPDATE work_order SET status='CANCELLED' WHERE work_order_id=%s",(work_orders[0],))
        for state, name in [('ASSIGNED','acceptDispatch'),('ACCEPTED','startDispatch'),('PRODUCING','submitReport')]:
            q.execute('UPDATE dispatch_task SET status=%s WHERE dispatch_no=%s',(state,tasks[0][1]))
            rejected = action(tasks[0][0],name,tasks[0][1],reportQty=1)
            assert not success(rejected) and '工单' in str(rejected),rejected
        assert rows('SELECT status FROM work_order WHERE work_order_id=%s',(work_orders[0],))[0]['status'] == 'CANCELLED'
        assert rows('SELECT COUNT(*) AS qty FROM work_report WHERE work_order_id=%s',(work_orders[0],))[0]['qty'] == 0
        result['cases'].append({'case':'terminal work order cannot be reopened by receipt/start/new report','passed':True})

        tasks = fixture(False,False)
        q.execute("UPDATE equipment SET status='MAINTAINING' WHERE equipment_id=%s",(machines[0],))
        unavailable = action(tasks[0][0],'acceptDispatch',tasks[0][1]); assert not success(unavailable),unavailable
        assert rows('SELECT status FROM dispatch_task WHERE dispatch_no=%s',(tasks[0][1],))[0]['status'] == 'ASSIGNED'
        result['cases'].append({'case':'maintenance equipment rejected without modifying assignment','passed':True})

        for repetition in range(3):
            tasks = fixture(True,True)
            q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE dispatch_no=%s",(tasks[1][1],))
            work_order_no = rows('SELECT work_order_no FROM work_order WHERE work_order_id=%s',(work_orders[1],))[0]['work_order_no']
            equipment_code = rows('SELECT equipment_code FROM equipment WHERE equipment_id=%s',(machines[0],))[0]['equipment_code']
            barrier = threading.Barrier(2)
            def create():
                barrier.wait(timeout=10)
                return call('li_manager','/mes/action',{'action':'createDispatch','operator':'li_manager','roleKey':'manager',
                    'payload':{'workOrderId':work_order_no,
                    'processStep':'主板装配','operator':'li_operator','equipmentCode':equipment_code,'planQty':10}})
            def receive():
                barrier.wait(timeout=10);return action(tasks[0][0],'acceptDispatch',tasks[0][1])
            with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
                created_future=pool.submit(create);received_future=pool.submit(receive)
                created,received=created_future.result(),received_future.result()
            assert success(received),received
            if not success(created): assert '进行中' in str(created),created
            assert rows("SELECT COUNT(*) AS qty FROM dispatch_task WHERE operator_id=%s AND status IN ('ACCEPTED','PRODUCING','RUNNING')",(users['li_operator'],))[0]['qty'] == 1
        result['cases'].append({'case':'queued creation/receipt race without FK deadlock','repetitions':3,'passed':True})

        plan_template = rows('SELECT * FROM production_plan ORDER BY plan_id LIMIT 1')[0]
        plan_no = 'PP-CLAIM-' + str(time.time_ns())
        plan_id = insert_copy('production_plan', {**plan_template,'plan_no':plan_no,'plan_status':'EXECUTING'}, 'plan_id')
        tasks = fixture(False,False)
        q.execute('UPDATE work_order SET plan_id=%s,plan_item_id=NULL WHERE work_order_id=%s',(plan_id,work_orders[0]))
        q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE dispatch_no IN (%s,%s)",(tasks[0][1],tasks[1][1]))
        code = rows('SELECT equipment_code FROM equipment WHERE equipment_id=%s',(machines[0],))[0]['equipment_code']
        single = [{'processStep':'主板装配','recommendedOperator':'li_operator','equipmentCode':code,'planQty':10}]
        version = call('li_manager', '/mes/manager/smart-dispatch/preview?planId='+plan_no)['data']['reviewVersion']
        barrier = threading.Barrier(2)
        def same_plan(_):
            barrier.wait(timeout=10)
            return call('li_manager','/mes/action',{'action':'confirmSmartDispatch','operator':'li_manager','roleKey':'manager','payload':{'planId':plan_no,'recommendations':single,'reviewVersion':version}})
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            confirmations = list(pool.map(same_plan,range(2)))
        winners = sum(success(value) for value in confirmations)
        created_rows = rows("SELECT COUNT(*) AS qty FROM dispatch_task WHERE work_order_id=%s AND status='ASSIGNED'",(work_orders[0],))[0]['qty']
        result['duplicatePlanConfirmation'] = {'requests':2,'successfulConfirmations':winners,'assignedRows':created_rows}
        assert winners == 1 and created_rows == 1,result['duplicatePlanConfirmation']
        result['cases'].append({'case':'same plan concurrent confirmation creates a single batch','passed':True})
        for repetition in range(3):
            tasks = fixture(False,False)
            q.execute('UPDATE work_order SET plan_id=%s,plan_item_id=NULL WHERE work_order_id=%s',(plan_id,work_orders[0]))
            q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE dispatch_no=%s",(tasks[0][1],))
            q.execute('UPDATE dispatch_task SET work_order_id=%s WHERE dispatch_no=%s',(work_orders[0],tasks[1][1]))
            codes = [rows('SELECT equipment_code FROM equipment WHERE equipment_id=%s',(machine,))[0]['equipment_code'] for machine in machines]
            assignments = [{'processStep':'主板装配','recommendedOperator':user,'equipmentCode':code,'planQty':5}
                           for user, code in zip(['li_operator','wu_operator'], codes)]
            before_rows = rows('SELECT COUNT(*) AS qty FROM dispatch_task WHERE work_order_id=%s',(work_orders[0],))[0]['qty']
            version = call('li_manager', '/mes/manager/smart-dispatch/preview?planId='+plan_no)['data']['reviewVersion']
            barrier = threading.Barrier(2)
            def batch():
                barrier.wait(timeout=10)
                return call('li_manager','/mes/action',{'action':'confirmSmartDispatch','operator':'li_manager','roleKey':'manager',
                    'payload':{'planId':plan_no,'recommendations':assignments,'reviewVersion':version}})
            def receive_existing():
                barrier.wait(timeout=10);return action(tasks[1][0],'acceptDispatch',tasks[1][1])
            with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
                batch_future=pool.submit(batch);received_future=pool.submit(receive_existing)
                rejected,received=batch_future.result(),received_future.result()
            assert success(received),received
            assert not success(rejected) and any(word in str(rejected) for word in ['已有该操作员','冲突','状态已变化','重新预览']),rejected
            active = rows("SELECT COUNT(*) AS qty FROM dispatch_task WHERE work_order_id=%s AND status IN ('ASSIGNED','ACCEPTED','PRODUCING','RUNNING')",(work_orders[0],))[0]['qty']
            evidence = rows('SELECT dispatch_no,status FROM dispatch_task WHERE work_order_id=%s',(work_orders[0],))
            result.setdefault('batchAttempts', []).append({'repetition':repetition,'activeRows':active,'rowsBefore':before_rows,'rowsAfter':len(evidence),'batchCode':rejected.get('code'),'receiptCode':received.get('code')})
            assert active == 1 and len(evidence) == before_rows, result['batchAttempts'][-1]
        result['cases'].append({'case':'batch confirmation/receipt race rejects conflict without partial commits','repetitions':3,'passed':True})

        # One report finishing the old task races the next receipt; no deadlock or double claim.
        tasks = fixture(True,False)
        q.execute("UPDATE dispatch_task SET status='PRODUCING' WHERE dispatch_no=%s",(tasks[0][1],))
        barrier = threading.Barrier(2)
        def report():
            barrier.wait(timeout=10)
            return action(tasks[0][0],'submitReport',tasks[0][1],reportQty=10,requestId='claim-report-'+str(time.time_ns()),startTime='2026-12-01 08:00:00',endTime='2026-12-01 09:00:00')
        def accept():
            barrier.wait(timeout=10);return action(tasks[1][0],'acceptDispatch',tasks[1][1])
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            report_future=pool.submit(report);accept_future=pool.submit(accept)
            reported, accepted=report_future.result(),accept_future.result()
        assert success(reported),reported
        if not success(accepted): assert '进行中' in str(accepted),accepted
        assert rows("SELECT COUNT(*) AS qty FROM dispatch_task WHERE operator_id=%s AND status IN ('ACCEPTED','PRODUCING','RUNNING')",(users['li_operator'],))[0]['qty'] <= 1
        result['cases'].append({'case':'report/next receipt race without deadlock','passed':True})
        result['success'] = True
    except Exception as error:
        result.update(success=False,error=str(error))
    finally:
        db.close(); args.output.parent.mkdir(parents=True,exist_ok=True)
        args.output.write_text(json.dumps(result,ensure_ascii=False,indent=2,default=str),encoding='utf-8')
    print(json.dumps({'success':result['success'],'cases':len(result['cases']),'error':result.get('error'),'output':str(args.output)},ensure_ascii=False))
    return 0 if result['success'] else 1


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8');sys.exit(main())
