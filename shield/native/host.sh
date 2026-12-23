#!/bin/sh
set -eu
cd "$(dirname "$0")"
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
BLOOD_DAEMON=0 "${BLOOD:-blood}" build shield_policy --emit cdylib -o "$d/libshield.so"
javac -d "$d" Policy.java PolicyTest.java
java -Djava.library.path="$d" -cp "$d" local.shield.PolicyTest
