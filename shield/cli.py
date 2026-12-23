"""Blood Android Shield local policy and fixture driver."""
import argparse, json, os, subprocess, sys, tempfile, time, zipfile
from pathlib import Path
from artifact import APPS, R, build, verify, run, digest

DEPS=dict(core=[], privacy=['core'], crypto=['core'], keys=['crypto'], auth=['keys','privacy'],
          records=['crypto','privacy'], backup=['records','auth'], database=['records'],
          files=['privacy'], sharing=['files'], network=['core'], integrity=['core'],
          approval=['auth','integrity'], service=['network','approval'])
PROFILES={'essential':[], 'standard':['sharing'], 'advanced':['backup'],
          'high-assurance':['backup','service'], 'custom':[]}
DEMOS={'calculator':'essential','files':'standard','vault':'advanced','finance':'custom'}

def resolve(config):
    if type(config)!=dict or set(config)!={'version','profile','modules'} or type(config['version'])!=int or config['version']!=1:
        raise ValueError('expected version 1, profile and modules')
    p,m=config['profile'],config['modules']
    if type(p)!=str or p not in PROFILES or type(m)!=list or any(type(x)!=str or x not in DEPS for x in m) or len(set(m))!=len(m):
        raise ValueError('unsupported profile or modules')
    if p!='custom' and m: raise ValueError('explicit modules require custom')
    if p=='custom' and not m: raise ValueError('empty custom selection')
    graph={}
    def add(name):
        for dep in DEPS[name]: add(dep)
        graph[name]=DEPS[name]
    for name in ['core']+PROFILES[p]+m: add(name)
    perms=[permission for name,permission in [('network','INTERNET'),('auth','USE_BIOMETRIC')] if name in graph]
    demo=next((app for app,profile in DEMOS.items() if p==profile and (p!='custom' or m==['approval'])),None)
    if p=='custom' and set(m)=={'backup','sharing','approval'}: demo='dashboard'
    if p=='custom' and set(m)=={'backup','sharing','approval','database'}: demo='autotest4'
    return dict(demo=demo,config=config,graph=graph,permissionsAdded=perms,device='NOT_RUN',
        status='PARTIAL' if demo or 'service' in graph else 'NOT_IMPLEMENTED',
        exclusions=['local service fixture only. Requires owned authorization service'] if 'service' in graph else ['device tests outstanding'])

def configuration(p,mods=()):
    return dict(version=1,profile=p,modules=list(mods))
def unique(pairs):
    if len(pairs)!=len(dict(pairs)): raise ValueError('duplicate field')
    return dict(pairs)
def read(path):
    if path.stat().st_size>16384: raise ValueError('policy too large')
    return resolve(json.loads(path.read_text(),object_pairs_hook=unique))
def emit(value):
    print(json.dumps(value,sort_keys=True,indent=2))
def tests():
    def call(*args,**kw): subprocess.run(args,check=True,**kw)
    call(sys.executable,'-B',R/'tests.py')
    call(sys.executable,'-B',R/'service/test_service.py')
    call(sys.executable,'-B',R/'assessment/test_audit.py')
    call('sh',R/'vault/test/run.sh')
    call('sh',R/'network/test/run.sh')
    call('sh',R/'native/host.sh')
    with tempfile.TemporaryDirectory() as tmp:
        call('javac','-d',tmp,R/'android/vault/Operation.java',R/'android/tests/OperationTest.java')
        call('java','-cp',tmp,'local.shield.OperationTest')
        call('javac','-d',tmp,R/'android/finance/Challenge.java',R/'android/tests/ChallengeTest.java')
        call('java','-cp',tmp,'local.shield.ChallengeTest')
        call('javac','-d',tmp,R/'android/files/Lease.java',R/'android/tests/LeaseTest.java')
        call('java','-cp',tmp,'local.shield.LeaseTest')
    call(os.getenv('BLOOD','blood'),'test','--engine','vm',cwd=R/'native',env=dict(os.environ,BLOOD_DAEMON='0'))
def main():
    parser=argparse.ArgumentParser(prog='blood-android shield')
    sub=parser.add_subparsers(dest='cmd',required=True)
    for cmd in ['init','configure','modules','check','report','build','verify','test','benchmark']:
        a=sub.add_parser(cmd)
        if cmd in ['init','configure','modules','check','report']: a.add_argument('policy',type=Path)
        if cmd in ['init','configure']:
            a.add_argument('--profile',choices=PROFILES,default='essential')
            a.add_argument('--modules',nargs='*',default=[])
        if cmd in ['build','verify']:
            a.add_argument('app',choices=APPS)
            a.add_argument('path',type=Path)
        if cmd=='build': a.add_argument('--policy',type=Path)
        if cmd=='verify':
            a.add_argument('signer')
            a.add_argument('sha256')
        if cmd=='report': a.add_argument('--markdown',action='store_true')
    a=parser.parse_args()
    if a.cmd in ['init','configure']:
        c=configuration(a.profile,a.modules)
        result=resolve(c)
        if a.cmd=='configure':
            read(a.policy)
            if a.policy.is_symlink(): raise ValueError('policy symlink')
            with tempfile.NamedTemporaryFile(mode='w',dir=a.policy.parent,delete=False) as f:
                json.dump(c,f,indent=2)
            os.replace(f.name,a.policy)
        else:
            with a.policy.open('x') as f: json.dump(c,f,indent=2)
        emit(result)
    elif a.cmd in ['modules','check','report']:
        r=read(a.policy)
        if a.cmd=='check' and not r['demo']: raise ValueError('planning only, no matching reference integration')
        if a.cmd=='report' and a.markdown:
            print('# Shield policy',r['config']['profile'])
            for k,v in r.items(): print('-',k,json.dumps(v))
        else: emit(r)
    elif a.cmd=='build':
        policy=read(a.policy or R/'profiles'/(a.app+'.json'))
        if policy['demo']!=a.app: raise ValueError('policy does not match this reference app')
        if (a.path/(a.app+'.apk')).exists(): raise ValueError('output exists')
        emit(build(a.app,a.path))
    elif a.cmd=='verify':
        r=verify(a.app,a.path,a.signer)
        if r['sha256']!=a.sha256: raise ValueError('candidate digest mismatch')
        emit(r)
    elif a.cmd=='benchmark':
        subprocess.run([sys.executable,'-B',R/'measure.py'],check=True)
        subprocess.run(['sh',R/'vault/test/run.sh'],check=True)
    else: tests()
if __name__=='__main__':
    try: main()
    except (ValueError,OSError,KeyError,subprocess.CalledProcessError,zipfile.BadZipFile,RecursionError) as e:
        print('Shield rejected:',e,file=sys.stderr)
        sys.exit(1)
