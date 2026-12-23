import unittest
from cli import configuration, resolve, read, R, tempfile, Path
class Policy(unittest.TestCase):
    def test_defaults(self):
        self.assertEqual(resolve(configuration('essential'))['permissionsAdded'],[])
    def test_no_network(self):
        self.assertEqual(resolve(configuration('advanced'))['permissionsAdded'],['USE_BIOMETRIC'])
    def test_dependency(self):
        self.assertIn('privacy',resolve(configuration('standard'))['graph'])
    def test_network(self):
        self.assertEqual(resolve(configuration('custom',['network']))['permissionsAdded'],['INTERNET'])
    def test_wrong(self):
        for c in [None,{},configuration('typo'),configuration('essential',['keys']),configuration('custom'),configuration('custom',['bad']),configuration('custom',['core','core']),dict(configuration('standard'),version=True)]:
            with self.assertRaises(ValueError): resolve(c)
    def test_duplicate(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/'bad.json'
            p.write_text('{"version":1,"version":1,"profile":"essential","modules":[]}')
            with self.assertRaises(ValueError): read(p)
    def test_service(self):
        self.assertEqual(resolve(configuration('high-assurance'))['status'],'PARTIAL')
if __name__=='__main__': unittest.main()
