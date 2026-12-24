#!/usr/bin/env bash
# Сборка APK без Gradle: aapt2 + javac + d8 + apksigner.
# Нужны JDK 17+ и Android SDK (ANDROID_HOME) с platforms;android-35 и build-tools;35.0.0.
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:?задайте ANDROID_HOME}
BT=$SDK/build-tools/35.0.0; JAR=$SDK/platforms/android-35/android.jar
OUT=build/apk; rm -rf $OUT; mkdir -p $OUT/{gen,cls,res}
$BT/aapt2 compile --dir res -o $OUT/res
$BT/aapt2 link -o $OUT/unsigned.apk -I $JAR --manifest AndroidManifest.xml --java $OUT/gen \
  --min-sdk-version 26 --target-sdk-version 35 --version-code 1 --version-name 1.0 $OUT/res/*.flat
javac -nowarn -encoding UTF-8 --release 8 -cp $JAR -d $OUT/cls $(find src $OUT/gen -name '*.java')
$BT/d8 --release --min-api 26 --lib $JAR --output $OUT $(find $OUT/cls -name '*.class')
(cd $OUT && zip -q -j unsigned.apk classes.dex)
$BT/zipalign -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk
# Ключ в репозиторий не кладём. Чтобы обновления ставились поверх, сохраните свой и задайте KEYSTORE.
KS=${KEYSTORE:-$HOME/.android/debug.keystore}
[ -f "$KS" ] || { mkdir -p "$(dirname "$KS")"; keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"; }
$BT/apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --out $OUT/Ambilight.apk $OUT/aligned.apk
echo "OK: $PWD/$OUT/Ambilight.apk"
