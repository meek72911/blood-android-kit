#!/usr/bin/env python3
"""Deterministic scaffold + explicit, argv-only Android host tools. No daemon."""
import argparse, hashlib, json, os, pathlib, re, shutil, subprocess, sys, tempfile, zipfile
from xml.etree import ElementTree as ET
ROOT=pathlib.Path(__file__).resolve().parent
P=pathlib.Path
PIN="blood 0.0.19 (#5e13f0cd"
ANDROID="{http://schemas.android.com/apk/res/android}"
class Failure(Exception): pass
def run(args, cwd=None, env=None, capture=False):
    p=subprocess.run([str(x) for x in args],cwd=cwd,env=env,check=False,text=True,
                     stdout=subprocess.PIPE if capture else None,stderr=subprocess.STDOUT if capture else None)
    if p.returncode: raise Failure(f"{P(str(args[0])).name} failed (exit {p.returncode})"+(f": {p.stdout.strip()}" if capture else ""))
    return p.stdout or ""
def pathenv(name):
    val=os.environ.get(name)
    if not val: raise Failure(f"Set {name} to installed trusted tool location")
    return P(val).expanduser().resolve()
def binary(name, path=None):
    value=str(path) if path else shutil.which(name)
    if not value or not P(value).is_file() or not os.access(value,os.X_OK): raise Failure(f"Missing executable {name}: {value or 'not on PATH'}")
    return P(value)
def revision(file, expected):
    text=file.read_text()
    if not re.search(r"(?m)^Pkg.Revision\s*=\s*"+re.escape(expected)+r"\s*$",text): raise Failure(f"Expected revision {expected}: {file}")
def sdk(require_ndk=True):
    blood=binary("blood",P(os.environ["BLOOD"]) if "BLOOD" in os.environ else None)
    if not run([blood,"--version"],capture=True).startswith(PIN): raise Failure("Install pinned Blood v0.0.19 (#5e13f0cd)")
    home=pathenv("ANDROID_HOME"); bt=P(os.environ.get("BUILD_TOOLS_DIR",home/"build-tools/35.0.0")).resolve()
    revision(bt/"source.properties","35.0.0")
    jar=home/"platforms/android-35/android.jar"
    if not jar.is_file(): raise Failure("Install SDK platform android-35")
    tools={n:binary(n,bt/n) for n in ("aapt2","d8","zipalign","apksigner")}
    java=binary("java"); keytool=binary("keytool")
    v=run([java,"-version"],capture=True)
    if not re.search(r'version "(17|21)[."]',v): raise Failure("Use JDK 17 or 21")
    javac=shutil.which("javac")
    jcmd=[javac] if javac else [java,"-m","jdk.compiler/com.sun.tools.javac.Main"]
    run([*jcmd,"-version"],capture=True)
    ndk=clang=readelf=None
    if require_ndk:
        ndk=pathenv("ANDROID_NDK_HOME"); revision(ndk/"source.properties","27.2.12479018")
        prebuilt=ndk/"toolchains/llvm/prebuilt/linux-x86_64/bin"
        clang=binary("clang",prebuilt/"clang"); readelf=binary("llvm-readelf",prebuilt/"llvm-readelf")
    return dict(blood=blood,jar=jar,bt=bt,java=java,jcmd=jcmd,keytool=keytool,ndk=ndk,clang=clang,readelf=readelf,**tools)
def doctor():
    t=sdk(); print("OK: Blood 0.0.19 (#5e13f0cd), NDK r27c, SDK35, build-tools35.0.0, JDK 17/21.")
    print("OK: daemon-free host; adb optional; no automatic install or signing.")
def project(path):
    root=P(path).resolve()
    cfg=json.loads((root/"android-build.json").read_text())
    if set(cfg)!={"entry","library","minApi"}: raise Failure("Invalid android-build.json shape")
    if not isinstance(cfg["entry"],str) or not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_.]*",cfg["entry"]): raise Failure("Invalid entry")
    if not isinstance(cfg["library"],str) or not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*",cfg["library"]): raise Failure("Invalid library")
    if type(cfg["minApi"]) is not int or cfg["minApi"]!=30: raise Failure("Only Android API 30 min supported in this alpha")
    for filename in ("package.blood","AndroidManifest.xml"):
        if not (root/filename).is_file(): raise Failure("Missing "+filename)
    man=ET.parse(root/"AndroidManifest.xml").getroot()
    uses=man.find("uses-sdk")
    if uses is None or uses.attrib.get(ANDROID+"minSdkVersion")!="30" or uses.attrib.get(ANDROID+"targetSdkVersion")!="35": raise Failure("Manifest SDK not aligned with pinned config")
    return root,cfg
