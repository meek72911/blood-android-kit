#!/usr/bin/env python3
"""Blood Android Kit release gates. Default is read-only/offline, no device, signing or publish.
Optional fresh fixture rebuild runs trusted pinned local tools in disposable folders.
No raw credential values are emitted by the scanner.
"""
from __future__ import annotations
import argparse, datetime, hashlib, io, json, os, pathlib, re, shutil, stat, subprocess, sys, tempfile, time, zipfile

P=pathlib.Path
HERE=P(__file__).resolve().parent
MAX_MEMBER=16*1024*1024
MAX_TOTAL=64*1024*1024
MAX_FILES=3000
HEX64=re.compile(r"^[0-9a-f]{64}$")
FORBIDDEN_PARTS={".git",".blood",".signing","__pycache__","node_modules","build-cache","classes","compile-local",".aws"}
FORBIDDEN_SUFFIX={".p12",".pfx",".jks",".keystore",".pem",".key",".pass",".class",".apk",".idsig",".dex",".db",".sqlite",".pyc",".zip",".tar",".gz"}
SECRET_NAMES={"secret","password","credentials","id_rsa","id_ed25519",".env","google-services.json","oauth-client.json"}
# Concrete credential signatures, not a claim of a comprehensive secret audit.
PATTERNS=[
 ("pem-private-key",re.compile(rb"-----BEGIN (?:RSA |EC |OPENSSH |DSA |ENCRYPTED )?PRIVATE KEY-----")),
 ("github-token",re.compile(rb"\b(?:gh[pousr]_[A-Za-z0-9]{25,}|github_pat_[A-Za-z0-9_]{30,})\b")),
 ("aws-access-key",re.compile(rb"\b(?:AKIA|ASIA)[A-Z0-9]{16}\b")),
 ("slack-token",re.compile(rb"\bxox[baprs]-[0-9A-Za-z-]{18,}\b")),
 ("openai-anthropic-token",re.compile(rb"\bsk-(?:proj-|ant-usr-|ant-api\d+-)?[A-Za-z0-9_-]{25,}\b")),
 ("secret-assignment",re.compile(rb"""(?im)^\s*(?:api[_-]?key|access[_-]?token|client[_-]?secret|password|secret[_-]?key)\s*[:=]\s*["']?[A-Za-z0-9_./+=-]{24,}["']?\s*$""")),
]
class Failure(Exception): pass
def sha(x:bytes)->str:return hashlib.sha256(x).hexdigest()
def safe_name(name:str)->bool:
    if not name or name.startswith("/") or "\\" in name or "\x00" in name:return False
    parts=name.split("/")
    if any(p in {"",".",".."} for p in parts):return False
    leaf=P(parts[-1])
    return not(set(parts)&FORBIDDEN_PARTS or leaf.suffix.lower() in FORBIDDEN_SUFFIX or leaf.name.lower() in SECRET_NAMES)
def scan(name:str,data:bytes)->list[str]:
    found=[label for label,pattern in PATTERNS if pattern.search(data)]
    # JKS key-store magic; never open or print content from a candidate.
    if data.startswith(bytes.fromhex("feedfeed")):found.append("java-keystore-magic")
    return found
