#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
javac -d "$TMP" app/src/main/java/br/com/sef100/diagnostic/{Program,LineFramer,Readings,UsbStartup}.java tests/TestCore.java tests/TestReadings.java tests/TestUsbStartup.java
java -ea -cp "$TMP" TestCore

java -ea -cp "$TMP" TestReadings

java -ea -cp "$TMP" TestUsbStartup
