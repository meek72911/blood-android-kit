#!/usr/bin/env python3
"""Local/external-CI matrix driver. Never installs SDKs, schedules remote jobs or touches a device."""
import argparse,json,os,pathlib,re,subprocess,sys
HERE=pathlib.Path(__file__).resolve().parent
def main():
    p=argparse.ArgumentParser()
    p.add_argument("--execute-host",action="store_true")
    p.add_argument("--sdk-root",type=pathlib.Path);p.add_argument("--archive",type=pathlib.Path);p.add_argument("--output",type=pathlib.Path)
    p.add_argument("--jdk17",type=pathlib.Path);p.add_argument("--jdk21",type=pathlib.Path)
    p.add_argument("--fresh-build",action="store_true")
    args=p.parse_args()
    matrix=json.loads((HERE/"matrix.json").read_text())
    if not args.execute_host:print(json.dumps(matrix,indent=2));return 0
    if not (args.sdk_root and args.archive and args.output):p.error("--execute-host requires --sdk-root --archive --output")
    out=args.output.resolve();out.mkdir(parents=True,exist_ok=True)
    results=[]
    for job in matrix["jobs"]:
        if job["id"] not in ("linux-jdk17","linux-jdk21"):
            results.append({"id":job["id"],"state":"SKIP","detail":"Dedicated approved Android device runner required; no automatic device connection."});continue
        major=17 if job["id"].endswith("17") else 21
        home=args.jdk17 if major==17 else args.jdk21
        if home is None or not (home/"bin/java").is_file():
            results.append({"id":job["id"],"state":"SKIP","detail":"Pinned JDK path not configured."});continue
        env=dict(os.environ,JAVA_HOME=str(home.resolve()),PATH=str(home.resolve()/"bin")+os.pathsep+os.environ.get("PATH",""),BLOOD_RELEASE_FRESH_BUILD="1" if args.fresh_build else "0")
        check=subprocess.run([str(home/"bin/java"),"-version"],text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        if check.returncode or not re.search(r'version "'+str(major)+r'[."]',check.stdout):
            results.append({"id":job["id"],"state":"FAIL","detail":"Configured JDK version does not match job."});continue
        evidence=out/job["id"];evidence.mkdir(exist_ok=True)
        with (evidence/"matrix-job.log").open("w") as log:
            proc=subprocess.run(["bash",str(HERE/"run_host_gate.sh"),"--execute-host",str(args.sdk_root.resolve()),str(args.archive.resolve()),str(evidence)],env=env,stdout=log,stderr=subprocess.STDOUT)
        results.append({"id":job["id"],"state":"PASS" if proc.returncode==0 else "FAIL","detail":"Host gate exit "+str(proc.returncode)+"; no device release certification."})
    final={"releaseGate":matrix["releaseGate"],"releaseReady":False,"jobs":results,"scope":"Local host jobs only; independently reviewed device jobs and license approval required."}
    (out/"matrix-result.json").write_text(json.dumps(final,indent=2)+"\n");print(json.dumps(final,indent=2))
    return 1 if any(r["state"]!="PASS" for r in results if r["id"].startswith("linux-jdk")) else 0
if __name__=="__main__":sys.exit(main())
