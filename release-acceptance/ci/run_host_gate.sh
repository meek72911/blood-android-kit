#!/bin/bash
set -euo pipefail
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
lane=$(dirname "$here")
mode=${1:---plan}
if [[ "$mode" == --plan ]]; then cat "$here/matrix.json"; exit 0; fi
if [[ "$mode" != --execute-host ]]; then echo "Only --plan or explicit --execute-host; no device/CI service calls." >&2; exit 2; fi
root=$(realpath "${2:?SDK root}")
archive=$(realpath "${3:?source archive}")
out=$(realpath -m "${4:?evidence directory}")
: "${BLOOD:?Set pinned official Blood executable}"
: "${ANDROID_HOME:?Set trusted SDK35}"
: "${ANDROID_NDK_HOME:?Set pinned NDK r27c}"
mkdir -p "$out"
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export BLOOD_JOBS=1 BLOOD_DAEMON=0 PYTHONDONTWRITEBYTECODE=1
java -version 2>&1 | tee "$out/jdk.log"
"$root/blood-android" doctor | tee "$out/doctor.log"
"$root/blood-android" check-host | tee "$out/host.log"
"$root/blood-android" check-blood | tee "$out/blood.log"
"$root/blood-android" check-android | tee "$out/android-compile.log"
python3 -m unittest discover -s "$lane/tests" -p 'test_release.py' -v 2>&1 | tee "$out/release-tests.log"
bash "$lane/consumer/run.sh" "$root" "$out"
bash "$lane/tests/run_reliability.sh" "$root" "$out"
# Optional explicit fresh build comparison; no signing, ADB, publishing or device action.
extra=()
if [[ "${BLOOD_RELEASE_FRESH_BUILD:-0}" == 1 ]]; then extra+=(--fresh-build); fi
python3 "$lane/release_checks.py" --root "$root" --archive "$archive" --evidence-dir "$out" "${extra[@]}" | tee "$out/release-check-output.log"
echo "Host gates completed; CI/device matrix, signing upgrade data, security/reliability and release approval still require evidence."
