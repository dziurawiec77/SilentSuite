# Przygotowanie publikacji — 28.12.2026

- Wersja źródłowa 1.2.0 zachowuje numer 10200 i wariant wydawcy `pl.silentnote`.
- Dodano podpis autorów w ustawieniach, README i AUTHORS.md.
- Raport AUDYT.md i wyniki docs/testy odnoszą się do pierwotnego audytowanego wydania 1.2.0, przed zmianą podpisu autorów.
- APK zbudowano lokalnie za pomocą Kotlin 2.2.21, SDK 36, aapt2 i R8; Gradle nie rozwiązał wymaganej wtyczki. Powtórzono 30/30 testów JVM, zweryfikowano podpis, manifest, ZIP i wyrównanie. Nowych testów Robolectric, lint i prób na fizycznym telefonie nie wykonano. [Pobierz podpisany APK w Releases](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNote-v1.2.0).
- Klucz i hasło nie należą do źródeł. Stały certyfikat wydawcy ma odcisk SHA-256 `6c49f79ed08bcb7327d118e149d83f9fb7de05cad86ce0400645b12b01f3a338`.
- Licencji kodu nie wybierano za właściciela.

# SilentNote 1.3.0 — 31.12.2026

- Optional strong biometric unlock; existing password and encrypted .snote v1 retained. The public release keeps `pl.silentnote` and certificate SHA-256 `6c49f79ed08bcb7327d118e149d83f9fb7de05cad86ce0400645b12b01f3a338`; versionCode 10300. No network permissions, trackers or publisher secrets.
- Release compilation, 34/34 JVM and 30/30 Robolectric tests across API 33/35/36 passed; release lint 0 errors / 3 tool/target update warnings. The actual signed 1.2.0 and 1.3.0 APKs passed certificate, APK integrity/alignment and identity checks. Signed 1.3.0 SHA-256: `164e1b649e27af44c6e3dad81df7f8ac324153918226d1f46848e09bb344f852`.
- Device jobs did not start the Android emulators; the direct signed in-place upgrade test and positive biometric authentication remained unconfirmed at publication. Published as a pre-release; the 1.2.0 stable release is retained. No physical device testing is claimed. Back up the existing notebook, then install over the public 1.2.0 without uninstalling. A locally built variant with another ID or certificate is not an in-place update target.
- Previous audit (AUDYT.md) describes the earlier 1.2.0 source.
