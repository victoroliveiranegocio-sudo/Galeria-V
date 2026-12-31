#!/bin/bash
# Build portátil do GaleriaV (CI e local), sem Gradle, no padrão da casa.
# Versão: tools/versao.txt ("<versionCode> <versionName>").
# Assinatura de release: KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS,
# KEY_PASSWORD no ambiente (Secrets do GitHub Actions). Sem essas
# variáveis, assina com chave debug (não instala por cima de release).
set -euo pipefail
SRC="$(cd "$(dirname "$0")/.." && pwd)"
read -r VC VN < "$SRC/tools/versao.txt"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/workspace/android-sdk}}"
BT="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)"; BT="${BT%/}"
AJAR="$SDK/platforms/android-34/android.jar"
test -f "$AJAR" || { echo "falta platform android-34 em $SDK"; exit 1; }
# Ícones launcher e botão de três traços são binários: no repositório
# viajam em base64 e são restaurados aqui se faltarem na árvore
# (confere os dois: launcher presente não garante o menu presente).
if [ ! -f "$SRC/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" ] \
   || [ ! -f "$SRC/app/src/main/res/drawable-nodpi/menu_tres_tracos.png" ]; then
  base64 -d "$SRC/tools/icones-launcher.tar.gz.b64" | tar xzf - -C "$SRC"
fi
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/gen" "$WORK/classes" "$WORK/dex" "$SRC/dist"
# assets/ pode não existir num checkout limpo (pasta vazia não vai ao
# git): só passa -A ao aapt2 se a pasta existir de verdade.
ASSETS_ARG=()
if [ -d "$SRC/app/src/main/assets" ]; then
  ASSETS_ARG=(-A "$SRC/app/src/main/assets")
fi
"$BT/aapt2" compile --dir "$SRC/app/src/main/res" -o "$WORK/res.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$AJAR" \
  --manifest "$SRC/app/src/main/AndroidManifest.xml" \
  ${ASSETS_ARG[@]+"${ASSETS_ARG[@]}"} "$WORK/res.zip" --java "$WORK/gen" \
  --custom-package com.victor.galeriav \
  --version-code "$VC" --version-name "$VN" \
  --min-sdk-version 26 --target-sdk-version 34
find "$SRC/app/src/main/java" "$WORK/gen" -name '*.java' > "$WORK/sources.txt"
javac -encoding UTF-8 -cp "$AJAR" -d "$WORK/classes" @"$WORK/sources.txt"
"$BT/d8" --release --min-api 26 --lib "$AJAR" --output "$WORK/dex" \
  $(find "$WORK/classes" -name '*.class')
(cd "$WORK/dex" && zip -q "$WORK/unsigned.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
OUT="$SRC/dist/GaleriaV-$VN.apk"
if [ -n "${KEYSTORE_PATH:-}" ]; then
  "$BT/apksigner" sign --ks "$KEYSTORE_PATH" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "pass:$KEYSTORE_PASSWORD" --key-pass "pass:$KEY_PASSWORD" \
    --out "$OUT" "$WORK/aligned.apk"
else
  echo "AVISO: sem chave de release, assinando debug (não instala por cima)"
  keytool -genkeypair -keystore "$WORK/debug.keystore" -alias debug \
    -keyalg RSA -keysize 2048 -validity 3650 -storepass android \
    -keypass android -dname "CN=debug" >/dev/null 2>&1
  "$BT/apksigner" sign --ks "$WORK/debug.keystore" --ks-key-alias debug \
    --ks-pass pass:android --key-pass pass:android \
    --out "$OUT" "$WORK/aligned.apk"
fi
"$BT/apksigner" verify --print-certs "$OUT" > "$WORK/certs.txt"; sed -n "1,2p" "$WORK/certs.txt"
"$BT/aapt2" dump badging "$OUT" > "$WORK/badging.txt"; sed -n "1p" "$WORK/badging.txt"
ls -lh "$OUT"
