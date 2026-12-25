#!/bin/bash
# The real app on an emulator, with invented notes: sorting, undo, order, drag.
P=io.anit.desknotes; O=/tmp/out; mkdir -p $O
adb install -r -g $(ls android/app/build/outputs/apk/debug/*.apk)
adb shell appops set $P SYSTEM_ALERT_WINDOW allow; adb shell cmd uimode night yes
adb shell settings put global window_animation_scale 0; adb shell settings put secure show_ime_with_hard_keyboard 0
shot() { adb exec-out screencap -p > $O/$1.png; }
notes() { echo "--- $1"; adb shell run-as $P cat files/notes.json | python3 -c "
import json,sys
for n in sorted(json.load(sys.stdin)['notes'],key=lambda n:-(n.get('rank') or n['created']*1e6)): print(n['section'][:4],'|',n.get('topic','-'),'|',n.get('title',''),'|',n['id'][:5],'inbox' if n.get('inbox') else '','|',n['text'].replace(chr(10),' // '))"; }
box() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -m1 -E "(text|content-desc)=\"$1" | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | tr -c '0-9\n' ' '; }
at() { b=$(box "$1"); set -- $b; [ -n "$1" ] && echo $((($1+$3)/2)) $((($2+$4)/2)); }
tap() { xy=$(at "$1"); echo "tap $1: $xy"; [ -n "$xy" ] && adb shell input tap $xy; }
put() { adb push "$1" /data/local/tmp/x >/dev/null; adb shell "cat /data/local/tmp/x | run-as $P sh -c 'mkdir -p $(dirname $2); cat > $2'"; }
{
put trial/notes.json files/notes.json
echo '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="enabled" value="true" /><boolean name="asked_notify" value="true" /></map>' > /tmp/edge.xml; put /tmp/edge.xml shared_prefs/edge.xml
sleep 25; adb shell am force-stop com.google.android.apps.nexuslauncher; adb logcat -c; adb shell am start -n $P/.MainActivity; sleep 12; tap 'Wait'; tap 'Close app'; sleep 2; shot 1-start
tap '\+ NEW NOTE'; sleep 1; tap 'PERSONAL NOTE'; sleep 3
adb shell input text 'buy%shand%scream'; adb shell input keyevent ENTER; adb shell input text 'book%sthe%sdentist'; adb shell input keyevent ENTER; adb shell input text 'buy%sa%sraincoat'; adb shell input keyevent ENTER; adb shell input text 'taxi%sfor%sthe%sLisbon%sflight'; sleep 1; shot 2-typing
adb shell input keyevent BACK; sleep 1; tap 'Back to all'; 
for i in $(seq 30); do echo "$i $(adb shell "p=\$(pidof $P:ai); [ -n \"\$p\" ] && grep VmHWM /proc/\$p/status" | tr -s ' \t\r' ' ')"; sleep 0.4; done
sleep 2; shot 3-sorted; notes "new note sorted"
tap '\[AI'; sleep 2; shot 4-dialog; tap 'SORT '; sleep 8; shot 5-old-sorted; notes "old notes sorted"
echo "ai process: [$(adb shell pidof $P:ai)]"
a=$(at 'Shopping'); b=$(at 'Money'); echo "drag $a -> $b"; set -- $a $b; adb shell input draganddrop $1 $2 $3 $(($4+60)) 1500; sleep 2; shot 6-dragged; notes "dragged"
xy=$(at 'Money'); adb shell input swipe $xy $xy 900; sleep 1; shot 7-menu; adb shell input keyevent BACK; sleep 1
tap 'Shopping'; sleep 2; shot 8-note; tap 'Move to another'; sleep 1; shot 9-label; tap 'HOME'; sleep 2; notes "one point moved by hand"; adb shell input keyevent BACK; adb shell input keyevent BACK; sleep 2
adb shell input keyevent HOME; sleep 2
sz=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | head -1); W=${sz%x*}; H=${sz#*x}; D=$(adb shell wm density | grep -oE '[0-9]+' | head -1)
adb shell input tap $((W-8)) $((H*35/100 + 55*D/160)); sleep 3; shot 10-drawer
adb shell input tap 20 $((H/2)); sleep 1; adb shell am start -n $P/.MainActivity; sleep 2; tap 'UNDO'; sleep 3; shot 11-undone; notes "undone"
echo "== log"; adb logcat -d | grep -E "DeskNotesAI|FATAL|E AndroidRuntime|Writer" | cut -c1-300 | tail -40
} 2>&1 | tee $O/emu.txt
exit 0
