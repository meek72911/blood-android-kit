import argparse
import json
import os
import sys
import tempfile
import unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent.parent))
import blood_android_test as b

ONE="List of devices attached\nfixture-1\tdevice product:test model:test transport_id:1\n"
TWO=ONE+"fixture-2\tdevice product:test\n"
EMPTY="List of devices attached\n\n"
UNAUTH="List of devices attached\nfixture-1 unauthorized\n"
OFFLINE="List of devices attached\nfixture-1 offline\n"
DENIED="List of devices attached\nfixture-1 no permissions (dummy)\n"
START="Starting: Intent { cmp=local.demo/.Main }\nStatus: ok\nLaunchState: WARM\nTotalTime: 120\nWaitTime: 132\nComplete\n"
FRAMES="""** Graphics info for pid 42 [local.demo] **
Total frames rendered: 10
Janky frames: 2 (20.00%)
---PROFILEDATA---
Flags,IntendedVsync,FrameDeadline,FrameInterval,FrameCompleted,
0,1000000000,1016666667,16666667,1010000000,
0,1020000000,1036666667,16666667,1040000000,
0,1050000000,0,8333333,1055000000,
1,1060000000,1070000000,10000000,1080000000,
0,1100000000,0,0,1100000000,
0,broken,0,0,1120000000,
---PROFILEDATA---
"""
MEM="""** MEMINFO in pid 42 [local.demo] **
App Summary
 TOTAL PSS: 12345 TOTAL RSS: 23456
** MEMINFO in pid 43 [local.demo:worker] **
 TOTAL PSS: 1000 TOTAL RSS: 1500
** MEMINFO in pid 44 [local.demox] **
 TOTAL PSS: 99999 TOTAL RSS: 99999
"""
CPU="""Load: 1.1 / 2.2 / 3.3
  12.5% 42/local.demo: 10.5% user + 2% kernel
  2.5% 43/local.demo:worker: 2% user + .5% kernel
  99% 44/local.demox: 99% user + 0% kernel
"""

class Fixture:
    """No subprocess or ADB calls: exact ADB argv and finite fixture replies."""
    def __init__(self, mapping):self.mapping=mapping;self.calls=[]
    def __call__(self,argv,timeout=15):
        key=tuple(argv[1:]);self.calls.append((key,timeout))
        if key not in self.mapping:raise AssertionError(f"unexpected command {key}")
        value=self.mapping[key]
        return value if isinstance(value,b.Cmd) else b.Cmd("ok",0,value)
def cmdargs(command,*values):
    return b.parser().parse_args(["--adb",sys.executable,command,*values])
def ready(command,*values):
    return cmdargs(command,"--serial","fixture-1","--confirm-device","fixture-1",*values)

