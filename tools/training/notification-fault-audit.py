"""Exercise real broker/consumer outages only in the explicitly named training stack."""
import argparse,base64,csv,json,subprocess,time,urllib.request,urllib.error,uuid
from pathlib import Path
import pymysql

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--stage',type=Path,required=True);ap.add_argument('--accounts',type=Path,required=True);args=ap.parse_args()
    root=Path(__file__).resolve().parents[2];stage=args.stage.resolve();cfg=json.loads((stage/'stack-private.json').read_text(encoding='utf8'))
    assert cfg['project']=='mes-training-20261130' and cfg['database']=='mes_training'
    compose=['docker','compose','--env-file',str(stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')]
    admin=next(r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig')) if r['username']=='admin')
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=cfg['appPassword'],database='mes_training',autocommit=True,cursorclass=pymysql.cursors.DictCursor)
    inbox=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_notification',password=cfg['notificationPassword'],database='mes_notifications',autocommit=True,cursorclass=pymysql.cursors.DictCursor)
    q=db.cursor();n=inbox.cursor();report={'cases':[]};tokens={};constraint=False
    def query(sql,args=()):q.execute(sql,args);return q.fetchall()
    def notification(sql,args=()):n.execute(sql,args);return n.fetchall()
    def service(name,action):
        assert name in ('rabbitmq','notification-service') and action in ('stop','start')
        p=subprocess.run(compose+[action,name],stdout=subprocess.PIPE,stderr=subprocess.PIPE);assert p.returncode==0,'Training service control failed'
    def call(user,path,body=None):
        headers={'Content-Type':'application/json'}
        if user in tokens:headers['Authorization']='Bearer '+tokens[user]
        req=urllib.request.Request('http://127.0.0.1:28088'+path,data=json.dumps(body).encode() if body is not None else None,headers=headers)
        try:r=urllib.request.urlopen(req,timeout=30)
        except urllib.error.HTTPError as e:r=e
        data=json.load(r);assert data.get('code') in (0,200,'200'),{'path':path,'code':data.get('code'),'message':data.get('msg')};return data['data']
    def action(name,**payload):return call('li_planner','/mes/action',{'action':name,'operator':'li_planner','roleKey':'planner','payload':payload})
    def wait(fn,seconds=35):
        end=time.monotonic()+seconds
        while time.monotonic()<end:
            result=fn()
            if result:return result
            time.sleep(.25)
        raise AssertionError('Training recovery condition timed out')
    def copy(table,row,pk):
        row=dict(row);row.pop(pk,None);q.execute('INSERT INTO `'+table+'` ('+','.join('`'+k+'`' for k in row)+') VALUES ('+','.join(['%s']*len(row))+')',list(row.values()));return q.lastrowid
    def plan():
        original=query('SELECT * FROM customer_order ORDER BY order_id LIMIT 1')[0];number='CO-MQ-'+str(time.time_ns());oid=copy('customer_order',{**original,'order_no':number,'audit_status':'PLAN_PENDING'},'order_id')
        item=query('SELECT * FROM customer_order_item WHERE order_id=%s LIMIT 1',(original['order_id'],))[0];copy('customer_order_item',{**item,'order_id':oid,'quantity':10,'material_id':7},'order_item_id')
        preview=action('loadManualPlanWizard',orderId=number,plannedQty=10)
        result=action('createPlan',orderId=number,plannedQty=10,planStart='2026-12-01',planEnd='2026-12-15',reviewVersion=preview['reviewVersion']);action('publishPlan',planId=result['id']);return result['id']
    def submit(number):
        started=time.monotonic();action('submitPlanToManager',planId=number)
        event=query("SELECT event_id,payload,status,attempt_count FROM mes_event_outbox WHERE event_type='production.plan.submitted' AND aggregate_id=%s",(number,))[0]
        return event,round((time.monotonic()-started)*1000,2)
    def received(event):return notification('SELECT event_id FROM notification_event WHERE event_id=%s',(event,))
    def management(path,body=None):
        auth=base64.b64encode((cfg['rabbitUser']+':'+cfg['rabbitPassword']).encode()).decode();req=urllib.request.Request('http://127.0.0.1:25673/api/'+path,data=json.dumps(body).encode() if body is not None else None,headers={'Content-Type':'application/json','Authorization':'Basic '+auth});return json.load(urllib.request.urlopen(req,timeout=5))
    def publish(body,routing='production.plan.submitted'):
        response=management('exchanges/%2F/mes.training.events/publish',{'routing_key':routing,'payload':body,'payload_encoding':'string','properties':{'delivery_mode':2,'content_type':'application/json'}});assert response['routed']
    def ddl(sql):
        p=subprocess.run(compose+['exec','-T','mysql-primary','sh','-c','MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -D mes_notifications'],input=sql.encode(),stdout=subprocess.PIPE,stderr=subprocess.PIPE);assert p.returncode==0,'Training fault constraint failed'
    try:
        tokens['li_planner']=call('li_planner','/auth/login',{'username':'li_planner','password':admin['password']})['token']
        first=plan();service('rabbitmq','stop');event,ms=submit(first)
        wait(lambda:query('SELECT attempt_count FROM mes_event_outbox WHERE event_id=%s',(event['event_id'],))[0]['attempt_count']>0,15)
        assert not received(event['event_id']);service('rabbitmq','start');wait(lambda:received(event['event_id']),60)
        report['cases'].append({'case':'broker outage commits business and later delivers the saved event','commitMs':ms,'eventId':event['event_id'],'passed':True})
        second=plan();service('notification-service','stop');event,ms=submit(second)
        wait(lambda:query('SELECT status FROM mes_event_outbox WHERE event_id=%s',(event['event_id'],))[0]['status']=='PUBLISHED');assert not received(event['event_id'])
        service('notification-service','start');wait(lambda:received(event['event_id']),60)
        report['cases'].append({'case':'durable queue holds messages across consumer restart','eventId':event['event_id'],'passed':True})
        publish(event['payload']);time.sleep(1)
        assert notification('SELECT COUNT(*) qty FROM notification_inbox WHERE event_id=%s',(event['event_id'],))[0]['qty']==1
        report['cases'].append({'case':'real broker redelivery creates one inbox row','passed':True})
        before=management('queues/%2F/mes.training.notifications.dead').get('messages',0);publish('{"schemaVersion":999}')
        wait(lambda:management('queues/%2F/mes.training.notifications.dead').get('messages',0)>before)
        report['cases'].append({'case':'invalid envelope is dead-lettered without hot requeue','passed':True})
        poison_id='FAULT-'+uuid.uuid4().hex;valid=json.loads(event['payload']);valid.update(eventId=str(uuid.uuid4()),eventType='system.notification',aggregateId=poison_id)
        ddl("ALTER TABLE notification_inbox ADD CONSTRAINT training_notification_reject CHECK(aggregate_id<>'"+poison_id+"')");constraint=True
        before=management('queues/%2F/mes.training.notifications.dead').get('messages',0);publish(json.dumps(valid),'system.notification')
        wait(lambda:management('queues/%2F/mes.training.notifications.dead').get('messages',0)>before)
        assert not received(valid['eventId'])
        dead=management('queues/%2F/mes.training.notifications.dead/get',{'count':10,'ackmode':'ack_requeue_true','encoding':'auto','truncate':100000})
        receipt=next(m for m in dead if valid['eventId'] in m.get('payload',''));assert receipt['properties']['headers']['mes-retry']==3
        ddl('ALTER TABLE notification_inbox DROP CHECK training_notification_reject');constraint=False
        publish(json.dumps(valid),'system.notification');wait(lambda:received(valid['eventId']))
        report['cases'].append({'case':'DB failure retries three times, rolls back dedup, then recovers after explicit replay','retryCount':3,'passed':True})
        report['success']=True
    except Exception as e:report['success']=False;report['error']=str(e)
    finally:
        if constraint:
            try:ddl('ALTER TABLE notification_inbox DROP CHECK training_notification_reject')
            except Exception:pass
        for name in ('rabbitmq','notification-service'):
            try:service(name,'start')
            except Exception:pass
        db.close();inbox.close();(stage/'checks/task3-faults.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps({'success':report.get('success'),'cases':len(report['cases']),'error':report.get('error')},ensure_ascii=False));return 0 if report.get('success') else 1
if __name__=='__main__':raise SystemExit(main())
