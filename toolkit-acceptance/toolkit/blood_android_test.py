#!/usr/bin/env python3
"""Bounded, explicit-device Android developer toolkit. Stdlib only; no device touches in self-test."""
from __future__ import annotations
import argparse
import csv
import json
import math
import os
import platform
import re
import shutil
import signal
import subprocess
import sys
import threading
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

SCHEMA = "blood.android.device-test.v1"
OUT_LIMIT = 2 * 1024 * 1024
SERIAL = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.:%-]{0,199}$")
PACKAGE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+$")
ACTIVITY = re.compile(r"^\.?[A-Za-z_$][A-Za-z0-9_.$]*$")
DEVICE_STATES = {"device", "offline", "unauthorized", "recovery", "sideload", "bootloader", "host"}
STARTUP_STATES = {"COLD", "WARM", "HOT", "UNKNOWN"}

@dataclass
class Cmd:
    status: str
    rc: Optional[int] = None
    out: str = ""
    err: str = ""
    elapsed_ms: int = 0

class ToolError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status

def bounded_run(args, timeout=15, limit=OUT_LIMIT):
    """No shell; bound elapsed time and each stdout/stderr buffer. Kill only own process group."""
    if timeout <= 0 or limit <= 0 or not args:
        raise ValueError("invalid process bounds")
    start = time.monotonic()
    try:
        p = subprocess.Popen(list(map(str, args)), stdin=subprocess.DEVNULL,
                             stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                             bufsize=0, start_new_session=(os.name == "posix"))
    except FileNotFoundError:
        return Cmd("tool_missing")
    except OSError:
        return Cmd("tool_denied")
    bufs = [bytearray(), bytearray()]
    overflow = threading.Event()
    def read(stream, buf):
        try:
            while True:
                chunk = stream.read(65536)
                if not chunk:
                    break
                room = limit - len(buf)
                buf.extend(chunk[:room])
                if len(chunk) > room:
                    overflow.set()
                    break
        except (OSError, ValueError):
            return
    threads = [threading.Thread(target=read,args=(stream,buf),daemon=True)
               for stream,buf in zip((p.stdout,p.stderr),bufs)]
    for t in threads: t.start()
    status = "ok"
    deadline = start + timeout
    while True:
        if overflow.is_set():
            status = "output_limit"
            break
        if p.poll() is not None and not any(t.is_alive() for t in threads):
            break
        if time.monotonic() >= deadline:
            status = "timeout"
            break
        time.sleep(.01)
    if status != "ok":
        try:
            if os.name == "posix": os.killpg(p.pid, signal.SIGKILL)
            elif p.poll() is None: p.kill()
        except ProcessLookupError: pass
        except OSError:
            try:
                if p.poll() is None: p.kill()
            except OSError: pass
    try: p.wait(timeout=1)
    except subprocess.TimeoutExpired: status = "timeout"
    for t,stream in zip(threads,(p.stdout,p.stderr)):
        t.join(timeout=.15)
        try:stream.close()
        except OSError:pass
    out, err = (bytes(b).decode("utf-8","replace") for b in bufs)
    if status == "ok" and p.returncode != 0:
        combined = (out+"\n"+err).lower()
        if any(x in combined for x in ("unauthorized", "no permissions", "permission denied", "operation not permitted")):
            status = "denied"
        elif "device offline" in combined: status = "offline"
        elif "no devices/emulators found" in combined or "device not found" in combined: status = "no_device"
        else: status = "command_failed"
    return Cmd(status,p.returncode,out,err,int((time.monotonic()-start)*1000))

def result(status, command, **kwargs):
    return dict(schema=SCHEMA,status=status,command=command,**kwargs)

def command_meta(cmd):
    # Do not emit arbitrary raw device logs, file paths, identifiers or error outputs.
    return {"status":cmd.status,"exit_code":cmd.rc,"elapsed_ms":cmd.elapsed_ms}

def sdk_root(arg=None):
    value = arg or os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    return Path(value).expanduser().resolve() if value else None

