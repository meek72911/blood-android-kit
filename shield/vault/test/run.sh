#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
sh ../native/publish.sh host "$work"
export LD_LIBRARY_PATH="$work${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
javac -source 8 -target 8 -d "$work" src/*.java test/VaultTest.java test/RotationTest.java
java -Xmx128m -cp "$work" local.shield.VaultTest "$work/sample.bin"
java -Xmx128m -cp "$work" local.shield.RotationTest "$work"
python3 test/interop.py "$work/sample.bin"
python3 test/schema.py
if [ -n "${ANDROID_JAR:-}" ]; then
    javac -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -d "$work" src/*.java database/*.java
    echo 'PASS vault and encrypted rows Android API compilation'
else
    echo 'NOT_RUN Android adapter compilation (set ANDROID_JAR)'
fi
if [ -n "${TINK_JAR:-}" ]; then
    hash=$(sha256sum "$TINK_JAR" | cut -d' ' -f1)
    test "$hash" = 86ff5d879d4ac5e827ae3974c90fce1a25e7c2698538af833ed824efbfe4c06e || {
        echo 'FAIL unexpected Tink artifact'; exit 1
    }
    mkdir "$work/large"
    cp="$work:$TINK_JAR"
    javac -source 8 -target 8 -cp "$cp" -d "$work" stream/*.java test/StreamTest.java
    java -Xmx32m -cp "$cp" local.shield.StreamTest "$work/large"
    python3 test/faults.py "$work/large" "$cp"
    if [ -n "${ANDROID_JAR:-}" ]; then
        javac -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -cp "$cp" -d "$work" stream/*.java
        echo 'PASS Tink adapter Android API compilation'
    fi
else
    echo 'NOT_RUN optional streaming tests (set TINK_JAR)'
fi
