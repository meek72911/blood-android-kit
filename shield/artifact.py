"""Private test build. Compare exact binary manifest to independently rebuilt policy."""
import hashlib, os, secrets, shutil, subprocess, tempfile, time, zipfile
from pathlib import Path
R=Path(__file__).resolve().parent
APPS={"autotest4":("Dashboard",["USE_BIOMETRIC"]),"dashboard":("Dashboard",["USE_BIOMETRIC"]),"files":("Files",[]),"finance":("Finance",["USE_BIOMETRIC"]),"calculator": ("Calculator", []), "vault": ("Vault", ["USE_BIOMETRIC"])}
def run(*args,**kw):
    return subprocess.check_output(list(map(str,args)), text=True,**kw).strip()
def digest(data):
    return hashlib.sha256(data).hexdigest()
def sdk():
    home=Path(os.environ['ANDROID_HOME'])
    return Path(os.getenv("BUILD_TOOLS_DIR",home/"build-tools/35.0.0")), home/"platforms/android-35/android.jar"
def manifest(app,d):
    title,permissions=APPS[app]
    uses=''.join(f'<uses-permission android:name="android.permission.{p}"/>' for p in permissions)
    query='<queries><intent><action android:name="android.intent.action.SEND"/><data android:mimeType="text/plain"/></intent></queries>' if app in ('files','dashboard','autotest4') else ''
    provider='<provider android:name="local.shield.FixtureProvider" android:authorities="local.shield.files.fixture" android:exported="false" android:grantUriPermissions="true"/>' if app in ('files','dashboard','autotest4') else ''
    if app in ('dashboard','autotest4'):
        provider=provider.replace('local.shield.files.fixture',f'local.shield.{app}.fixture')
        for name in ['Vault','Files','Calculator','Finance']:
            provider+=f'<activity android:name="local.shield.{name}Activity" android:exported="false" android:excludeFromRecents="true"/>'
    version=4 if app=='autotest4' else 2
    label='Shield Auto Test 4' if app=='autotest4' else 'Shield '+title
    xml=f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="local.shield.{app}" android:versionCode="{version}" android:versionName="{version}.0-test">
    <uses-sdk android:minSdkVersion="30" android:targetSdkVersion="35"/>{uses}{query}
    <application android:label="{label}" android:allowBackup="false" android:debuggable="false" android:usesCleartextTraffic="false" android:theme="@android:style/Theme.Material.Light.NoActionBar">
    <activity android:name="local.shield.{title}Activity" android:exported="true" android:excludeFromRecents="true">
    <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity>
    {provider}</application></manifest>"""
    (d/'AndroidManifest.xml').write_text(xml)
    bt,jar=sdk()
    run(bt/'aapt2','link','-I',jar,'--manifest',d/'AndroidManifest.xml','-o',d/'base.apk')
    return d/'base.apk'
def verify(app,apk,signer):
    bt,_=sdk()
    run(bt/'zipalign','-c','-P','16','4',apk)
    cert=run(bt/'apksigner','verify','--verbose','--print-certs',apk)
    lines=[s.split(': ')[-1] for s in cert.splitlines() if s.startswith('Signer #') and 'certificate SHA-256 digest:' in s]
    if lines!=[signer] or 'Number of signers: 1' not in cert.splitlines() or 'Verified using v3 scheme (APK Signature Scheme v3): true' not in cert:
        raise ValueError('unexpected signer or signature scheme')
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as z, zipfile.ZipFile(manifest(app,Path(tmp))) as ref:
        if z.read('AndroidManifest.xml')!=ref.read('AndroidManifest.xml'):
            raise ValueError('binary manifest differs from policy')
        lib='lib/arm64-v8a/libshield.so'
        extra=set()
        if app in ('vault','dashboard','autotest4'):
            pub='lib/arm64-v8a/libshield_publish.so'
            extra.add(pub)
            if z.read(pub)!=(R/'native/out/libshield_publish.so').read_bytes():
                raise ValueError('publication library mismatch')
        if len(set(z.namelist()))!=len(z.namelist()) or set(z.namelist())!={lib,'classes.dex','AndroidManifest.xml','resources.arsc'}|extra:
            raise ValueError('unexpected package contents')
        if z.read('resources.arsc')!=ref.read('resources.arsc') or z.read(lib)!=(R/'native/out/libshield.so').read_bytes():
            raise ValueError('resources or native build differ')
        dex=z.read('classes.dex')
        if not dex.startswith(b'dex\n') or (app=='calculator' and any(t in dex for t in [b'Vault;',b'Ljava/net/',b'Ljavax/crypto/'])):
            raise ValueError('unexpected DEX')
    return dict(versionCode=4 if app=="autotest4" else 2,app=app,package='local.shield.'+app,permissions=APPS[app][1],signer=signer,sha256=digest(apk.read_bytes()),bytes=apk.stat().st_size,device="NOT_RUN")
def build(app,out):
    bt,jar=sdk()
    start=time.monotonic()
    with tempfile.TemporaryDirectory() as tmp:
        d=Path(tmp)
        raw=manifest(app,d)
        folder={'autotest4':'dashboard','dashboard':'preview2'}.get(app,app)
        src=list((R/'android'/folder).glob('*.java'))+[R/'native/Policy.java']
        if app in ('dashboard','autotest4'):
            for child in ['vault','files','calculator','finance']:
                src+=list((R/'android'/child).glob('*.java'))
        if app in ('vault','dashboard'): src.append(R/'vault/src/Vault.java')
        if app=='autotest4': src+=list((R/'vault/src').glob('*.java'))
        classes=d/'classes'
        classes.mkdir()
        run('java','-m','jdk.compiler/com.sun.tools.javac.Main','-source','8','-target','8','-bootclasspath',f'{jar}:{bt}/core-lambda-stubs.jar','-d',classes,*sorted(src))
        run('java','-Xmx768m','-cp',bt/'lib/d8.jar','com.android.tools.r8.R8','--release','--lib',jar,
            '--pg-conf',R/'rules.pro','--min-api','30','--output',d,*sorted(classes.rglob('*.class')))
        with zipfile.ZipFile(raw,'a') as z:
            z.writestr(zipfile.ZipInfo('classes.dex'),(d/'classes.dex').read_bytes())
            z.writestr(zipfile.ZipInfo('lib/arm64-v8a/libshield.so'),(R/'native/out/libshield.so').read_bytes())
            if app in ('vault','dashboard','autotest4'):
                z.writestr(zipfile.ZipInfo('lib/arm64-v8a/libshield_publish.so'),(R/'native/out/libshield_publish.so').read_bytes())
        run(bt/'zipalign','-P','16','4',raw,d/'aligned.apk')
        unsigned=digest((d/'aligned.apk').read_bytes())
        env=dict(os.environ,SHIELD_TMP=secrets.token_hex(24))
        key=d/'test.p12'
        run('keytool','-genkeypair','-keystore',key,'-storepass:env','SHIELD_TMP','-alias','fixture','-keyalg','RSA','-keysize',3072,'-validity',90,'-dname','CN=Disposable Shield Test',env=env)
        signer=digest(subprocess.check_output(['keytool','-exportcert','-keystore',key,'-storepass:env','SHIELD_TMP','-alias','fixture'],env=env))
        apk=d/'candidate.apk'
        run(bt/'apksigner','sign','--ks',key,'--ks-pass','env:SHIELD_TMP','--v1-signing-enabled','false','--v2-signing-enabled','true','--v4-signing-enabled','false','--out',apk,d/'aligned.apk',env=env)
        result=verify(app,apk,signer)
        result['dex_sha256']=digest((d/'classes.dex').read_bytes())
        result['unsigned_sha256']=unsigned
        result['tool']='R8 release without obfuscation'
        if app in ('vault','dashboard','autotest4'):
            src.extend([R/'native/publish.c',R/'native/publish.sh'])
            result['publish_sha256']=digest((R/'native/out/libshield_publish.so').read_bytes())
        result['sources']={str(p.relative_to(R)):digest(p.read_bytes()) for p in sorted(src+[R/'rules.pro',R/'artifact.py'])}
        result['seconds']=round(time.monotonic()-start,3)
        out.mkdir(parents=True,exist_ok=True)
        with (out/(app+'.apk')).open('xb') as target: target.write(apk.read_bytes())
        return result
