#!/system/bin/sh
# Post-reboot check (run as root): is the Snapture KernelSU module routing
# system screenshots to Snapture?  Usage: su -c "sh /path/to/verify-system.sh"
S=/storage/emulated/0/Pictures/Screenshots
echo "--- overlay state (expect [x] com.mcjosh.snapture.overlay.android)"
cmd overlay list android | grep -i snapture || echo "FAIL: overlay not installed/enabled (module active? rebooted?)"
echo "--- trigger a system screenshot (same path as power + volume down)"
M=/data/local/tmp/sysshot_mark; : > $M
input keyevent 120    # KEYCODE_SYSRQ -> PhoneWindowManager -> ScreenshotHelper
sleep 4
N=$(find $S -maxdepth 1 -name 'Screenshot_*' -newer $M | head -n 1)
rm -f $M
[ -z "$N" ] && { echo "FAIL: no new screenshot"; exit 1; }
OWNER=$(content query --uri content://media/external_primary/images/media --projection owner_package_name --where "_display_name='$(basename "$N")'" | sed 's/.*owner_package_name=//')
echo "new: $N (owner: $OWNER)"
[ "$OWNER" = "com.mcjosh.snapture" ] && echo "PASS: system screenshots go to Snapture" \
    || echo "FAIL: saved by $OWNER (stock SystemUI still handling screenshots)"
