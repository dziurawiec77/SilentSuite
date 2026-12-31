# SilentPocket 1.0.4-beta1 verification

30 December 2026 · Build 7 · com.silentpocket.app · Android 13 and later

**Signed candidate for beta testing.** All 70 host checks passed in each build variant. The Android instrumentation suite passed 10/10 on API 33 and 10/10 on API 35. Testing used virtual devices. Physical ARM64 phones remain to be checked.

## Automated results

| Check | Debug | Release |
| --- | ---: | ---: |
| JVM unit cases | 24/24 | 24/24 |
| Robolectric with Android 13, API 33 | 23/23 | 23/23 |
| Robolectric with Android 15, API 35 | 23/23 | 23/23 |
| Total executed per variant | **70/70** | **70/70** |
| Skips | 0 | 0 |
| Lint errors | 0 | 0 |
| Lint warnings | 10 | 8 |

These are the same cases across two build variants. Release unit tests use the release configuration on the host. Running the optimized, signed APK on a phone is a separate check. See the [build summary](reports/current/build.txt), [debug cases](reports/current/testDebugUnitTest.json) and [release cases](reports/current/testReleaseUnitTest.json).

- Data protection checks covered first use, creating a note, manual lock and reopen, session tokens, credential cooldown, concealment of a generated password after pause, clipboard expiry, notification privacy and local settings.
- Both API levels restored a [synthetic 1.0.3 backup](reports/current/legacy-103.txt) created with the earlier production code on the other API. The restored Polish text and file contents matched. No personal data was used. The Room v1 to v2 migration, pending drafts, rescue counts, failed writes, cancellation and rollback were exercised.
- File checks included a 21 MiB + 17 byte import, cancellation, copy, export, the partial-output warning and an invalid batch selection. Separate [host checks](reports/current/host-final.log) included a 32 MiB + 19 byte backup model, SQL, resource pairs, privacy text, manifest controls and test-runner fixtures with simulated ADB output.
- A [focused check](reports/current/closeguard.txt) found no remaining SQLite resources on either API after the test-owned service container was closed. This observation covers the tested UI scenario.

## Scan and PDF coverage

The first expanded run returned 68/70 in each variant. A [standalone framework probe](reports/current/pdf-framework.txt) reproduced the two failures without application code. A new PdfDocument in Robolectric 4.18.1 could not create the first page. The revised host cases cover two encrypted pages, reading, crop size, colour, empty scan rejection, cleanup and PNG. The Android instrumentation case checks PDF bytes, the filename, progress and rendering both pages. See the Android results below for PDF generation.

## Release package

The [APK verification](reports/current/verified-release.log) and [certificate report](reports/current/certificate.log) cover the release identity, v2 and v3 signatures, checks at API 33, 35 and 37, manifest and permissions. The release requests no internet, network-state or advertising permission. All 16 native libraries across ARM64, ARMv7, x86 and x86_64 passed the 16 KiB alignment checks. Packaging checks do not prove execution on 16 KiB hardware.

The [bundle and signing checks](reports/current/package-checks.txt) cover certificate continuity, AAB validation, binary comparison and split selection for two ARM64 profiles. The [runtime dependency tree](reports/current/dependencies.txt) and static APK checks found no recognized advertising or analytics SDK among the tested signatures. See [licenses](LICENSES.md) and [source changes](reports/current/source-changes.txt).

[Debug Lint](reports/current/lint-debug.txt) and [release Lint](reports/current/lint-release.txt) list the warnings. The version suffix beta1 is intentional. The conservative free-space check may reject a file that would fit after cache eviction. Some tools and libraries have new versions. The beta keeps the tested dependency versions of 1.0.3.

## Android device status

The release APK was installed on two clean AOSP automated test devices. Each installed file matched the SHA-256 digest of the signed beta. Both devices resumed the launcher and showed the expected title, both setup fields and the submit button. Subsequent instrumented tests use a separate debug installation. The [device summary](reports/current/android-devices.txt) lists the images and methods.

| Test | API 33 | API 35 |
| --- | :---: | :---: |
| Release APK installation, cold start and setup controls | PASS | PASS |
| firstRunNotesLockThemesAndNavigation | PASS | PASS |
| installedPackageDoesNotAskForNetworkOrAdvertisingPermissions | PASS | PASS |
| migratesVersionOneWithoutRewritingNotes | PASS | PASS |
| protectedNotebookSurvivesNewKeysSessionAndDetectsDamage | PASS | PASS |
| threeFailedAttemptsStartCredentialCooldown | PASS | PASS |
| largeImportCancellationCopyExportAndDamagedBlob | PASS | PASS |
| multiSelectIsAtomicAndTrashClearsAssociatedReminders | PASS | PASS |
| portableRestoreWithNewKeystoreAndCancelledReplace | PASS | PASS |
| offlineScanProducesTwoPdfPagesAndImagePreview | PASS | PASS |
| exifOrientationAndDamagedPdfDoNotPreventNextPreview | PASS | PASS |

The signed APK was also tested as an update over a private copy of this beta with a lower version code. This exercise checks Android package acceptance, an unchanged UID and first installation time, the existing PIN and the content of a saved note. Results on API 33 and API 35 are **PASS** and **pending**, respectively. The internal fixture is not distributed. Version 1.0.3 used a different signing certificate and requires a separate backup migration.

The [device summary](reports/current/android-devices.txt) lists the available AndroidJUnitRunner logs and APK checksums. The two fast cases on each API were confirmed in an earlier run; its original logs were lost during a workspace reset. The final audit journal records the two API 33 fast cases rerun successfully (stage 42) and the API 35 restore case returning OK (1 test), with method codes verified (stage 43). The source archive was saved at stage 41, so the retained raw logs cover 15/20 methods; no missing logs have been reconstructed. The API 35 in-place update exercise has no confirmed result. The first run of the separate update helper on API 33 expected the existing-note heading on a new note. The helper was corrected to find the editor by its Done action and text fields.

Early boot attempts without KVM hit a watchdog. With an instruction-based clock the initial API 35 UI test reached its 120 second wait limit after PIN submission. The initial API 33 run was interrupted. The revised test scrolls the form into view, checks that the submit button is enabled, reports visible errors and accepts a longer wait on software emulators. No app timeout or credential protection was changed. Only completed checks are credited.

Use the [build guide](BUILD.md) and [Polish checklist](BETA_CHECKLIST_PL.md). Outstanding hardware checks include the signed release on ARM64, biometric unlock, screen locking, physical camera scans, reminders after reboot, document providers and a restore on another phone. Verify an in-place update with the next build signed by the same publisher. Keep installations with valuable data intact.
