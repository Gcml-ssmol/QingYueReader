#!/bin/bash
# Preview builds on macOS, Linux and Windows (Git Bash). Set PYTHON to a Python 3 executable if needed.
# The result uses the application id cn.qingyue.pdf.preview and a throw-away key, so it installs
# beside the released app and can never be mistaken for, or replace, an official update.
# Usage: ANDROID_SDK_ROOT=... ./build-preview.sh [build-directory] [output.apk]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT}"
windows=false
case "$(uname -s)" in MINGW*|MSYS*) windows=true; SDK="$(cygpath -u "$SDK")";; esac
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
BUILD="${1:-$ROOT/build-preview}"
OUT="${2:-$ROOT/qingyue-pdf-preview.apk}"
APP_ID="cn.qingyue.pdf.preview"
SRC="$ROOT/app/src/main"
DEPS="$ROOT/third-party"
OCR="$DEPS/ocr"

mkdir -p "$BUILD"
BUILD="$(cd "$BUILD" && pwd -P)"
for child in classes dex generated libraries stage; do
    target="$BUILD/$child"
    [ ! -L "$target" ] || { echo "Linked build directory: $target" >&2; exit 1; }
    if [ -d "$target" ]; then
        [ "$(cd "$target" && pwd -P)" = "$target" ] || exit 1
        rm -rf "$target"
    fi
    mkdir -p "$target"
done
rm -f "$BUILD/unsigned.apk" "$BUILD/aligned.apk" "$BUILD/signed.apk" "$BUILD/resources.zip" "$BUILD/classes.jar"

sha() {
    if command -v sha256sum >/dev/null; then sha256sum "$1"; else shasum -a 256 "$1"; fi | awk '{print $1}'
}
PYTHON="${PYTHON:-python3}"
# Verify pinned dependency bytes before extracting.
"$PYTHON" -I -c 'import json,sys
for d in json.load(open(sys.argv[1],encoding="utf-8-sig")):
    sys.stdout.buffer.write((d["file"]+" "+d["sha256"].lower()+"\n").encode())' "$DEPS/dependencies.json" > "$BUILD/dependency-sums.txt"
while read -r file expected; do
    [ "$(sha "$DEPS/$file")" = "$expected" ] || { echo "Dependency checksum mismatch: $file" >&2; exit 1; }
done < "$BUILD/dependency-sums.txt"
while read -r expected relative; do
    [ -z "$expected" ] && continue
    relative="${relative%$'\r'}"
    [ "$(sha "$OCR/$relative")" = "$(echo "$expected" | tr 'A-F' 'a-f')" ] || { echo "OCR checksum mismatch: $relative" >&2; exit 1; }
done < "$OCR/SHA256SUMS"

unzip -q "$DEPS/pdfbox-android-2.0.27.0.aar" -d "$BUILD/libraries/pdfbox"
unzip -q "$OCR/tesseract4android-4.9.0.aar" -d "$BUILD/libraries/ocr"
LIBS=("$BUILD/libraries/pdfbox/classes.jar" "$BUILD/libraries/ocr/classes.jar" "$OCR/annotation-1.3.0.jar")
for jar in "$DEPS"/*.jar; do LIBS+=("$jar"); done
CP="$ANDROID_JAR"; for jar in "${LIBS[@]}"; do CP="$CP:$jar"; done

mkdir -p "$BUILD/libraries/desugar" "$BUILD/libraries/desugar-dex"
DESUGAR_LIB="$DEPS/build-tools/desugar_jdk_libs_nio-2.1.5.jar"
DESUGAR_CFG="$DEPS/build-tools/desugar_jdk_libs_configuration_nio-2.1.5.jar"
unzip -q "$DESUGAR_CFG" -d "$BUILD/libraries/desugar"
DESUGAR_JSON="$BUILD/libraries/desugar/META-INF/desugar/d8/desugar.json"

# Resources keep the code package for R, while the installed id is the preview one.
sed -e "s/package=\"cn.qingyue.pdf\"/package=\"$APP_ID\"/" \
    -e 's/android:name="\./android:name="cn.qingyue.pdf./g' \
    -e 's/android:label="晴阅"/android:label="晴阅测试"/' \
    -e 's/android:versionName="\([^"]*\)"/android:versionName="\1-preview"/' \
    "$SRC/AndroidManifest.xml" > "$BUILD/AndroidManifest.xml"
grep -q "package=\"$APP_ID\"" "$BUILD/AndroidManifest.xml"
"$BT/aapt2" compile --dir "$SRC/res" -o "$BUILD/resources.zip"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" -I "$ANDROID_JAR" --manifest "$BUILD/AndroidManifest.xml" \
    --custom-package cn.qingyue.pdf --java "$BUILD/generated" "$BUILD/resources.zip"

source_list="$BUILD/sources.txt"
if $windows; then
    find "$SRC/java" "$BUILD/generated" -name '*.java' | cygpath -mf - | sed 's/.*/"&"/' > "$source_list"
    CP="$(cygpath -mp "$CP")"
    source_list="$(cygpath -m "$source_list")"
