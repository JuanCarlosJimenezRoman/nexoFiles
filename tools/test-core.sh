#!/usr/bin/env bash
# Tests the disk engine without the Android SDK.
set -euo pipefail
export LC_ALL=C.UTF-8 # File names with accents need it.
cd "$(dirname "$0")/.."
bash tools/fetch-libs.sh
libs=build/test-libs
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
if command -v javac >/dev/null; then
  compiler=(javac)
else
  compiler=(java -m jdk.compiler/com.sun.tools.javac.Main)
fi
"${compiler[@]}" -encoding UTF-8 -source 17 -target 17 -cp "$libs/*" -d "$out" app/src/main/java/com/nexofiles/app/core/*.java tools/FileEngineSmokeTest.java
java -cp "$out:$libs/*" FileEngineSmokeTest