def host_tool(name, root=None, override=None):
    if override:
        p=Path(override).expanduser()
        if p.is_file() and os.access(p, os.X_OK): return str(p.resolve())
        raise ToolError("tool_missing", f"Explicit {name} path is not executable.")
    executable = name + (".exe" if os.name=="nt" else "")
    if root:
        rel = {"adb":"platform-tools","emulator":"emulator"}.get(name)
        if rel:
            p=root/rel/executable
            if p.is_file() and os.access(p, os.X_OK): return str(p)
    return shutil.which(executable)

def parse_devices(raw):
    """Only trust recognizable ADB table. Unknown or duplicate rows fail rather than choose."""
    lines=raw.splitlines()
    headers=[i for i,line in enumerate(lines) if line.strip()=="List of devices attached"]
    if len(headers)!=1: raise ToolError("malformed","ADB did not return a recognizable device table.")
    rows=[]; seen=set()
    for line in lines[headers[0]+1:]:
        line=line.strip()
        if not line: continue
        parts=line.split()
        if len(parts)<2 or not SERIAL.fullmatch(parts[0]):
            raise ToolError("malformed","ADB device table contained an invalid row.")
        serial,state=parts[:2]
        if state=="no" and len(parts)>2 and parts[2]=="permissions": state="denied"
        elif state not in DEVICE_STATES:
            raise ToolError("malformed","ADB device table contained an unknown state.")
        if serial in seen: raise ToolError("malformed","ADB device table contained a duplicate serial.")
        seen.add(serial)
        rows.append({"serial":serial,"state": state})
    return rows

def discover(adb, runner=bounded_run):
    if not adb: raise ToolError("tool_missing","ADB not found. Install Android SDK platform-tools; see README.")
    cmd=runner([adb,"devices","-l"],8)
    if cmd.status!="ok": raise ToolError(cmd.status,"ADB discovery failed. Check USB debugging, device authorization and ADB service.")
    return parse_devices(cmd.out)

def choose_device(rows, serial, confirmation):
    if not rows: raise ToolError("no_device","No Android device or emulator is attached.")
    if not serial:
        if len(rows)>1: raise ToolError("multiple_devices","Multiple devices; choose one explicit --serial.")
        if rows[0]["state"]!="device": raise ToolError(rows[0]["state"],"ADB device is not authorized and ready.")
        raise ToolError("serial_required","Use --serial and matching --confirm-device; never infer a device.")
    if not SERIAL.fullmatch(serial): raise ToolError("invalid_argument","Invalid serial.")
    matching=[row for row in rows if row["serial"]==serial]
    if len(matching)!=1: raise ToolError("unknown_serial","Selected serial not in the ADB table.")
    if matching[0]["state"]!="device": raise ToolError(matching[0]["state"],"Selected device isn't authorized and ready.")
    if confirmation!=serial: raise ToolError("confirmation_required","Repeat the selected serial as --confirm-device to authorize this test-device action.")
    return serial

def checked_package(package):
    if not package or len(package)>255 or not PACKAGE.fullmatch(package):
        raise ToolError("invalid_argument","Expected a valid Android package name.")
    return package

def component(package, activity):
    checked_package(package)
    if not activity or len(activity)>255 or not ACTIVITY.fullmatch(activity):
        raise ToolError("invalid_argument","Expected an activity or instrumentation runner class.")
    return package+"/"+activity

def apk_file(path):
    p=Path(path).expanduser().resolve()
    if not p.is_file() or p.suffix.lower()!=".apk" or p.stat().st_size<1 or p.stat().st_size>1024**3:
        raise ToolError("invalid_argument","Provide a local .apk file (1 byte–1 GiB).")
    return p

def stats(values):
    """Nearest rank; null for empty. No invented percentiles."""
    seq=sorted(values)
    if not seq:return {"samples":0,"p50":None,"p95":None,"p99":None,"max":None}
    def at(percent):
        return round(seq[max(0,math.ceil(percent*len(seq)/100)-1)],4)
    return {"samples":len(seq),"p50":at(50),"p95":at(95),"p99":at(99),"max":round(seq[-1],4)}

