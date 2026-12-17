#!/usr/bin/env bash
# Fetches the two open-source libraries the app needs into third_party/ (git-ignored):
#   Vosk 0.3.45 (Apache-2.0)  -- Java bindings + armeabi-v7a libvosk.so, for the on-device wake word
#   JNA 5.13.0 (Apache-2.0/LGPL-2.1) -- classes.jar + armeabi-v7a libjnidispatch.so, used by Vosk
set -euo pipefail
cd "$(dirname "$0")"
TP=third_party; rm -rf "$TP" && mkdir -p "$TP/lib/armeabi-v7a" "$TP/jna" "$TP/tmp"
git clone -q --depth 1 --branch v0.3.45 --filter=blob:none --sparse https://github.com/alphacep/vosk-api "$TP/tmp/vosk-api"
git -C "$TP/tmp/vosk-api" sparse-checkout set android/lib/src/main/java/org/vosk
mkdir -p "$TP/vosk-src/org/vosk"
cp "$TP/tmp/vosk-api/android/lib/src/main/java/org/vosk/"*.java "$TP/vosk-src/org/vosk/"   # not the org.vosk.android helpers
curl -sSL -o "$TP/tmp/vosk.zip" https://github.com/alphacep/vosk-api/releases/download/v0.3.45/vosk-android-0.3.45.zip
unzip -q -j -o "$TP/tmp/vosk.zip" armeabi-v7a/libvosk.so -d "$TP/lib/armeabi-v7a"
git clone -q --depth 1 --branch 5.13.0 --filter=blob:none --sparse https://github.com/java-native-access/jna "$TP/tmp/jna"
git -C "$TP/tmp/jna" sparse-checkout set dist
unzip -q -o "$TP/tmp/jna/dist/jna.aar" -d "$TP/tmp/jna-aar"
cp "$TP/tmp/jna-aar/classes.jar" "$TP/jna/classes.jar"
cp "$TP/tmp/jna-aar/jni/armeabi-v7a/libjnidispatch.so" "$TP/lib/armeabi-v7a/"
rm -rf "$TP/tmp"; echo "third_party ready"
