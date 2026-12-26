#!/bin/bash
P=io.anit.desknotes; O=/tmp/out; mkdir -p $O
adb install -r -g $(ls android/app/build/outputs/apk/debug/*.apk); adb shell appops set $P SYSTEM_ALERT_WINDOW allow; adb shell cmd uimode night yes
shot() { adb exec-out screencap -p > $O/$1.png; }
put() { adb push "$1" /data/local/tmp/x >/dev/null; adb shell "cat /data/local/tmp/x | run-as $P sh -c 'mkdir -p $(dirname $2); cat > $2'"; }
box() { adb shell uiautomator dump --windows /sdcard/u.xml >/dev/null 2>&1 || adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -m1 -E "(text|content-desc)=\"$1" | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | tr -c '0-9\n' ' '; }
tap() { set -- "$1" $(box "$1"); echo "tap $1: $2 $3 $4 $5"; [ -n "$2" ] && adb shell input tap $((($2+$4)/2)) $((($3+$5)/2)); }
order() { adb shell run-as $P cat files/notes.json > /tmp/n.json; python3 - "$1" <<'PY'
import json,sys
d=json.load(open('/tmp/n.json')); o=lambda n:n.get('rank') or n['created']*1e6
for s in ('personal','work'): print(sys.argv[1],s,[n['id']+('/'+n['topic'] if n.get('topic') else '') for n in sorted(d['notes'],key=o,reverse=True) if n['section']==s])
print(sys.argv[1],'ui',d['ui'])
PY
}
# drag NAME x y0 y1 : hold, then move in small steps, on the phone itself so it is smooth
drag() { adb shell "screenrecord --time-limit 14 --bit-rate 6000000 /sdcard/$1.mp4" & sleep 1.5
  adb shell "input motionevent DOWN $2 $3; sleep 0.9; y=$3; s=\$(( ($4-$3)/40 )); i=0; while [ \$i -lt 40 ]; do y=\$((y+s)); input motionevent MOVE $2 \$y; i=\$((i+1)); done; sleep 1; input motionevent UP $2 \$y"; sleep 1; wait; adb pull /sdcard/$1.mp4 $O/$1.mp4 >/dev/null; }
{
put trial/notes.json files/notes.json
echo '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="enabled" value="true" /><boolean name="asked_notify" value="true" /></map>' > /tmp/edge.xml; put /tmp/edge.xml shared_prefs/edge.xml
sleep 15; adb logcat -c; adb shell am start -n $P/.MainActivity; sleep 14; tap 'Close app'; sleep 1; shot 1-main; order start
adb shell run-as $P cat shared_prefs/task_ai.xml | grep -o 'name="labels">[^<]*'
open_bake() { adb shell am start -n $P/.MainActivity --es io.anit.desknotes.NOTE_ID bake; sleep 4; }
open_bake; shot 2-words; tap 'SHOW ALL'; sleep 1; shot 3-words-full; tap 'SHOW LESS'; adb shell input keyevent BACK; sleep 1
tap '\[AI '; sleep 2; tap 'DOWNLOAD'; for i in $(seq 150); do s=$(adb shell run-as $P ls -la no_backup 2>/dev/null | grep writer.litertlm); [ -n "$s" ] && break; sleep 2; done; echo "model $s"; sleep 60; adb shell input keyevent BACK; sleep 1
open_bake; shot 4-brief; tap 'SHOW ALL'; sleep 1; shot 5-brief-full; adb shell input swipe 500 900 500 600 400; sleep 1; shot 6-scrolled; tap 'SHOW LESS'; sleep 1; shot 7-less; tap 'DONE 21'; sleep 1; shot 8-done; tap 'DONE 21'; adb shell input keyevent BACK; sleep 1; adb shell input keyevent HOME; sleep 2
sz=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | head -1); W=${sz%x*}; H=${sz#*x}; D=$(adb shell wm density | grep -oE '[0-9]+' | head -1); adb shell input tap $((W-8)) $((H*35/100 + 55*D/160)); sleep 3; shot 9-drawer
adb logcat -d | grep -E "FATAL|E AndroidRuntime|DeskNotes" | cut -c1-250 | head -40
} 2>&1 | tee $O/emu.txt
exit 0
