#!/bin/bash
# Builds ServerYab.apk without Gradle / Android Studio.
#
# Needs (Ubuntu/Debian):
#   sudo apt-get install -y openjdk-17-jdk aapt dalvik-exchange android-sdk-platform-23 apksigner zipalign unzip zip curl
#
# Signing: set KEYSTORE, KS_PASS and KS_ALIAS to sign with your own key.
# Updates only install over an existing app if they are signed with the SAME key.
set -euo pipefail
cd "$(dirname "$0")"

AJ=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
KEYSTORE=${KEYSTORE:-release.jks}
KS_PASS=${KS_PASS:-serveryab123}
KS_ALIAS=${KS_ALIAS:-serveryab}

./scripts/fetch-libxray.sh

if [ ! -f "$KEYSTORE" ]; then
  echo "No keystore found -> creating a NEW one at $KEYSTORE (keep it safe; don't commit it)"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KS_PASS" -keypass "$KS_PASS" -alias "$KS_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=ServerYab, O=ServerYab, C=IR"
fi

rm -rf build && mkdir -p build/gen build/classes
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$AJ" -F build/res.apk
javac --release 8 -encoding UTF-8 -nowarn -d build/classes -cp "$AJ:libs/libxray-classes.jar" \
  -sourcepath src:build/gen $(find src build/gen -name "*.java")
(cd build/classes && unzip -q -o ../../libs/libxray-classes.jar -x 'META-INF/*')
dalvik-exchange --dex --min-sdk-version=21 --output=build/classes.dex build/classes
cp build/res.apk build/unsigned.apk
zip -j -q build/unsigned.apk build/classes.dex
(cd native && zip -q -r -9 ../build/unsigned.apk lib)
zipalign -f -p 4 build/unsigned.apk build/aligned.apk
apksigner sign --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --min-sdk-version 21 --out build/ServerYab.apk build/aligned.apk
apksigner verify build/ServerYab.apk
echo "OK -> build/ServerYab.apk"
