"""Publish a portable, anonymized MES demo copy. The source session is read-only."""
import argparse,base64,datetime,decimal,gzip,hashlib,json,os,re,socket
from pathlib import Path

ROOT=Path(__file__).resolve().parents[2]
EMPTY_TABLES={'assistant_order_draft_v2','mes_face_audit','mes_face_binding','mes_face_cleanup'}
CONTACT=re.compile(r'phone|mobile|email|contact|ip_address|bank_account|account_number|account_no',re.I)
SECRET=re.compile(r'password|secret|token|api.?key|authorization|credential|private.?key|face.?image',re.I)
CITIES='上海 北京 天津 重庆 深圳 广州 杭州 南京 苏州 合肥 福州 厦门 武汉 长沙 郑州 济南 青岛 成都 西安 昆明 贵阳 南宁 沈阳 哈尔滨 乌鲁木齐 呼和浩特 宁波 东莞 佛山 无锡'.split()

def allowed_target_database(name):return bool(re.fullmatch(r'mes_demo(?:_[a-zA-Z0-9_]+)?',name or ''))
def region(value):
    value=str(value or '')
    match=re.match(r'^(.{1,12}?(?:省|自治区))?(.{1,12}?(?:市|自治州|地区))',value)
    if match:return match.group(0)+'（演示区域）'
    city=next((city for city in CITIES if city in value),None)
    return city+'市（演示区域）' if city else '演示区域（未定位）'

class PublicDataPolicy:
    def __init__(self,users,customers,suppliers,demo_hash):
        self.demo_hash=demo_hash;self.names={}
        for index,name in enumerate(sorted({str(n) for n in customers if n})):self.names[name]=name if name.startswith('演示客户') else f'历史演示客户{index+1:03d}'
        for index,name in enumerate(sorted({str(n) for n in suppliers if n})):self.names[name]=f'演示供应商{index+1:03d}'
        for index,user in enumerate(users):
            name=user.get('real_name')
            if name and name not in self.names:self.names[str(name)]=f'演示人员{index+1:03d}'
    def text(self,value):
        for old,new in sorted(self.names.items(),key=lambda p:-len(p[0])):value=value.replace(old,new)
        value=re.sub(r'(?<!\w)1[3-9]\d{9}(?!\w)','[演示联系方式]',value)
        value=re.sub(r'[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}','demo@example.invalid',value)
        value=re.sub(r'\b(?:sk-|app-)[A-Za-z0-9_-]{20,}','[REMOVED]',value)
        return value
    def value(self,key,value):
        if value is None:return None
        if SECRET.search(key):return '[REMOVED]'
        if CONTACT.search(key):return ''
        if 'address' in key.lower():return region(value)
        if isinstance(value,dict):return {k:self.value(k,v) for k,v in value.items() if not SECRET.search(k)}
        if isinstance(value,list):return [self.value('',v) for v in value]
        if isinstance(value,str):
            if value.lstrip().startswith(('{','[')):
                try:return json.dumps(self.value('',json.loads(value)),ensure_ascii=False,separators=(',',':'))
                except ValueError:pass
            return self.text(value)
        return value
    def record(self,table,row):
        result={key:self.value(key,value) for key,value in row.items()}
        if table=='user':
            result['username']=row['username'];result['password_hash']=self.demo_hash
        if table=='operation_log':
            if 'operation_content' in result:result['operation_content']='演示操作记录（参数正文已移除）'
            if 'error_message' in result:result['error_message']=''
        if table=='material' and 'image_url' in result:result['image_url']=''
        return result

def source_settings(root=ROOT):
    import yaml
    resource=root/'backend/src/main/resources';data=yaml.safe_load((resource/'application.yaml').read_text(encoding='utf8'));local=resource/'application-local.yaml'
    ds=dict(data['spring']['datasource'])
    if local.exists():ds.update(yaml.safe_load(local.read_text(encoding='utf8'))['spring']['datasource'])
    def resolve(value):return re.sub(r'\$\{([^}:]+):([^}]*)\}',lambda m:os.environ.get(m[1],m[2]),str(value))
    match=re.search(r'jdbc:mysql://([^/:]+)(?::(\d+))?/([^?]+)',resolve(ds['url']))
    if not match:raise ValueError('Explicit MySQL source required')
    return {'host':match[1],'port':int(match[2] or 3306),'database':match[3],'user':resolve(ds['username']),'password':resolve(ds['password'])},data

def encode(value):
    if isinstance(value,(datetime.datetime,datetime.date,datetime.time,decimal.Decimal)):return str(value)
    if isinstance(value,bytes):return {'$binary':base64.b64encode(value).decode()}
    raise TypeError(type(value).__name__)
