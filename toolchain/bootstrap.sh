#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
: "${BLOOD:=blood}"
version=$("$BLOOD" --version)
printf "%s\n" "$version"
case "$version" in "blood 0.0.19 (#5e13f0cd"*) ;; *) echo "Pinned Blood v0.0.19 (#5e13f0cd) required" >&2; exit 1;; esac
mkdir -p "$ROOT/bin"
cd "$ROOT/cli"
BLOOD_DAEMON=0 BLOOD_JOBS=1 "$BLOOD" test
BLOOD_DAEMON=0 BLOOD_JOBS=1 "$BLOOD" check
BLOOD_DAEMON=0 BLOOD_JOBS=1 "$BLOOD" lint
BLOOD_DAEMON=0 BLOOD_JOBS=1 "$BLOOD" build blood_android_cli.main -o "$ROOT/bin/blood-android"
