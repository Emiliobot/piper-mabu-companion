# Third-party notices

The Piper Android app (`android/`, and the APK on the Releases page) bundles these open-source libraries.
Everything else in this repository is under the MIT licence in [LICENSE](LICENSE).

| Library | Version | Used for | Licence |
|---|---|---|---|
| [Vosk API](https://github.com/alphacep/vosk-api) (Java bindings and `libvosk.so`) | 0.3.45 | on-device wake word | Apache License 2.0 |
| [JNA – Java Native Access](https://github.com/java-native-access/jna) | 5.13.0 | loads the Vosk native library | Apache License 2.0 (JNA is dual-licensed Apache 2.0 / LGPL 2.1; used here under Apache 2.0) |

The full Apache License 2.0 text is in [licenses/Apache-2.0.txt](licenses/Apache-2.0.txt).
Copyright in each library belongs to its authors (Alpha Cephei Inc. and contributors; Timothy Wall and the JNA contributors).

Not bundled: the small English Vosk speech model is downloaded by the app on first run from
[alphacephei.com](https://alphacephei.com/vosk/models) and is distributed under its own licence (Apache 2.0).
