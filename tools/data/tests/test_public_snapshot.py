import sys,unittest,json
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from public_snapshot import PublicDataPolicy,allowed_target_database
class PublicSnapshotTest(unittest.TestCase):
    def policy(self):return PublicDataPolicy([{'real_name':'原联系人','username':'li_operator'}],['原客户公司'],['原供应商'],'DEMO_HASH')
    def test_preserves_business_numbers_and_region_but_not_credentials_or_contacts(self):
        policy=self.policy();row=policy.record('user',{'user_id':7,'username':'li_operator','real_name':'原联系人','password_hash':'original-private-hash','phone':'13912345678','email':'person@example.com','shipping_address':'广东省深圳市南山区私人街道88号','customer_name':'原客户公司','role_id':3})
        self.assertEqual(row['username'],'li_operator');self.assertEqual(row['role_id'],3);self.assertEqual(row['password_hash'],'DEMO_HASH');self.assertEqual(row['phone'],'');self.assertNotIn('私人',row['shipping_address']);self.assertIn('深圳市',row['shipping_address']);self.assertNotIn('原客户',row['customer_name'])
    def test_scrubs_nested_history_without_losing_quantities_or_references(self):
        row=self.policy().record('production_plan_history',{'snapshot_json':json.dumps({'planId':19,'quantity':100,'customerName':'原客户公司','phone':'13912345678','apiKey':'a-private-credential'},ensure_ascii=False)})
        result=json.loads(row['snapshot_json']);self.assertEqual(result['planId'],19);self.assertEqual(result['quantity'],100);self.assertNotIn('a-private-credential',row['snapshot_json']);self.assertNotIn('13912345678',row['snapshot_json'])
    def test_import_target_never_accepts_the_original_or_training_database(self):
        for name in ['display_manufacturing','mes_training','mysql','mes_demo;DROP DATABASE x']:self.assertFalse(allowed_target_database(name))
        self.assertTrue(allowed_target_database('mes_demo'));self.assertTrue(allowed_target_database('mes_demo_verify_20261206'))
if __name__=='__main__':unittest.main()
