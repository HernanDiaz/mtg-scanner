#!/usr/bin/env bash
# Evalúa el reconocimiento de páginas de carpeta (varias cartas por foto) en el emulador/móvil.
# Uso (Git Bash):  tools/run_binder_eval.sh [subconjunto] [lado_máximo]
#   Por defecto: testset/binder (tools/make_binder_pages.py) a 4000 px.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/d/AndroidStudio/jbr}"
export MSYS_NO_PATHCONV=1
ADB="${ANDROID_HOME:-/d/AndroidSdk}/platform-tools/adb.exe"
PKG=com.hernan.mtgscanner
FILES=/sdcard/Android/data/$PKG/files
s="${1:-binder}"
maxside="${2:-4000}"

./gradlew -q assembleDebug assembleDebugAndroidTest
"$ADB" install -r -t app/build/outputs/apk/debug/app-debug.apk >/dev/null
"$ADB" install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null

local_sum=$(md5sum < "testset/$s/labels.csv" | cut -d' ' -f1)
remote_sum=$("$ADB" shell "md5sum $FILES/testset/$s/labels.csv 2>/dev/null" | tr -d '\r' | cut -d' ' -f1 || true)
if [ "$local_sum" != "$remote_sum" ]; then
  echo "Copiando testset/$s..."
  "$ADB" shell "rm -rf $FILES/testset/$s; mkdir -p $FILES/testset"
  "$ADB" push -q "testset/$s" "$FILES/testset/" >/dev/null
fi
"$ADB" shell am instrument -w -e class $PKG.BinderEval -e subset "$s" -e maxside "$maxside" \
  $PKG.test/androidx.test.runner.AndroidJUnitRunner | tail -1
mkdir -p build/eval
for f in binder_$s.tsv binder_${s}_summary.tsv; do "$ADB" pull -q "$FILES/$f" build/eval/; done
echo "== $s ($maxside px)"; cat "build/eval/binder_${s}_summary.tsv"
