#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
javac -d "$TMP" app/src/main/java/br/com/sef100/diagnostic/{Program,LineFramer,Readings}.java tests/TestCore.java tests/TestReadings.java
java -ea -cp "$TMP" TestCore

java -ea -cp "$TMP" TestReadings
