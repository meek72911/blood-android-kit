#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../.." && pwd)
SOURCE="$ROOT/diagnostic/src"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$T" "$SOURCE/RequestGate.java" "$SOURCE/Route.java" "$SOURCE/TransferBudget.java" "$SOURCE/ResponseQueue.java" "$SOURCE/CoreContract.java" "$SOURCE/RequestFence.java" "$SOURCE/ScopedHandles.java" "$SOURCE/StreamBudget.java" "$SOURCE/SessionWindow.java" "$SOURCE/CommitToken.java" "$SOURCE/CoreMailbox.java" "$HERE/../patch/MediaPolicy.java" "$HERE/../patch/RedactionReason.java" "$HERE/GuardChecks.java"
java -cp "$T" local.family.vault.nativebridge.GuardChecks
