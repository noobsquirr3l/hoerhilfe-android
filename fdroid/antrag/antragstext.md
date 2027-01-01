<!-- Text für den Merge Request bei https://gitlab.com/fdroid/fdroiddata, Titel: „New app: Tabletop Hearing“.
     Vor dem Einreichen: die Stelle mit TODO ausfüllen und Version, versionCode und commit in der .yml auf den neuesten Stand bringen.
     Die Checkliste aus der Vorlage von F-Droid bleibt darunter stehen und wird dort abgehakt. -->

## Abstract for new app inclusion

### Functions and usage

Tabletop Hearing turns an Android phone and a pair of wired headphones into a conversation helper for the kitchen table. The phone lies on
the table and listens; the app reduces background noise, makes voices louder and clearer and plays them straight to the headphones. After a
short reading sample it can also take the wearer's own voice out, so they do not hear themselves booming in their ears.

Everything runs on the phone. The app has no internet permission, no telemetry, no ads and no account, and it never stores sound. It is not
a medical device. Screenshots are in `fastlane/metadata/android/en-US/images/phoneScreenshots`.

### Why this app, and what is unique

Hearing aids are expensive, but many people already own an old phone and wired headphones. The part I have not found in another free app is
the removal of the wearer's own voice while everybody else at the table stays audible, done offline on the phone.

### Notes for reviewers

- **Six months in public:** the repository has been public since 27 December 2026. TODO: either submit after 27 June 2027, or link the
  feedback from real users here ("proven to have some users").
- **Reproducible build:** enabled with `Binaries` and `AllowedAPKSigningKeys`. `fdroid build` with fdroidserver 2.4.6 reproduced the
  published APK of 0.29. `-Poffiziell` builds the real application ID without our key, `-PnurHandy` builds arm64 only.
- **`scanignore`:** the three files are neural network weights, not executable code:
  - `rauschfilter.bin`: unmodified `DeepFilterNet3_ll_onnx.tar.gz` from https://github.com/Rikorose/DeepFilterNet (MIT/Apache-2.0)
  - `deep_filter_mobile_model`: the DeepFilterNet3 model with two values changed in `config.ini` (MIT/Apache-2.0)
  - `stimmen_skala.bin`: our own table of numbers for comparing voice fingerprints (Apache-2.0)
- **Other networks:** `stimmerkennung.onnx` is CAM++ from 3D-Speaker (Apache-2.0). `stimme_entfernen.onnx` is our own network, trained on
  LibriSpeech, MUSAN and DEMAND (CC BY 4.0). Sources and licences are listed in the README.
- **Prebuilt libraries** come from Maven Central and Google Maven only: AndroidDeepFilterNet (Apache-2.0), ONNX Runtime (MIT), Oboe
  (Apache-2.0). ONNX Runtime stays at 1.23.2 on purpose, because 1.32 reports usage data to Microsoft.
- **Made with AI:** idea, decisions and listening tests come from a human; the code was written and our own network trained with Claude
  (Anthropic). The README says so too.
