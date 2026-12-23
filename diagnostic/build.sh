#!/bin/bash
set -euo pipefail
P="$(cd "$(dirname "$0")" && pwd)"
: "${ANDROID_HOME:?}"; : "${BUILD_TOOLS_DIR:?}"
BT=$BUILD_TOOLS_DIR; JAR=$ANDROID_HOME/platforms/android-35/android.jar
NATIVE=false; if [ -f "$P/out/libsdkdiagnostic.so" ]; then NATIVE=true; fi
printf 'package local.blood.sdk.diagnostic; final class BuildInfo { static final boolean NATIVE_INCLUDED=%s; }\n' "$NATIVE" > "$P/src/BuildInfo.java"
mkdir -p "$P/out/classes"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$JAR:$BT/core-lambda-stubs.jar" -d "$P/out/classes" "$P/src/"*.java > "$P/out/compile-final.log" 2>&1
"$BT/d8" --lib "$JAR" --min-api 30 --output "$P/out" $(find "$P/out/classes" -name '*.class') > "$P/out/d8-final.log" 2>&1
"$BT/aapt2" link -I "$JAR" --manifest "$P/AndroidManifest.xml" -o "$P/out/raw.apk"
python3 - "$P" <<'PY'
import sys, zipfile
from pathlib import Path
p=Path(sys.argv[1])/'out'
with zipfile.ZipFile(p/'raw.apk','a') as z:
    z.write(p/'classes.dex','classes.dex',compress_type=zipfile.ZIP_STORED)
    if (p/'libsdkdiagnostic.so').exists():z.write(p/'libsdkdiagnostic.so','lib/arm64-v8a/libsdkdiagnostic.so',compress_type=zipfile.ZIP_STORED)
    if (p/'libblooduiaccept.so').exists():z.write(p/'libblooduiaccept.so','lib/arm64-v8a/libblooduiaccept.so',compress_type=zipfile.ZIP_STORED)
PY
"$BT/zipalign" -P 16 -f 4 "$P/out/raw.apk" "$P/out/aligned.apk"
"$BT/zipalign" -c -P 16 4 "$P/out/aligned.apk" > "$P/out/alignment.log"
echo "Unsigned APK prepared: $P/out/aligned.apk"
echo "Sign explicitly with your own local test key stored outside the repository."
