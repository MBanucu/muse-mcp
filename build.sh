#!/usr/bin/env bash
# Builds the Muse MCP APK with the plain Android command line tools
# (aapt, javac, d8, zipalign, apksigner). No Gradle, no SDK manager.
set -euo pipefail
cd "$(dirname "$0")"

SDK_JAR="${ANDROID_JAR:-$HOME/android-sdk/platforms/android-34/android.jar}"
OUT=build
APK="$OUT/muse-mcp.apk"
KS="${KEYSTORE:-debug.keystore}"
KS_ALIAS="${KEY_ALIAS:-muse-mcp}"
KS_PASS="${KEYSTORE_PASSWORD:-android}"
KEY_PASS="${KEY_PASSWORD:-android}"

for tool in aapt javac d8 zipalign apksigner keytool; do
    command -v "$tool" >/dev/null 2>&1 || {
        echo "missing $tool - install the Android build tools (or: pkg install openjdk-17)" >&2
        exit 1
    }
done
[ -f "$SDK_JAR" ] || {
    echo "missing $SDK_JAR - put an android.jar there or set ANDROID_JAR" >&2
    exit 1
}
# The tunnel binaries are optional: a build without them still serves on the LAN
# and localhost, it just cannot open a public URL.
for asset in cloudflared ngrok; do
    [ -f "assets/$asset" ] || {
        echo "warning: assets/$asset missing - the APK will not bundle $asset" >&2
    }
done

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

aapt package -f -m \
    -J "$OUT/gen" \
    -M AndroidManifest.xml \
    -S res \
    -A assets \
    -I "$SDK_JAR"
javac -source 8 -target 8 -nowarn \
    -classpath "$SDK_JAR" \
    -d "$OUT/classes" \
    $(find src "$OUT/gen" -name '*.java')
d8 --lib "$SDK_JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

aapt package -f -F "$OUT/app-unsigned.apk" \
    -M AndroidManifest.xml \
    -S res \
    -A assets \
    -I "$SDK_JAR"
cp "$OUT/dex/classes.dex" "$OUT/classes.dex"
( cd "$OUT" && aapt add app-unsigned.apk classes.dex >/dev/null )
zipalign -f 4 "$OUT/app-unsigned.apk" "$APK"
if [ ! -f "$KS" ]; then
    keytool -genkeypair -keystore "$KS" -storepass "$KS_PASS" -keypass "$KEY_PASS" \
        -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Muse MCP" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-key-alias "$KS_ALIAS" \
    --ks-pass "pass:$KS_PASS" --key-pass "pass:$KEY_PASS" "$APK"

echo "built $APK ($(du -h "$APK" | cut -f1))"