def parse_start(raw):
    states=re.findall(r"(?im)^Status:[ \t]*(.+?)[ \t]*$",raw)
    if re.search(r"(?im)^\s*(Error(?:\s|:)|Exception)",raw) or any(state.strip().lower()!="ok" for state in states):
        return {"status":"launch_failed","launch_state":None,"total_ms":None,"wait_ms":None}
    if len(states)!=1:
        return {"status":"unavailable","launch_state":None,"total_ms":None,"wait_ms":None}
    def number(key):
        m=re.search(r"(?m)^"+key+r":\s*(\d{1,9})\s*$",raw)
        return int(m[1]) if m else None
    state=re.search(r"(?m)^LaunchState:\s*(\w+)\s*$",raw)
    launch=state[1].upper() if state and state[1].upper() in STARTUP_STATES else "UNKNOWN"
    total=number("TotalTime")
    return {"status":"ok" if total is not None and total>0 else "no_timing",
            "launch_state":launch,"total_ms":total if total and total>0 else None,"wait_ms":number("WaitTime")}

def startup_summary(runs):
    groups={}
    for run in runs:
        if run.get("status")=="ok" and run.get("total_ms") is not None:
            groups.setdefault(run["launch_state"],[]).append(run["total_ms"])
    return {state:stats(samples) for state,samples in sorted(groups.items())}

def parse_frames(raw, refresh_hz=None):
    """Android gfxinfo recent completed app frames; no reset or forced cold start."""
    durations=[]; budgets=[]; rejected=0; valid=False; current=None
    for line in raw.splitlines():
        stripped=line.strip()
        if stripped.startswith("---PROFILEDATA---"):
            current=None;continue
        if stripped.startswith("Flags,") and "IntendedVsync" in stripped and "FrameCompleted" in stripped:
            current=next(csv.reader([stripped]));valid=True;continue
        if current is None or not stripped:continue
        if not stripped[0].isdigit() and not stripped[0]=="-":current=None;continue
        try:
            cols=next(csv.reader([stripped]));row=dict(zip(current,cols))
            flags=int(row["Flags"]); intended=int(row["IntendedVsync"]); complete=int(row["FrameCompleted"])
            delta=complete-intended
            if flags!=0 or intended<=0 or complete<=0 or delta<=0 or delta>60_000_000_000:
                rejected+=1;continue
            d=delta/1e6;durations.append(d)
            def optional(name):
                try:return int(row.get(name,"0") or 0)
                except ValueError:return 0
            deadline=optional("FrameDeadline")
            interval=optional("FrameInterval")
            # Some Android versions emit Long.MAX_VALUE sentinels, invalid deadlines or absent fields.
            if intended<deadline<=intended+1_000_000_000:budgets.append((complete>deadline,"frame_deadline"))
            elif 1_000_000<=interval<=1_000_000_000:budgets.append((delta>interval,"frame_interval"))
            elif refresh_hz is not None:budgets.append((d>1000/refresh_hz,"configured_refresh"))
        except (KeyError,ValueError,OverflowError,csv.Error):
            rejected+=1
    misses=sum(1 for miss,_ in budgets if miss)
    sources=sorted(set(source for _,source in budgets))
    total_match=re.search(r"(?m)^\s*Total frames rendered:\s*(\d+)\s*$",raw)
    jank_match=re.search(r"(?m)^\s*Janky frames:\s*(\d+)\s*\(",raw)
    android_summary=None
    if total_match and jank_match:
        total=int(total_match[1]); janky=int(jank_match[1])
        if total>0 and 0<=janky<=total:
            android_summary={"total_frames":total,"janky_frames":janky,"jank_percent":round(100*janky/total,2)}
    return {"status":"ok" if durations else "no_valid_frames" if valid else "unavailable",
            "frame_duration_ms":stats(durations),"invalid_or_flagged_rows":rejected,
            "budget_checked_frames":len(budgets),"budget_missed_frames":misses if budgets else None,
            "budget_miss_percent":round(100*misses/len(budgets),2) if budgets else None,
            "budget_sources":sources,"android_summary":android_summary,
            "scope":"recent process frame history; budget misses are not equivalent to Android's jank metric"}