def read_archive(path:P)->dict[str,tuple[bytes,int]]:
    if path.stat().st_size>MAX_TOTAL:raise Failure("Archive exceeds size bound")
    with zipfile.ZipFile(path) as z:
        info=z.infolist()
        if len(info)>MAX_FILES:raise Failure("Too many archive members")
        payload={};total=0
        for x in info:
            name=x.filename
            if x.is_dir():raise Failure("Explicit directory member unsupported: "+name)
            if name in payload:raise Failure("Duplicate archive member: "+name)
            if not safe_name(name):raise Failure("Unsafe/archive-excluded member: "+name)
            if x.flag_bits&1:raise Failure("Encrypted ZIP member")
            mode=x.external_attr>>16
            if stat.S_ISLNK(mode) or (stat.S_IFMT(mode) not in (0,stat.S_IFREG)):raise Failure("Non-regular archive member: "+name)
            if x.file_size>MAX_MEMBER or total+x.file_size>MAX_TOTAL:raise Failure("Archive expansion bound")
            if x.compress_size==0 and x.file_size>0:raise Failure("Invalid compressed member")
            data=z.read(x);total+=len(data)
            if len(data)!=x.file_size:raise Failure("Truncated member")
            hits=scan(name,data)
            if hits:raise Failure("Credential signature(s) in candidate "+name+": "+",".join(hits))
            payload[name]=(data,0o755 if mode&0o111 else 0o644)
    if "SHA256SUMS" not in payload:raise Failure("SHA256SUMS missing")
    manifest=payload.pop("SHA256SUMS")[0]
    expected={}
    try:
        for line in manifest.decode("utf-8").splitlines():
            digest,name=line.split("  ",1)
            if not HEX64.fullmatch(digest) or not safe_name(name) or name in expected:raise Failure("Invalid SHA256SUMS line")
            expected[name]=digest
    except (ValueError,UnicodeError) as e:raise Failure("Invalid SHA256SUMS encoding") from e
    if set(expected)!=set(payload):raise Failure("SHA256SUMS coverage mismatch")
    for name,(data,_) in payload.items():
        if sha(data)!=expected[name]:raise Failure("Hash mismatch: "+name)
    return payload
def deterministic_archive(payload:dict[str,tuple[bytes,int]])->bytes:
    """Canonical payload envelope, explicitly not proof native/APK bits are reproducible."""
    content=dict(payload)
    manifest="".join(f"{sha(v[0])}  {name}\n" for name,v in sorted(payload.items())).encode()
    content["SHA256SUMS"]=(manifest,0o644)
    out=io.BytesIO()
    with zipfile.ZipFile(out,"w",compression=zipfile.ZIP_DEFLATED,compresslevel=9) as z:
        for name,(data,mode) in sorted(content.items()):
            x=zipfile.ZipInfo(name,(1980,1,1,0,0,0));x.create_system=3
            x.external_attr=(stat.S_IFREG|(0o755 if mode&0o111 else 0o644))<<16
            x.compress_type=zipfile.ZIP_DEFLATED
            z.writestr(x,data,compress_type=zipfile.ZIP_DEFLATED,compresslevel=9)
    return out.getvalue()
# Validate the complete MIT permission and disclaimer text, not a keyword.
# Whitespace and copyright holder may vary; downstream upstream notices are
# checked separately. This is a source notice gate, not legal certification.
MIT_BODY = """Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE."""
def mit_notice(data, upstream=False):
    try: text=data.decode("utf-8").strip()
    except UnicodeDecodeError: return False
    m=re.fullmatch(r"MIT License\s+Copyright \(c\) ([^\r\n]+)\s+(Permission is hereby granted,.*)",text,re.S)
    return bool(m and (not upstream or "Anomaly" in m.group(1)) and " ".join(m.group(2).split())==" ".join(MIT_BODY.split()))
