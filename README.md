# SilentSuite

**Made by Maxi & Dżipiti Kapela**

A collection of independent, privacy-minded Android apps, developed as a hobby project. Each app has its own source code, build instructions, application ID, release history and signing key. No user account is required. SilentNews uses the network to retrieve feeds; the other apps are designed to work locally.

## Apps

| App | Version | Android | Description |
| --- | --- | --- | --- |
| [SilentNote](SilentNote/) | 1.3.0 · pre-release | 13+ | Local encrypted notebook with folders, search, optional biometric unlock and .snote backups. [1.3.0 signed APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNote-v1.3.0) · [1.2.0 stable](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNote-v1.2.0). |
| [SilentMonitor](SilentMonitor/) | 1.0-alpha2 | 12+ | Local device information, battery and diagnostic tools. [Signed APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentMonitor-v1.0-alpha2). |
| [SilentNews](SilentNews/) | 1.0-alpha2 | 12+ | RSS/Atom reader with manual refresh, bookmarks and portable OPML lists. [Signed APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNews-v1.0-alpha2). |
| [SilentGallery](SilentGallery/) | 1.0-beta1 | 12+ | Private encrypted vault for photos, videos, audio, text files and notes. [Signed APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentGallery-v1.0-beta1). |
| [SilentPocket](SilentPocket/) | 1.0.4-beta1 | 13+ | Offline notebook and encrypted file vault with PIN/password protection, optional biometrics, PDF scans, reminders and portable encrypted backups. [Beta release](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentPocket-v1.0.4-beta1) · [Test report](SilentPocket/TEST_REPORT.md). |

**[All releases](https://github.com/dziurawiec77/SilentSuite/releases)**

## Installation and updates

Download the matching signed APK from Releases. You do not need a private signing key on your phone. Keep a verified backup before replacing a test installation. Android accepts in-place updates when the application ID and signing identity match and the version code increases. Earlier test builds may use different certificates: do not uninstall or clear an app containing your only copy of important data. Follow the individual migration instructions.

Alpha and beta builds are intended for testing. SilentPocket's signed beta started on both Android 13 and 15 emulators; the separate debug instrumentation suite passed 10/10 on each. See its test report for scope, retained logs and outstanding physical-device checks. Automated checks are not a guarantee of security or compatibility on every phone.

## Privacy, licensing and development

Publisher keys, passwords and other signing credentials are kept outside the public repository. Every app is an independent Gradle project. Follow its README to build and test it. SilentNote's nested workflow files are templates from its previous repository; GitHub Actions does not run them automatically from that directory. Workflows require review and path adjustments before activation. No signing secrets are configured in GitHub.

Third-party libraries retain their own licenses. The authors have not yet selected a common license for their original code; public source access does not itself grant an open-source license.

## Po polsku

SilentSuite to rodzina niezależnych aplikacji na Androida, rozwijana hobbystycznie z naciskiem na prywatność. Każda ma własny kod, instrukcję budowania i klucz wydawniczy. Nie wymagamy konta użytkownika; SilentNews pobiera kanały z internetu, pozostałe aplikacje działają lokalnie.

Podpisane instalatory znajdują się w [Releases](https://github.com/dziurawiec77/SilentSuite/releases). Przed zmianą instalacji sprawdź kopię danych. Wersje alfa i beta służą do prób. SilentPocket jest przeznaczony dla Androida 13+, z priorytetem Androida 13 i 15; szczegóły testów i bezpiecznej migracji znajdują się w [dokumentacji aplikacji](SilentPocket/).
