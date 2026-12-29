# SilentGallery 1.0-beta1 — public release

**Made by Maxi and Dżipiti Kapela** · 29.12.2026 · beta (not stable)

The audited archive was checked before publication (110/110 SHA-256 entries). Its application sources, manifest and resources remain unchanged. The APK was rebuilt with the pinned Android/Kotlin toolchain and signed locally with the existing SilentGallery release key instead of Astra's test key. All four non-signature APK entries are byte-for-byte identical to the audited test APK: `classes.dex`, `AndroidManifest.xml`, `resources.arsc`, `res/drawable/logo.xml`.

## Release identity

- Package ID: `pl.silentgallery.beta1` — preserve in future beta and stable updates.
- versionName: `1.0-beta1`; versionCode: `5` (increase to at least 6 for the next update).
- minSdk 31 (Android 12); targetSdk 37.
- Release certificate SHA-256: `f66d3747792f50b1af12f754577fd217ae78e854a7ff2f3397ae3a6847f984a1`.
- Signed APK SHA-256: `95dccbb17202f1ccdf1cc53d171cfb740af301b12a02df0d4d3e0635e178a9d1`.
- The public certificate is `release-certificate.pem`. Private key/password remain outside GitHub; local release signing instructions are in README.md.

## Installation and updates

Download **SilentGallery-1.0-beta1-release.apk** from GitHub Releases. An older alpha with a different package ID can coexist. Export a verified `.sg` archive from that alpha; restore into the empty beta before creating a vault. Astra's test-signed beta has the SAME package ID but a DIFFERENT certificate, so Android will reject an in-place replacement. If it is installed, export and verify the `.sg` backup and retain the original media first. Only after verifying recovery on a separate empty test profile/device should you uninstall the test-signed beta, install the release and restore before creating a vault. Never remove the only copy of your data. Once the release-signed APK is installed, updates with the same package and release certificate and a higher versionCode install over it. Users do not need a private key on their phones.

## Verification

- Fresh build: all 12 dependency/toolchain checks passed; APK signature, ZIP and alignment, DEX checksum, manifest and signatures for API 33/35/37 passed.
- No declared permissions, including INTERNET; no network/tracker indicators in the supplied DEX scan. This is a static check, not a guarantee of absolute security.
- Fresh JVM regression tests passed (including alpha4 fixture, password rotation, corruption, interruption, export and deletion failure).
- Fresh stress test: 1,000 notes, 67,108,987 bytes, ten seek positions, restore and exact export; passed.
- Fresh interruption tests: all four scenarios passed recovery; residual files remain a known disk-space limitation.
- Fresh MP4/M4A/TXT tests: byte-identical restored exports; 96 video and 173 audio frame checksums equal after FFmpeg decoding.
- The prior upstream audit reports 31/31 Robolectric tests and emulator tests on APIs 33, 35, 37; these were not independently rerun on an emulator for this publication. Physical-device testing remains open, especially media playback and system file providers. Use expendable media and keep automatic original deletion disabled during testing.

Original audit records are retained in `Audyt.md` and `evidence/`. They describe the TEST-signed artifact and its original SHA-256, not the public certificate. `evidence/publication-*.txt` records the new local checks. The application UI has not been changed to preserve the audited code; author credit is present in project documentation and will be added to UI in a separate cosmetic update. No license for the project's own code was selected on behalf of the owner; dependency license files are retained.
