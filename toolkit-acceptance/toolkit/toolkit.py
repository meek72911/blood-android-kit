#!/usr/bin/env python3
"""Blood Android host acceptance utilities. No automatic downloads, private logs or personal device actions."""
import argparse, json, os, re, shutil, sys, tempfile
from pathlib import Path
from xml.etree import ElementTree as ET
from blood_android_test import (bounded_run, command_meta, sdk_root,host_tool,adb_selected, checked_package,
                              component, apk_file, ToolError, parse_start)
ROOT=Path(__file__).resolve().parent
ANDROID="{http://schemas.android.com/apk/res/android}"
PKG=re.compile(r"[a-z][a-z0-9]*(?:\.[a-z][a-z0-9]*){2,}")
def ret(status,**details): return dict(status=status,**details)
def scaffold(dest, pkg):
    if not PKG.fullmatch(pkg): raise ValueError("invalid application ID")
    dest=Path(dest).absolute()
    if dest.exists() or dest.is_symlink(): raise ValueError("destination exists")
    # stage sibling; only publish complete new project, no overwrite of existing paths
    with tempfile.TemporaryDirectory(dir=dest.parent,prefix=".blood-scaffold-") as d:
        stage=Path(d)/"project"; stage.mkdir()
        shutil.copytree(ROOT/"hello",stage/"app")
        app=stage/"app"
        for f in ("main.blood","package.blood","AndroidManifest.xml","platform/MainActivity.java"):
            p=app/f
            p.write_text(p.read_text().replace("local.blood.hello",pkg).replace("Java_local_blood_hello_","Java_"+pkg.replace(".","_")+"_"))
        p=app/"main.blood"
        p.write_text(p.read_text().replace("pub fn answer() -> i32 { 6 * 7 }","pub fn answer() -> i32 { sample.logic.answer() }"))
        p=app/"package.blood"
        p.write_text(p.read_text().replace('name: "hello_android"', 'name: "hello_android"\n    deps: [Dep { name: "sample.logic" }]'))
        (app/"package.lock").unlink() # fixture lock described old no-dependency graph
        (stage/"logic").mkdir()
        (stage/"logic"/"package.blood").write_text('Package { name: "sample.logic"\n    caps: [] }\n')
        (stage/"logic"/"logic.blood").write_text('namespace sample.logic\npub fn answer() -> i32 { 6 * 7 }\ntest "answer" { assert answer() == 42 }\n')
        (stage/"workspace.blood").write_text('Workspace { members: ["app", "logic"] }\n')
        (stage/"README.md").write_text("Multi-package Blood workspace. Set pinned toolchain per SDK README. Run blood check and blood test --engine vm from this root; use SDK blood-android build app and package app. Generate lock with pinned compiler. Native linkage must be verified on your host; scaffold itself is not that proof.\n")
        if dest.exists(): raise ValueError("destination exists")
        # mkdir reserve destination, then copy only newly created project files; no overwrites
        dest.mkdir()
        shutil.copytree(stage,dest,dirs_exist_ok=True)
    return ret("ok",modules=["hello_android","sample.logic"],device_runtime="not_tested")
def manifest(path, allowed):
    path=Path(path)
    if path.stat().st_size>1024*1024: raise ValueError("manifest too large")
    raw=path.read_bytes()
    if b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper(): raise ValueError("DTD forbidden")
    root=ET.fromstring(raw)
    issues=[]; perms=[]
    if root.tag!="manifest" or not PKG.fullmatch(root.get("package","")): issues.append("invalid_package")
    sdk=root.find("uses-sdk")
    if sdk is None or sdk.get(ANDROID+"minSdkVersion")!="30" or sdk.get(ANDROID+"targetSdkVersion")!="35": issues.append("sdk_not_pinned")
    for p in root:
        if p.tag.startswith("uses-permission"):
            name=p.get(ANDROID+"name","")
            if not name or name not in allowed: issues.append("permission_not_allowed")
            perms.append(name)
    app=root.find("application")
    if app is None: issues.append("application_missing")
    else:
        for attr in ("allowBackup","usesCleartextTraffic"):
            if app.get(ANDROID+attr)!="false": issues.append(attr+"_not_disabled")
        for c in app:
            if c.tag in ("activity","activity-alias","service","receiver","provider"):
                exported=c.get(ANDROID+"exported")
                if exported not in ("true","false"): issues.append("component_export_policy_missing")
                launcher=any(f.find("action[@"+ANDROID+"name='android.intent.action.MAIN']") is not None and f.find("category[@"+ANDROID+"name='android.intent.category.LAUNCHER']") is not None for f in c.findall("intent-filter"))
                if exported=="true" and not (launcher and c.tag in ("activity","activity-alias")): issues.append("unexpected_exported_component")
    return ret("ok" if not issues else "rejected",permission_count=len(perms),issues=sorted(set(issues)),scope="source-policy check, not manifest merger or security audit")
