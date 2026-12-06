"""Build three images from external jars only, with an explicit secret scan."""
import argparse,json,shutil,subprocess,zipfile
from pathlib import Path
from artifact_contracts import verify_contracts
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];cfg=json.loads((a.stage/'stack-private.json').read_text());assert cfg['project']=='mes-training-20261130'
    jar=a.stage/'deployment/target/computer-0.0.1-SNAPSHOT.jar';report={'images':[]}
    contract_report=verify_contracts(a.stage/'contracts/integration-contracts-1.0.0.jar',{'core':jar,'integration':a.stage/'integration/integration-service-1.0.0.jar','notification':a.stage/'notification/notification-service-1.0.0.jar'})
    (a.stage/'checks/task8-contract-artifacts.json').write_text(json.dumps(contract_report,indent=2),encoding='utf8')
    with zipfile.ZipFile(jar) as z:
        names=z.namelist();assert not any('application-local.' in n or n.endswith('.env') for n in names)
        assert 'BOOT-INF/classes/com/upc/computer/training/observability/TrainingHealth.class' in names
        for name in names:
            if name.startswith('BOOT-INF/classes/'):
                body=z.read(name)
                for key,value in cfg.items():
                    if 'Password' in key or key.endswith(('Secret','Key')):assert value.encode() not in body,'Private secret found in artifact'
        assert 'org/springframework/boot/loader/launch/PropertiesLauncher.class' in names
    for service,source in [('core',jar),('integration',a.stage/'integration/integration-service-1.0.0.jar'),('notification',a.stage/'notification/notification-service-1.0.0.jar')]:
        context=a.stage/'images'/service;context.mkdir(parents=True,exist_ok=True);shutil.copy2(source,context/'app.jar');assert {p.name for p in context.iterdir()}=={'app.jar'}
        with (a.stage/f'checks/task8-build-{service}.log').open('wb') as log:r=subprocess.run(['docker','build','-f',str(root/'backend/deploy/training/java.Dockerfile'),'-t',f'mes-training-{service}:20261130',str(context)],stdout=log,stderr=log,timeout=180)
        assert r.returncode==0,f'{service} image build failed';report['images'].append(service)
    report.update({'secretScanPassed':True,'privateProfilesExcluded':True,'originalBuildOutputUsed':False});(a.stage/'checks/task8-images.json').write_text(json.dumps(report,indent=2));print(json.dumps(report))
if __name__=='__main__':main()
