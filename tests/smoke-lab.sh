#!/usr/bin/env bash
set -euo pipefail
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell svc wifi disable
adb shell svc data disable
adb shell am start -W -n br.com.sef100.lab/br.com.sef100.diagnostic.LabActivity
for i in $(seq 1 20); do
  adb shell uiautomator dump /sdcard/lab-ui.xml >/dev/null || true
  if adb shell cat /sdcard/lab-ui.xml | grep -q 'Interface pronta'; then
    echo 'WebView e ponte JavaScript inicializadas sem internet.'
    exit 0
  fi
  sleep 1
done
adb shell cat /sdcard/lab-ui.xml || true
adb logcat -d -t 200 || true
echo 'Falha: não houve confirmação de inicialização da interface.'
exit 1
