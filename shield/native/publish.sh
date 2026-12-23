#!/bin/sh
set -eu
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK r27c}"
tools="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
case "$1" in
 android) cc="$tools/bin/aarch64-linux-android30-clang"; mkdir -p out; dest=out; set -- ;;
 host) cc=gcc; dest="${2:?absolute host output path required}"; cp "$tools/sysroot/usr/include/jni.h" "$dest/jni.h"; set -- -I"$dest" ;;
 *) exit 2 ;;
esac
"$cc" -std=c11 -Wall -Wextra -Werror "$@" \
    -O2 -shared -fPIC -fvisibility=hidden -fstack-protector-strong -D_FORTIFY_SOURCE=2 \
    -Wl,-z,relro,-z,now,-z,noexecstack,-z,max-page-size=16384,--no-undefined,-s \
    -Wl,-soname,libshield_publish.so publish.c -o "$dest/libshield_publish.so"
