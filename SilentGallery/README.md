# SilentGallery 1.0 beta 1

**Made by Maxi and Dżipiti Kapela**

[Download the signed APK / Pobierz APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentGallery-v1.0-beta1) · **Pre-release (beta)**

Private offline vault for photos, video, audio, text files and notes. Encrypted local storage, password-based unlocking, and encrypted `.sg` backups; no INTERNET permission. Android 12+ (tested upstream on Android 13, 15 and 17 emulators). Physical-device testing remains open. See [PUBLICATION.md](PUBLICATION.md) for signing and migration details.

Prywatny schowek na multimedia, pliki TXT i notatki. Wersja beta ma pakiet `pl.silentgallery.beta1`, kod wersji 5, minSdk 31, compileSdk i targetSdk 37. Do migracji z alpha4 służy kopia .sg. Sposób instalacji i obsługi opisuje Instrukcja.txt, a wyniki, ograniczenia i sumy plików opisuje Audyt.md.

Przed rozpoczęciem pracy na telefonie zapoznaj się z Testy-telefon.md. Oryginalny wykaz `SHA256SUMS` zachowano w `evidence/original-archive-SHA256SUMS` jako dokumentację audytu otrzymanej paczki; nie jest wykazem aktualnego repozytorium (zmieniono dokumentację i skrypty wydawnicze, pominięto testowy APK).

## Kompilacja w systemie Linux x86_64

Potrzebne są JDK 21, Bash, curl, unzip, zip, strings i sha256sum. Testy interfejsu wymagają dodatkowo Pythona 3.11 lub nowszego. Korzystanie z narzędzi Android SDK podlega warunkom Google. Pracuj w nowym katalogu. Zachowaj oryginalny podpisany APK osobno, ponieważ polecenie budowania zastępuje lokalny plik o tej nazwie.

```bash
export SG="$PWD/sg-tools"
bash prepare.sh
bash build.sh test
bash stress.sh
bash build.sh
bash audit.sh
```

Skrypt weryfikuje pobrane zależności przy użyciu dependencies.sha256. SDK i Build Tools mają oddzielne katalogi. Kompilacja tworzy lokalny testowy klucz w SG, jeżeli go tam nie ma. Nie publikuj go. Własna kompilacja z innym podpisem nie zaktualizuje instalacji z tej paczki. Przed zmianą instalacji zachowaj i sprawdź kopię .sg. Prywatny klucz nie jest częścią repozytorium. Do wydania publicznego w Releases używamy stałego klucza SilentGallery, a odcisk certyfikatu jest w PUBLICATION.md.

```bash
# Tylko na prywatnym stanowisku wydawcy; pliki poza repozytorium.
export SIGNING_KEYSTORE=/private/path/SilentGallery-release.p12
export SIGNING_PASSWORD_FILE=/private/path/password.txt
bash build.sh
bash audit.sh SilentGallery-1.0-beta1-release.apk
```

Instalacja testowa Astry ma inny certyfikat mimo identycznego pakietu. Jeśli już ją instalowałeś, najpierw wyeksportuj i sprawdź kopię `.sg`, zachowaj oryginały, a dopiero później migruj zgodnie z PUBLICATION.md. Nie odinstalowuj jej bez kopii.

## Powtarzanie testów

Testy JVM obejmują pliki Test.kt i Regression.kt. Próbkę tests/alpha4-sample.sg zapisano oryginalnym kodem alpha4 z syntetyczną notatką oraz obrazem robolectric/test.jpg. W przykładzie użyto wyłącznie hasła testowego.

Skrypt stress.sh uruchamia dodatkową próbę dużego strumienia danych i 1000 notatek przy limicie sterty JVM 192 MiB. Potrzebuje około 350 MiB wolnego miejsca tymczasowego. Dane binarne oznaczone jako wideo służą do sprawdzenia zapisu i odczytu losowego. Test nie korzysta z dekodera filmów.

Po kompilacji testów polecenie `bash restart.sh` sprawdza odzyskiwanie danych po przerwaniu procesu JVM. W czterech oddzielnych procesach potomnych przerywa przywracanie, zapis indeksu, import i zmianę hasła. Korzysta wyłącznie z nowego katalogu tymczasowego i wzorcowej kopii alpha4. Za każdym razem porównuje zawartość notatki, eksport JPEG i ponowną kopię z oryginałami. Symuluje zakończenie procesu bez wykonania bloków porządkujących. Próba nie odtwarza awarii sprzętu ani zaniku zasilania.

Polecenie `bash media.sh` wymaga skompilowanych testów oraz FFmpeg i ffprobe z obsługą libx264 i AAC. Skrypt tworzy 4-sekundową ruchomą planszę kontrolną, ścieżkę ciszy i tekst UTF-8. Sprawdza metadane zapisane przez aplikację, odczyt wybranych fragmentów i koniec pliku, a po odtworzeniu kopii porównuje eksport bajt po bajcie i zdekodowane klatki. Dane testowe powstają lokalnie, w katalogu tymczasowym.

