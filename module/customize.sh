# Snapture system screenshots: install-time setup (APatch / KernelSU / Magisk).
# Keeps the Recents screenshot resolution chosen in the Snapture app
# (full / stock / low) across module updates instead of resetting to full.

OVL="$MODPATH/system/product/overlay"
OLD="${SNAPTURE_OLD_MODULE:-/data/adb/modules/snapture_system_screenshot}"

MODE=full
if [ -f "$OLD/snapshot_scale" ]; then
    MODE=$(cat "$OLD/snapshot_scale")
fi
case "$MODE" in
    full|stock|low) ;;
    *) MODE=full ;;
esac

rm -f "$OVL/SnaptureSnapshotOverlay.apk"
if [ "$MODE" != stock ]; then
    cp "$MODPATH/variants/snapshot_$MODE.apk" "$OVL/SnaptureSnapshotOverlay.apk"
fi
echo "$MODE" > "$MODPATH/snapshot_scale"
ui_print "- Recents screenshot resolution: $MODE (change it in the Snapture app)"

set_perm_recursive "$MODPATH" 0 0 0755 0644
for f in "$OVL"/*.apk "$MODPATH"/variants/*.apk; do
    [ -f "$f" ] && chcon u:object_r:system_file:s0 "$f"
done
ui_print "- Reboot to apply"
