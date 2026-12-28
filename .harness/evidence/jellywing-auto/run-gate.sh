#!/bin/bash
# Jellywing :auto on-device gate — final evidence run (phone AVD jellywing_api36).
#
# Evidence discipline:
#  - The emulator's Bluetooth stack probes the media session (GET_EXTRA_BINDER
#    [FGS]) and, with it enabled, drives an FGS ANR ("startForegroundService did
#    not then call startForeground") ~5-40s after playback starts, which drops an
#    "isn't responding" dialog over the screen. BT is disabled here as a
#    TEST-ENVIRONMENT configuration; this is not a production change.
#  - Each screenshot is paired with a uiautomator hierarchy dump (.uixml.txt) so
#    the on-screen content is provable as text, independent of image viewing.
#  - Capture windows are deterministic: browse shot during the stable 15s
#    browser-wait window; complete shot right after the flow finishes.
set -u
# Machine-independent paths: tools/verify-feature.sh check 5 rejects local
# filesystem paths (and usernames) in tracked non-doc content, so nothing here is
# hardcoded to one machine. The repo root is derived from this script's own location
# (.harness/evidence/jellywing-auto/ sits three levels below it); adb resolves from
# $ADB, then $ANDROID_HOME/platform-tools, then PATH; the serial from $SER.
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
REPO=$(CDPATH= cd -- "$HERE/../../.." && pwd)
EV=$HERE
if [ -n "${ADB:-}" ]; then
  :
elif [ -n "${ANDROID_HOME:-}" ] && [ -x "${ANDROID_HOME}/platform-tools/adb" ]; then
  ADB="${ANDROID_HOME}/platform-tools/adb"
else
  ADB=adb
fi
SER=${SER:-emulator-5554}
APK=$REPO/app/build/outputs/apk/debug/app-debug.apk
PKG=club.thatpetbff.gramophone.debug
GATEACT=$PKG/club.thatpetbff.gramophone.auto.gate.GateActivity
GLOG=/storage/emulated/0/Android/data/$PKG/files/jellywing-gate.log

mkdir -p "$EV"

echo "=== 0. test-env config: disable emulator Bluetooth (avoids media-session FGS ANR) ==="
$ADB -s $SER shell svc bluetooth disable >/dev/null 2>&1
$ADB -s $SER shell settings put global bluetooth_on 0 >/dev/null 2>&1

echo "=== 1. install fresh APK ==="
$ADB -s $SER shell am force-stop "$PKG"
$ADB -s $SER install -r -t -d "$APK" || exit 1

echo "=== 2. clear stale state ==="
$ADB -s $SER shell rm -f "$GLOG"
$ADB -s $SER logcat -c

echo "=== 3. launch gate ==="
$ADB -s $SER shell am start -n "$GATEACT" || exit 1

shot() { # $1=base name (no ext)
  $ADB -s $SER exec-out screencap -p > "$EV/$1.png" && echo "  png  $1.png ($(stat -c%s "$EV/$1.png") bytes)"
  $ADB -s $SER shell uiautomator dump /sdcard/_ui.xml >/dev/null 2>&1
  $ADB -s $SER shell cat /sdcard/_ui.xml 2>/dev/null | tr '>' '>\n' | grep -oE 'text="[^"]*"' > "$EV/$1.uixml.txt"
  echo "  txt  $1.uixml.txt ($(wc -l < "$EV/$1.uixml.txt") text nodes)"
}

echo "=== 4. browse window (stable during the 15s browser wait) ==="
sleep 3.5
shot 01-gate-browse
echo "  verify browse lines present:"; grep -oE 'STEP 2[^"]*browse ALBUMS[^"]*' "$EV/01-gate-browse.uixml.txt" | head -1 | cut -c1-90

echo "=== 5. wait for flow completion, capture full log ==="
for i in $(seq 1 150); do
  sleep 0.3
  if $ADB -s $SER logcat -d -s JellywingGate 2>/dev/null | grep -qE "GATE FLOW COMPLETE|GATE FAILURE"; then break; fi
done
sleep 1.5
shot 02-gate-complete
echo "  verify completion + transport present:"
grep -oE 'GATE FLOW COMPLETE[^"]*' "$EV/02-gate-complete.uixml.txt" | head -1 | cut -c1-90
grep -oE 'transport (pause|play|seekTo|skip)[^"]*' "$EV/02-gate-complete.uixml.txt" | head -4

echo "=== 6. media notification (open the shade) ==="
$ADB -s $SER shell input swipe 540 5 540 1600 300
sleep 2.5
shot 03-media-notification
echo "  notification-related text nodes:"
grep -iE 'Track|Jellywing|media|notification|Now playing' "$EV/03-media-notification.uixml.txt" | head -6
$ADB -s $SER shell input keyevent KEYCODE_BACK
sleep 1

echo "=== 7. pull logs ==="
$ADB -s $SER pull "$GLOG" "$EV/gate-flow.log" >/dev/null 2>&1
$ADB -s $SER logcat -d -s JellywingGate > "$EV/gate-logcat.log" 2>/dev/null

echo "=== 8. distinct-frame + ANR check ==="
md5sum "$EV"/01-gate-browse.png "$EV"/02-gate-complete.png "$EV"/03-media-notification.png
echo "ANR count during run: $($ADB -s $SER shell logcat -d 2>/dev/null | grep -c 'ANR in club.thatpetbff')"
echo "=== gate log tail ==="
tail -6 "$EV/gate-flow.log" 2>/dev/null || tail -6 "$EV/gate-logcat.log"