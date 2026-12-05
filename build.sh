#!/data/data/com.termux/files/usr/bin/bash
# Builds dist/RootScreenshot.apk. Requires: openjdk, aapt, aapt2, d8, apksigner, dex2jar (Termux pkgs).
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

# 2. Resources + manifest
mkdir -p build/classes build/dex dist signing
rm -rf build/gen build/classes && mkdir -p build/gen build/classes
rm -f build/res.zip build/unsigned.apk build/aligned.apk build/classes.jar dist/RootScreenshot.apk
aapt2 compile --dir res -o build/res.zip
aapt2 link -o build/unsigned.apk -I "$FW_RES" --manifest AndroidManifest.xml --java build/gen build/res.zip

# 3. Compile + dex
javac -source 8 -target 8 -nowarn -cp "$STUBS" -d build/classes \
    src/com/muse/rootscreenshot/*.java build/gen/com/muse/rootscreenshot/R.java
jar cf build/classes.jar -C build/classes .
D8_CP=""
for j in tools/stubs/*.jar; do D8_CP="$D8_CP --classpath $j"; done
d8 --min-api 24 --output build/dex $D8_CP build/classes.jar

# 4. Pack dex, align
(cd build/dex && aapt add ../unsigned.apk classes.dex)
python3 tools/zipalign.py build/unsigned.apk build/aligned.apk

# 5. Sign (local debug key, generated once)
if [ ! -f signing/debug.keystore ]; then
    keytool -genkeypair -keystore signing/debug.keystore -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Root Screenshot,O=Muse,C=US"
fi
apksigner sign --ks signing/debug.keystore --ks-pass pass:android --key-pass pass:android \
    --ks-key-alias androiddebugkey --out dist/RootScreenshot.apk build/aligned.apk

echo "=== verify ==="
apksigner verify --verbose dist/RootScreenshot.apk
echo "=== badging ==="
aapt dump badging dist/RootScreenshot.apk | head -n 12
ls -lh dist/RootScreenshot.apk
