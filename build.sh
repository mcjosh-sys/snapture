#!/data/data/com.termux/files/usr/bin/bash
# Builds dist/RootScreenshot.apk. Requires: openjdk, aapt, aapt2, d8, apksigner, dex2jar (Termux pkgs).
set -e
cd "$(dirname "$0")"

FW_JAR=/system/framework/framework.jar
FW_RES=/system/framework/framework-res.apk

# 1. Framework compile stubs (once): device framework dex -> class jars
if ! ls tools/stubs/fw-*.jar >/dev/null 2>&1; then
    mkdir -p tools/dex tools/stubs
    python3 - "$FW_JAR" <<'PY'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
for n in z.namelist():
    if n.endswith('.dex'):
        open('tools/dex/' + n, 'wb').write(z.read(n))
PY
    for d in tools/dex/classes*.dex; do
        d2j-dex2jar -f -o "tools/stubs/fw-$(basename "$d" .dex).jar" "$d"
    done
fi
STUBS=$(ls tools/stubs/fw-*.jar | tr '\n' ':' | sed 's/:$//')

# 2. Resources + manifest
mkdir -p build/classes build/dex dist signing
rm -f build/res.zip build/unsigned.apk build/aligned.apk build/classes.jar dist/RootScreenshot.apk
aapt2 compile --dir res -o build/res.zip
aapt2 link -o build/unsigned.apk -I "$FW_RES" --manifest AndroidManifest.xml build/res.zip

# 3. Compile + dex
javac -source 8 -target 8 -cp "$STUBS" -d build/classes src/com/muse/rootscreenshot/*.java
jar cf build/classes.jar -C build/classes .
D8_CP=""
for j in tools/stubs/fw-*.jar; do D8_CP="$D8_CP --classpath $j"; done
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