def merge_check(files, allowed):
    """Conservative pre-merge conflict check; Android's actual manifest merger remains authority."""
    issues=[]; signatures={}; count=0
    for path in files:
        individual=manifest(path,allowed)
        issues.extend(individual["issues"])
        root=ET.parse(path).getroot()
        count+=1
        app=root.find("application")
        if app is not None:
            for attr in ("allowBackup","usesCleartextTraffic"):
                key=("application",attr); value=app.get(ANDROID+attr)
                if key in signatures and signatures[key]!=value:issues.append("application_policy_conflict")
                signatures[key]=value
            for c in app:
                if c.tag not in ("activity","activity-alias","service","receiver","provider"): continue
                name=c.get(ANDROID+"name","")
                if name.startswith("."):name=root.get("package","")+name
                elif "." not in name:name=root.get("package","")+"."+name
                key=(c.tag,name)
                value=tuple(c.get(ANDROID+x) for x in ("exported","permission","readPermission","writePermission","authorities"))
                if key in signatures and signatures[key]!=value:issues.append("component_policy_conflict")
                signatures[key]=value
        for p in root:
            if p.tag.startswith("uses-permission"):
                key=("permission",p.get(ANDROID+"name",""))
                value=(p.tag,p.get(ANDROID+"maxSdkVersion"),p.get(ANDROID+"usesPermissionFlags"))
                if key in signatures and signatures[key]!=value:issues.append("permission_declaration_conflict")
                signatures[key]=value
    return ret("rejected" if issues else "ok",manifests=count,issues=sorted(set(issues)),scope="Conservative source policy and merge-conflict preflight, not actual Android manifest merger.")
def gradle(path):
    root=Path(path)
    wrapper=root/"gradlew"; props=root/"gradle/wrapper/gradle-wrapper.properties"
    files=[p for p in (root/"build.gradle",root/"build.gradle.kts",root/"app/build.gradle",root/"app/build.gradle.kts") if p.is_file()]
    if any(p.stat().st_size>1024*1024 for p in files): raise ValueError("build file too large")
    raw="\n".join(p.read_text(errors="replace") for p in files)
    ptext=props.read_text(errors="replace") if props.is_file() and props.stat().st_size<65536 else ""
    return ret("detected" if files else "not_configured",wrapper_present=wrapper.is_file(),gradle_local=bool(shutil.which("gradle")),
               gradle_distribution_checksum_declared=bool(re.search(r"(?m)^distributionSha256Sum=[0-9a-fA-F]{64}$",ptext)),
               android_plugin="com.android.application" in raw or "com.android.library" in raw,
               androidx_declared="androidx." in raw, note="Static discovery only. No wrapper execution/download, no dependency resolution or Gradle/AndroidX plugin compatibility claim.")
def emulator(args, runner=bounded_run):
    tool=host_tool("emulator",sdk_root(args.sdk_root),args.emulator)
    if not tool:return ret("tool_missing",booted=False)
    accel=runner([tool,"-accel-check"],8); avds=runner([tool,"-list-avds"],8)
    good=bool(re.search(r"(?m)^\s*accel:\s*(?:\n\s*)?0\s*$",accel.out)) and accel.status=="ok"
    names=[x for x in avds.out.splitlines() if re.fullmatch(r"[A-Za-z0-9_.-]{1,128}",x)]
    return ret("available" if good and avds.status=="ok" and names else "unavailable",acceleration=good,known_avd_count=len(names) if avds.status=="ok" else None,booted=False,notes="No automatic boot; explicit disposable AVD and manual emulator start required.")
def crash_counts(raw):
    # PID-scoped bounded log, discard all raw log strings. No stack text.
    return {"java_fatal":len(re.findall(r"(?m)FATAL EXCEPTION",raw)), "native_fatal":len(re.findall(r"(?m)Fatal signal",raw)), "anr_markers":len(re.findall(r"(?m)ANR in ",raw))}
def battery(raw):
    out={}
    for k in ("level","scale","temperature","voltage"):
        m=re.search(r"(?m)^\s*"+k+r":\s*(-?\d+)\s*$",raw)
        out[k]=int(m[1]) if m else None
    if out["scale"] and out["level"] is not None and 0<=out["level"]<=out["scale"]: out["percent"]=round(out["level"]*100/out["scale"],2)
    else:out["percent"]=None
    temp=out.pop("temperature")
    out["temperature_c"]=temp/10 if temp is not None and -1000<temp<1500 else None
    out["voltage_mv"]=out.pop("voltage")
    return out
