# SilentNote 1.3.0

**Made by Maxi & Dżipiti Kapela**

[Pobierz podpisaną wersję 1.3.0 (pre-release)](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNote-v1.3.0). [Poprzednie wydanie stabilne 1.2.0](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNote-v1.2.0).

1.3.0: kompilacja, 34 testy JVM, 30 testów Robolectric (API 33/35/36), lint bez błędów i weryfikacja podpisu APK zaliczone. Pełny test aktualizacji na emulatorze i pozytywny test biometrii nie są jeszcze potwierdzone; zobacz [PUBLICATION-NOTE.md](PUBLICATION-NOTE.md).

Polski notes na Androida 13 i nowsze wersje. Zapisuje notatki w zaszyfrowanym pliku na urządzeniu. Nie wymaga konta, dostępu do internetu ani zgody na odczyt pamięci całego telefonu.

![Wizualizacja dwóch motywów z przykładowymi notatkami](docs/motywy.png)

Po pierwszej instalacji notes jest pusty. Wersję sprawdzisz u dołu ekranu ustawień. Jedyne uprawnienie aplikacji to USE_BIOMETRIC; nie ma uprawnień sieciowych.

## Aktualizacja publicznego wydania 1.2.0 → 1.3.0

Publiczne pakiety mają ten sam identyfikator `pl.silentnote` i wymagają tego samego certyfikatu wydawcy. Kod wersji rośnie z 10200 do 10300. Zainstaluj podpisany APK jako aktualizację, bez odinstalowywania. Wcześniej wyeksportuj i sprawdź kopię .snote. Biometria jest domyślnie wyłączona, dotychczasowe hasło i format danych działają bez migracji.

W **Ustawienia → Odblokowanie biometryczne** wybierz „Włącz biometrię”, potwierdź hasło notesu i silną biometrię Androida. Po zablokowaniu możesz użyć przycisku „Odblokuj biometrycznie” lub hasła. Hasło jest nadal potrzebne do kopii oraz ponownej konfiguracji po zmianie biometrii. Zmiana hasła lub potwierdzone odtworzenie kopii wyłącza biometrię; nie jest ona przenoszona między urządzeniami.

## English summary

An offline encrypted notebook for Android 13+. Version 1.3.0 adds optional device-local strong biometric unlock through Android Keystore and the system BiometricPrompt. The existing master password and encrypted .snote format remain unchanged. Back up your notebook before updating. Biometric access is not part of portable backups and must be enabled again after a password change, restore, or biometric enrollment change.

## Przenoszenie notatek z lokalnych wcześniejszych wersji

**Zachowaj starą aplikację, dopóki nie sprawdzisz treści w nowej.** Lokalne wydanie 1.2.0 ma identyfikator `pl.silentnote.local`. Wcześniejszy lokalny pakiet 1.1.0 miał identyfikator `pl.silentnote.beta110`. Android przechowuje ich dane osobno.

1. W starym notesie wejdź w ustawienia i wybierz **Eksportuj .snote**. Wskaż nowy plik lokalny lub USB. Ponownie odblokuj notes, potwierdź zapis i poczekaj na komunikat o sprawdzeniu kopii.
2. Zainstaluj aktualne podpisane wydanie SilentNote. Na ekranie startowym wybierz **Przywróć kopię**, wskaż plik i podaj hasło obowiązujące w chwili eksportu.
3. Porównaj liczbę wpisów, potwierdź przywrócenie i sprawdź kilka notatek, foldery oraz kosz. Zablokuj notes i otwórz go jeszcze raz.
4. Zachowaj sprawdzoną kopię w bezpiecznym miejscu. Nie usuwaj starej aplikacji, jeśli import się nie udał.

Jeśli nowy notes jest już utworzony, skorzystaj z **Importuj .snote** w ustawieniach. Najpierw wyeksportuj jego zawartość do osobnego pliku. **Import zastępuje cały notes wraz z hasłem, ustawieniami pisma i czasem blokady.** Nie scala wpisów. Motyw jasny lub ciemny pozostaje lokalnym ustawieniem aplikacji.

## Użytkowanie

