#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
MODE=${1:-host}
cd "$ROOT"
case "$MODE" in
 host)
  ./host/test.sh
  bash core/tests/run.sh
  TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT HUP INT TERM
  java -m jdk.compiler/com.sun.tools.javac.Main -d "$TMP" media/java/dev/blood/android/media/MediaPolicy.java media/tests/MediaPolicyTest.java media/java/dev/blood/android/media/AudioPlaybackPolicy.java media/tests/AudioPlaybackPolicyTest.java data/java/DataLimits.java data/tests/DataLimitsTest.java diagnostic/src/MatrixLedger.java diagnostic/tests/MatrixLedgerTest.java
  java -cp "$TMP" MediaPolicyTest
  java -cp "$TMP" AudioPlaybackPolicyTest
  java -cp "$TMP" MatrixLedgerTest
  java -cp "$TMP" dev.blood.android.data.DataLimitsTest
  PYTHONDONTWRITEBYTECODE=1 ./testing/blood-android-test selftest
  (cd toolchain && PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tests -p 'test*.py')
  ;;
 blood)
  : "${BLOOD:=blood}"
  "$BLOOD" --version
  export BLOOD_DAEMON=0 BLOOD_JOBS=1
  "$BLOOD" check
  "$BLOOD" test --engine vm
  ;;
 android)
  : "${ANDROID_HOME:?Set ANDROID_HOME to Android SDK35}"
  BT=${BUILD_TOOLS_DIR:-$ANDROID_HOME/build-tools/35.0.0}
  TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT HUP INT TERM
  mkdir -p "$TMP/classes" "$TMP/dex"
  set -- $(find host/src core/android/java media/java data/java -name '*.java' | sort)
  if command -v javac >/dev/null 2>&1; then
    javac -source 8 -target 8 -bootclasspath "$ANDROID_HOME/platforms/android-35/android.jar:$BT/core-lambda-stubs.jar" -d "$TMP/classes" "$@"
  else
    java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$ANDROID_HOME/platforms/android-35/android.jar:$BT/core-lambda-stubs.jar" -d "$TMP/classes" "$@"
  fi
  set -- $(find "$TMP/classes" -name '*.class' | sort)
  "$BT/d8" --lib "$ANDROID_HOME/platforms/android-35/android.jar" --min-api 30 --output "$TMP/dex" "$@"
  test -s "$TMP/dex/classes.dex"
  echo 'PASS: integrated core/media/data+host compiled SDK35 and D8 produced classes.dex (not installed/run).'
  ;;
 *) echo 'Usage: verify/run.sh host|blood|android' >&2; exit 2 ;;
esac
