"""Linux-only fault injection in disposable JVM child processes."""
import hashlib
from pathlib import Path
import resource
import signal
import subprocess
import sys

base = Path(sys.argv[1])
command = ["java", "-Xmx32m", "-cp", sys.argv[2], "local.shield.StreamTest", str(base)]

def digest(file):
    with file.open("rb") as source:
        return hashlib.file_digest(source, "sha256").digest()

def snapshot():
    return {f: digest(base / f) for f in ("local", "portable", "copy")}

def cap():
    resource.setrlimit(resource.RLIMIT_FSIZE, (1048576, 1048576))
    signal.signal(signal.SIGXFSZ, signal.SIG_IGN)

before = snapshot()
subprocess.run(command + ["quota"], check=True, preexec_fn=cap, timeout=90)
if snapshot() != before or len(list(base.iterdir())) != 3:
    raise RuntimeError("unexpected quota residue")
process = subprocess.run(command + ["crash"], timeout=90)
stages = list(base.glob(".shield-large-*.part"))
if (process.returncode != 71 or (base / "failed").exists() or snapshot() != before
        or len(stages) != 1 or stages[0].stat().st_size < 1048576):
    raise RuntimeError("crash isolation failed")
print("PASS abrupt JVM halt during stage leaves original, backup and copy identical")
