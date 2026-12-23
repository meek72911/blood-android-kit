#!/bin/bash
set -euo pipefail
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
sdk=$(realpath "${1:?Usage: run_reliability.sh SDK_ROOT EVIDENCE_DIR}")
evidence=$(realpath -m "${2:?Evidence directory}")
mkdir -p "$evidence"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
base="$sdk/host/src/dev/blood/android/integration"
java -m jdk.compiler/com.sun.tools.javac.Main -d "$tmp" "$base"/{RequestGate,ResponseQueue,Route,TransferBudget}.java "$here/ReliabilityBench.java"
java -cp "$tmp" local.blood.sdk.release.ReliabilityBench | tee "$evidence/reliability-result.json"
