# Przygotowanie publikacji — 28.12.2026

- Wersja źródłowa 1.2.0 zachowuje numer 10200 i wariant wydawcy `pl.silentnote`.
- Dodano podpis autorów w ustawieniach, README i AUTHORS.md.
- Raport AUDYT.md i wyniki docs/testy odnoszą się do pierwotnego audytowanego wydania 1.2.0, przed zmianą podpisu autorów.
- APK zbudowano lokalnie za pomocą Kotlin 2.2.21, SDK 36, aapt2 i R8; Gradle nie rozwiązał wymaganej wtyczki. Powtórzono 30/30 testów JVM, zweryfikowano podpis, manifest, ZIP i wyrównanie. Nowych testów Robolectric, lint i prób na fizycznym telefonie nie wykonano. [Pobierz podpisany APK w Releases](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNote-v1.2.0).
- Klucz i hasło nie należą do źródeł. Stały certyfikat wydawcy ma odcisk SHA-256 `6c49f79ed08bcb7327d118e149d83f9fb7de05cad86ce0400645b12b01f3a338`.
- Licencji kodu nie wybierano za właściciela.
