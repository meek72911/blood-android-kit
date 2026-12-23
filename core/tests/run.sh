#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
src=android/java/local/family/vault/nativebridge
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" "$src"/{CoreContract,RequestFence,ScopedHandles,StreamBudget,CoreMailbox}.java tests/CoreChecks.java
java -cp "$out" local.family.vault.nativebridge.CoreChecks
