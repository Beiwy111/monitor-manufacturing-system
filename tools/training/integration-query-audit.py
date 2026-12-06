"""Real RMI/SOAP and database-scope checks through the isolated MES HTTP entry."""
import argparse,csv,json,time,urllib.request,urllib.error,urllib.parse
from pathlib import Path
from decimal import Decimal
import pymysql

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--stage',type=Path,required=True);ap.add_argument('--accounts',type=Path,required=True);args=ap.parse_args();cfg=json.loads((args.stage/'stack-private.json').read_text(encoding='utf8'));assert cfg['project']=='mes-training-20261130' and cfg['database']=='mes_training'
    account=next(r for r in csv.DictReader(args.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');tokens={};report={'cases':[]}
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=cfg['appPassword'],database='mes_training',autocommit=True,cursorclass=pymysql.cursors.DictCursor);q=db.cursor()
    def call(user,path,body=None):
        headers={'Content-Type':'application/json'}
        if user in tokens:headers['Authorization']='Bearer '+tokens[user]
        req=urllib.request.Request('http://127.0.0.1:28088'+path,data=json.dumps(body).encode() if body is not None else None,headers=headers)
        try:r=urllib.request.urlopen(req,timeout=20)
        except urllib.error.HTTPError as e:r=e
        return json.load(r)
    try:
        q.execute("UPDATE user SET password_hash=(SELECT secret FROM (SELECT password_hash AS secret FROM user WHERE username='admin') p),status=1 WHERE username='wu_operator'")
        for user in ['admin','li_planner','li_manager','li_operator','wu_operator','chen_qc','zhou_warehouse']:
            for i in range(30):
                try:value=call(user,'/auth/login',{'username':user,'password':account['password']});assert value.get('code')==200;tokens[user]=value['data']['token'];break
                except Exception:
                    if i==29:raise
                    time.sleep(.5)
        stock=call('li_planner','/training/inventory-reference');assert stock.get('code')==200,stock
        q.execute('SELECT inventory_id,material_id,quantity_on_hand,quantity_reserved,quantity_available FROM inventory');expected={r['inventory_id']:r for r in q.fetchall()};assert len(stock['data']['rows'])==len(expected)
        for row in stock['data']['rows']:
            source=expected[row['inventoryId']];assert source['material_id']==row['materialId']
            for actual,key in [('onHand','quantity_on_hand'),('reserved','quantity_reserved'),('available','quantity_available')]:assert Decimal(str(row[actual]))==source[key]
        report['cases'].append({'case':'cross-JVM RMI matches every inventory ID/material/three quantities','rows':len(expected),'servedBy':stock['data']['serviceInstance'],'passed':True})
        assert call('li_operator','/training/inventory-reference').get('code')==403
        assert call('li_planner','/training/inventory-reference?materialCode=MISSING').get('code')==404
        assert call('anonymous','/training/inventory-reference').get('code')==401
        report['cases'].append({'case':'RMI roles, nonexistent material and anonymous entry rejected','passed':True})
        chain=json.loads((args.stage/'checks/task4-core-chain.json').read_text(encoding='utf8'));path='/training/work-order-trace?'+urllib.parse.urlencode({'workOrderNo':chain['workOrder']})
        result=call('li_manager',path);assert result.get('code')==200,result;data=result['data'];assert data['workOrder']['workOrderNo']==chain['workOrder'] and Decimal(data['workOrder']['completedQuantity'])==10
        assert len(data['reports'])==8 and len(data['inspections'])==1 and len(data['receipts'])==1
        assert Decimal(data['receipts'][0]['quantity'])==10
        assert call('li_operator',path).get('code')==200
        assert call('wu_operator',path).get('code')==403
        assert call('li_manager','/training/work-order-trace?workOrderNo=WO-MISSING').get('code')==404
        report['cases'].append({'case':'SOAP trace joins WO/eight reports/QI/one receipt, with persisted assignee scope','passed':True})
        wsdl=urllib.request.urlopen('http://127.0.0.1:28095/soap?wsdl',timeout=5).read();assert b'GetWorkOrderTrace' in wsdl and b'http://schemas.xmlsoap.org/wsdl/soap/' in wsdl
        (args.stage/'checks/task5-live.wsdl').write_bytes(wsdl)
        reader=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_read',password=cfg['readPassword'],database='mes_training',autocommit=True)
        try:
            with reader.cursor() as r:
                try:r.execute('UPDATE inventory SET quantity_on_hand=quantity_on_hand WHERE inventory_id=1');raise AssertionError('Read-only service credential can write')
                except pymysql.err.OperationalError as e:assert e.args[0]==1142
        finally:reader.close()
        report['cases'].append({'case':'published WSDL and actual read-only DB grant verified','passed':True})
        q.execute("SELECT order_no FROM customer_order WHERE audit_status IN ('APPROVED','PLAN_PENDING') ORDER BY order_id LIMIT 1");order=q.fetchone()['order_no']
        wizard=call('li_planner','/mes/action',{'action':'loadManualPlanWizard','payload':{'orderId':order,'plannedQty':10}});assert wizard.get('code')==200 and wizard['data'].get('inventoryReference') is not None,wizard
        report['cases'].append({'case':'native manual planning entry consumes remote inventory reference','passed':True})
        report.update(success=True,workOrder=chain['workOrder'])
    except Exception as e:report.update(success=False,error=str(e))
    finally:db.close();(args.stage/'checks/task5-live.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps({'success':report.get('success'),'cases':len(report['cases']),'error':report.get('error')},ensure_ascii=False));return 0 if report.get('success') else 1
if __name__=='__main__':raise SystemExit(main())
