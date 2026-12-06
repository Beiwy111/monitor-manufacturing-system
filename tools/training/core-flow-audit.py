"""Exercise real MES actions only in a separately provisioned audit database/app.

The private config and credentials are outside version control. Never target the
development app: HTTP 28088, a restricted MySQL user, and an audit DB are required.
"""
import argparse
import csv
import concurrent.futures
import json
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request
from decimal import Decimal

import pymysql


class AuditRequestFailure(RuntimeError):
    def __init__(self, entry):
        super().__init__(str(entry))
        self.entry = entry


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--config', type=pathlib.Path, required=True)
    parser.add_argument('--accounts', type=pathlib.Path, required=True)
    parser.add_argument('--output', type=pathlib.Path, required=True)
    parser.add_argument('--sql-log', type=pathlib.Path)
    parser.add_argument('--verify-retries', action='store_true')
    parser.add_argument('--pause-after-dispatch', action='store_true')
    parser.add_argument('--pause-before-quality', action='store_true')
    parser.add_argument('--first-operator',default='li_operator')
    parser.add_argument('--resume', action='store_true')
    parser.add_argument('--http-port',type=int,choices=[28088,28090],default=28088)
    parser.add_argument('--verify-rollback', action='store_true')
    parser.add_argument('--pause-before-inbound', action='store_true', help='Persist a real pending task for restart verification')
    args = parser.parse_args()
    settings = json.loads(args.config.read_text(encoding='utf-8-sig'))
    legacy_audit = bool(re.fullmatch(r'mes_core_audit_\d{6}', settings['database'])) and settings['mysqlPort']==3306 and settings['redisPort']==26379 and settings['username'].startswith('mes_core_')
    training_stack = settings['database']=='mes_training' and settings['mysqlPort']==23306 and settings['redisPort']==26380 and settings['username']=='mes_training_app'
    assert settings['httpPort']==28088 and (legacy_audit or training_stack), 'Only a guarded isolated audit target is accepted'
    assert args.first_operator=='li_operator' or (training_stack and 0<len(args.first_operator)<=80 and not any(ord(ch)<32 for ch in args.first_operator)), 'Custom fixture actor requires the isolated training stack'
    db = pymysql.connect(host='127.0.0.1', port=settings['mysqlPort'],
                         user=settings['username'], password=settings['password'],
                         database=settings['database'], charset='utf8mb4',
                         cursorclass=pymysql.cursors.DictCursor, autocommit=True)
    q = db.cursor()
    q.execute('SELECT DATABASE() AS db')
    assert q.fetchone()['db'] == settings['database']
    q.execute('SHOW GRANTS')
    grants = ' '.join(str(row) for row in q.fetchall())
    assert not re.search(r'GRANT (?!USAGE)[^;]*ON \*\.\*', grants), 'Audit user has global privileges'
    accounts = {row['username']: row for row in csv.DictReader(args.accounts.open(encoding='utf-8-sig'))}
    tokens = {}
    result = {'database': settings['database'], 'port': args.http_port, 'requests': [], 'states': []}

    def request(user, path, body=None):
        if user not in tokens and path != '/auth/login':
            login = request(user, '/auth/login', {'username': user, 'password': accounts.get(user, accounts['admin'])['password']})
            tokens[user] = login['token']
        headers = {'Content-Type': 'application/json'}
        if user in tokens:
            headers['Authorization'] = 'Bearer ' + tokens[user]
        req = urllib.request.Request('http://127.0.0.1:'+str(args.http_port)+('/api' if args.http_port==28090 else '') + path,
                                     data=json.dumps(body, ensure_ascii=False).encode() if body is not None else None,
                                     headers=headers)
        start = time.perf_counter()
        log_offset = args.sql_log.stat().st_size if args.sql_log else None
        try:
            response = urllib.request.urlopen(req, timeout=90)
        except urllib.error.HTTPError as error:
            response = error
        data = json.loads(response.read())
        entry = {'user': user, 'path': path, 'action': (body or {}).get('action'),
                 'ms': round((time.perf_counter() - start) * 1000, 2),
                 'code': data.get('code'), 'message': data.get('msg', data.get('message'))}
        if args.sql_log:
            with args.sql_log.open('rb') as log:
                log.seek(log_offset)
                entry['sqlStatements'] = log.read().count(b'==>  Preparing:')
        result['requests'].append(entry)
        if data.get('code') not in (0, 200, '200'):
            raise AuditRequestFailure(entry)
        return data.get('data')

    def action(user, role, name, **payload):
        if name == 'createPlan' and 'reviewVersion' not in payload:
            preview = action(user, role, 'loadManualPlanWizard', orderId=payload['orderId'], plannedQty=payload.get('plannedQty', 10))
            payload['reviewVersion'] = preview['reviewVersion']
        return request(user, '/mes/action', {'action': name, 'operator': user, 'roleKey': role, 'payload': payload})

    def rows(sql, params=()):
        q.execute(sql, params)
        return q.fetchall()

    def checkpoint(label):
        result['states'].append({'stage': label,
            'plans': rows('SELECT plan_no,plan_status FROM production_plan WHERE plan_no=%s', (result.get('plan'),)),
            'workOrders': rows('SELECT work_order_no,status,planned_quantity,completed_quantity,qualified_quantity FROM work_order WHERE work_order_no=%s', (result.get('workOrder'),)),
            'dispatches': rows('SELECT dispatch_no,status,assigned_quantity,completed_quantity FROM dispatch_task WHERE work_order_id=%s', (result.get('workOrderId'),)),
            'inspections': rows('SELECT inspection_no,inspection_status,sample_quantity,qualified_quantity,unqualified_quantity FROM quality_inspection WHERE work_order_id=%s', (result.get('workOrderId'),)),
            'stockLedger': rows('SELECT transaction_type,quantity,related_work_order_id FROM inventory_transaction WHERE related_work_order_id=%s', (result.get('workOrderId'),))})

    try:
        if args.resume:
            result=json.loads(args.output.read_text(encoding='utf8'))
            assert result['database']==settings['database'] and result['port']==args.http_port and result.get('phase')=='dispatched', 'Only the recorded dispatched fixture may resume'
        else:
            # Fixture reset is restricted to the copied audit database, never the original.
            q.execute("UPDATE dispatch_task SET status='CANCELLED' WHERE status IN ('ASSIGNED','ACCEPTED','PRODUCING','RUNNING','QC_PENDING')")
            q.execute("UPDATE equipment SET status='IDLE'")
            # These copied role accounts use one known test credential in the clone.
            q.execute("SELECT password_hash FROM user WHERE username='admin'")
            password_hash = q.fetchone()['password_hash']
            for username in ['li_planner', 'li_manager', 'li_operator', 'huang_operator', 'yang_operator', 'zhao_operator', 'wang_operator', 'gu_operator', 'sun_operator', 'han_operator', 'chen_qc', 'zhou_warehouse',args.first_operator]:
                q.execute('UPDATE user SET password_hash=%s,status=1 WHERE username=%s', (password_hash, username))
            q.execute("SELECT * FROM customer_order WHERE audit_status IN ('APPROVED','PLAN_PENDING') ORDER BY order_id LIMIT 1")
            order = q.fetchone()
            source_id = order.pop('order_id')
            order.update(order_no='CORE-AUDIT-' + str(time.time_ns()), audit_status='PLAN_PENDING')
            def insert_copy(table, row):
                q.execute('INSERT INTO ' + table + ' (' + ','.join('`' + k + '`' for k in row) + ') VALUES (' + ','.join(['%s'] * len(row)) + ')', list(row.values()))
                return q.lastrowid
            order_id = insert_copy('customer_order', order)
            q.execute('SELECT * FROM customer_order_item WHERE order_id=%s ORDER BY order_item_id LIMIT 1', (source_id,))
            item = q.fetchone()
            item.pop('order_item_id')
            item.update(order_id=order_id, quantity=Decimal(10), material_id=7)
            insert_copy('customer_order_item', item)
            result['order'] = order['order_no']
            result['plan'] = action('li_planner', 'planner', 'createPlan', orderId=order['order_no'], planStart='2026-12-01', planEnd='2026-12-15', plannedQty=10)['id']
            action('li_planner', 'planner', 'publishPlan', planId=result['plan'])
            action('li_planner', 'planner', 'submitPlanToManager', planId=result['plan'])
            checkpoint('plan submitted')
            result['workOrder'] = action('li_manager', 'manager', 'createWorkOrder', planId=result['plan'])['id']
            wo = rows('SELECT work_order_id,route_id FROM work_order WHERE work_order_no=%s', (result['workOrder'],))[0]
            result['workOrderId'] = wo['work_order_id']
            step_names = ['主板装配', '电源板装配', '接口板装配', '显示屏加工', '面板贴附', '外壳装配', '整机组装', '支架底座装配']
            operators = [args.first_operator, 'huang_operator', 'yang_operator', 'zhao_operator', 'wang_operator', 'gu_operator', 'sun_operator', 'han_operator']
            preview = request('li_manager', '/mes/manager/smart-dispatch/preview?planId=' + result['plan'])
            machines = {row['processStep']: row for row in preview['recommendations']}
            result['dispatches'] = []
            for name, user in zip(step_names, operators):
                machine = machines[name]
                assert machine.get('equipmentCode'), machine
                dispatch = action('li_manager', 'manager', 'createDispatch', workOrderId=result['workOrder'], processStep=name, operator=user, planQty=10, equipmentCode=machine['equipmentCode'], equipment=machine['equipmentName'])
                result['dispatches'].append({'id': dispatch['id'], 'operator': user, 'equipmentCode': machine['equipmentCode']})
            checkpoint('all eight stages dispatched')
        if args.pause_after_dispatch:
            result.update(phase='dispatched',success=True)
            print(json.dumps({'success':True,'phase':'dispatched','requests':len(result['requests'])}))
            return 0
        for index, task in enumerate(result['dispatches']):
            if args.resume:
                existing=rows('SELECT status,completed_quantity,(SELECT SUM(w.completed_quantity) FROM work_report w WHERE w.dispatch_id=d.dispatch_id) AS reported FROM dispatch_task d WHERE dispatch_no=%s',(task['id'],))
                if existing and existing[0]['status'] in ('QC_PENDING','COMPLETED') and existing[0]['completed_quantity']==Decimal(10) and existing[0]['reported']==Decimal(10):
                    continue
            user, dispatch = task['operator'], task['id']
            notices = request(user, '/mes/notifications/inbox')
            if training_stack:
                deadline=time.monotonic()+12
                while not any(n.get('dispatchNo')==dispatch for n in notices) and time.monotonic()<deadline:
                    time.sleep(.15);notices=request(user,'/mes/notifications/inbox')
            assert any(n.get('dispatchNo') == dispatch for n in notices)
            action(user, 'operator', 'acceptDispatch', dispatchId=dispatch)
            picked = action(user, 'operator', 'pickAllMaterials', dispatchId=dispatch)
            assert picked['allDone'], picked
            action(user, 'operator', 'startDispatch', dispatchId=dispatch)
            report_fields = dict(dispatchId=dispatch, reportQty=10, startTime='2026-12-01 08:00:00', endTime='2026-12-01 09:00:00', requestId='audit-' + dispatch)
            if args.verify_retries and index == 0:
                try:
                    action(user, 'operator', 'submitReport', **{**report_fields, 'reportQty': 11, 'requestId': 'overrun-' + dispatch})
                    raise AssertionError('Overrun was accepted')
                except AuditRequestFailure as expected:
                    assert '剩余' in str(expected)
                    expected.entry['expectedFailure'] = True
                partial = {**report_fields, 'reportQty': 3, 'requestId': 'partial-' + dispatch}
                with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
                    same_request_results = list(pool.map(lambda _: action(user, 'operator', 'submitReport', **partial), range(2)))
                assert same_request_results[0]['id'] == same_request_results[1]['id']
                persisted = rows('SELECT completed_quantity FROM dispatch_task WHERE dispatch_no=%s', (dispatch,))[0]
                assert persisted['completed_quantity'] == Decimal(3)
                report_fields['reportQty'] = 7
                result['concurrentReportRetry'] = {'sameReportId': True, 'completedQuantityAfterTwoRequests': 3}
            report = action(user, 'operator', 'submitReport', **report_fields)
            if args.verify_retries and index == 0:
                assert action(user, 'operator', 'submitReport', **report_fields)['id'] == report['id']
            result.setdefault('reports', []).append(report)
        checkpoint('all eight stages reported')
        if args.pause_before_quality:
            result.update(phase='reported',success=True)
            print(json.dumps({'success':True,'phase':'reported','requests':len(result['requests'])}))
            return 0
        inspections = rows('SELECT inspection_id,inspection_no,inspection_status FROM quality_inspection WHERE work_order_id=%s', (result['workOrderId'],))
        assert len(inspections) == 1 and inspections[0]['inspection_status'] == 'PENDING', inspections
        qi = inspections[0]
        result['inspection'] = qi['inspection_no']
        request('chen_qc', '/quality/inspection/pass', {'inspectionId': qi['inspection_id'], 'operator': 'chen_qc', 'sampleQuantity': 10, 'qualifiedQuantity': 10, 'unqualifiedQuantity': 0, 'remark': 'isolated core flow audit'})
        checkpoint('quality passed')
        # Read the independent Redis runtime through the MES snapshot contract.
        snapshot = request('zhou_warehouse', '/mes/snapshot')
        result['snapshotKeys'] = list(snapshot)
        args.output.parent.mkdir(parents=True, exist_ok=True)
        (args.output.parent / 'snapshot.json').write_text(json.dumps(snapshot, ensure_ascii=False, default=str), encoding='utf-8')
        tasks = snapshot.get('inboundTasks', [])
        task = next(t for t in tasks if t.get('refNo') == qi['inspection_no'])
        if args.pause_before_inbound:
            result['pendingInboundTask'] = task
            result['pausedBeforeInbound'] = True
            result['success'] = True
            print(json.dumps({'success': True, 'pausedBeforeInbound': True, 'requests': len(result['requests'])}))
            return 0
        slots = request('zhou_warehouse', '/warehouse/slots/available?category=FINISHED')
        def inbound():
            return action('zhou_warehouse', 'warehouse', 'confirmInbound', taskId=task['id'], slotCode=slots[0]['slotCode'])
        if args.verify_rollback:
            before_stock = rows('SELECT COALESCE(SUM(quantity_on_hand),0) AS qty FROM inventory WHERE material_id=7')[0]['qty']
            receipt = 'ITQI' + str(qi['inspection_id'])
            q.execute("ALTER TABLE inventory_transaction ADD CONSTRAINT core_audit_receipt_reject CHECK (transaction_no <> '" + receipt + "')")
            try:
                try:
                    inbound()
                    raise AssertionError('Receipt failure was swallowed')
                except AuditRequestFailure as expected:
                    expected.entry['expectedFailure'] = True
                after_stock = rows('SELECT COALESCE(SUM(quantity_on_hand),0) AS qty FROM inventory WHERE material_id=7')[0]['qty']
                assert before_stock == after_stock
                assert not rows('SELECT transaction_id FROM inventory_transaction WHERE transaction_no=%s', (receipt,))
                status = request('zhou_warehouse', '/mes/snapshot')
                assert any(t['id'] == task['id'] and t['status'] == '待入库' for t in status['inboundTasks'])
                result['receiptFailureRollback'] = {'stockUnchanged': True, 'noReceiptCommitted': True, 'taskStillPending': True}
            finally:
                q.execute('ALTER TABLE inventory_transaction DROP CHECK core_audit_receipt_reject')
        if args.verify_retries:
            def attempt(_):
                try:
                    return inbound()
                except AuditRequestFailure as expected:
                    assert any(word in str(expected) for word in ['已入库', '不允许确认'])
                    expected.entry['expectedFailure'] = True
                    return None
            with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
                attempts = list(pool.map(attempt, range(2)))
            successful = [value for value in attempts if value is not None]
            assert len(successful) == 1, attempts
            result['inbound'] = successful[0]
            result['concurrentInbound'] = {'requests': 2, 'successfulCommits': 1}
        else:
            result['inbound'] = inbound()
        checkpoint('warehouse inbound confirmed')
        final = result['states'][-1]
        assert final['workOrders'][0]['completed_quantity'] == Decimal(10)
        assert final['workOrders'][0]['qualified_quantity'] == Decimal(10)
        product_in = [t for t in final['stockLedger'] if t['transaction_type'] == 'PRODUCT_IN']
        assert len(product_in) == 1 and product_in[0]['quantity'] == Decimal(10), product_in
        assert all(t['status'] == 'COMPLETED' and t['completed_quantity'] == Decimal(10) for t in final['dispatches'])
        result['success'] = True
        result['phase'] = 'completed'
    except Exception as error:
        result['success'] = False
        result['error'] = str(error)
    finally:
        db.close()
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(result, ensure_ascii=False, indent=2, default=str), encoding='utf-8')
    print(json.dumps({'success': result['success'], 'requests': len(result['requests']), 'error': result.get('error'), 'output': str(args.output)}, ensure_ascii=False))
    return 0 if result['success'] else 1


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    sys.exit(main())
