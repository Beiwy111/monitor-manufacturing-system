"""Catch stale repackaged/uber jars even when the Maven version is unchanged."""
import hashlib,io,zipfile
def verify_contracts(contract,applications):
    with zipfile.ZipFile(contract) as z:
        expected={name:z.read(name) for name in z.namelist() if name.startswith('com/upc/training/contracts/') and name.endswith('.class')}
    assert expected,'No compiled integration contract found'
    report={'services':{},'currentContractSha256':hashlib.sha256(contract.read_bytes()).hexdigest()}
    for service,path in applications.items():
        copies={name:[] for name in expected}
        with zipfile.ZipFile(path) as application:
            names=set(application.namelist())
            for name in expected:
                for prefix in ['', 'BOOT-INF/classes/']:
                    if prefix+name in names:copies[name].append(application.read(prefix+name))
            for library in names:
                if library.startswith('BOOT-INF/lib/integration-contracts-') and library.endswith('.jar'):
                    with zipfile.ZipFile(io.BytesIO(application.read(library))) as bundled:
                        for name in expected:
                            if name in bundled.namelist():copies[name].append(bundled.read(name))
        for name,body in expected.items():
            assert copies[name],f'{service}: runtime contract class absent: {name}'
            assert all(actual==body for actual in copies[name]),f'{service}: stale runtime contract class: {name}'
        report['services'][service]={'classes':len(expected),'allRuntimeCopiesMatch':True}
    return report
