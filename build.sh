#!/data/data/com.termux/files/usr/bin/bash
# Builds dist/Snapture.apk. Requires: openjdk, aapt, aapt2, d8, apksigner, dex2jar (Termux pkgs).
set -e
cd "$(dirname "$0")"

FW_RES=/system/framework/framework-res.apk
# Compile-time stubs: the device's own framework plus mainline modules whose
# APIs we use (MediaStore lives in the MediaProvider APEX since Android 11).
STUB_SRCS="fw:/system/framework/framework.jar mp:/apex/com.android.mediaprovider/javalib/framework-mediaprovider.jar"

# 1. Framework compile stubs (once per source jar): dex -> class jars
mkdir -p tools/dex tools/stubs
for entry in $STUB_SRCS; do
    tag=${entry%%:*}; jar=${entry#*:}
    ls tools/stubs/$tag-*.jar >/dev/null 2>&1 && continue
    python3 - "$jar" "$tag" <<'PY2'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
for n in z.namelist():
    if n.endswith('.dex'):
        open('tools/dex/' + sys.argv[2] + '-' + n, 'wb').write(z.read(n))
PY2
    for d in tools/dex/$tag-classes*.dex; do
        d2j-dex2jar -f -o "tools/stubs/$(basename "$d" .dex).jar" "$d"
    done
done
STUBS=$(ls tools/stubs/*.jar | tr '\n' ':' | sed 's/:$//')

# 0. Signing key. Releases use a password-protected key kept OUTSIDE the repo:
#      SNAPTURE_KEYSTORE       keystore path (default ~/.config/snapture/release.jks)
#      SNAPTURE_KEYSTORE_PASS  its password (env var, or exported from
#                              ~/.config/snapture/signing.env)
#      SNAPTURE_KEY_ALIAS      key alias (default snapture)
#    Without them, a local debug key (signing/, git-ignored) is used so anyone
#    can build. Passwords are passed to apksigner via env:, never on argv.
CFG="$HOME/.config/snapture"
if [ -z "$SNAPTURE_KEYSTORE_PASS" ] && [ -f "$CFG/signing.env" ]; then . "$CFG/signing.env"; fi
KS="${SNAPTURE_KEYSTORE:-$CFG/release.jks}"
if [ -f "$KS" ] && [ -n "$SNAPTURE_KEYSTORE_PASS" ]; then
    export SNAPTURE_KEYSTORE_PASS
    SIGN_ARGS="--ks $KS --ks-pass env:SNAPTURE_KEYSTORE_PASS --ks-key-alias ${SNAPTURE_KEY_ALIAS:-snapture}"
    echo "Signing with release key: $KS"
else
    mkdir -p signing
    if [ ! -f signing/debug.keystore ]; then
        keytool -genkeypair -keystore signing/debug.keystore -storepass android -keypass android \
            -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=Snapture Debug,O=McJosh,C=US"
    fi
    SIGN_ARGS="--ks signing/debug.keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey"
    echo "WARNING: release key not found; signing with the local DEBUG key"
fi

# 1b. Framework overlays (signed like the app). The Recents snapshot variants
#     are also bundled as app assets so Snapture can swap them at runtime.
sign() { apksigner sign $SIGN_ARGS --out "$2" "$1" && rm -f "$2.idsig"; }
rm -rf build/overlay build/assets && mkdir -p build/overlay build/assets dist
aapt2 compile --dir overlay/res -o build/overlay/res.zip
aapt2 link -o build/overlay/unsigned.apk -I "$FW_RES" --manifest overlay/AndroidManifest.xml build/overlay/res.zip
python3 tools/zipalign.py build/overlay/unsigned.apk build/overlay/aligned.apk
sign build/overlay/aligned.apk build/overlay/SnaptureScreenshotOverlay.apk
for variant in full:1.0 low:0.5; do
    name=${variant%%:*}; scale=${variant#*:}; d=build/overlay/snapshot_$name
    mkdir -p $d/res/values
    cat > $d/res/values/config.xml <<XML
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <item name="config_highResTaskSnapshotScale" format="float" type="dimen">$scale</item>
</resources>
XML
    aapt2 compile --dir $d/res -o $d/res.zip
    aapt2 link -o $d/unsigned.apk -I "$FW_RES" --manifest overlay-snapshot/AndroidManifest.xml $d/res.zip
    python3 tools/zipalign.py $d/unsigned.apk $d/aligned.apk
    sign $d/aligned.apk build/assets/snapshot_$name.apk
done

# 2. Resources + manifest
mkdir -p build/classes build/dex dist
rm -rf build/gen build/classes && mkdir -p build/gen build/classes
rm -f build/res.zip build/unsigned.apk build/aligned.apk build/classes.jar dist/Snapture.apk
aapt2 compile --dir res -o build/res.zip
aapt2 link -o build/unsigned.apk -I "$FW_RES" --manifest AndroidManifest.xml --java build/gen -A build/assets build/res.zip

# 3. Compile + dex
javac -source 8 -target 8 -nowarn -cp "$STUBS" -d build/classes \
    src/com/mcjosh/snapture/*.java build/gen/com/mcjosh/snapture/R.java
jar cf build/classes.jar -C build/classes .
D8_CP=""
for j in tools/stubs/*.jar; do D8_CP="$D8_CP --classpath $j"; done
d8 --min-api 24 --output build/dex $D8_CP build/classes.jar

# 4. Pack dex, align
(cd build/dex && aapt add ../unsigned.apk classes.dex)
python3 tools/zipalign.py build/unsigned.apk build/aligned.apk

# 5. Sign
apksigner sign $SIGN_ARGS --out dist/Snapture.apk build/aligned.apk
rm -f dist/Snapture.apk.idsig

# 6. Root-manager module (APatch / KernelSU / Magisk): screenshot overlay, both
#    Recents snapshot variants and an installer that keeps the user's choice.
rm -f dist/Snapture-SystemScreenshot-module.zip
python3 - <<'PY2'
import zipfile
S, D = zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED
with zipfile.ZipFile('dist/Snapture-SystemScreenshot-module.zip', 'w', D) as z:
    for f in ('module.prop', 'customize.sh',
              'META-INF/com/google/android/update-binary',
              'META-INF/com/google/android/updater-script'):
        z.write('module/' + f, f)
    z.writestr('snapshot_scale', 'full\n')
    z.write('build/overlay/SnaptureScreenshotOverlay.apk',
            'system/product/overlay/SnaptureScreenshotOverlay.apk', S)
    z.write('build/assets/snapshot_full.apk',
            'system/product/overlay/SnaptureSnapshotOverlay.apk', S)
    for v in ('full', 'low'):
        z.write('build/assets/snapshot_%s.apk' % v, 'variants/snapshot_%s.apk' % v, S)
PY2

echo "=== verify ==="
apksigner verify --verbose --print-certs dist/Snapture.apk | grep -E "Verifies|v3 scheme|certificate DN|SHA-256"
echo "=== badging ==="
aapt dump badging dist/Snapture.apk | head -n 12
ls -lh dist/Snapture.apk dist/Snapture-SystemScreenshot-module.zip
