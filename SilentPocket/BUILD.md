# Budowanie SilentPocket 1.0.4-beta1

Katalog SilentPocket zawiera niezależny projekt Gradle. Wymagane są JDK 21, Android SDK Platform 37.0 (r2), Build Tools 36.0.0 i 37.0.0, Platform Tools oraz ustawiona zmienna `ANDROID_HOME`. Kontrole hosta korzystają z Bash, Pythona 3.11+ i pakietu cryptography. Użyto Gradle 9.5.0 z AGP 9.3.3. Wersje zależności określa `gradle/libs.versions.toml`.

## Kontrole lokalne

Przy pierwszej kompilacji potrzebny jest dostęp do repozytoriów zależności Gradle, Google Maven i Maven Central. Sama aplikacja nie ma uprawnienia do internetu.

```bash
bash tools/test_host.sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:testReleaseUnitTest
./gradlew :app:lintDebug :app:lintRelease
./gradlew :app:assembleRelease :app:bundleRelease
```

Robolectric uruchamia na JVM symulowane API 33 i 35. Opcjonalny parametr `-PlocalAndroidJars=/pełna/ścieżka` wskazuje katalog z plikami android-all-instrumented w wersjach 13-robolectric-9030017-i7, 15-robolectric-14663667-2-i7 i 17-robolectric-16653203-i7. Wersja 17 odpowiada poziomowi kompilacji. Wtyczki testowe nie trafiają do APK wydawniczego.

## Testy na Androidzie

Użyj oddzielnych, czystych emulatorów z API 33 oraz 35. Przykładowe numery zastąp faktycznymi numerami z listy urządzeń. Uruchom aplikację testową wyłącznie w izolowanym środowisku bez danych użytkownika. Test ekranu tworzy własny profil i pomija się, gdy profil już istnieje. Skrypt odrzuca taki przebieg.

```bash
adb devices -l
bash tools/test_device.sh emulator-5554
bash tools/test_device.sh emulator-5556
```

Alternatywnie można wykonać `./gradlew :app:connectedDebugAndroidTest` na dedykowanym urządzeniu testowym. Nie podłączaj równocześnie telefonu z ważną instalacją. Dodatkowo na telefonach ARM64 sprawdź blokadę po zgaszeniu ekranu, biometrię, odmowę dostępu do aparatu i powiadomień, restart, skany, widok PDF i wybór plików. Sprawdź przerwanie eksportu, brak miejsca i pełną kopię na drugim telefonie.

### Wznawianie wybranych grup

Na innym czystym emulatorze można zainstalować gotowe pakiety, a następnie wybrać tylko brakujące grupy. Przykład dla nowej instalacji na API 33 lub 35

```bash
bash tools/select.sh emulator-5554 install
for group in fast ui media data storage restore; do
  bash tools/select.sh emulator-5554 "$group" || exit 1
done
```

Skrypt wymaga sha256sum. Sprawdza sumy obu zainstalowanych APK i zapisuje osobne wyniki w logs/. Zestaw ui wymaga świeżego profilu. Na wolnych emulatorach grupa ui korzysta z parametru instrumentacji `authWaitMs=900000`. Domyślnie test czeka 120 sekund na zakończenie operacji logowania. Zmiana limitu oczekiwania testu nie zmienia działania aplikacji. W obu trybach skrypt sprawdza klasę i nazwę każdej metody oraz jej wynik. Lista przypadków jest w `tools/device_results.py`.

### Opcjonalny przebieg w GitHub Actions

Plik `tools/android-emulators.yml.example` jest nieaktywnym szablonem. Można go umieścić w głównym katalogu repozytorium pod nazwą `.github/workflows/silentpocket-emulators.yml`. Działa przy układzie z projektem w katalogu SilentPocket lub bezpośrednio w katalogu głównym. Uruchomienie ręczne tworzy dwa oddzielne zadania z KVM, po jednym na API 33 i 35. Wymaga obrazu Ubuntu z Android SDK i JDK 21. Szablon nie korzysta z klucza wydawcy i nie publikuje plików. Weryfikacja składni w audycie nie potwierdza wykonania zadań w GitHub Actions.

## Podpis i kontrola wydania

1. Zachowaj `com.silentpocket.app`. W kolejnych wydaniach zwiększ kod powyżej 7 i zmień numer wersji w konfiguracji, zasobach, zasadach prywatności, dokumentacji i skrypcie. Po zmianie polityk uruchom `python3 tools/sync_privacy.py`.
2. Przygotuj magazyn wydawcy poza katalogiem źródeł. Skrypt `bash tools/build_release.sh` obsługuje zmienne SP_KEYSTORE (pełna ścieżka), SP_KEY_ALIAS, SP_STORE_PASSWORD oraz SP_KEY_PASSWORD przekazane z prywatnego środowiska budowania. Wartości nie powinny trafić do logów, historii powłoki ani repozytorium. Uruchamiaj podpisywanie tylko na zaufanym kodzie. Po zakończeniu usuń zmienne z sesji.
3. Bez magazynu Gradle utworzy niepodpisane artefakty wydania. Takich plików nie publikuj. Do niezależnego podpisywania można użyć [apksigner](https://developer.android.com/tools/apksigner) z Build Tools. Weryfikator wymaga tego samego certyfikatu co beta. Nie zmieniaj odcisku, aby wymusić pozytywny wynik.
4. Sprawdź finalny APK przy użyciu Build Tools 37.0.0 w PATH. Do instalacji z GitHuba służy podpisany APK. AAB jest artefaktem dla sklepu. Mapowanie R8 przechowuj prywatnie wraz z numerem wydania.

```bash
python3 tools/verify_apk.py /pełna/ścieżka/SilentPocket-1.0.4-beta1-release.apk
```

Weryfikator sprawdza certyfikat na API 33, 35 i 37, identyfikator i kod wersji, uprawnienia, wybrane wpisy manifestu oraz wyrównanie [ZIP i segmentów ELF do 16 KiB](https://developer.android.com/guide/practices/page-sizes). Plik signer.sha256 zawiera odcisk certyfikatu. Suma całego APK jest inna dla każdego wydania.

Próba aktualizacji powinna używać dwóch wydań z tym samym certyfikatem, na urządzeniu z danymi testowymi. Wcześniejszy testowy APK 1.0.3 ma inny podpis. Postępowanie opisuje [instrukcja użytkownika](USER_GUIDE_PL.md).
