#!/usr/bin/env python3
"""Narrow Blood 0.0.19 generated LLVM declaration workaround; compiler unchanged.
Only insert canonical LLVM integer funnel-shift intrinsic declarations, when
a call references the exact name and no declaration or definition exists.
Every modified module is a temporary copy; preserve the original.
"""
import os, pathlib, re, subprocess, sys, tempfile
clang=pathlib.Path(os.environ["ANDROID_NDK_HOME"])/"toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
args=sys.argv[1:]
temporary=[]
try:
    for i,arg in enumerate(args):
        if not arg.endswith(".ll") or not pathlib.Path(arg).is_file(): continue
        path=pathlib.Path(arg)
        ir=path.read_text()
        additions=[]
        for op in ("fshl","fshr"):
            for width in (32,64):
                symbol=f"llvm.{op}.i{width}"
                if not re.search(r"\bcall\b[^\n]*@"+re.escape(symbol)+r"\(",ir): continue
                if re.search(r"(?m)^\s*(declare|define)\b[^\n]*@"+re.escape(symbol)+r"\(",ir): continue
                t=f"i{width}"
                additions.append(f"declare {t} @{symbol}({t}, {t}, {t})")
        if additions:
            with tempfile.NamedTemporaryFile(prefix=path.stem+".repair-",suffix=".ll",dir=path.parent,delete=False,mode="w") as f:
                f.write(ir+"\n"+"\n".join(additions)+"\n")
                temporary.append(f.name)
            args[i]=f.name
            log=pathlib.Path(__file__).resolve().parent/"intrinsic-repair.log"
            with log.open("a") as out: out.write(path.name+": "+"; ".join(additions)+"\n")
    sys.exit(subprocess.call([str(clang),*args]))
finally:
    for p in temporary:
        try: os.unlink(p)
        except FileNotFoundError: pass