def device(args, runner=bounded_run):
    pkg=checked_package(args.package)
    if args.command=="reload":
        target=component(pkg,args.activity); apk=apk_file(args.apk)
        # Pin aapt2 from user's SDK, and verify actual local package + signing using official tools before device install.
        root=sdk_root(args.sdk_root)
        bt=(root/"build-tools"/"35.0.0") if root else None
        if not bt or not (bt/"aapt2").is_file() or not (bt/"apksigner").is_file():return ret("tool_missing",note="Set SDK35 build-tools.")
        a=runner([str(bt/"aapt2"),"dump","badging",str(apk)],10)
        s=runner([str(bt/"apksigner"),"verify",str(apk)],15)
        if a.status!="ok" or s.status!="ok" or not re.search(r"(?m)^package: name='"+re.escape(pkg)+r"'",a.out):return ret("rejected",note="Package or signature verification failed.")
    invoke=adb_selected(args,runner)
    if args.command=="reload":
        a=invoke(["install","-r",str(apk)],60)
        if a.status!="ok" or not re.search(r"(?m)^Success\s*$",a.out): return ret("install_unverified",probe=command_meta(a))
        l=invoke(["shell","am","start","-W","-n",target],20)
        return ret("ok" if l.status=="ok" and parse_start(l.out)["status"]=="ok" else "launch_unverified",probe=command_meta(l),note="Signed reinstall + launch; not true live code reload. No clear or force-stop.")
    if args.command=="perfetto":
        r=invoke(["shell","perfetto","--query"],8)
        return ret("available" if r.status=="ok" and r.out.strip() else "unavailable",probe=command_meta(r),trace_collected=False,note="Capability query only; no trace collection. Jank metrics via existing device profile.")
    if args.command=="crash":
        p=invoke(["shell","pidof",pkg],8)
        if p.status!="ok" or not re.fullmatch(r"[1-9][0-9]{0,9}",p.out.strip()):return ret("no_single_process")
        r=invoke(["logcat","-d","--pid="+p.out.strip(),"-t","500","-v","brief"],10)
        if r.status!="ok":return ret(r.status,probe=command_meta(r))
        return ret("ok",**crash_counts(r.out),note="PID snapshot only, ANRs often logged elsewhere; no raw messages or proof of crash-free behavior.")
    if args.command=="energy":
        r=invoke(["shell","dumpsys","battery"],8)
        if r.status!="ok":return ret(r.status,probe=command_meta(r))
        data=battery(r.out)
        return ret("ok" if data["percent"] is not None else "unavailable",battery=data,note="Whole-device battery/thermal context only; no app power or energy attribution. Compare controlled runs externally.")
    raise ValueError("invalid command")
def parser():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--sdk-root");p.add_argument("--adb");p.add_argument("--emulator")
    sp=p.add_subparsers(dest="command",required=True)
    q=sp.add_parser("new-workspace");q.add_argument("dest");q.add_argument("--package",required=True)
    q=sp.add_parser("manifest");q.add_argument("file");q.add_argument("--allow-permission",action="append",default=[])
    q=sp.add_parser("merge-check");q.add_argument("files",nargs="+");q.add_argument("--allow-permission",action="append",default=[])
    q=sp.add_parser("gradle-doctor");q.add_argument("project")
    sp.add_parser("emulator-doctor")
    for name in ("perfetto","crash","energy","reload"):
        q=sp.add_parser(name);q.add_argument("--serial",required=True);q.add_argument("--confirm-device",required=True);q.add_argument("--package",required=True)
        if name=="reload":q.add_argument("--apk",required=True);q.add_argument("--activity",required=True)
    return p
def main():
    a=parser().parse_args()
    try:
        if a.command=="new-workspace":r=scaffold(a.dest,a.package)
        elif a.command=="manifest":r=manifest(a.file,set(a.allow_permission))
        elif a.command=="merge-check":r=merge_check(a.files,set(a.allow_permission))
        elif a.command=="gradle-doctor":r=gradle(a.project)
        elif a.command=="emulator-doctor":r=emulator(a)
        else:r=device(a)
    except ToolError as e:r=ret(e.status,message=str(e))
    except (ValueError,OSError,ET.ParseError): r=ret("invalid_or_unavailable",note="Check input, permissions, or tool availability.")
    print(json.dumps(r,indent=2,sort_keys=True))
    return 0 if r["status"] in ("ok","available","detected") else 2
if __name__=="__main__": sys.exit(main())