def parse_mem(raw, package):
    # Prefer Android App Summary. Multiple processes => retain individual snapshots, not a forged combined total.
    chunks=re.split(r"(?m)^\s*\*\* MEMINFO in pid (\d+) \[([^\]]+)\] \*\*\s*$",raw)
    records=[]
    pairs=[(chunks[i],chunks[i+1],chunks[i+2]) for i in range(1,len(chunks)-2,3)] if len(chunks)>1 else []
    if not pairs and re.search(r"(?m)^\s*TOTAL PSS:",raw):pairs=[("",package,raw)]
    for pid,name,part in pairs:
        if name!=package and not name.startswith(package+":"):continue
        pss=re.search(r"(?m)^\s*TOTAL PSS:\s*(\d+)",part)
        rss=re.search(r"(?m)\bTOTAL RSS:\s*(\d+)",part)
        if not pss:pss=re.search(r"(?m)^\s*TOTAL\s+(\d+)\s+\d+",part)
        if pss:
            records.append({"process":"main" if name==package else "subprocess",
                            "pss_kb":int(pss[1]),"rss_kb":int(rss[1]) if rss else None})
    return {"status":"ok" if records else "unavailable",
            "process_count":len(records),"pss_kb_sum":sum(x["pss_kb"] for x in records) if records else None,
            "rss_kb_sum":sum(x["rss_kb"] for x in records) if records and all(x["rss_kb"] is not None for x in records) else None,
            "processes":records,"scope":"point-in-time dumpsys meminfo; not peak memory"}

def parse_cpu(raw, package):
    records={}
    for match in re.finditer(r"(?m)^\s*([0-9]+(?:\.[0-9]+)?)%\s+(\d+)/([^:\s]+(?::[^:\s]+)?):\s",raw):
        try:
            value,pid,name=float(match[1]),match[2],match[3]
            if (name==package or name.startswith(package+":")) and math.isfinite(value) and value>=0:
                records.setdefault(pid,value)
        except ValueError:continue
    return {"status":"ok" if records else "unavailable","process_count":len(records),
            "reported_cpu_percent_sum":round(sum(records.values()),2) if records else None,
            "scope":"Android dumpsys cpuinfo sample; process percent may exceed one core or differ by OS"}

def parse_instrument(raw):
    counts=re.findall(r"(?m)^OK \((\d+) tests?\)\s*$",raw)
    code=re.findall(r"(?m)^INSTRUMENTATION_CODE:\s*(-?\d+)\s*$",raw)
    bad=bool(re.search(r"(?im)^(FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED)|shortMsg=|Process crashed|numfailures=[1-9]",raw))
    ok=not bad and len(counts)==1 and int(counts[0])>0 and len(code)==1 and int(code[0])==-1
    return {"status":"ok" if ok else "test_failed_or_unverified","tests":int(counts[0]) if counts and not bad else None,
            "instrumentation_code":int(code[-1]) if code else None}

def doctor(args, runner=bounded_run):
    root=sdk_root(args.sdk_root)
    adb=host_tool("adb",root,args.adb)
    emulator=host_tool("emulator",root,args.emulator)
    adb_v=runner([adb,"version"],5) if adb else Cmd("tool_missing")
    # -accel-check checks hardware; it does not launch an emulator or create an AVD.
    accel=runner([emulator,"-accel-check"],8) if emulator else Cmd("tool_missing")
    kvm=Path("/dev/kvm")
    # No ADB server discovery in doctor: never start/connect a device service implicitly.
    version=next((l.strip() for l in adb_v.out.splitlines() if l.startswith("Android Debug Bridge version")),None)
    accel_code=re.search(r"(?m)^\s*accel:\s*(?:\n\s*)?(\d+)\s*$",accel.out)
    return result("ok" if adb_v.status=="ok" and version else "malformed" if adb_v.status=="ok" else "tool_missing" if not adb else adb_v.status,"doctor",
                  adb={"available":bool(adb),"probe":command_meta(adb_v),"version":version},
                  emulator={"available":bool(emulator),"acceleration_probe":command_meta(accel),
                            "hypervisor_usable":int(accel_code[1])==0 if accel_code and accel.status=="ok" else None},
                  host={"os":platform.system(),"machine":platform.machine(),
                        "kvm_present":kvm.exists() if platform.system()=="Linux" else None,
                        "kvm_rw_access":os.access(kvm,os.R_OK|os.W_OK) if platform.system()=="Linux" else None},
                  sdk_root_configured=bool(root),device_runtime="not_tested",
                  notes=["No emulator boot or device action was performed.",
                         "Run devices explicitly to discover through the existing Android SDK ADB service."])