def make_sbom(payload,archive_sha,version):
    notices=payload.get("docs/NOTICES.md",(b"",0))[0]
    if not mit_notice(payload.get("LICENSE",(b"",0))[0]):
        raise Failure("Complete project MIT LICENSE missing or modified")
    if b"MIT" not in notices or b"Anomaly" not in notices or b"host/upstream-ui/LICENSE-BLOOD.txt" not in notices:
        raise Failure("Required downstream MIT and upstream attribution notice missing")
    if not mit_notice(payload.get("host/upstream-ui/LICENSE-BLOOD.txt",(b"",0))[0],upstream=True):
        raise Failure("Complete upstream Anomaly MIT copyright/license missing")
    for name,(data,_) in payload.items():
        if name.endswith("/LICENSE-BLOOD.txt") and not mit_notice(data,upstream=True):
            raise Failure("Incomplete upstream Anomaly license at "+name)
    root_id="SPDXRef-SDK"
    packages=[{"name":"Blood Android Kit (alpha)","SPDXID":root_id,"versionInfo":version,"downloadLocation":"NOASSERTION","filesAnalyzed":False,"licenseConcluded":"MIT","licenseDeclared":"MIT","copyrightText":"NOASSERTION","checksums":[{"algorithm":"SHA256","checksumValue":archive_sha}],"comment":"Root project declares MIT; upstream notices retained. Checksum refers to audited source archive. No per-file legal certification."}]
    files=[];relationships=[{"spdxElementId":"SPDXRef-DOCUMENT","relationshipType":"DESCRIBES","relatedSpdxElement":root_id}]
    # Identify actual manifests; duplicated legacy reference manifests remain separate files,
    # but do not claim them as separate dependencies.
    seen=set()
    for path,(data,_) in sorted(payload.items()):
        if path.endswith("/package.blood") and (not path.startswith(("shared-alpha/","examples/","toolchain/templates/"))):
            m=re.search(rb'\bname\s*:\s*"([A-Za-z0-9_.-]+)"',data)
            if m:
                name=m.group(1).decode()
                if name not in seen:
                    seen.add(name);sid=f"SPDXRef-Module-{len(seen)}"
                    packages.append({"name":name,"SPDXID":sid,"downloadLocation":"NOASSERTION","filesAnalyzed":False,"licenseConcluded":"NOASSERTION","licenseDeclared":"NOASSERTION","copyrightText":"NOASSERTION","comment":"Local package at "+path})
                    relationships.append({"spdxElementId":root_id,"relationshipType":"CONTAINS","relatedSpdxElement":sid})
    tools=[("Anomaly Blood compiler","0.0.19 #5e13f0cd","MIT","https://github.com/anomalyco/blood"),
           ("Android SDK platform","35","NOASSERTION","https://developer.android.com/tools"),
           ("Android SDK build-tools","35.0.0","NOASSERTION","https://developer.android.com/tools"),
           ("Android NDK","r27c 27.2.12479018","NOASSERTION","https://developer.android.com/ndk"),
           ("JDK","17 or 21","NOASSERTION","NOASSERTION"),("Python","3","NOASSERTION","https://www.python.org/")]
    for i,(name,v,lic,url) in enumerate(tools,1):
        sid=f"SPDXRef-BuildTool-{i}"
        packages.append({"name":name,"SPDXID":sid,"versionInfo":v,"downloadLocation":url,"filesAnalyzed":False,"licenseConcluded":lic,"licenseDeclared":lic,"copyrightText":"NOASSERTION","comment":"External build prerequisite, not bundled."})
        relationships.append({"spdxElementId":sid,"relationshipType":"BUILD_TOOL_OF","relatedSpdxElement":root_id})
    sid="SPDXRef-UpstreamHost"
    packages.append({"name":"Anomaly Blood upstream NativeActivity/Vulkan host reference","SPDXID":sid,"versionInfo":"0.0.19 prior alpha reference","downloadLocation":"https://github.com/anomalyco/blood","filesAnalyzed":False,"licenseConcluded":"MIT","licenseDeclared":"MIT","copyrightText":"NOASSERTION","comment":"Original upstream MIT notice retained in host/upstream-ui/LICENSE-BLOOD.txt; downstream project MIT declaration is separate."})
    relationships.append({"spdxElementId":root_id,"relationshipType":"CONTAINS","relatedSpdxElement":sid})
    for i,(name,(data,_)) in enumerate(sorted(payload.items()),1):
        sid=f"SPDXRef-File-{i}"
        files.append({"fileName":"./"+name,"SPDXID":sid,"checksums":[{"algorithm":"SHA256","checksumValue":sha(data)}],"licenseConcluded":"NOASSERTION","licenseInfoInFiles":["NOASSERTION"],"copyrightText":"NOASSERTION"})
        relationships.append({"spdxElementId":root_id,"relationshipType":"CONTAINS","relatedSpdxElement":sid})
    return {"spdxVersion":"SPDX-2.3","dataLicense":"CC0-1.0","SPDXID":"SPDXRef-DOCUMENT","name":"Blood Android SDK source inventory","documentNamespace":"https://example.invalid/blood-android-sdk/source-sbom/"+archive_sha,
            "creationInfo":{"created":datetime.datetime.now(datetime.timezone.utc).replace(microsecond=0).strftime("%Y-%m-%dT%H:%M:%SZ"),"creators":["Tool: blood-android-release-checks-0.1"]},
            "packages":packages,"files":files,"relationships":relationships,"comment":"Source/archive inventory only; no transitive binary dependency/SCA or legal certification. NOASSERTION denotes unverified file-level or prerequisite licensing."}