def decoded(value):return base64.b64decode(value['$binary']) if isinstance(value,dict) and set(value)=={'$binary'} else value
def quote(identifier):
    if not re.fullmatch(r'[A-Za-z0-9_]+',identifier):raise ValueError('Invalid SQL identifier')
    return '`'+identifier+'`'
def write_gzip(path,body):
    with path.open('wb') as stream:
        with gzip.GzipFile(filename='',mode='wb',fileobj=stream,mtime=0) as archive:archive.write(body)

def read_runtime(data):
    # RESP GET only: no Redis keys or sessions are modified/exported.
    config=data['spring']['data']['redis'];host=config.get('host','localhost');port=int(config.get('port',6379));database=int(config.get('database',0))
    with socket.create_connection((host,port),timeout=4) as sock:
        stream=sock.makefile('rb')
        def command(*parts):
            args=[str(p).encode() for p in parts];sock.sendall(b'*'+str(len(args)).encode()+b'\r\n'+b''.join(b'$'+str(len(p)).encode()+b'\r\n'+p+b'\r\n' for p in args));line=stream.readline()
            if line.startswith(b'-'):raise ValueError('Redis source access failed')
            if line.startswith(b'$'):
                length=int(line[1:]);body=stream.read(length) if length>=0 else None
                if length>=0:stream.read(2)
                return body
            return line
        if config.get('password'):command('AUTH',config['password'])
        command('SELECT',database);raw=command('GET','mes:runtime:state')
    return json.loads(raw) if raw else {}

