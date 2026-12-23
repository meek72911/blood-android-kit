"""Linux host-only benchmark. First iteration includes class/provider initialization."""
import os, json, resource, subprocess, tempfile, sqlite3, re, time
from pathlib import Path
from statistics import median
from artifact import R

with tempfile.TemporaryDirectory() as tmp:
    d=Path(tmp)
    subprocess.run([os.getenv('BLOOD','blood'),'build','shield_policy','--emit','cdylib','-o',d/'libshield.so'],
                   cwd=R/'native',check=True,env=dict(os.environ,BLOOD_DAEMON='0'),stdout=subprocess.DEVNULL)
    subprocess.run(['javac','-d',d,R/'native/Policy.java',R/'native/Measure.java',R/'vault/src/Vault.java'],check=True)
    report={}
    start=time.perf_counter()
    with (d/'metrics').open('w') as f:
        p=subprocess.Popen(['java','-Xmx128m',f'-Djava.library.path={d}','-cp',d,'local.shield.Measure'],stdout=f)
        _,code,usage=os.wait4(p.pid,0)
        p.returncode=os.waitstatus_to_exitcode(code)
        if p.returncode: raise RuntimeError('benchmark failed')
    report['jvm']={'wall_s':time.perf_counter()-start,'peak_rss_KiB':usage.ru_maxrss,
                   'user_cpu_s':usage.ru_utime,'system_cpu_s':usage.ru_stime}
    rows=[list(map(int,line.split())) for line in (d/'metrics').read_text().splitlines()]
    if len(rows)!=6: raise RuntimeError('missing measurement')
    for n,label in enumerate(['host_jni_100000_calls_ns','seal_1MiB_ns','open_and_compare_1MiB_ns']):
        warm=[r[n] for r in rows[1:]]
        report[label]={'first':rows[0][n],'warm':warm,'warm_median':median(warm)}
    sql=dict(re.findall(r'static final String (\w+) = "(.*)";',(R/'vault/database/EncryptedRows.java').read_text()))
    db=sqlite3.connect(d/'test.db')
    db.execute(sql['CREATE'])
    db.execute(sql['CAP'])
    blob=bytes(4096)
    times=[]
    for i in range(21):
        slot=f'{i:032x}'
        start=time.perf_counter_ns()
        with db: db.execute(sql['ADD'],(slot,blob))
        if db.execute(sql['GET'],(slot,)).fetchone()!=(blob,): raise RuntimeError()
        times.append(time.perf_counter_ns()-start)
    db.close()
    report['sqlite_4KiB_opaque_insert_commit_select_ns']={'first':times[0],'warm':times[1:],'warm_median':median(times[1:])}
    print(json.dumps(report,indent=2))
