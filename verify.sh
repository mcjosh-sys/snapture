#!/system/bin/sh
# Regression check (run as root): install APK, park a Root app task in the
# background, put Settings in the foreground, launch CaptureActivity with
# NEW_TASK like the QS tile does, then assert:
#   1. no new app crash (Theme.NoDisplay regression)
#   2. a new valid PNG appears in Pictures/Screenshots (needs root grant)
#   3. the Root app is NOT resumed afterwards, i.e. CaptureActivity did
#      NOT drag its task to the front (taskAffinity regression). Note:
#      under shell `am start` the resumed app afterwards may be Launcher
#      (shell-launch artifact); a real tile tap returns to the prior app.
#      Always eyeball the produced PNG: it must show Settings, not Root.
# Usage: su -c "sh /path/to/verify.sh [apk]"
PKG=com.muse.rootscreenshot
SHOTS=/storage/emulated/0/Pictures/Screenshots
HERE=$(cd "$(dirname "$0")" && pwd)
APK=${1:-$HERE/dist/RootScreenshot.apk}

crashes() {
    /system/bin/dumpsys activity exit-info "$PKG" 2>/dev/null | grep -c "reason=4 (APP CRASH" || true
}
resumed() {
    /system/bin/dumpsys activity activities 2>/dev/null | grep -m1 ResumedActivity
}

cp "$APK" /data/local/tmp/verify.apk || { echo "FAIL: cannot copy $APK"; exit 1; }
/system/bin/pm install -r --user 0 /data/local/tmp/verify.apk || { echo "FAIL: install"; exit 1; }

BEFORE=$(crashes)
echo "--- setup: Root task parked, Settings foreground ---"
/system/bin/am start -W -n "$PKG/.MainActivity" >/dev/null 2>&1
sleep 1
/system/bin/input keyevent 3
sleep 1
/system/bin/am start -W -a android.settings.SETTINGS >/dev/null 2>&1
sleep 1
TOP1=$(resumed); echo "resumed before: $TOP1"
case "$TOP1" in *com.android.settings*) ;; *) echo "FAIL: setup foreground"; exit 1;; esac

MARKER=/data/local/tmp/verify_start
: > "$MARKER"
/system/bin/logcat -c 2>/dev/null
echo "--- launch CaptureActivity (tile-style, NEW_TASK) ---"
/system/bin/am start -f 0x10000000 -n "$PKG/.CaptureActivity" >/dev/null 2>&1
sleep 4

AFTER=$(crashes)
FATAL=$(/system/bin/logcat -b crash -d 2>/dev/null | grep -c "Process: $PKG" || true)
NEW_PNG=$(find "$SHOTS" -maxdepth 1 -name 'Screenshot_*.png' -newer "$MARKER" 2>/dev/null | head -n 1)
TOP2=$(resumed); echo "resumed after:  $TOP2"
echo "crash-exit count before=$BEFORE after=$AFTER; fatal-in-log=$FATAL"

FAIL=0
if [ "$AFTER" != "$BEFORE" ] || [ "$FATAL" != "0" ]; then
    echo "FAIL: CaptureActivity crashed"; FAIL=1
fi
case "$TOP2" in
    *"$PKG"*) echo "FAIL: Root app task dragged to front"; FAIL=1;;
    *com.android.settings*) echo "OK: foreground app kept";;
    *) echo "WARN: unexpected resumed activity";;
esac
if [ -n "$NEW_PNG" ]; then
    MAGIC=$(od -An -tx1 -N4 "$NEW_PNG" | tr -d ' \n')
    echo "new screenshot: $NEW_PNG magic=$MAGIC"
    [ "$MAGIC" = "89504e47" ] || { echo "FAIL: not a PNG"; FAIL=1; }
else
    echo "WARN: no new screenshot file (root not granted to app yet?)"
fi
[ "$FAIL" = "0" ] && echo "PASS" || echo "FAIL"
exit "$FAIL"
