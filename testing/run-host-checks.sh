#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
"$HERE/blood-android-test" selftest
if [ "${BLOOD:-}" != "" ]; then
  (cd "$HERE/blood" && "$BLOOD" test --release && "$BLOOD" check && "$BLOOD" lint)
else
  echo "Blood timing checks not run: set BLOOD to an absolute Blood compiler path."
fi
