"""Verify original rows and schema, allowing exactly the captured preview audit.

Unlike a byte-equal dump check, this explicitly accounts for the real assistant
preview's append-only audit entry. It never deletes that log to obtain equality.
"""
import argparse, hashlib, json, os, re, subprocess
from pathlib import Path
import yaml

def tuples(statement):
    data=statement.split(' VALUES ',1)[1].rstrip(';');out=[];depth=0;quoted=False;escape=False;start=0
    for index,char in enumerate(data):
        if quoted:
            if escape:escape=False
            elif char=='\\':escape=True
            elif char=="'":quoted=False
            continue
        if char=="'":quoted=True
        elif char=='(':
            if depth==0:start=index
            depth+=1
        elif char==')':
            depth-=1
            if depth==0:out.append(data[start:index+1])
    assert depth==0 and not quoted
    return out

def main():
    ap=argparse.ArgumentParser();ap.add_argument('--backup-root',type=Path,required=True);ap.add_argument('--checks',type=Path,required=True);args=ap.parse_args()
    root=Path(__file__).resolve().parents[2];resource=root/'backend/src/main/resources';ds=yaml.safe_load((resource/'application.yaml').read_text(encoding='utf-8-sig'))['spring']['datasource'];ds.update(yaml.safe_load((resource/'application-local.yaml').read_text(encoding='utf-8-sig'))['spring']['datasource'])
    def resolve(s):return re.sub(r'\$\{([^}:]+):([^}]*)\}',lambda m:os.environ.get(m[1],m[2]),s)
    env=os.environ.copy();env['MYSQL_PWD']=resolve(ds['password']);after=args.checks/'original-business-preserved.sql'
    with after.open('wb') as handle:
        process=subprocess.run([r'D:/MySQL/MySQL Server 8.0/bin/mysqldump.exe','--host=127.0.0.1','--user='+resolve(ds['username']),'--single-transaction','--skip-lock-tables','--no-tablespaces','--set-gtid-purged=OFF','--default-character-set=utf8mb4','display_manufacturing'],env=env,stdout=handle,stderr=subprocess.PIPE)
    assert process.returncode==0,'Read-only dump failed'
    before=(args.backup_root/'original-business.sql').read_text(encoding='utf8');current=after.read_text(encoding='utf8')
    def canonical(text):return '\n'.join(line for line in text.splitlines() if not line.startswith(('-- Dump completed on ','-- Host: ')))
    def audit_rows(text):return tuples(next(line for line in text.splitlines() if line.startswith('INSERT INTO `operation_log` ')))
    old=audit_rows(before);new=audit_rows(current);assert set(old).issubset(new),'An original audit row changed or disappeared'
    appended=[r for r in new if r not in set(old)]
    wire=json.loads((args.checks/'assistant-confirmation/confirmation-events.json').read_text(encoding='utf8'))
    pending=[e.get('payload',{}).get('legacy',{}).get('data',{}) for e in wire];pending=[r for r in pending if r.get('status')=='PENDING' and r.get('actionCode')=='production.dispatch.remind'];assert len(pending)==1
    proposal=pending[0]['confirmation']['proposalId'];assert len(appended)==1 and proposal in appended[0] and "'AI_PLAN_CREATED'" in appended[0] and 'production.dispatch.remind' in appended[0]
    def without_verified_audit(text):
        table=None;out=[]
        for line in canonical(text).splitlines():
            if line.startswith('CREATE TABLE `'):table=line.split('`')[1]
            if line.startswith('INSERT INTO `operation_log` '):continue
            if table=='operation_log' and line.startswith(') ENGINE='):line=re.sub(r' AUTO_INCREMENT=\d+','',line)
            out.append(line)
        return '\n'.join(out)
    unchanged=without_verified_audit(before)==without_verified_audit(current);assert unchanged,'Unexpected original data or schema change'
    runtime=subprocess.check_output(['redis-cli','--raw','GET','mes:runtime:state']).rstrip(b'\r\n');runtime_before=(args.backup_root/'redis-runtime-before.json').read_bytes().rstrip(b'\r\n');assert runtime==runtime_before
    report={'wholeDumpByteIdentical':canonical(before)==canonical(current),'allExistingRowsAndSchemaPreserved':unchanged,'originalRedisBusinessStateUnchanged':True,'onlyAddedRows':[{'table':'operation_log','logId':int(re.match(r'\((\d+),',appended[0])[1]),'operation':'AI_PLAN_CREATED','action':'production.dispatch.remind','proposalId':proposal,'executed':False}],'originalAuditRows':len(old),'currentAuditRows':len(new),'beforeCanonicalSha256':hashlib.sha256(canonical(before).encode()).hexdigest(),'afterCanonicalSha256':hashlib.sha256(canonical(current).encode()).hexdigest()}
    (args.checks/'data-preservation-verified.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps({'existingRowsAndSchemaPreserved':True,'originalRedisUnchanged':True,'expectedAppendedPreviewAuditRows':1,'wholeDumpByteIdentical':report['wholeDumpByteIdentical']}))

if __name__=='__main__':main()