Testy Robolectric wymagają wcześniejszej pełnej kompilacji i nadal ustawionego SG. Korzystają z kodu aplikacji w out/app.jar oraz zasobów i manifestu z out/base.apk. Skrypt sprawdza flagę systemowego powrotu w binarnym manifeście. Na API 33 odtwarza jej wartość w obiekcie ApplicationInfo przy próbie nowej nawigacji, a osobno sprawdza starszą funkcję powrotu.

```bash
cd robolectric
python3 fetch.py
sha256sum -c dependencies.sha256
bash run
cd ..
```

Można ograniczyć testy przez `APIS=33 bash run` w katalogu robolectric. Testy dostawcy dokumentów korzystają z lokalnych plików tymczasowych.

## Dodatkowe próby na pustym emulatorze

Wymagają adb i uruchomionego emulatora. Nie uruchamiaj na telefonie z danymi. Test interfejsu zakłada nowy schowek ze znanym hasłem i tworzy w MediaStore dwa syntetyczne zdjęcia, które później usuwa. Użyj APK z tej samej lokalnej kompilacji, co test instrumentacyjny. Na emulatorze nie może istnieć wcześniejszy schowek tej wersji. Poczekaj na pełny rozruch, aż polecenie `adb shell getprop sys.boot_completed` wypisze `1`. Po powiększeniu zdjęcia skrypt potwierdza dopasowanie do ekranu przed próbą zmiany zdjęcia.

```bash
bash device/build
adb install SilentGallery-1.0-beta1.apk
adb install device/check.apk
adb shell am instrument -w sg.check/.Check
```

Opcjonalny drugi scenariusz sprawdza ponowne wejście do schowka oraz odtwarzanie filmu i ścieżki ciszy na emulatorze. Wymaga FFmpeg z libx264 i AAC. Przed zbudowaniem testu wykonaj `bash device/clips`, następnie `bash device/build` i instalacje opisane wyżej. Krótkie nagrania trafiają wyłącznie do APK testu. Po prawidłowym zakończeniu `sg.check/.Check` uruchom na tym samym emulatorze poniższe polecenie.

```bash
adb shell am instrument -w sg.check/.Playback
```

Próba sprawdza stan systemowego odtwarzacza, postęp czasu filmu, rozmiar wideo, pauzę, wznowienie i zwolnienie odtwarzacza. Pliki w MediaStore tworzy test, po czym przekazuje ich adresy do obsługi wyniku wyboru. Nie wymaga ręcznego wskazywania plików. Stan faktycznie przeprowadzonych prób opisuje Audyt.md.

Na czystym emulatorze AOSP można po udanym teście `sg.check/.Check` sprawdzić też systemowy selektor plików. Test używa tego samego schowka z nowym testowym hasłem. Tworzy jeden syntetyczny JPEG w MediaStore, otwiera DocumentsUI, anuluje, wybiera zdjęcie podczas drugiej próby, sprawdza nową miniaturę oraz zgodność oryginału i na końcu usuwa tylko przygotowany przez siebie plik źródłowy. Nie korzysta z katalogów użytkownika na komputerze. Nie uruchamiaj na swoim telefonie.

```bash
bash device/picker-build
adb install -t out/picker/picker.apk
adb shell am instrument -w sg.picker/sg.check.Picker
```

Niezależna próba silnika w Android Runtime tworzy tymczasowy katalog z kopią syntetyczną. Używa DEX skompilowanego ze źródła Vault.kt. Wyniku tej próby nie należy utożsamiać z uruchomieniem zainstalowanej aplikacji.

```bash
bash device/smoke-build
bash device/smoke-run
```

## Dane i zależności

- Aplikacja przechowuje schowek w noBackupFilesDir/safe. Plik key zawiera sól, IV i zabezpieczony klucz schowka. Plik index zawiera zaszyfrowane metadane oraz notatki. Pliki multimedialne mają nazwy UUID.
- Zachowano format SG1 z nagłówkiem SGG1. Zależności aplikacji to Kotlin 2.1.21, Tink Android 1.24.0 i Bouncy Castle 1.87. Licencje znajdują się w katalogu licenses.
- Format wykorzystuje Argon2id, 65536 KiB, trzy iteracje i jeden wątek. Klucz schowka ma 32 bajty. Dane plików i indeks chroni mechanizm strumieniowy Tink AES-GCM-HKDF z segmentami 65536 bajtów.
- Kopia ujawnia długości bloków. Nie ma zabezpieczenia przed podstawieniem starszej poprawnej kopii. Zmiana hasła nie unieważnia poprzednich kopii. Komunikat o zgodności zapisu oznacza ponowny odczyt bajtów, a pełna próba odtworzenia stanowi osobny krok.
- Katalog evidence zawiera logi i materiały audytu. Kod w katalogu device i testy nie wchodzą do APK użytkownika.