- Wybierz hasło zawierające co najmniej 16 znaków. Maksymalna długość pola wynosi 256 jednostek UTF-16. Niektóre emoji zajmują dwie jednostki. Starsze kopie nadal otworzysz dotychczasowym hasłem.
- **Nie ma funkcji resetu hasła.** Po zmianie hasła wykonaj nowy eksport. Dotychczasowe kopie wymagają poprzedniego hasła.
- Szukaj po tytule i treści. Do notatki możesz przypisać folder i przypiąć ją na początku listy. Kosz wlicza się do limitów 2048 notatek i 4 MiB zaszyfrowanych danych.
- Po zakończeniu pisania odczekaj na **Zapisano** lub użyj **Zapisz i wróć**. Przy błędzie pozostań w edytorze, zwolnij miejsce i ponów zapis. Blokada i przejście do tła zamykają sesję nawet po awarii zapisu. Niezapisana treść może wtedy przepaść.
- Okno wyboru pliku obsługuje Android. Wybranie dostawcy chmurowego może wysłać zaszyfrowaną kopię do sieci.

Opis formatu znajduje się w [SECURITY.md](SECURITY.md). Wyniki testów i ograniczenia zebrano w [AUDYT.md](AUDYT.md).

## Budowanie

Wymagane są JDK 17, Android SDK 36, Build Tools 35.0.0 i 36.0.0, narzędzia wiersza poleceń SDK, Bash oraz Python 3. Ustaw `ANDROID_HOME`. W katalogu głównym projektu uruchom poniższe polecenia.

```bash
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/build-tools/36.0.0:$PATH"
sha256sum -c ci/wrapper.sha256
python3 ci/version.py
./gradlew clean testDebugUnitTest lintDebug lintRelease assembleDebug assembleRelease
python3 ci/check.py app/build/outputs/apk/debug/app-debug.apk debug
python3 ci/check.py app/build/outputs/apk/release/app-release-unsigned.apk unsigned
```

W pliku `VERSION` podaj numer w formacie `major.minor.patch`. Dwa ostatnie człony mają zakres od 0 do 99. Gradle i narzędzia CI obliczają kod według wzoru `major × 10000 + minor × 100 + patch`. Dla 1.3.0 wynikiem jest 10300. Zmiana numeru odbywa się w jednym pliku. Każda kompilacja tej samej wersji ma ten sam kod.

| Wariant | Identyfikator | Zastosowanie |
|---|---|---|
| Debug | `pl.silentnote.debug` | Praca nad projektem i diagnostyka |
| Lokalny | `pl.silentnote.local` | Osobna instalacja z własnymi danymi |
| Release | `pl.silentnote` | Wydanie podpisywane stałym kluczem wydawcy |

### Instalator lokalny z optymalizacją R8

```bash
./gradlew -PlocalApk assembleRelease
bash ci/package-local.sh
```

Wynik znajdziesz w `build/local/`. Domyślny podpis jest jednorazowy. Ponowne zbudowanie paczki z innym kluczem uniemożliwi aktualizację tej samej instalacji w miejscu. Przed zmianą instalacji zawsze wykonaj eksport. Aby samodzielnie budować aktualizacje lokalne, od pierwszej własnej kompilacji używaj tego samego prywatnego magazynu PKCS12 poza katalogiem projektu. Przekaż zmienne `LOCAL_KEYSTORE`, `LOCAL_ALIAS` i `LOCAL_PASSWORD` z bezpiecznego magazynu. Hasło klucza i magazynu musi być takie samo. Nie dodawaj ich do repozytorium.

Alternatywny skrypt `bash ci/local.sh` buduje lokalny pakiet bez Gradle przy użyciu D8. Wymaga też curl, zip i OpenSSL. Przed uruchomieniem sprawdza pobrane biblioteki i wykonuje testy JVM. Nie obejmuje testów Robolectric.

### Testy ekranów

Dla wszystkich trzech poziomów API użyj JDK 21. Zależności interfejsu są włączane tylko na żądanie.

```bash
./gradlew -Pandroid.useAndroidX=true -PuiTests testDebugUnitTest
```

Testy Robolectric symulują Androida 13, 15 i 16. Testy na emulatorach uruchamia `ci/probe.sh` w oddzielnych zadaniach CI. Używaj świeżych emulatorów przeznaczonych wyłącznie do testów. Test przerywa pracę po wykryciu istniejącego notesu. Opcja `-PprobeRelease` podpisuje pakiet na potrzeby testu i nie powinna trafiać do publikacji. Procedura wydawnicza w `.github/workflows/release.yml` korzysta z osobnego podpisu i sprawdza odcisk certyfikatu.

Przy zgłaszaniu błędów podaj wersję aplikacji, wersję Androida oraz kroki na fikcyjnych danych. Nie załączaj haseł, kopii, kluczy ani treści prywatnych notatek.
