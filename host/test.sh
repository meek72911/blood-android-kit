#!/bin/sh
set -eu
cd "$(dirname "$0")"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT HUP INT TERM
java -m jdk.compiler/com.sun.tools.javac.Main -d "$TMP" src/dev/blood/android/integration/Route.java src/dev/blood/android/integration/ResponseQueue.java src/dev/blood/android/integration/RequestGate.java src/dev/blood/android/integration/TransferBudget.java src/dev/blood/android/integration/RedactionReason.java tests/RedactionReasonTest.java tests/dev/blood/android/integration/RouteChecks.java
java -cp "$TMP" dev.blood.android.integration.RouteChecks

java -cp "$TMP" RedactionReasonTest