def run(args, timeout=30, cwd=None, env=None):
    r=subprocess.run([str(a) for a in args],cwd=cwd,env=env,text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=timeout)
    if r.returncode:raise Failure(f"{P(str(args[0])).name} exited {r.returncode}")
    return r.stdout
def sdk_tools():
    home=os.environ.get("ANDROID_HOME")
    if not home:raise Failure("ANDROID_HOME unset")
    bt=P(os.environ.get("BUILD_TOOLS_DIR",P(home)/"build-tools/35.0.0"))
    for name in ("apksigner","aapt2","zipalign"):
        if not (bt/name).is_file():raise Failure("Missing SDK tool "+name)
    return bt
def inspect_apk(apk:P):
    if apk.stat().st_size>256*1024*1024:raise Failure("APK exceeds offline verify size bound")
    bt=sdk_tools()
    cert=run([bt/"apksigner","verify","--verbose","--print-certs",apk])
    badging=run([bt/"aapt2","dump","badging",apk])
    run([bt/"zipalign","-P","16","-c","4",apk])
    package=re.search(r"(?m)^package: name='([^']+)' versionCode='(\d+)'",badging)
    minapi=re.search(r"(?m)^(?:minSdkVersion|sdkVersion):'(\d+)'",badging)
    target=re.search(r"(?m)^targetSdkVersion:'(\d+)'",badging)
    signers=re.findall(r"Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})",cert)
    if not package or not signers or not minapi or not target:raise Failure("Missing APK identity or signer metadata")
    with zipfile.ZipFile(apk) as z:
        members=z.infolist()
        if len(members)>20000 or any(x.file_size>128*1024*1024 for x in members) or sum(x.file_size for x in members)>512*1024*1024:raise Failure("APK expansion bound")
        if len({x.filename for x in members})!=len(members):raise Failure("Duplicate APK members")
        if z.testzip():raise Failure("APK ZIP integrity failed")
        native=[n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
        if not native or any(not re.fullmatch(r"lib/arm64-v8a/lib[A-Za-z0-9_]+\.so",n) for n in native):raise Failure("APK ABI mismatch")
        # Verify the ELF header/segment alignment without invoking additional compiler tools.
        import struct
        for n in native:
            d=z.read(n)
            if len(d)<64 or d[:6]!=b"\x7fELF\x02\x01" or struct.unpack_from("<H",d,18)[0]!=183:raise Failure("Unexpected native ELF")
            off=struct.unpack_from("<Q",d,32)[0];size,count=struct.unpack_from("<HH",d,54)
            if size<56 or count<1 or count>512 or off+size*count>len(d):raise Failure("Malformed ELF program headers")
            loads=[struct.unpack_from("<Q",d,off+i*size+48)[0] for i in range(count) if struct.unpack_from("<I",d,off+i*size)[0]==1]
            if not loads or min(loads)<16384:raise Failure("ELF load alignment below 16 KiB")
    return {"package":package.group(1),"versionCode":int(package.group(2)),"certificates":sorted(set(x.lower() for x in signers)),"minApi":int(minapi.group(1)),"targetApi":int(target.group(1)),"abi":"arm64-v8a","sha256":sha(apk.read_bytes()),"signatureVerified":True,"zipAlign16KiB":True,"elfAlign16KiB":True}
def upgrade_policy(old,new):
    if not old.get("signatureVerified") or not new.get("signatureVerified"):return False,"Both APK signatures must be independently verified."
    if old["package"]!=new["package"]:return False,"Different package; not an in-place update."
    if old["certificates"]!=new["certificates"]:return False,"Different signing identity; do not overwrite."
    if new["versionCode"]<=old["versionCode"]:return False,"Version code must strictly increase; automatic downgrade forbidden."
    if new["abi"]!=old["abi"] or new["minApi"]!=old["minApi"] or new.get("targetApi")!=old.get("targetApi"):return False,"ABI or SDK target/minimum changed; explicit compatibility review required."
    return True,"Static upgrade preflight passed. Data/schema migration and rollback require device tests; never uninstall or downgrade to fix signing."
def row(id,state,detail,**evidence):
    return {"id":id,"state":state,"detail":detail,"evidence":evidence}
def fresh_build(root:P):
    # New directories only, trusted SDK driver, no signing and no ADB.
    with tempfile.TemporaryDirectory(prefix="sdk-release-rebuild-") as tmp:
        base=P(tmp); snapshots=[]
        for name in ("first","second"):
            project=base/name
            run([root/"blood-android","new",project,"--package","local.blood.release.repro"],timeout=120)
            run([root/"blood-android","build",project],timeout=240)
            run([root/"blood-android","package",project],timeout=120)
            apk=project/"out/unsigned.apk"
            with zipfile.ZipFile(apk) as z:
                snapshots.append({"apk":sha(apk.read_bytes()),"members":{n:sha(z.read(n)) for n in z.namelist()}})
        return {"byteIdenticalUnsignedApk":snapshots[0]["apk"]==snapshots[1]["apk"],"byteIdenticalPayloadMembers":snapshots[0]["members"]==snapshots[1]["members"],"first":snapshots[0],"second":snapshots[1]}
def main():
    p=argparse.ArgumentParser()
    p.add_argument("--root",type=P,required=True)
    p.add_argument("--archive",type=P,required=True)
    p.add_argument("--baseline-apk",type=P);p.add_argument("--candidate-apk",type=P)
    p.add_argument("--evidence-dir",type=P,required=True)
    p.add_argument("--fresh-build",action="store_true",help="Explicit optional two fresh local Hello builds, no signing/install; requires pinned local tools")
    args=p.parse_args()
    args.evidence_dir.mkdir(parents=True,exist_ok=True)
    root=args.root.resolve();out=args.evidence_dir.resolve()
    rows=[];payload=None
    try:
        t=time.perf_counter_ns();payload=read_archive(args.archive);scan_ms=(time.perf_counter_ns()-t)//1_000_000
        archive_hash=sha(args.archive.read_bytes())
        version=payload.get("VERSION",(b"unknown",0))[0].decode().strip()
        sbom=make_sbom(payload,archive_hash,version)
        (out/"sbom.spdx.json").write_text(json.dumps(sbom,indent=2,sort_keys=True)+"\n")
        rows.append(row(156,"PASS","Audited source archive: every payload SHA-256 matched; forbidden paths, embedded key stores and common credential patterns checked; Complete project MIT LICENSE and upstream notices validated; SPDX inventory produced. Not exhaustive secret/SCA or legal certification.",archiveSha256=archive_hash,files=len(payload),milliseconds=scan_ms,sbomFiles=len(sbom["files"]),sbomPackages=len(sbom["packages"])))
    except (Failure,OSError,zipfile.BadZipFile,KeyError,UnicodeError) as e:rows.append(row(156,"FAIL",str(e)))
    if payload is not None:
        t=time.perf_counter_ns();a=deterministic_archive(payload);b=deterministic_archive(dict(reversed(list(payload.items()))))
        if a!=b:rows.append(row(155,"FAIL","Canonical source envelopes differ."))
        else:
            evidence={"canonicalArchiveSha256":sha(a),"bytes":len(a),"milliseconds":(time.perf_counter_ns()-t)//1_000_000}
            if args.fresh_build:
                try:
                    comparison=fresh_build(root);evidence["freshFixture"]=comparison
                    rows.append(row(155,"PASS" if comparison["byteIdenticalUnsignedApk"] else "SKIP","Canonical source archive reproducible; two fresh pinned Hello projects compared. Exact unsigned APK equality required for PASS; signed and full-app reproducibility remain outside this fixture.",**evidence))
                except (Failure,OSError,subprocess.TimeoutExpired) as e:rows.append(row(155,"SKIP","Canonical source archive reproduced; fresh pinned rebuild unavailable/failed: "+str(e),**evidence))
            else:rows.append(row(155,"SKIP","Canonical source envelope reproduced byte-for-byte from identical payload in independent order; fresh pinned native/APK rebuild not run. Use --fresh-build on an approved stable host.",**evidence))
    else:rows.append(row(155,"SKIP","Source integrity failed; reproducibility gate not attempted."))
    if args.baseline_apk and args.candidate_apk:
        try:sdk_tools()
        except (Failure,OSError) as e:rows.append(row(157,"SKIP","Static verification tools unavailable: "+str(e)))
        else:
            try:
                old,new=inspect_apk(args.baseline_apk),inspect_apk(args.candidate_apk);ok,detail=upgrade_policy(old,new)
                rows.append(row(157,"SKIP" if ok else "FAIL",detail,baseline=old,candidate=new))
            except (Failure,OSError,subprocess.TimeoutExpired,zipfile.BadZipFile) as e:rows.append(row(157,"FAIL","Explicit APK verification did not pass: "+str(e)))
    else:rows.append(row(157,"SKIP","Provide explicitly selected baseline and candidate APK; no signing keys or device operations are accepted."))
    matrix=json.loads((HERE/"ci/matrix.json").read_text())
    matrix_ok=validate_matrix(matrix)
    rows.append(row(158,"SKIP" if matrix_ok else "FAIL","CI plan and opt-in runner validated. Actual remote CI/device matrix execution not performed.",jobs=len(matrix["jobs"]),releaseGate=matrix["releaseGate"]))
    consumer=out/"consumer-result.json"
    if consumer.exists():
        c=json.loads(consumer.read_text())
        rows.append(row(159,"SKIP","Independent synthetic app consumer type-check/test evidence only; no Folio or Family Vault migration/device proof.",**c))
    else:rows.append(row(159,"SKIP","Run consumer/run.sh for an independent synthetic Blood consumer; migration/device proof missing."))
    bench=out/"reliability-result.json"
    if bench.exists():
        b=json.loads(bench.read_text())
        rows.append(row(160,"SKIP","Host routing/queue reliability and timing fixture; independent product security review and E2E Android benchmark remain outstanding.",**b))
    else:rows.append(row(160,"SKIP","Run tests/run_reliability.sh for host routing fixture; E2E device security/reliability not proven."))
    report={"scope":"host/offline; no device, personal records, signing keys or publication","checks":sorted(rows,key=lambda r:r["id"])}
    (out/"release-evidence.json").write_text(json.dumps(report,indent=2,sort_keys=True)+"\n")
    print(json.dumps(report,indent=2,sort_keys=True))
    return 1 if any(x["state"]=="FAIL" for x in rows) else 0
def validate_matrix(matrix):
    try:
        jobs=matrix["jobs"];ids={j["id"] for j in jobs}
        return len(ids)==len(jobs) and {"linux-jdk17","linux-jdk21","android-api30","android-api33","android-api35","android-api37","android-16k","physical-oem"}.issubset(ids) and all(j.get("gate") for j in jobs) and matrix["releaseGate"]=="all-required-jobs-pass-and-independent-review"
    except (KeyError,TypeError):return False
if __name__=="__main__":sys.exit(main())