def output(root):
    p=root/"out"; p.mkdir(exist_ok=True)
    if p.is_symlink(): raise Failure("Do not symlink output")
    return p
def build(path):
    root,c=project(path); t=sdk(); out=output(root)
    env=dict(os.environ,BLOOD_DAEMON="0",BLOOD_JOBS="1",BLOOD_CC=str(t["clang"]))
    # The narrow compiler release workaround is opt-in for complex UI templates.
    if os.environ.get("BLOOD_ANDROID_INTRINSIC_REPAIR")=="1":
        env["BLOOD_CC"]=str(ROOT/"cc-intrinsic-repair.py")
    run([t["blood"],"pkg","fetch"],root,env)
    run([t["blood"],"check"],root,env)
    run([t["blood"],"build",c["entry"],"--emit","cdylib","--target","android-arm64","-o",out/("lib"+c["library"]+".so")],root,env)
    elf(out/("lib"+c["library"]+".so"),t)
def elf(file,t):
    text=run([t["readelf"],"-h","-lW",file],capture=True)
    if "AArch64" not in text or "ELF64" not in text: raise Failure("Native library not ARM64 ELF64")
    loads=[line.split()[-1] for line in text.splitlines() if line.strip().startswith("LOAD ")]
    if not loads or any(int(v,16)<16384 for v in loads): raise Failure("ELF load alignment below 16 KiB")
def package(path):
    root,c=project(path); t=sdk(); out=output(root); lib=out/("lib"+c["library"]+".so"); elf(lib,t)
    with tempfile.TemporaryDirectory(prefix="blood-android-") as d:
        d=P(d); raw=d/"raw.apk"; link=[t["aapt2"],"link","-I",t["jar"],"--manifest",root/"AndroidManifest.xml","-o",raw]
        if (root/"res").is_dir():
            run([t["aapt2"],"compile","--dir",root/"res","-o",d/"res.zip"]); link.append(d/"res.zip")
        run(link)
        java=sorted((root/"platform").glob("*.java"))
        if java:
            classes=d/"classes"; classes.mkdir()
            run([*t["jcmd"],"-source","8","-target","8","-bootclasspath",str(t["jar"])+os.pathsep+str(t["bt"]/"core-lambda-stubs.jar"),"-d",classes,*java])
            run([t["d8"],"--lib",t["jar"],"--min-api","30","--output",d,*sorted(classes.rglob("*.class"))])
        with zipfile.ZipFile(raw,"a") as z:
            z.write(lib,"lib/arm64-v8a/"+lib.name,compress_type=zipfile.ZIP_STORED)
            for dex in sorted(d.glob("classes*.dex")): z.write(dex,dex.name)
        run([t["zipalign"],"-P","16","-f","4",raw,out/"unsigned.apk"])
    print("Unsigned APK:",out/"unsigned.apk")
def signer(path,mode,keystore=None,alias=None,pass_file=None):
    root,c=project(path); t=sdk(False); out=output(root)
    if mode=="debug":
        # Path must be supplied explicitly; never use/replace a real project signing key.
        key=P(keystore).expanduser().resolve() if keystore else None
        if not key: raise Failure("Debug mode needs explicit --keystore PATH")
        if key.is_file(): raise Failure("Refuse to overwrite existing keystore; use release with explicit existing key")
        if pass_file is not None: raise Failure("Debug creates a new separate password file")
        passwd=P(str(key)+".pass")
        if passwd.exists(): raise Failure("Refuse to overwrite password file")
        key.parent.mkdir(parents=True,exist_ok=True)
        old=os.umask(0o077)
        try:
            import secrets
            fd=os.open(passwd,os.O_EXCL|os.O_CREAT|os.O_WRONLY,0o600)
            with os.fdopen(fd,"w") as f: f.write(secrets.token_hex(24)+"\n")
            alias="sdkdebug"
            run([t["keytool"],"-genkeypair","-alias",alias,"-keystore",key,"-storepass:file",passwd,"-keyalg","RSA","-keysize","3072","-validity","10000","-dname","CN=Blood SDK Debug"])
        finally: os.umask(old)
    elif mode=="release":
        if not all((keystore,alias,pass_file)): raise Failure("Release requires explicit --keystore --alias --pass-file")
        key=P(keystore).expanduser().resolve(); passwd=P(pass_file).expanduser().resolve()
        if not key.is_file() or not passwd.is_file(): raise Failure("Existing keystore/password file required")
    else: raise Failure("Choose explicit debug or release")
    run([t["apksigner"],"sign","--ks",key,"--ks-key-alias",alias,"--ks-pass","file:"+str(passwd),"--out",out/"app.apk",out/"unsigned.apk"])
    verify(out/"app.apk")