def adb_selected(args, runner=bounded_run):
    root=sdk_root(args.sdk_root);adb=host_tool("adb",root,args.adb)
    serial=choose_device(discover(adb,runner),args.serial,args.confirm_device)
    def invoke(parts,timeout=15):
        return runner([adb,"-s",serial,*parts],timeout)
    return invoke

def execute(args, runner=bounded_run):
    command=args.command
    if command=="doctor":return doctor(args,runner)
    if command=="devices":
        rows=discover(host_tool("adb",sdk_root(args.sdk_root),args.adb),runner)
        return result("ok" if rows else "no_device",command,devices=rows)
    if command=="selftest":
        tests=Path(__file__).resolve().parent/"tests"
        run=runner([sys.executable,"-m","unittest","discover","-s",str(tests),"-p","test_*.py","-v"],30)
        return result("ok" if run.status=="ok" else run.status,command,probe=command_meta(run),
                      synthetic_tests_only=True,summary=[l for l in run.err.splitlines() if l.startswith("Ran ") or l in ("OK","FAILED")])
    # Validate all potentially dangerous input before even discovering devices.
    if command in ("run","instrument"):target=component(args.package,args.activity)
    elif command=="install":apk=apk_file(args.apk)
    elif command in ("profile","logcat"):
        package=checked_package(args.package)
        if command=="profile":
            target=component(package,args.activity) if args.activity else None
            apk=apk_file(args.apk) if args.apk else None
    invoke=adb_selected(args,runner)
    if command=="install":
        cmd=invoke(["install","-r",str(apk)],60)
        ok=cmd.status=="ok" and bool(re.search(r"(?m)^Success\s*$",cmd.out)) and "Failure" not in cmd.out
        return result("ok" if ok else cmd.status if cmd.status!="ok" else "install_unverified",command,
                      apk_size_bytes=apk.stat().st_size,probe=command_meta(cmd),
                      note="Only update/install requested; never clear data, downgrade or uninstall.")
    if command=="run":
        cmd=invoke(["shell","am","start","-W","-n",target],20)
        launch=parse_start(cmd.out) if cmd.status=="ok" else {"status":cmd.status}
        return result(launch["status"],command,launch=launch,probe=command_meta(cmd),
                      note="System reported launch; UI behavior is not verified by this command.")
    if command=="instrument":
        cmd=invoke(["shell","am","instrument","-w","-r",target],60)
        tests=parse_instrument(cmd.out) if cmd.status=="ok" else {"status":cmd.status,"tests":None}
        return result(tests["status"],command,tests=tests,probe=command_meta(cmd))
    if command=="logcat":
        pid=invoke(["shell","pidof",package],8)
        if pid.status!="ok":return result(pid.status,command,probe=command_meta(pid))
        ids=pid.out.strip().split()
        if len(ids)!=1 or not re.fullmatch(r"[1-9]\d{0,9}",ids[0]):
            return result("no_single_process",command,note="PID unavailable or ambiguous. No log read.")
        cmd=invoke(["logcat","-d","--pid="+ids[0],"-t",str(args.lines),"-v","brief"],10)
        if cmd.status!="ok":return result(cmd.status,command,probe=command_meta(cmd))
        fatal=sum(1 for line in cmd.out.splitlines() if re.search(r"FATAL EXCEPTION|Fatal signal|ANR in ",line))
        return result("ok",command,probe=command_meta(cmd),lines_scanned=len(cmd.out.splitlines()),crash_markers=fatal,
                      note="PID-scoped snapshot; no raw logs retained, zero markers does not prove no crash.")
    if command=="profile":
        startup=[]
        if target:
            for _ in range(args.runs):
                cmd=invoke(["shell","am","start","-W","-n",target],20)
                startup.append(parse_start(cmd.out) if cmd.status=="ok" else {"status":cmd.status})
                if cmd.status!="ok":break
        g=invoke(["shell","dumpsys","gfxinfo",package,"framestats"],20)
        m=invoke(["shell","dumpsys","meminfo",package],20)
        c=invoke(["shell","dumpsys","cpuinfo"],15)
        frames=parse_frames(g.out,args.refresh_hz) if g.status=="ok" else {"status":g.status}
        memory=parse_mem(m.out,package) if m.status=="ok" else {"status":m.status}
        cpu=parse_cpu(c.out,package) if c.status=="ok" else {"status":c.status}
        measured=any(x.get("status")=="ok" for x in (frames,memory,cpu)) or bool(startup_summary(startup))
        complete=all(x.get("status")=="ok" for x in (frames,memory,cpu)) and (not target or len(startup)==args.runs and all(x.get("status")=="ok" for x in startup))
        return result("ok" if complete else "partial" if measured else "unavailable",command,
                      startup={"runs":startup,"grouped_total_ms":startup_summary(startup),"scope":"am start -W; no force-stop; never labels unknown launches cold"},
                      frames=frames,memory=memory,cpu=cpu,apk_size_bytes=apk.stat().st_size if apk else None,
                      probes={"gfxinfo":command_meta(g),"meminfo":command_meta(m),"cpuinfo":command_meta(c)},
                      note="Selected real device snapshot only if metrics available; no UI pass, no reset, no peak/RAM or battery claim.")
    raise ToolError("invalid_argument","Unknown command.")

