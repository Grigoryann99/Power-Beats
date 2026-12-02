# Offline caption runtime

These are unmodified official Maven Central artifacts. The local repository is restricted to their two groups and uses POM metadata only so builds remain offline and reproducible.

| Dependency | Source | SHA256 (AAR) |
| --- | --- | --- |
| Vosk Android 0.3.75 | https://repo.maven.apache.org/maven2/com/alphacephei/vosk-android/0.3.75/ | ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad |
| JNA 5.18.1 | https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.18.1/ | 7f053e3ec99e14dd71259c82c1c8a02738d64a13c31226b2acc170f3060951e0 |

The Vosk project Android demo currently declares these versions: https://github.com/alphacep/vosk-android-demo/blob/master/app/build.gradle . Both AARs contain 16 KB aligned arm64-v8a / x86_64 libraries. The app ABI filters discard 32-bit libraries. Keep JNA method names and Vosk names for native mappings when shrinking.

The original English model archive is in core-media/src/main/assets/captions, together with its per-file manifest, Apache 2.0 text, JNA dual-license notice, and attribution. The app uses JNA under its Apache 2.0 option. The model is vosk-model-small-en-us-0.15 from https://alphacephei.com/vosk/models . Model extraction verifies every file against the manifest before publishing a completion marker.

No network endpoint, microphone permission, audio recording or Android SpeechRecognizer is used by this feature. Only imported source audio is decoded. First run expands approximately 71 MB into private storage. Recognition quality is that of the bundled small English model; it is not Meta Edits' engine.
