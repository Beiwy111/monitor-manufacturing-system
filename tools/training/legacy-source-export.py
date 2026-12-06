"""Export only historical inbound proof under a read-only MySQL transaction.

The runtime input is the immutable pre-audit backup. No SQL updates, schema
changes, credentials or arbitrary SQL are accepted or emitted by this tool.
"""
import argparse, datetime, decimal, json, os, re
from pathlib import Path
import pymysql
import yaml

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--runtime-backup',type=Path,required=True);ap.add_argument('--output',type=Path,required=True);args=ap.parse_args()
    root=Path(__file__).resolve().parents[2];resources=root/'backend/src/main/resources'
    settings=yaml.safe_load((resources/'application.yaml').read_text(encoding='utf-8-sig'))['spring']['datasource']
    settings.update(yaml.safe_load((resources/'application-local.yaml').read_text(encoding='utf-8-sig'))['spring']['datasource'])
    def resolve(value):return re.sub(r'\$\{([^}:]+):([^}]*)\}',lambda m:os.environ.get(m[1],m[2]),value)
    runtime=json.loads(args.runtime_backup.read_text(encoding='utf-8-sig'))
    db=pymysql.connect(host='127.0.0.1',user=resolve(settings['username']),password=resolve(settings['password']),database='display_manufacturing',cursorclass=pymysql.cursors.DictCursor)
    try:
        with db.cursor() as q:
            q.execute('START TRANSACTION READ ONLY')
            result={}
            for key,sql in [('flows',"SELECT * FROM inventory_transaction WHERE transaction_type='PRODUCT_IN'"),('inspections','SELECT * FROM quality_inspection'),('barcodes',"SELECT * FROM inventory_barcode WHERE source_type='PRODUCT_IN'"),('workOrders','SELECT work_order_id,work_order_no FROM work_order')]:
                q.execute(sql);result[key]=q.fetchall()
            result['tasks']=runtime['inboundTasks']
        def encode(value):
            if isinstance(value,(datetime.datetime,datetime.date)):return value.isoformat()
            if isinstance(value,decimal.Decimal):return str(value)
            raise TypeError(type(value).__name__)
        args.output.write_text(json.dumps(result,ensure_ascii=False,indent=2,default=encode),encoding='utf8')
        print(json.dumps({'readOnly':True,'counts':{k:len(v) for k,v in result.items()}}))
    finally:db.rollback();db.close()

if __name__=='__main__':main()
