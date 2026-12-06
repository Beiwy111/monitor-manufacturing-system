"""Read-only exact check of the original development database and original Redis runtime."""
import argparse,json,os,re,subprocess,hashlib
from pathlib import Path
import yaml
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((a.stage/'stack-private.json').read_text());assert cfg['project']=='mes-training-20261130';resource=root/'backend/src/main/resources';ds=yaml.safe_load((resource/'application.yaml').read_text(encoding='utf8'))['spring']['datasource'];ds.update(yaml.safe_load((resource/'application-local.yaml').read_text(encoding='utf8'))['spring']['datasource'])
    def resolve(s):return re.sub(r'\$\{([^}:]+):([^}]*)\}',lambda m:os.environ.get(m[1],m[2]),s)
    env=os.environ.copy();env['MYSQL_PWD']=resolve(ds['password']);after=a.stage/'checks/original-business-after.sql'
    with after.open('wb') as f:r=subprocess.run([r'D:/MySQL/MySQL Server 8.0/bin/mysqldump.exe','--host=127.0.0.1','--user='+resolve(ds['username']),'--single-transaction','--skip-lock-tables','--no-tablespaces','--set-gtid-purged=OFF','--default-character-set=utf8mb4','display_manufacturing'],env=env,stdout=f,stderr=subprocess.PIPE,timeout=60)
    assert r.returncode==0,'Original read-only snapshot unavailable; no data modified'
    def canonical(path):return '\n'.join(line for line in path.read_text(encoding='utf8').splitlines() if not line.startswith(('-- Dump completed on ','-- Host: ')))
    before=canonical(a.stage/'original-business-before.sql');current=canonical(after)
    redis=subprocess.check_output(['redis-cli','--raw','GET','mes:runtime:state']).rstrip(b'\r\n');original=(a.stage/'redis-runtime-before.json').read_bytes();report={'originalDatabase':'display_manufacturing','schemaAndRowsExactlyUnchanged':before==current,'originalTables':len(re.findall(r'CREATE TABLE `',before)),'originalRedisRuntimeUnchanged':json.loads(redis)==json.loads(original),'beforeSha256':hashlib.sha256(before.encode()).hexdigest(),'afterSha256':hashlib.sha256(current.encode()).hexdigest(),'checkReadOnly':True};report['success']=report['schemaAndRowsExactlyUnchanged'] and report['originalRedisRuntimeUnchanged'];(a.stage/'checks/original-preservation.json').write_text(json.dumps(report,indent=2),encoding='utf8');print(json.dumps(report));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