else
    find "$SRC/java" "$BUILD/generated" -name '*.java' | sed 's/.*/"&"/' > "$source_list"
fi
javac -encoding UTF-8 --release 8 -nowarn -classpath "$CP" -d "$BUILD/classes" @"$source_list"
jar cf "$BUILD/classes.jar" -C "$BUILD/classes" .
java -Xmx2g -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 23 --lib "$ANDROID_JAR" --desugared-lib "$DESUGAR_JSON" --output "$BUILD/dex" "$BUILD/classes.jar" "${LIBS[@]}"
java -Xmx2g -cp "$BT/lib/d8.jar" com.android.tools.r8.L8 --release --min-api 23 --lib "$ANDROID_JAR" \
    --desugared-lib "$DESUGAR_JSON" --output "$BUILD/libraries/desugar-dex" "$DESUGAR_LIB" "$DESUGAR_CFG"
next=$(( $(ls "$BUILD/dex"/*.dex | wc -l) + 1 ))
for dex in "$BUILD/libraries/desugar-dex"/*.dex; do cp "$dex" "$BUILD/dex/classes$next.dex"; next=$((next+1)); done

STAGE="$BUILD/stage"
cp "$BUILD/dex"/*.dex "$STAGE/"
mkdir -p "$STAGE/assets" "$STAGE/lib"
for assets in "$BUILD/libraries/pdfbox/assets" "$DEPS/licenses" "$OCR/models" "$SRC/assets"; do
    (cd "$assets" && find . -type f) | while read -r asset; do
        [ -e "$STAGE/assets/$asset" ] && { echo "Duplicate asset: $asset" >&2; exit 1; }
        mkdir -p "$STAGE/assets/$(dirname "$asset")"; cp "$assets/$asset" "$STAGE/assets/$asset"
    done
done
cp -R "$BUILD/libraries/ocr/jni/." "$STAGE/lib/"
for required in assets/tessdata/chi_sim.traineddata assets/tessdata/eng.traineddata assets/ocr/ocr-font.ttf \
        lib/arm64-v8a/libtesseract.so lib/armeabi-v7a/libtesseract.so lib/x86_64/libtesseract.so lib/x86/libtesseract.so \
        assets/com/tom_roush/pdfbox/resources/glyphlist/glyphlist.txt assets/com/tom_roush/fontbox/resources/cmap/Adobe-GB1-UCS2 \
        assets/com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf assets/PDFBox-Android-LICENSE.txt; do
    [ -f "$STAGE/$required" ] || { echo "Missing packaged file: $required" >&2; exit 1; }
done
add_entries() {
    local mode="$1"; shift
    if $windows; then
        if [ "$mode" = stored ]; then jar u0f "$BUILD/unsigned.apk" "$@"; else jar uf "$BUILD/unsigned.apk" "$@"; fi
    else
        if [ "$mode" = stored ]; then zip -q -r -0 "$BUILD/unsigned.apk" "$@"; else zip -q -r "$BUILD/unsigned.apk" "$@"; fi
    fi
}
(cd "$STAGE" && add_entries compressed classes*.dex assets && add_entries stored lib)
# Copy provider data with the same exclusions as build-apk.ps1. Native unzip wildcard
# handling differs on Windows, where silently adding Java bytecode bloats the review APK.
"$PYTHON" -I - "$BUILD/unsigned.apk" "${LIBS[@]}" <<'PY'
import sys
from zipfile import ZIP_DEFLATED, ZipFile
with ZipFile(sys.argv[1], "a", compression=ZIP_DEFLATED) as apk:
    names = set(apk.namelist())
    for library in sys.argv[2:]:
        with ZipFile(library) as jar:
            for entry in jar.infolist():
                name = entry.filename
                if entry.is_dir() or name.endswith(".class") or name.startswith("META-INF/") or name in names:
                    continue
                apk.writestr(name, jar.read(entry))
                names.add(name)
PY

"$BT/zipalign" -f -P 16 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
KEY="$BUILD/preview-only.keystore"
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias preview \
    -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=QingYue Preview Build, O=Personal, C=CN' >/dev/null 2>&1
java -jar "$BT/lib/apksigner.jar" sign --ks "$KEY" --ks-key-alias preview --ks-pass pass:android --key-pass pass:android \
    --out "$BUILD/signed.apk" "$BUILD/aligned.apk"
java -jar "$BT/lib/apksigner.jar" verify "$BUILD/signed.apk"
"$BT/zipalign" -c -P 16 4 "$BUILD/signed.apk" >/dev/null
cp "$BUILD/signed.apk" "$OUT"
"$BT/aapt2" dump badging "$OUT" | sed -n '1,2p'
sha "$OUT"