def verify(apk):
    f=P(apk).resolve(); t=sdk()
    cert=run([t["apksigner"],"verify","--verbose","--print-certs",f],capture=True)
    badging=run([t["aapt2"],"dump","badging",f],capture=True)
    if "minSdkVersion:'30'" not in badging or "targetSdkVersion:'35'" not in badging: raise Failure("Unexpected APK SDK levels")
    package_line=next((line for line in badging.splitlines() if line.startswith("package: name='")), "")
    if not package_line: raise Failure("APK package name missing")
    package_name=package_line.split("'")[1]
    run([t["zipalign"],"-P","16","-c","4",f])
    with zipfile.ZipFile(f) as z:
        if z.testzip(): raise Failure("ZIP integrity failed")
        libs=[n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
        if not libs or any(not re.fullmatch(r"lib/arm64-v8a/lib[A-Za-z0-9_]+\.so",n) for n in libs): raise Failure("Unexpected native libraries")
        with tempfile.TemporaryDirectory() as tmp:
            for n in libs:
                b=P(tmp)/P(n).name; b.write_bytes(z.read(n)); elf(b,t)
    sha=hashlib.sha256(f.read_bytes()).hexdigest()
    manifest={"sha256":sha,"package":package_name,"size":f.stat().st_size,"abi":"arm64-v8a","minApi":30,"targetApi":35,
              "signatureVerified":True,"zipAlign16KiB":True,"elfAlign16KiB":True}
    f.with_suffix(".manifest.json").write_text(json.dumps(manifest,indent=2,sort_keys=True)+"\n")
    print(cert); print(json.dumps(manifest,sort_keys=True))
def new(path, package="local.blood.hello"):
    if not re.fullmatch(r"[a-z][a-z0-9]*(?:\.[a-z][a-z0-9]*){2,}",package):
        raise Failure("Use at least three lowercase dotted Java package components")
    root=P(path).resolve()
    if root.exists(): raise Failure("Destination exists; never overwrite projects")
    shutil.copytree(ROOT/"templates/hello",root)
    if package!="local.blood.hello":
        for name in ("main.blood","package.blood","AndroidManifest.xml","platform/MainActivity.java"):
            f=root/name; text=f.read_text().replace("local.blood.hello",package).replace("Java_local_blood_hello_", "Java_"+package.replace(".","_")+"_"); f.write_text(text)
    print("Created",root)
def main():
    parser=argparse.ArgumentParser(prog="blood-android")
    p=parser.add_subparsers(dest="command",required=True)
    p.add_parser("doctor")
    for c in ("new","build","package","sign"):
        s=p.add_parser(c); s.add_argument("project")
        if c=="new": s.add_argument("--package",default="local.blood.hello")
        if c=="sign":
            s.add_argument("--mode",choices=["debug","release"],required=True)
            s.add_argument("--keystore",required=True); s.add_argument("--alias"); s.add_argument("--pass-file")
    s=p.add_parser("verify"); s.add_argument("apk")
    for c in ("install","run"): p.add_parser(c)
    a=parser.parse_args()
    if a.command=="doctor": doctor()
    elif a.command=="new": new(a.project,a.package)
    elif a.command=="build": build(a.project)
    elif a.command=="package": package(a.project)
    elif a.command=="sign": signer(a.project,a.mode,a.keystore,a.alias,a.pass_file)
    elif a.command=="verify": verify(a.apk)
    else: raise Failure("Device install/run intentionally delegated: use device-testing scripts with explicit serial and consent.")
if __name__=="__main__":
    try: main()
    except (Failure,OSError,ValueError,KeyError,ET.ParseError,zipfile.BadZipFile) as e:
        print("ERROR:",e,file=sys.stderr); sys.exit(1)
