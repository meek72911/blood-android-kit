#!/bin/bash
set -euo pipefail
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
root=$(realpath "${1:?Usage: run.sh SDK_ROOT EVIDENCE_DIR}")
evidence=$(realpath -m "${2:?Evidence directory}")
blood=${BLOOD:-blood}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$evidence" "$work/consumer" "$work/host/blood"
for module in bridge core media data; do
  mkdir -p "$work/$module"
  cp "$root/$module/"*.blood "$work/$module/"
done
cp "$root/bridge/bridge.c" "$work/bridge/"
cp "$root/host/blood/"*.blood "$work/host/blood/"
cp "$here/"*.blood "$work/consumer/"
cat > "$work/workspace.blood" <<'EOF'
Workspace { members: ["bridge", "core", "media", "data", "host/blood", "consumer"] }
EOF
export BLOOD_JOBS=1 BLOOD_DAEMON=0
(cd "$work"; "$blood" check consumer; "$blood" test consumer --engine vm; "$blood" lint consumer) | tee "$evidence/consumer.log"
python3 - "$evidence" <<'PY'
import json,pathlib,re,sys
root=pathlib.Path(sys.argv[1]);log=(root/"consumer.log").read_text()
m=re.search(r"picked=(\d+) executed=(\d+) passed=(\d+) failed=(\d+) skipped=(\d+) refused=(\d+)",log)
assert m and int(m[3])==3 and int(m[4])==0 and int(m[6])==0
assert "ok: check" in log and "ok: 0 lint findings" in log
(root/"consumer-result.json").write_text(json.dumps({"syntheticBloodConsumerVmTests":3,"typecheck":True,"lintFindings":0,"runtimeAndroid":False,"independentModel":"synthetic catalog; no Folio/Vault migration"},indent=2)+"\n")
PY
