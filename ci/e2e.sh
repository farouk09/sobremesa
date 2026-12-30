#!/bin/bash
# Télécharge les vrais modèles, joue un dîner enregistré à la place du micro, attend des résumés français.
P=app.sobremesa; mkdir -p shots; fail=0
shot(){ adb exec-out screencap -p > shots/$1.png; }
log(){ adb logcat -d -s Sobremesa:V AndroidRuntime:E; }
act(){ adb shell am start -n $P/.MainActivity "$@" >/dev/null; }
adb install -r -g sobremesa-debug.apk || exit 1
adb push ci/diner.wav /data/local/tmp/ >/dev/null; adb shell "run-as $P sh -c 'mkdir -p files && cp /data/local/tmp/diner.wav files/'"
act; sleep 6; shot 1-accueil
act --es do download; sleep 15; shot 2-telechargement
D=/sdcard/Android/data/$P/files/models
for i in $(seq 90); do adb shell ls $D 2>/dev/null | grep -q 'E2B-it.litertlm$' && break; sleep 5; done
adb shell ls -l $D
echo "== micro réel"; act --es do listen
for i in $(seq 80); do log | grep -q "ready engine" && break; sleep 3; done
sleep 5; shot 3-micro; act --es do stop; sleep 12; log | tail -5; adb logcat -c
echo "== dîner"; act --es do listen --es voice on --es wav /data/data/$P/files/diner.wav
for i in $(seq 120); do n=$(log | grep -c "summary forced"); [ $i = 14 ] && shot 4-ecoute; [ "$n" -ge 4 ] && break; sleep 5; done
sleep 4; shot 5-resumes; log
adb shell dumpsys meminfo $P | grep -E "TOTAL|Native Heap" | head -4
[ "$(log | grep -c 'summary forced')" -ge 3 ] || { echo "PAS ASSEZ DE RÉSUMÉS"; fail=1; }
log | grep -q FATAL && fail=1
adb shell pidof $P || { echo "APPLI MORTE"; fail=1; }
exit $fail