class ParseTests(unittest.TestCase):
    def test_empty_table(self):self.assertEqual(b.parse_devices(EMPTY),[])
    def test_two_table(self):self.assertEqual([x["serial"] for x in b.parse_devices(TWO)],["fixture-1","fixture-2"])
    def test_states(self):
        self.assertEqual(b.parse_devices(UNAUTH)[0]["state"],"unauthorized")
        self.assertEqual(b.parse_devices(OFFLINE)[0]["state"],"offline")
        self.assertEqual(b.parse_devices(DENIED)[0]["state"],"denied")
    def test_bad_table(self):
        for raw in ("not a table","List of devices attached\nfixture nope\n","List of devices attached\nfixture device\nfixture device\n","List of devices attached\n!bad device\n"):
            with self.subTest(raw=raw),self.assertRaises(b.ToolError):b.parse_devices(raw)
    def test_start_ok(self):
        result=b.parse_start(START);self.assertEqual(result["status"],"ok");self.assertEqual(result["total_ms"],120);self.assertEqual(result["launch_state"],"WARM")
        self.assertEqual(b.parse_start(START.replace("\n","\r\n"))["status"],"ok")
    def test_start_failure(self):
        self.assertEqual(b.parse_start("Error: Activity not started")["status"],"launch_failed")
        self.assertEqual(b.parse_start("Status: failed")["status"],"launch_failed")
        self.assertEqual(b.parse_start("Status: ok\n")["status"],"no_timing")
        self.assertEqual(b.parse_start("random")["status"],"unavailable")
    def test_jank(self):
        result=b.parse_frames(FRAMES)
        self.assertEqual(result["status"],"ok")
        self.assertEqual(result["frame_duration_ms"],{"samples":3,"p50":10.0,"p95":20.0,"p99":20.0,"max":20.0})
        self.assertEqual(result["budget_missed_frames"],1)
        self.assertEqual(result["budget_checked_frames"],3)
        self.assertAlmostEqual(result["budget_miss_percent"],33.33)
        self.assertEqual(result["android_summary"]["jank_percent"],20.0)
        self.assertEqual(result["budget_sources"],["frame_deadline","frame_interval"])
        self.assertEqual(result["invalid_or_flagged_rows"],3)
    def test_no_frame_budget(self):
        text="---PROFILEDATA---\nFlags,IntendedVsync,FrameCompleted\n0,1000000000,1020000000\n---PROFILEDATA---"
        self.assertIsNone(b.parse_frames(text)["budget_miss_percent"])
        self.assertEqual(b.parse_frames(text,120)["budget_miss_percent"],100)
        self.assertIsNone(b.parse_frames("Permission Denial")["frame_duration_ms"]["p99"])
    def test_optional_frame_fields(self):
        txt="Flags,IntendedVsync,FrameDeadline,FrameInterval,FrameCompleted\n0,1000000000,bad,9223372036854775807,1010000000"
        result=b.parse_frames(txt)
        self.assertEqual(result["frame_duration_ms"]["samples"],1)
        self.assertIsNone(result["budget_missed_frames"])
        self.assertEqual(result["invalid_or_flagged_rows"],0)
    def test_invalid_frames(self):
        txt="Flags,IntendedVsync,FrameCompleted\n0,1000000000,9223372036854775807\n0,1,0"
        self.assertEqual(b.parse_frames(txt)["status"],"no_valid_frames")
    def test_mem(self):
        r=b.parse_mem(MEM,"local.demo")
        self.assertEqual(r["pss_kb_sum"],13345);self.assertEqual(r["rss_kb_sum"],24956);self.assertEqual(r["process_count"],2)
        self.assertIsNone(b.parse_mem("No process found","local.demo")["pss_kb_sum"])
        old="** MEMINFO in pid 42 [local.demo] **\n TOTAL 123 45 67 89"
        self.assertEqual(b.parse_mem(old,"local.demo")["pss_kb_sum"],123)
        self.assertIsNone(b.parse_mem(old,"local.demo")["rss_kb_sum"])
    def test_cpu(self):
        self.assertEqual(b.parse_cpu(CPU,"local.demo")["reported_cpu_percent_sum"],15)
        self.assertIsNone(b.parse_cpu("Load: 2.0","local.demo")["reported_cpu_percent_sum"])
    def test_instrument(self):
        self.assertEqual(b.parse_instrument("OK (4 tests)\nINSTRUMENTATION_CODE: -1")["status"],"ok")
        for sample in ("OK (0 tests)\nINSTRUMENTATION_CODE: -1","OK (4 tests)\nINSTRUMENTATION_CODE: 0","INSTRUMENTATION_FAILED","OK (4 tests)","FAILURES!!!\nOK (4 tests)\nINSTRUMENTATION_CODE: -1"):
            with self.subTest(sample=sample):self.assertNotEqual(b.parse_instrument(sample)["status"],"ok")
    def test_startup_groups(self):
        runs=[b.parse_start(START),b.parse_start(START.replace("WARM","HOT").replace("120","10")),b.parse_start("error")]
        actual=b.startup_summary(runs)
        self.assertEqual(actual["WARM"]["p95"],120)
        self.assertEqual(actual["HOT"]["p95"],10)
        self.assertNotIn("COLD",actual)
    def test_empty_stats(self):
        self.assertIsNone(b.stats([])["p50"])

