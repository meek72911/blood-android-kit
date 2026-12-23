#!/usr/bin/env python3
"""Check every archived file against manifest, reject credentials/stores and traversal."""
import hashlib, pathlib, sys, zipfile, re
archive=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(archive) as z:
    bad=z.testzip()
    if bad: raise SystemExit('CRC failure: '+bad)
    files=[n for n in z.namelist() if not n.endswith('/')]
    if len(files)!=len(set(files)): raise SystemExit('Duplicate names')
    forbidden=re.compile(r'(^|/)(?:\.signing|\.blood|\.git|__pycache__|node_modules|build-cache)(?:/|$)|\.(?:p12|jks|keystore|pem|key|class|apk|idsig)$',re.I)
    for n in files:
        p=pathlib.PurePosixPath(n)
        if p.is_absolute() or '..' in p.parts or '\\' in n or forbidden.search(n): raise SystemExit('Unsafe archive member: '+n)
    manifest=z.read('SHA256SUMS').decode('utf-8').splitlines()
    expected={}
    for line in manifest:
        digest,name=line.split('  ',1)
        if name in expected or not re.fullmatch('[a-f0-9]{64}',digest):raise SystemExit('Invalid manifest')
        expected[name]=digest
    if set(expected)!=set(files)-{'SHA256SUMS'}:raise SystemExit('Manifest coverage mismatch')
    for name,digest in expected.items():
        if hashlib.sha256(z.read(name)).hexdigest()!=digest:raise SystemExit('Hash mismatch: '+name)
    assert not any(n.endswith('examples/java/DeviceKey.java') for n in files)
    print(f'PASS: {len(expected)} hashed payload files; integrity, paths and no signing/build artifacts validated')
print('Archive SHA-256:',hashlib.sha256(archive.read_bytes()).hexdigest())
