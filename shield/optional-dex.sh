#!/bin/sh
set -eu
cd "$(dirname "$0")"
: "${TINK_JAR:?Set TINK_JAR to reviewed Tink Android jar}"
: "${ANDROID_JAR:?Set ANDROID_JAR to Android 35 android.jar}"
: "${BUILD_TOOLS_DIR:?Set BUILD_TOOLS_DIR to Android build tools 35.0.0}"
test "$(sha256sum "$TINK_JAR" | cut -d' ' -f1)" = 86ff5d879d4ac5e827ae3974c90fce1a25e7c2698538af833ed824efbfe4c06e
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
mkdir "$d/classes" "$d/dex"
javac -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -cp "$TINK_JAR" -d "$d/classes" vault/src/*.java vault/database/*.java vault/stream/*.java network/src/*.java
"$BUILD_TOOLS_DIR/d8" --lib "$ANDROID_JAR" --min-api 30 --output "$d/dex" "$TINK_JAR" $(find "$d/classes" -name '*.class' | sort)
test -s "$d/dex/classes.dex"
for name in LargeVault BoundedHttps EncryptedRows VaultRotation; do
    grep -alq "Llocal/shield/$name;" "$d"/dex/classes*.dex
done
wc -c "$d"/dex/classes*.dex
echo 'PASS optional adapters and Tink DEX compilation. No install.'