class SafetyAndExecution(unittest.TestCase):
    def assert_refusal(self,args,table,expected):
        f=Fixture({("devices","-l"):table})
        with self.assertRaises(b.ToolError) as error:b.execute(args,f)
        self.assertEqual(error.exception.status,expected)
        self.assertEqual(len(f.calls),1)
    def test_no_device(self):self.assert_refusal(ready("run","--package","local.demo","--activity",".Main"),EMPTY,"no_device")
    def test_multiple_no_selection(self):self.assert_refusal(cmdargs("profile","--package","local.demo"),TWO,"multiple_devices")
    def test_single_no_selection(self):self.assert_refusal(cmdargs("profile","--package","local.demo"),ONE,"serial_required")
    def test_confirmation_required(self):
        self.assert_refusal(cmdargs("run","--serial","fixture-1","--package","local.demo","--activity",".Main"),ONE,"confirmation_required")
    def test_wrong_confirmation(self):
        self.assert_refusal(cmdargs("run","--serial","fixture-1","--confirm-device","fixture-2","--package","local.demo","--activity",".Main"),TWO,"confirmation_required")
    def test_offline_unauthorized_denied(self):
        for table,status in ((UNAUTH,"unauthorized"),(OFFLINE,"offline"),(DENIED,"denied")):
            with self.subTest(status=status):self.assert_refusal(ready("run","--package","local.demo","--activity",".Main"),table,status)
    def test_discovery_timeout(self):
        self.assert_refusal(ready("profile","--package","local.demo"),b.Cmd("timeout"),"timeout")
    def test_discovery_denied(self):
        self.assert_refusal(ready("profile","--package","local.demo"),b.Cmd("denied"),"denied")
    def test_discovery_malformed(self):
        self.assert_refusal(ready("profile","--package","local.demo"),"bad","malformed")
    def test_unknown_serial(self):
        args=cmdargs("run","--serial","other","--confirm-device","other","--package","local.demo","--activity",".Main")
        self.assert_refusal(args,ONE,"unknown_serial")
    def test_shell_injection_rejected_before_adb(self):
        for pkg,activity in (("x; rm","Main"),("local.demo",".Main;id"),("local.demo","$(id)")):
            with self.subTest(pkg=pkg,activity=activity):
                f=Fixture({})
                with self.assertRaises(b.ToolError):b.execute(ready("run","--package",pkg,"--activity",activity),f)
                self.assertFalse(f.calls)
    def test_run(self):
        f=Fixture({("devices","-l"):TWO,("-s","fixture-1","shell","am","start","-W","-n","local.demo/.Main"):START})
        r=b.execute(ready("run","--package","local.demo","--activity",".Main"),f)
        self.assertEqual(r["status"],"ok");self.assertEqual(len(f.calls),2)
        self.assertEqual(r["launch"]["total_ms"],120)
    def test_install_no_uninstall(self):
        with tempfile.TemporaryDirectory() as d:
            apk=Path(d)/"mock.apk";apk.write_bytes(b"synthetic")
            f=Fixture({("devices","-l"):ONE,("-s","fixture-1","install","-r",str(apk)):"Success\n"})
            r=b.execute(ready("install","--apk",str(apk)),f)
            self.assertEqual(r["status"],"ok");self.assertEqual(r["apk_size_bytes"],9)
            f=Fixture({("devices","-l"):ONE,("-s","fixture-1","install","-r",str(apk)):"Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"})
            self.assertEqual(b.execute(ready("install","--apk",str(apk)),f)["status"],"install_unverified")
    def test_profile_complete(self):
        f=Fixture({("devices","-l"):ONE,
                   ("-s","fixture-1","shell","am","start","-W","-n","local.demo/.Main"):START,
                   ("-s","fixture-1","shell","dumpsys","gfxinfo","local.demo","framestats"):FRAMES,
                   ("-s","fixture-1","shell","dumpsys","meminfo","local.demo"):MEM,
                   ("-s","fixture-1","shell","dumpsys","cpuinfo"):CPU})
        r=b.execute(ready("profile","--package","local.demo","--activity",".Main","--runs","2"),f)
        self.assertEqual(r["status"],"ok")
        self.assertEqual(r["startup"]["grouped_total_ms"]["WARM"]["samples"],2)
        self.assertEqual(r["frames"]["budget_missed_frames"],1)
        self.assertEqual(r["memory"]["pss_kb_sum"],13345)
        self.assertEqual(r["cpu"]["reported_cpu_percent_sum"],15)
        self.assertNotIn("reset",str(f.calls))
    def test_profile_partial(self):
        f=Fixture({("devices","-l"):ONE,
                   ("-s","fixture-1","shell","dumpsys","gfxinfo","local.demo","framestats"):FRAMES,
                   ("-s","fixture-1","shell","dumpsys","meminfo","local.demo"):b.Cmd("denied"),
                   ("-s","fixture-1","shell","dumpsys","cpuinfo"):b.Cmd("timeout")})
        r=b.execute(ready("profile","--package","local.demo"),f)
        self.assertEqual(r["status"],"partial")
        self.assertEqual(r["memory"]["status"],"denied")
        self.assertEqual(r["cpu"]["status"],"timeout")
    def test_profile_no_metrics_not_pass(self):
        f=Fixture({("devices","-l"):ONE,
                   ("-s","fixture-1","shell","dumpsys","gfxinfo","local.demo","framestats"):"",
                   ("-s","fixture-1","shell","dumpsys","meminfo","local.demo"):"",
                   ("-s","fixture-1","shell","dumpsys","cpuinfo"):""})
        self.assertEqual(b.execute(ready("profile","--package","local.demo"),f)["status"],"unavailable")
    def test_logcat_filtered(self):
        f=Fixture({("devices","-l"):ONE,("-s","fixture-1","shell","pidof","local.demo"):"42",
                   ("-s","fixture-1","logcat","-d","--pid=42","-t","5","-v","brief"):"FATAL EXCEPTION\nSENSITIVE_SYNTHETIC_SECRET"})
        r=b.execute(ready("logcat","--package","local.demo","--lines","5"),f)
        self.assertEqual(r["crash_markers"],1);self.assertNotIn("SENSITIVE",json.dumps(r))
    def test_logcat_multiple_pid(self):
        f=Fixture({("devices","-l"):ONE,("-s","fixture-1","shell","pidof","local.demo"):"42 43"})
        self.assertEqual(b.execute(ready("logcat","--package","local.demo"),f)["status"],"no_single_process")
        self.assertEqual(len(f.calls),2)
    def test_instrument_selected(self):
        f=Fixture({("devices","-l"):ONE,
                   ("-s","fixture-1","shell","am","instrument","-w","-r","local.demo.test/.Runner"):"OK (2 tests)\nINSTRUMENTATION_CODE: -1"})
        r=b.execute(ready("instrument","--package","local.demo.test","--activity",".Runner"),f)
        self.assertEqual(r["status"],"ok");self.assertEqual(r["tests"]["tests"],2)
    def test_doctor_no_device_access(self):
        f=Fixture({("version",):"Android Debug Bridge version 1.0.41\n",("-accel-check",):"accel:\n0\nKVM usable\n"})
        r=b.execute(b.parser().parse_args(["--adb",sys.executable,"--emulator",sys.executable,"doctor"]),f)
        self.assertEqual(r["device_runtime"],"not_tested")
        self.assertTrue(r["emulator"]["hypervisor_usable"])
        self.assertEqual(len(f.calls),2)

class BoundedProcess(unittest.TestCase):
    def test_actual_stdout(self):
        r=b.bounded_run([sys.executable,"-c","print('hello')"],2)
        self.assertEqual(r.status,"ok");self.assertEqual(r.out.strip(),"hello")
    def test_actual_timeout(self):
        r=b.bounded_run([sys.executable,"-c","import time;time.sleep(10)"],.1)
        self.assertEqual(r.status,"timeout");self.assertLess(r.elapsed_ms,2000)
    def test_actual_limit(self):
        r=b.bounded_run([sys.executable,"-c","print('x'*1000000)"],2,limit=1024)
        self.assertEqual(r.status,"output_limit");self.assertLessEqual(len(r.out),1024)
    def test_actual_denial(self):
        r=b.bounded_run([sys.executable,"-c","import sys;print('Permission denied',file=sys.stderr);sys.exit(1)"],2)
        self.assertEqual(r.status,"denied")
    def test_actual_missing(self):
        self.assertEqual(b.bounded_run(["/not-a-real-tool-1234"],1).status,"tool_missing")

if __name__=="__main__":unittest.main()
