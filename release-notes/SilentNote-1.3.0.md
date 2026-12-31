**Made by Maxi & Dżipiti Kapela**

SilentNote is an offline encrypted notebook for Android 13 and later. This update adds optional strong biometric unlock using the Android system prompt and Android Keystore.

- Biometric access is disabled by default; enable it in Settings after confirming the existing master password.
- Existing password, encrypted .snote format, application ID and publisher certificate are unchanged. Version code: 10300. No trackers or network permissions added.
- Back up and verify your existing notebook first. Install the signed APK over the public 1.2.0 without uninstalling it. Local builds with different package IDs/signatures require .snote export and import instead.
- 34 JVM tests and 30 Robolectric UI tests on API 33/35/36 passed; release lint reported no errors. Both signed APKs passed integrity, signing identity and APK structure checks. The complete in-place upgrade test and successful biometric authentication on an actual Android environment are not confirmed at publication due to emulator startup issues. This is a pre-release; the 1.2.0 stable release remains available.

**Po polsku:** Wersja dodaje biometrię (domyślnie wyłączoną). W ustawieniach potwierdź dotychczasowe hasło i skorzystaj z systemowego okna biometrii. Zrób kopię .snote i zainstaluj APK bez odinstalowywania poprzedniej publicznej wersji. Zachowaj hasło główne.

Download the APK and optionally verify its SHA-256 using the accompanying checksum.
