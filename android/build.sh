#!/usr/bin/env bash
# Builds the Piper app without Gradle, with the Debian/Ubuntu Android tools:
#   sudo apt-get install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 openjdk-17-jdk-headless
# Third-party pieces go in android/third_party/ (git-ignored) -- run ./fetch_deps.sh once.
# Signing: KEYSTORE / KS_PASS env vars (default: android/piper-release.keystore, created on first run).
#   Keep that keystore safe: Android only installs an update over an app signed with the same key.
set -euo pipefail
cd "$(dirname "$0")"
SDK=${ANDROID_SDK:-/usr/lib/android-sdk}
JAR=$SDK/platforms/android-23/android.jar
DX=$SDK/build-tools/debian/dx
TP=third_party
KEYSTORE=${KEYSTORE:-piper-release.keystore}
KS_PASS=${KS_PASS:-android}
[ -f "$TP/jna/classes.jar" ] && [ -d "$TP/vosk-src/org/vosk" ] && [ -f "$TP/lib/armeabi-v7a/libvosk.so" ] || { echo "Missing third_party files: run ./fetch_deps.sh"; exit 1; }

rm -rf build && mkdir -p build/gen build/classes build/apk/lib build/apk/assets
# the face page ships inside the app as a fallback; the live copy comes from the update server
cp ../tablet/mabu_face.html build/apk/assets/face.html
cp assets/bridge.html build/apk/assets/bridge.html
cp assets/THIRD_PARTY_NOTICES.txt build/apk/assets/THIRD_PARTY_NOTICES.txt

aapt2 compile --dir res -o build/res.zip
aapt2 link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml --java build/gen build/res.zip
# Java 8 bytecode, no lambdas (the legacy dx dexer can't handle invokedynamic)
javac -nowarn --release 8 -cp "$JAR:$TP/jna/classes.jar" -d build/classes \
  $(find src build/gen "$TP/vosk-src" -name '*.java')
( cd build/classes && jar xf "../../$TP/jna/classes.jar" com )
"$DX" --dex --min-sdk-version=21 --output=build/apk/classes.dex build/classes
cp -r "$TP/lib/armeabi-v7a" build/apk/lib/
cp build/base.apk build/unsigned.apk
( cd build/apk && zip -qr ../unsigned.apk classes.dex assets lib )
zipalign -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias piper -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -dname "CN=Piper companion" >/dev/null
  echo "Created a new signing key: $KEYSTORE (back it up!)"
fi
apksigner sign --ks "$KEYSTORE" --ks-key-alias piper --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --min-sdk-version 21 --out build/piper.apk build/aligned.apk
apksigner verify build/piper.apk && echo "Built android/build/piper.apk"
