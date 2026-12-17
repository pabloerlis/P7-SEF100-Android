#!/usr/bin/env bash
set -euo pipefail
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell svc wifi disable
adb shell svc data disable
adb shell am start -W -n br.com.sef100.lab/br.com.sef100.diagnostic.LabActivity
ready=0
for i in $(seq 1 20); do
  adb shell uiautomator dump /sdcard/lab-ui.xml >/dev/null || true
  adb shell cat /sdcard/lab-ui.xml > /tmp/lab-ui.xml || true
  if grep -q 'Interface pronta' /tmp/lab-ui.xml; then
    echo 'WebView e ponte JavaScript inicializadas sem internet.'
    ready=1
    break
  fi
  sleep 1
done
if [ "$ready" != 1 ]; then
  cat /tmp/lab-ui.xml || true
  adb logcat -d -t 200 || true
  echo 'Falha: não houve confirmação de inicialização da interface.'
  exit 1
fi
# Acionar o botão nativo (não a cópia HTML), sem depender de baud pré-configurado.
coords=$(python3 - <<'PY'
import xml.etree.ElementTree as ET
import re
tree=ET.parse('/tmp/lab-ui.xml')
buttons=[x for x in tree.iter('node') if x.attrib.get('text')=='Conectar USB' and x.attrib.get('class')=='android.widget.Button' and x.attrib.get('enabled')=='true']
assert buttons, 'Botão USB nativo ausente ou bloqueado'
bounds=list(map(int,re.findall(r'\d+',buttons[0].attrib['bounds'])))
print((bounds[0]+bounds[2])//2,(bounds[1]+bounds[3])//2)
PY
)
adb shell input tap $coords
for i in $(seq 1 10); do
  adb shell uiautomator dump /sdcard/lab-ui.xml >/dev/null || true
  adb shell cat /sdcard/lab-ui.xml > /tmp/lab-ui.xml || true
  if grep -q 'Dispositivos USB detectados pelo Android:' /tmp/lab-ui.xml || grep -q 'Escolha o Arduino USB' /tmp/lab-ui.xml; then
    echo 'Botão nativo inicia enumeração USB e mostra resultado sem depender do baud.'
    exit 0
  fi
  sleep 1
done
cat /tmp/lab-ui.xml || true
adb logcat -d -t 200 || true
echo 'Falha: botão USB não abriu seleção ou diagnóstico.'
exit 1
