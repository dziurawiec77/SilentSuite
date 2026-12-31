# SilentPocket 1.0.4-beta1

Made by **Maxi & Dżipiti Kapela** · Android 13+ (API 33+) · Build 7

First public SilentPocket beta in SilentSuite: an offline notebook and encrypted file vault with local PIN/password protection, optional biometric unlock, folder organization, file preview, offline PDF scans and reminders. Polish and English are supported.

## Download

- `SilentPocket-1.0.4-beta1-release.apk` — signed installable Android package.
- `SilentPocket-1.0.4-beta1-source.zip` — original audited standalone source archive; its test report is the stage-41 snapshot. The final stage-43 results are documented in the repository.
- `SilentPocket-1.0.4-beta1-SHA256SUMS.txt` — SHA-256 checksums for both.

## Verification

- 70/70 host unit/Robolectric tests passed for each of debug and release; no lint errors (10 debug and 8 release warnings).
- 10/10 debug instrumentation cases passed on Android 13 and 10/10 on Android 15 emulators. Signed release installed and reached the setup screen on both.
- Same-signer in-place upgrade (synthetic code 6 → released code 7) preserved the PIN and test note on Android 13. Android 15 upgrade result is unconfirmed.
- Physical phone coverage, including hardware biometrics and camera behavior, remains outstanding. The available raw instrumentation logs cover 15/20 tests; the final remaining cases were confirmed in the audit journal. See [the test report](https://github.com/dziurawiec77/SilentSuite/blob/e15027118c89e7c03546e1a82819732fe56c027f/SilentPocket/TEST_REPORT.md).

**Migration warning:** earlier 1.0.3 test builds have a different signing certificate. Do not uninstall a working installation or erase its data to force this update. Make and verify a full encrypted backup, keep it outside the phone and check a restore/merge on a separate device before removing anything. Reminders must be recreated. The release key cannot decrypt your data.

Application ID: `com.silentpocket.app`. Publisher certificate SHA-256: `055e1113af8ee610172b6bf98733f2047672741a99bb15894ce79e2c1c5c0946`. Future in-place updates require the same signing identity and an increased version code. Use beta software with test data and keep the originals of valuable files.

**Po polsku:** podpisana beta dla Androida 13 i nowszych, szczególnie sprawdzona na emulatorach Androida 13 i 15. Zobacz [instrukcję użytkownika](https://github.com/dziurawiec77/SilentSuite/blob/e15027118c89e7c03546e1a82819732fe56c027f/SilentPocket/USER_GUIDE_PL.md) oraz [listę prób na telefonie](https://github.com/dziurawiec77/SilentSuite/blob/e15027118c89e7c03546e1a82819732fe56c027f/SilentPocket/BETA_CHECKLIST_PL.md). Przed migracją z wersji testowej sprawdź kopię na drugim urządzeniu. 
