import importlib.util, pathlib, tempfile, unittest, json, subprocess
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("driver",ROOT/"platform_driver.py"); driver=importlib.util.module_from_spec(spec); spec.loader.exec_module(driver)
class DriverTests(unittest.TestCase):
    def test_scaffold_deterministic_nonoverwrite(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d); a=p/"a"; b=p/"b"
            driver.new(a); driver.new(b)
            self.assertEqual({x.relative_to(a):x.read_bytes() for x in a.rglob("*") if x.is_file()}, {x.relative_to(b):x.read_bytes() for x in b.rglob("*") if x.is_file()})
            with self.assertRaises(driver.Failure): driver.new(a)
    def test_command_arg_is_literal(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/"don't ; touch unexpected"
            driver.new(p)
            self.assertTrue((p/"package.blood").is_file())
            self.assertEqual(driver.run(["/bin/echo","abc;echo DEF"],capture=True).strip(),"abc;echo DEF")
    def test_invalid_library_and_entry(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/"a"; driver.new(p)
            c=p/"android-build.json"; obj=json.loads(c.read_text())
            obj["library"]="../escape"; c.write_text(json.dumps(obj))
            with self.assertRaises(driver.Failure): driver.project(p)
            obj["library"]="ok"; obj["entry"]="x; id"; c.write_text(json.dumps(obj))
            with self.assertRaises(driver.Failure): driver.project(p)
    def test_custom_package(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/"custom"; driver.new(p,"org.sample.demo")
            self.assertIn("org.sample.demo", (p/"AndroidManifest.xml").read_text())
            self.assertIn("Java_org_sample_demo_MainActivity_nativeAnswer", (p/"main.blood").read_text())
            self.assertIn("Java_org_sample_demo_MainActivity_nativeAnswer", (p/"package.blood").read_text())
            with self.assertRaises(driver.Failure): driver.new(pathlib.Path(d)/"bad","org.evil;id")
    def test_wrong_api(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/"a"; driver.new(p)
            c=p/"android-build.json"; obj=json.loads(c.read_text()); obj["minApi"]=28; c.write_text(json.dumps(obj))
            with self.assertRaises(driver.Failure): driver.project(p)
    def test_nonzero(self):
        with self.assertRaises(driver.Failure): driver.run(["/bin/false"])
    def test_no_auto_install(self):
        r=subprocess.run(["python3",str(ROOT/"platform_driver.py"),"install"],capture_output=True,text=True)
        self.assertNotEqual(r.returncode,0); self.assertIn("explicit serial and consent",r.stderr)
if __name__=="__main__": unittest.main(verbosity=2)
