import unittest, tempfile, sys, json
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import toolkit as t
from blood_android_test import Cmd, ToolError
class ToolkitTests(unittest.TestCase):
 def test_scaffold(self):
  with tempfile.TemporaryDirectory() as d:
   dest=Path(d)/"new"
   self.assertEqual(t.scaffold(dest,"local.tests.example")["status"],"ok")
   self.assertIn('members: ["app", "logic"]',(dest/"workspace.blood").read_text())
   self.assertIn('sample.logic.answer()',(dest/"app/main.blood").read_text())
   self.assertIn('Java_local_tests_example_MainActivity_nativeAnswer',(dest/"app/package.blood").read_text())
   self.assertEqual(t.manifest(dest/"app/AndroidManifest.xml",set())["status"],"ok")
   with self.assertRaises(ValueError):t.scaffold(dest,"local.tests.example")
   with self.assertRaises(ValueError):t.scaffold(Path(d)/"other","bad")
 def test_manifest(self):
  with tempfile.TemporaryDirectory() as d:
   p=Path(d)/"manifest.xml"
   src=(t.ROOT/"hello/AndroidManifest.xml").read_text()
   p.write_text(src.replace("<uses-sdk","<uses-permission android:name=\"android.permission.CAMERA\"/><uses-sdk"))
   self.assertIn("permission_not_allowed",t.manifest(p,set())["issues"])
   self.assertEqual(t.manifest(p,{"android.permission.CAMERA"})["status"],"ok")
   p.write_text(src.replace('allowBackup="false"','allowBackup="true"'))
   self.assertIn("allowBackup_not_disabled",t.manifest(p,set())["issues"])
   p.write_text(src.replace("</application>","<receiver android:name=\".R\" android:exported=\"true\"/></application>"))
   self.assertIn("unexpected_exported_component",t.manifest(p,set())["issues"])
   p.write_text("<!DOCTYPE test [<!ENTITY x 'hi'>]><manifest/>")
   with self.assertRaises(ValueError):t.manifest(p,set())
 def test_merge(self):
  with tempfile.TemporaryDirectory() as d:
   a,b=Path(d)/"a.xml",Path(d)/"b.xml"
   src=(t.ROOT/"hello/AndroidManifest.xml").read_text()
   a.write_text(src);b.write_text(src)
   self.assertEqual(t.merge_check([a,b],set())["status"],"ok")
   b.write_text(src.replace('android:exported="true"','android:exported="false"'))
   self.assertIn("component_policy_conflict",t.merge_check([a,b],set())["issues"])
   self.assertTrue(t.gradle(t.ROOT/"gradle-sample")["androidx_declared"])
 def test_gradle(self):
  with tempfile.TemporaryDirectory() as d:
   root=Path(d)
   self.assertEqual(t.gradle(root)["status"],"not_configured")
   (root/"build.gradle.kts").write_text('plugins { id("com.android.application") }; dependencies { implementation("androidx.core:core:1") }')
   (root/"gradle/wrapper").mkdir(parents=True)
   (root/"gradle/wrapper/gradle-wrapper.properties").write_text("distributionSha256Sum="+"a"*64)
   g=t.gradle(root)
   self.assertTrue(g["androidx_declared"])
   self.assertTrue(g["android_plugin"])
   self.assertTrue(g["gradle_distribution_checksum_declared"])
 def test_emulator(self):
  a=SimpleNamespace(sdk_root=None,emulator=None)
  with patch.object(t,"host_tool",return_value=None):self.assertEqual(t.emulator(a)["status"],"tool_missing")
  with patch.object(t,"host_tool",return_value="fake"):
   r=t.emulator(a,lambda args,*_:Cmd("ok",0,"accel:\n0\n" if "-accel-check" in args else "fixture\n"))
   self.assertEqual(r["status"],"available")
   self.assertFalse(r["booted"])
   self.assertEqual(t.emulator(a,lambda *_:Cmd("denied"))["status"],"unavailable")
 def test_crash_redaction(self):
  out=t.crash_counts("FATAL EXCEPTION private-password\nFatal signal user@email.example\nANR in private")
  self.assertEqual(out,{"java_fatal":1,"native_fatal":1,"anr_markers":1})
  self.assertNotIn("private",json.dumps(out))
 def test_battery(self):
  out=t.battery("level: 80\nscale: 100\ntemperature: 350\nvoltage: 4000\nserial: SECRET")
  self.assertEqual(out["percent"],80)
  self.assertEqual(out["temperature_c"],35)
  self.assertNotIn("SECRET",str(out))
  self.assertIsNone(t.battery("level: 101\nscale: 100")["percent"])
 def test_device_guard(self):
  a=SimpleNamespace(command="perfetto",package="local.test.app",serial="test",confirm_device="wrong",adb=None,sdk_root=None)
  with patch.object(t,"adb_selected",side_effect=ToolError("confirmation_required","required")):
   with self.assertRaises(ToolError):t.device(a)
  with patch.object(t,"adb_selected",return_value=lambda *_:Cmd("ok",0,"private-data")):
   r=t.device(a);self.assertFalse(r["trace_collected"]);self.assertNotIn("private-data",str(r))
 def test_crash_device(self):
  a=SimpleNamespace(command="crash",package="local.test.app")
  with patch.object(t,"adb_selected",return_value=lambda *_:Cmd("ok",0,"1 2")):self.assertEqual(t.device(a)["status"],"no_single_process")
  with patch.object(t,"adb_selected",return_value=lambda args,*_:Cmd("ok",0,"12" if args[0]=="shell" else "FATAL EXCEPTION secret")):
   r=t.device(a);self.assertEqual(r["java_fatal"],1);self.assertNotIn("secret",str(r))
if __name__=="__main__": unittest.main()
