# Android app (Piper wrapper)

The app is a thin native wrapper around `tablet/mabu_face.html`:
a full-screen WebView served from `http://127.0.0.1:47321`, plus native pieces the old WebView can't do itself:
microphone recording with voice-activity endpointing, the on-device Vosk wake word, Groq/Google speech-to-text,
Google Cloud text-to-speech playback, settings import, and self-update from the PC update server.

Ready-to-install builds are on the [Releases](../../../releases) page.

## About this source
The original source was lost with its build workspace, so `src/` was **recovered from the v1.49 build** by decompiling it.
The few methods the decompiler mangled (the wake-word loop, on-device dictation, the model download, `netInfo` and the
HTTP helper threads) were rewritten by hand; elsewhere variable names are the decompiler's (`str2`, `i3`, ...).
Builds from this source (v1.50 and v1.51) have been installed and run on the Mabu's tablet.

## Building (no Gradle)
```
sudo apt-get install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 openjdk-17-jdk-headless
./fetch_deps.sh      # Vosk 0.3.45 + JNA 5.13.0 into third_party/ (git-ignored)
./build.sh           # -> build/piper.apk
```
`build.sh` copies `../tablet/mabu_face.html` into the app as its built-in fallback page, compiles with
`javac --release 8` (no lambdas: the legacy `dx` dexer can't handle them), and signs with `piper-release.keystore`
(created on first run; set `KEYSTORE` / `KS_PASS` to use your own). **Keep your keystore**: Android only installs an
update over an app signed with the same key.

## Licences of bundled libraries
- [Vosk](https://github.com/alphacep/vosk-api) — Apache 2.0
- [JNA](https://github.com/java-native-access/jna) — Apache 2.0 / LGPL 2.1 (used under Apache 2.0)

Full notices: [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md) (also inside the APK as `assets/THIRD_PARTY_NOTICES.txt`).
