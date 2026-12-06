import sys,tempfile,unittest,zipfile
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from artifact_contracts import verify_contracts
class ArtifactContractsTest(unittest.TestCase):
    def test_actual_embedded_class_must_equal_the_current_contract_not_only_its_version(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);contract=root/'contracts.jar';app=root/'app.jar';entry='com/upc/training/contracts/SignedQuery.class'
            with zipfile.ZipFile(contract,'w') as z:z.writestr(entry,b'new-contract')
            with zipfile.ZipFile(app,'w') as z:z.writestr(entry,b'old-ascii-contract')
            with self.assertRaises(AssertionError):verify_contracts(contract,{'integration':app})
            with zipfile.ZipFile(app,'w') as z:z.writestr(entry,b'new-contract')
            self.assertEqual(verify_contracts(contract,{'integration':app})['services']['integration']['classes'],1)
    def test_a_runtime_jar_cannot_omit_the_contract(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);contract=root/'contracts.jar';app=root/'app.jar'
            with zipfile.ZipFile(contract,'w') as z:z.writestr('com/upc/training/contracts/SignedQuery.class',b'new')
            with zipfile.ZipFile(app,'w') as z:z.writestr('META-INF/MANIFEST.MF','')
            with self.assertRaises(AssertionError):verify_contracts(contract,{'integration':app})
if __name__=='__main__':unittest.main()
