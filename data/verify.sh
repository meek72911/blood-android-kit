#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_JAR:?set ANDROID_JAR to platforms/android-35/android.jar}"
mkdir -p .verify/android .verify/host
JAVAC=(java -m jdk.compiler/com.sun.tools.javac.Main)
"${JAVAC[@]}" -source 11 -target 11 -cp "$ANDROID_JAR" -d .verify/android java/*.java
echo "Android adapter compilation: PASS SDK35"
"${JAVAC[@]}" -source 11 -target 11 -d .verify/host java/DataLimits.java tests/DataLimitsTest.java
java -cp .verify/host dev.blood.android.data.DataLimitsTest
