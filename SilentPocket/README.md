# SilentPocket

**1.0.4-beta1 · Android 13+ · Made by Maxi & Dżipiti Kapela**

SilentPocket is an offline notebook and private file vault. Keep notes in folders, scan pages to a PDF, preview supported files and set reminders with generic notifications. Choose Polish or English and a system, light, dark or AMOLED theme.

## Trying the beta

Use a test device or a clean profile on a separate device. Keep the originals of important files. This beta targets Android 13 and later, with priority on Android 13 and 15. See the [test report](TEST_REPORT.md) for the exact coverage.

1. Install the signed APK from the [SilentPocket beta pre-release](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentPocket-v1.0.4-beta1). Set a local PIN or password. No sign-in is required.
2. Try a sample note, lock the app and unlock it. Test a file import and export using copies.
3. Create a full encrypted backup with its own password. Use **Verify backup** and try a merge on the second device. Check text, folders, file contents and trash. A rescue backup may omit data. Reminders stay local.

**Coming from a test build** — 1.0.3 and this beta have different certificates. Keep the old installation. Use its full backup, verify the backup and confirm the restore on a separate device before removing anything. Uninstalling or clearing storage can permanently remove access to local data. The release signing key cannot decrypt a vault or recover a forgotten backup password.

## Privacy and source

The app requests no internet or advertising permission. Android handles biometrics, document selection, camera access and notifications. A chosen document provider can use its own cloud sync. A normal file export leaves an unencrypted copy outside the vault.

- [Instrukcja po polsku](USER_GUIDE_PL.md) · [Próby na telefonie](BETA_CHECKLIST_PL.md)
- [Privacy policy](PRIVACY_POLICY_EN.md) · [Polityka prywatności](PRIVACY_POLICY_PL.md)
- [Build and tests](BUILD.md) · [Release notes](RELEASE.md) · [Changes](CHANGELOG.md)
- [Protection and limitations](SECURITY.md) · [Technical notes](TECHNICAL.md) · [Third-party licenses](LICENSES.md)

The application ID is `com.silentpocket.app`. This directory is an independent Gradle project. The public certificate fingerprint is in [signer.sha256](signer.sha256). Keep signing credentials outside version control. No license for the original SilentPocket code has been selected by its authors.
