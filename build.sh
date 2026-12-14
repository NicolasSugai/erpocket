#!/bin/bash
# Build manual do Erpocket (sem Gradle): aapt2 + javac + d8 + zipalign + apksigner.
# Motivo: o ambiente não baixa dependências do Gradle pelo proxy; o app não
# tem nenhuma dependência externa, então as ferramentas do SDK bastam.
set -e
cd "$(dirname "$0")"
TC="${ERPOCKET_TOOLCHAIN:-$HOME/workspace/erpocket/toolchain}"
export JAVA_HOME="${JAVA_HOME:-$TC/jdk17}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$TC/android-sdk}}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
SRC="app/src/main"
OUT="build-manual"
rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/res-flat"

# 1) Recursos
find "$SRC/res" -type f | while read -r f; do
  "$BT/aapt2" compile "$f" -o "$OUT/res-flat/"
done
"$BT/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
  --manifest "$SRC/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  "$OUT"/res-flat/*.flat

# 2) Java -> classes -> dex
find "$SRC/java" "$OUT/gen" -name "*.java" > "$OUT/sources.txt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 17 -target 17 \
  -cp "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"
"$BT/d8" --min-api 24 --lib "$ANDROID_JAR" --output "$OUT" \
  $(find "$OUT/classes" -name "*.class")

# 3) Empacotar, alinhar e assinar (debug)
cp "$OUT/base.apk" "$OUT/unsigned.apk"
cd "$OUT" && zip -q unsigned.apk classes.dex && cd ..
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [ ! -f debug.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore debug.keystore \
    -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Erpocket,C=BR" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out ../erpocket-v0.1.apk "$OUT/aligned.apk"
"$BT/apksigner" verify ../erpocket-v0.1.apk && echo "Assinatura OK"
ls -lh ../erpocket-v0.1.apk
