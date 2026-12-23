#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -source 8 -target 8 -d "$work" src/*.java test/NetworkTest.java
java -cp "$work" local.shield.NetworkTest
javac -cp "$work" -d "$work" test/Loopback.java
python3 test/loopback.py "$work"
if [ -n "${ANDROID_JAR:-}" ]; then
    javac -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -d "$work" src/*.java
    echo 'PASS network Android API compilation'
else
    echo 'NOT_RUN Android network compilation (set ANDROID_JAR)'
fi
