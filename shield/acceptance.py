"""Run the CLI against fresh local builds with trusted sibling JSON receipts."""
from pathlib import Path
import json, subprocess, sys, tempfile
root=Path(__file__).resolve().parent
out=Path(sys.argv[1]).resolve()
def check(label,ok,*args):
    r=subprocess.run([root.parent/'blood-android','shield',*args],capture_output=True,text=True)
    if r.returncode!=(0 if ok else 1):
        raise RuntimeError((label,r.returncode,r.stderr))
    print('PASS',label,'accepted' if ok else 'rejected',flush=True)
with tempfile.TemporaryDirectory() as d:
    p=Path(d)/'fixture.json'
    check('init',True,'init',p)
    check('existing file',False,'init',p)
    check('configure',True,'configure',p,'--profile','advanced')
    check('modules',True,'modules',p)
    check('report',True,'report',p,'--markdown')
    check('unsupported service',False,'check',root/'profiles/service.json')
    check('inconsistent build',False,'build','calculator',d,'--policy',p)
    for app in ('calculator','files','finance','dashboard','autotest4','vault'):
        check(app+' policy',True,'check',root/'profiles'/(app+'.json'))
        rec=json.loads((out/(app+'.json')).read_text())
        apk=out/(app+'.apk')
        cert,sha=rec['signer'],rec['sha256']
        check(app,True,'verify',app,apk,cert,sha)
    check('wrong signer',False,'verify','vault',apk,'0'*64,sha)
    check('wrong manifest',False,'verify','calculator',apk,cert,sha)
    check('wrong digest',False,'verify','vault',apk,cert,'0'*64)
    damaged=Path(d)/'altered.apk'
    blob=bytearray(apk.read_bytes())
    blob[1000]^=1
    damaged.write_bytes(blob)
    check('altered APK',False,'verify','vault',damaged,cert,sha)
