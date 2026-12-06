"""Actual upstream headers, in-flight connection, real source IPs and owned-node failure."""
import argparse,csv,json,re,subprocess,time
from pathlib import Path
import requests,yaml
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);p.add_argument('--accounts',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((a.stage/'stack-private.json').read_text());assert cfg['project']=='mes-training-20261130';base=['docker','compose','--env-file',str(a.stage/'stack.env'),'-f',str(root/'backend/deploy/training/compose.yaml')];report={'cases':[]}
    password=next(r['password'] for r in csv.DictReader(a.accounts.open(encoding='utf-8-sig')) if r['username']=='admin');login=requests.post('http://127.0.0.1:28088/auth/login',json={'username':'admin','password':password},timeout=8).json();assert login['code']==200;headers={'Authorization':'Bearer '+login['data']['token']}
    def install(name):
        (a.stage/'nginx-active.conf').write_text((root/f'backend/deploy/training/nginx/{name}.conf').read_text(),encoding='utf8');subprocess.run(base+['exec','-T','nginx','nginx','-t'],check=True,capture_output=True);subprocess.run(base+['exec','-T','nginx','nginx','-s','reload'],check=True,capture_output=True);time.sleep(.25)
    def request(path='/training/health'):
        r=requests.get('http://127.0.0.1:28090/api'+path,headers=headers,timeout=8);assert r.status_code==200
        return r,r.headers.get('X-MES-Instance')
    try:
        install('round-robin');seen=[]
        for _ in range(12):
            r,node=request('/auth/userInfo');assert r.json()['data']['username']=='admin';seen.append(node)
        assert set(seen)=={'mes-a','mes-b'} and abs(seen.count('mes-a')-seen.count('mes-b'))<=2,seen
        report['cases'].append({'case':'RR distributes real authenticated requests; shared session accepted on both','upstreams':seen,'passed':True})
        install('least-connections')
        with requests.get('http://127.0.0.1:28090/api/training/acceptance/hold',headers=headers,stream=True,timeout=6) as hold:
            lines=hold.iter_lines(chunk_size=1);opened=next(lines);assert opened==b'data: opened';busy=hold.headers['X-MES-Instance'];choices=[request()[1] for _ in range(6)];assert all(node!=busy for node in choices),(busy,choices)
        report['cases'].append({'case':'least_conn routes short requests away from a real in-flight stream','heldNode':busy,'shortRequestNodes':choices,'passed':True})
        install('ip-hash');image=yaml.safe_load((root/'backend/deploy/training/compose.yaml').read_text())['services']['nginx']['image'];clients=[]
        for suffix,subnet in [('a','172.30.10.'),('b','172.30.21.')]:
            script='hostname -i; for n in 1 2 3 4; do wget -S -O /dev/null http://nginx/api/training/health 2>&1; done'
            r=subprocess.run(['docker','run','--rm','--network',cfg['project']+'_lb-clients-'+suffix,image,'sh','-c',script],capture_output=True,text=True,timeout=25);assert r.returncode==0;nodes=re.findall(r'X-MES-Instance: (mes-[ab])',r.stdout+r.stderr,re.I);assert len(nodes)==4 and len(set(nodes))==1,(suffix,nodes);ip=r.stdout.splitlines()[0].strip();assert ip.startswith(subnet);clients.append({'actualSourceIP':ip,'nodes':nodes})
        assert clients[0]['nodes'][0]!=clients[1]['nodes'][0],clients
        report['cases'].append({'case':'ip_hash keeps each actual /24 client stable and distributes different clients','clients':clients,'passed':True})
        install('round-robin');subprocess.run(base+['stop','mes-b'],check=True,capture_output=True,timeout=35);nodes=[request('/auth/userInfo')[1] for _ in range(8)];assert set(nodes)=={'mes-a'},nodes
        report['cases'].append({'case':'owned MES-b container stopped; same JWT continues through surviving MES-a','nodes':nodes,'passed':True})
        subprocess.run(base+['start','mes-b'],check=True,capture_output=True,timeout=30)
        end=time.monotonic()+90
        while time.monotonic()<end:
            try:
                if set(request()[1] for _ in range(6))=={'mes-a','mes-b'}:break
            except Exception:pass
            time.sleep(1)
        else:raise AssertionError('Recovered node not rejoined')
        report['cases'].append({'case':'recovered node rejoins without re-login','passed':True})
    except Exception as e:report['error']=str(e)
    finally:
        subprocess.run(base+['start','mes-b'],capture_output=True,timeout=30)
        try:install('round-robin')
        except Exception:pass
        report['success']='error' not in report and len(report['cases'])==5;(a.stage/'checks/task9-nginx.json').write_text(json.dumps(report,indent=2),encoding='utf8')
    print(json.dumps(report));return 0 if report['success'] else 1
if __name__=='__main__':raise SystemExit(main())