def export(output):
    import pymysql,bcrypt
    settings,data=source_settings();db=pymysql.connect(**settings,charset='utf8mb4',cursorclass=pymysql.cursors.DictCursor,autocommit=False)
    output.mkdir(parents=True,exist_ok=True);q=db.cursor();q.execute('SET SESSION TRANSACTION READ ONLY');q.execute('SET SESSION TRANSACTION ISOLATION LEVEL REPEATABLE READ');db.begin()
    try:
        q.execute('SHOW FULL TABLES');names=[list(r.values())[0] for r in q.fetchall() if list(r.values())[1]=='BASE TABLE'];tables=[]
        for name in names:
            q.execute('SHOW CREATE TABLE '+quote(name));ddl=q.fetchone()['Create Table'];q.execute('SELECT * FROM '+quote(name));rows=q.fetchall();tables.append({'name':name,'ddl':ddl,'sourceRowCount':len(rows),'rows':rows})
        source={t['name']:t['rows'] for t in tables};users=source.get('user',[]);customers=[r.get('customer_name') for rows in source.values() for r in rows if 'customer_name' in r];suppliers=[r.get('supplier_name') for rows in source.values() for r in rows if 'supplier_name' in r]
        demo_hash=bcrypt.hashpw(b'MesDemo!2026',bcrypt.gensalt(prefix=b'2a')).decode();policy=PublicDataPolicy(users,customers,suppliers,demo_hash)
        for table in tables:
            table['ddl']=table['ddl'].replace(quote(settings['database'])+'.','')
            table['rows']=[] if table['name'] in EMPTY_TABLES else [policy.record(table['name'],r) for r in table['rows']]
        q.execute('SHOW TRIGGERS');triggers=[]
        for item in q.fetchall():triggers.append('CREATE TRIGGER '+quote(item['Trigger'])+' '+item['Timing']+' '+item['Event']+' ON '+quote(item['Table'])+' FOR EACH ROW '+item['Statement'].replace(quote(settings['database'])+'.',''))
        runtime=read_runtime(data);safe_runtime={}
        for key in ['inboundTasks','issueTasks','stockFlows','extras','logSeq']:
            value=runtime.get(key,{} if key=='extras' else 0 if key=='logSeq' else [])
            if key=='extras':value={k:v for k,v in value.items() if not re.search(r'assistant|agent|chat|conversation|confirmation|proposal|ocr|face|token',k,re.I)}
            safe_runtime[key]=policy.value(key,value)
        safe_runtime.update(operationLogs=[],operatorNotices=[],voiceNotices=[])
        state_sql=(ROOT/'sql/training/003_core_task_persistence.sql').read_text(encoding='utf8');state_ddl=state_sql[state_sql.index('CREATE TABLE'):].strip().rstrip(';')
        tables=[t for t in tables if t['name']!='mes_core_runtime_state'];tables.append({'name':'mes_core_runtime_state','ddl':state_ddl,'sourceRowCount':1,'rows':[{'state_key':'core','state_version':0,'state_json':json.dumps(safe_runtime,ensure_ascii=False,separators=(',',':'))}]})
        document={'format':'mes-public-demo-v1','exportedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'sourceDatabase':settings['database'],'readOnlySource':True,'tables':tables,'triggers':triggers}
        raw=json.dumps(document,ensure_ascii=False,default=encode,allow_nan=False,separators=(',',':')).encode();write_gzip(output/'mes-demo.snapshot.json.gz',raw)
        sql=['-- Sanitized demo only. Import into an EMPTY mes_demo database.','SET NAMES utf8mb4;','SET FOREIGN_KEY_CHECKS=0;','SET SQL_MODE=\'NO_AUTO_VALUE_ON_ZERO\';']
        for table in tables:
            sql.append(table['ddl']+';')
            for row in table['rows']:
                sql.append('INSERT INTO '+quote(table['name'])+' ('+','.join(quote(k) for k in row)+') VALUES ('+','.join(db.escape(decoded(v)) for v in row.values())+');')
        sql.append('DELIMITER $$');sql.extend(trigger+'$$' for trigger in triggers);sql+=['DELIMITER ;','SET FOREIGN_KEY_CHECKS=1;'];write_gzip(output/'mes-demo.sql.gz','\n'.join(sql).encode())
        manifest={'format':document['format'],'exportedAt':document['exportedAt'],'sourceReadOnly':True,'tableRowCounts':{t['name']:len(t['rows']) for t in tables},'triggers':len(triggers),'excludedSensitiveData':sorted(EMPTY_TABLES),'runtimeIncluded':['inboundTasks','issueTasks','stockFlows','business extras'],'anonymized':['customer/supplier/person display names','phones/email/detailed addresses','user password hashes','operation bodies','secrets in JSON'],'demoLogin':{'username':'admin','password':'MesDemo!2026'},'files':{f.name:{'sha256':hashlib.sha256(f.read_bytes()).hexdigest(),'bytes':f.stat().st_size} for f in output.glob('mes-demo*.gz')}}
        (output/'manifest.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf8');print(json.dumps({'tables':len(tables),'orders':manifest['tableRowCounts'].get('customer_order'),'inventory':manifest['tableRowCounts'].get('inventory'),'triggers':len(triggers),'output':str(output),'sourceReadOnly':True}))
    finally:db.rollback();db.close()

def restore(snapshot,database,host,port,user):
    import pymysql
    if not allowed_target_database(database):raise ValueError('Only a NEW mes_demo or mes_demo_* database is accepted; original/training databases are refused')
    document=json.loads(gzip.decompress(snapshot.read_bytes()));assert document['format']=='mes-public-demo-v1'
    db=pymysql.connect(host=host,port=port,user=user,password=os.environ.get('DEMO_MYSQL_PASSWORD',''),charset='utf8mb4',autocommit=True,cursorclass=pymysql.cursors.DictCursor);q=db.cursor()
    try:
        q.execute('SELECT table_name FROM information_schema.tables WHERE table_schema=%s',(database,))
        if q.fetchall():raise ValueError('Target database is not empty; existing data will never be overwritten')
        q.execute('CREATE DATABASE IF NOT EXISTS '+quote(database)+' CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci');q.execute('USE '+quote(database));q.execute('SET FOREIGN_KEY_CHECKS=0')
        for table in document['tables']:q.execute(table['ddl'])
        for table in document['tables']:
            for row in table['rows']:q.execute('INSERT INTO '+quote(table['name'])+' ('+','.join(quote(k) for k in row)+') VALUES ('+','.join(['%s']*len(row))+')',[decoded(v) for v in row.values()])
        for trigger in document['triggers']:q.execute(trigger)
        q.execute('SET FOREIGN_KEY_CHECKS=1');counts={}
        for table in document['tables']:
            q.execute('SELECT COUNT(*) n FROM '+quote(table['name']));counts[table['name']]=q.fetchone()['n'];assert counts[table['name']]==len(table['rows']),table['name']
        print(json.dumps({'restored':True,'database':database,'tables':len(counts),'orders':counts.get('customer_order'),'inventory':counts.get('inventory'),'existingDatabasesUntouched':True}))
    finally:db.close()

def main():
    p=argparse.ArgumentParser(description=__doc__);sub=p.add_subparsers(dest='action',required=True);e=sub.add_parser('export');e.add_argument('--output',type=Path,default=ROOT/'sql/demo');r=sub.add_parser('restore');r.add_argument('--snapshot',type=Path,default=ROOT/'sql/demo/mes-demo.snapshot.json.gz');r.add_argument('--database',default='mes_demo');r.add_argument('--host',default='127.0.0.1');r.add_argument('--port',type=int,default=3306);r.add_argument('--user',default='root');a=p.parse_args()
    if a.action=='export':export(a.output)
    else:restore(a.snapshot,a.database,a.host,a.port,a.user)
if __name__=='__main__':main()
