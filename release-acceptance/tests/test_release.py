import io,json,pathlib,stat,sys,tempfile,unittest,warnings,zipfile
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent.parent))
import release_checks as r
class ReleaseTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.base=pathlib.Path(self.tmp.name)
    def tearDown(self):self.tmp.cleanup()
    def zip(self,name,payload):
        path=self.base/name;path.write_bytes(r.deterministic_archive(payload));return path
    def minimal(self):
        return {"VERSION":(b"0.1",0o644),"core/package.blood":(b'Package { name: "android.core" }',0o644),
                "LICENSE":(("MIT License\n\nCopyright (c) 2026 Synthetic fixture\n\n"+r.MIT_BODY+"\n").encode(),0o644),
                "docs/NOTICES.md":(b"project MIT; upstream Anomaly MIT at host/upstream-ui/LICENSE-BLOOD.txt",0o644),
                "host/upstream-ui/LICENSE-BLOOD.txt":(("MIT License\n\nCopyright (c) 2026 Anomaly\n\n"+r.MIT_BODY+"\n").encode(),0o644)}
    def test_determinism_and_verified_manifest(self):
        p=self.minimal();a=self.zip("a.zip",p);b=self.zip("b.zip",dict(reversed(list(p.items()))))
        self.assertEqual(a.read_bytes(),b.read_bytes());self.assertEqual(r.read_archive(a),p)
    def test_bad_manifest(self):
        p=self.base/"bad.zip"
        with zipfile.ZipFile(p,"w") as z:
            z.writestr("file.txt","altered");z.writestr("SHA256SUMS","0"*64+"  file.txt\n")
        with self.assertRaises(r.Failure):r.read_archive(p)
    def test_bad_paths(self):
        for name in ("../outside","/abs","x\\y",".git/config","a/test.keystore","a/.env","a/classes.dex","a/nested.zip"):
            self.assertFalse(r.safe_name(name),name)
            with self.assertRaises(r.Failure):r.read_archive(self.zip("unsafe.zip",{name:(b"x",0o644)}))
    def test_symlink(self):
        p=self.base/"link.zip"
        with zipfile.ZipFile(p,"w") as z:
            info=zipfile.ZipInfo("alias");info.create_system=3;info.external_attr=(stat.S_IFLNK|0o777)<<16
            z.writestr(info,"target");z.writestr("SHA256SUMS",r.sha(b"target")+"  alias\n")
        with self.assertRaises(r.Failure):r.read_archive(p)
    def test_duplicate(self):
        p=self.base/"duplicate.zip"
        with warnings.catch_warnings():
            warnings.simplefilter("ignore")
            with zipfile.ZipFile(p,"w") as z:z.writestr("a","1");z.writestr("a","2");z.writestr("SHA256SUMS","")
        with self.assertRaises(r.Failure):r.read_archive(p)
    def test_secret_patterns_without_actual_credentials(self):
        samples=[
          b"-----BEGIN "+b"PRIVATE KEY-----",
          b"ghp_"+b"A"*30,
          b"AKIA"+b"B"*16,
          b"xoxb-"+b"1"*20,
          b"sk-proj-"+b"C"*40,
          b"api_key="+b"D"*35,
          bytes.fromhex("feedfeed")+b"synthetic"
        ]
        for fake in samples:
            self.assertTrue(r.scan("fixture",fake))
            with self.assertRaises(r.Failure) as e:r.read_archive(self.zip("secret.zip",{"fixture.txt":(fake,0o644)}))
            self.assertNotIn(fake.decode(errors="ignore"),str(e.exception))
    def test_scan_safe_synthetic(self):
        self.assertFalse(r.scan("docs.txt",b"API key must be provided by user; no key saved."))
    def test_sbom_coverage(self):
        p=self.minimal();sbom=r.make_sbom(p,"0"*64,"0.1")
        self.assertEqual(len(sbom["files"]),len(p));self.assertEqual(sbom["spdxVersion"],"SPDX-2.3")
        self.assertIn("android.core",[x["name"] for x in sbom["packages"]])
        self.assertEqual(sbom["packages"][0]["licenseDeclared"],"MIT")
        self.assertEqual(sbom["packages"][0]["licenseConcluded"],"MIT")
        self.assertEqual(sbom["files"][0]["licenseConcluded"],"NOASSERTION")
        for absent in ("LICENSE","docs/NOTICES.md","host/upstream-ui/LICENSE-BLOOD.txt"):
            q=dict(p); q.pop(absent)
            with self.assertRaises(r.Failure):r.make_sbom(q,"0"*64,"0.1")
        for path in ("LICENSE","host/upstream-ui/LICENSE-BLOOD.txt"):
            q=dict(p); q[path]=(b"MIT License; Permission is hereby granted",0o644)
            with self.assertRaises(r.Failure):r.make_sbom(q,"0"*64,"0.1")
        q=dict(p); q["candidate/example/LICENSE-BLOOD.txt"]=(b"incomplete",0o644)
        with self.assertRaises(r.Failure):r.make_sbom(q,"0"*64,"0.1")
    def test_upgrade_policy(self):
        old={"package":"local.test.app","versionCode":1,"certificates":["a"],"signatureVerified":True,"abi":"arm64-v8a","minApi":30}
        new=dict(old,versionCode=2)
        self.assertTrue(r.upgrade_policy(old,new)[0])
        for changed in (dict(new,signatureVerified=False),dict(new,package="local.test.other"),dict(new,certificates=["b"]),dict(new,versionCode=1),dict(new,versionCode=0),dict(new,minApi=31),dict(new,abi="x86_64")):
            self.assertFalse(r.upgrade_policy(old,changed)[0])
    def test_matrix_coverage(self):
        m=json.loads((r.HERE/"ci/matrix.json").read_text())
        self.assertTrue(r.validate_matrix(m));m["jobs"].pop();self.assertFalse(r.validate_matrix(m))
    def test_path_and_member_limits(self):
        old=r.MAX_MEMBER;r.MAX_MEMBER=2
        try:
            with self.assertRaises(r.Failure):r.read_archive(self.zip("limit.zip",{"a":(b"abc",0o644)}))
        finally:r.MAX_MEMBER=old
if __name__=="__main__":unittest.main(verbosity=2)
