#!/bin/sh
set -eu
cd "$(dirname "$0")"
d=$(mktemp -d)
sh native/publish.sh host "$d"
trap 'rm -rf "$d"' EXIT
(cd native && BLOOD_DAEMON=0 "${BLOOD:-blood}" build shield_policy --emit cdylib -o "$d/libshield.so")
javac -d "$d" native/Policy.java vault/src/*.java android/vault/Operation.java android/files/Lease.java android/finance/Challenge.java android/dashboard/AutoChecks.java android/dashboard/TestReport.java android/tests/*.java
for name in ReportTest OperationTest LeaseTest ChallengeTest AutoChecksTest StorageReportTest; do
    java -Xmx64m -Djava.library.path="$d" -cp "$d" local.shield.$name
done
python3 -B tests.py
python3 -B assessment/test_audit.py
