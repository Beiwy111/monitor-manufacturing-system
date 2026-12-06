"""Compare actual native assistant stream facts with the isolated authoritative SQL."""
import argparse,json
from pathlib import Path
from decimal import Decimal
import pymysql
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--dialogue',type=Path,required=True);p.add_argument('--draft',required=True);a=p.parse_args();c=json.loads((a.stage/'stack-private.json').read_text());assert c['project']=='mes-training-20261130'
    dialogue=json.loads((a.dialogue/'dialogue.json').read_text(encoding='utf8'));assert dialogue['completed'] and not dialogue['pageErrors']
    def dictionaries(value):
        if isinstance(value,dict):
            yield value
            for v in value.values():yield from dictionaries(v)
        elif isinstance(value,list):
            for v in value:yield from dictionaries(v)
    events=json.loads((a.dialogue/'inventory-events.json').read_text(encoding='utf8'));groups=[d['rows'] for d in dictionaries(events) if isinstance(d.get('rows'),list) and d['rows'] and isinstance(d['rows'][0],dict) and 'record_id' in d['rows'][0]];assert groups;rows=groups[-1]
    db=pymysql.connect(host='127.0.0.1',port=23306,user='mes_training_app',password=c['appPassword'],database='mes_training',cursorclass=pymysql.cursors.DictCursor)
    try:
        q=db.cursor();q.execute('SELECT inventory_id,material_id,quantity_on_hand,quantity_reserved,quantity_available FROM inventory ORDER BY inventory_id');sql={str(r['inventory_id']):r for r in q.fetchall()};assert {str(r['record_id']) for r in rows}==set(sql)
        for row in rows:
            source=sql[str(row['record_id'])];assert str(row['material_id'])==str(source['material_id'])
            for field in ['quantity_on_hand','quantity_reserved','quantity_available']:assert Decimal(str(row[field]))==source[field]
        confirmation=json.loads((a.dialogue/'confirmation-events.json').read_text(encoding='utf8'));assert any(d.get('status')=='PENDING' and d.get('actionCode')=='publishPlan' for d in dictionaries(confirmation));q.execute('SELECT plan_status FROM production_plan WHERE plan_no=%s',(a.draft,));assert q.fetchone()['plan_status']=='DRAFT'
        ordinary=next(x for x in dialogue['cases'] if x['name']=='ordinary');assert ordinary['hasReply'] and '暂不可用' not in ordinary['reply']
        report={'inventoryRowsMatchedToTrainingSQL':len(rows),'allInventoryIdentitiesAndThreeQuantitiesMatched':True,'pendingFixtureStillDraft':True,'noConfirmationExecuted':True,'ordinarySeconds':ordinary['seconds'],'pageErrors':dialogue['pageErrors'],'success':True};(a.stage/'checks/final-assistant-proof.json').write_text(json.dumps(report,indent=2),encoding='utf8');print(json.dumps(report))
    finally:db.close()
if __name__=='__main__':main()