def int_range(lo,hi):
    def parse(value):
        number=int(value)
        if not lo<=number<=hi:raise argparse.ArgumentTypeError(f"expected {lo} to {hi}")
        return number
    return parse

def hz(value):
    n=float(value)
    if not math.isfinite(n) or not 20<=n<=1000:raise argparse.ArgumentTypeError("refresh rate must be 20–1000 Hz")
    return n

def parser():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--sdk-root",help="Android SDK root (or ANDROID_SDK_ROOT/ANDROID_HOME)")
    p.add_argument("--adb",help="Explicit path to Android SDK adb")
    p.add_argument("--emulator",help="Explicit path to emulator")
    sp=p.add_subparsers(dest="command",required=True)
    sp.add_parser("doctor",help="Compatibility probe without device operations")
    sp.add_parser("devices",help="Explicit ADB discovery (may use standard ADB service)")
    sp.add_parser("selftest",help="Deterministic host fixture tests, no ADB device")
    def scoped(name,help):
        q=sp.add_parser(name,help=help)
        q.add_argument("--serial",help="Exact ID from devices")
        q.add_argument("--confirm-device",help="Repeat exact serial; authorize this test-device action")
        return q
    install=scoped("install","Install/update a local test APK, no clear/uninstall")
    install.add_argument("--apk",required=True)
    for name,help in (("run","Launch the specified test activity"),("instrument","Run an installed instrumentation target")):
        q=scoped(name,help);q.add_argument("--package",required=True);q.add_argument("--activity",required=True,help="Activity / fully qualified test runner")
    log=scoped("logcat","Crash marker counts for one specified running process")
    log.add_argument("--package",required=True);log.add_argument("--lines",type=int_range(1,5000),default=500)
    profile=scoped("profile","Selected-device startup/frame/memory/CPU report")
    profile.add_argument("--package",required=True);profile.add_argument("--activity",help="Optional launch test activity for startup timings")
    profile.add_argument("--runs",type=int_range(1,5),default=1);profile.add_argument("--refresh-hz",type=hz,help="Optional fallback device refresh rate, not assumed")
    profile.add_argument("--apk",help="Optional local APK size, independent of installed size")
    return p

def main(argv=None):
    args=parser().parse_args(argv)
    try:output=execute(args)
    except ToolError as e:output=result(e.status,args.command,message=str(e))
    except (OSError,ValueError,OverflowError):output=result("invalid_or_unavailable",args.command,message="Tool inputs or local resources unavailable.")
    print(json.dumps(output,indent=2,sort_keys=True,allow_nan=False))
    return 0 if output["status"]=="ok" else 3 if output["status"]=="partial" else 2
if __name__=="__main__":raise SystemExit(main())
