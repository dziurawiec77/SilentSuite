# SilentNote 1.2.0 · raport z audytu

**28 grudnia 2026 r.** · Android 13–16 · `versionCode 10200`

**Wynik końcowy — 57 testów zaliczonych, 0 nieudanych, 0 pominiętych.** Zbudowano lokalny APK z optymalizacją R8 i wyłączonym debugowaniem. Podpis, manifest, integralność archiwum i wyrównanie plików APK przeszły kontrolę. Android Lint zakończył się bez zgłoszeń dla debug i release w końcowym przebiegu offline.

**Granica weryfikacji.** Testy ekranów odbyły się na JVM w Robolectric. Nie uruchomiono gotowego APK na sprzętowym telefonie ani na działającym pełnym emulatorze. Środowisko bez KVM uruchomiło emulator Androida 15 w trybie programowym, lecz podczas optymalizowania pakietów systemowych mechanizm Watchdog zrestartował usługi systemu. Testy instrumentacyjne udało się skompilować dla debug i release. Przed dystrybucją publiczną pozostaje sprawdzenie instalacji, obsługi systemowego wyboru pliku i zachowania w tle na urządzeniu.

## Najważniejsze dla właściciela notatek

**Nie odinstalowuj starej aplikacji przed sprawdzeniem kopii.** Lokalna wersja 1.2.0 instaluje się jako osobny program. Nie przejmuje automatycznie danych wersji 1.1.0.

1. W starym notesie wybierz **Ustawienia → Eksportuj .snote**. Wskaż nowy plik, ponownie odblokuj notes i potwierdź zapis.
2. W nowej instalacji wybierz **Przywróć kopię**, wskaż plik i podaj hasło z dnia tworzenia kopii.
3. Po potwierdzeniu sprawdź wpisy, foldery i kosz. Zablokuj, a następnie ponownie otwórz notes. Zachowaj sprawdzoną kopię.

Import z ustawień zastępuje cały bieżący notes wraz z jego hasłem. Jeśli utworzono już nowe notatki w wersji 1.2.0, najpierw wyeksportuj je do osobnego pliku.

## Wyniki weryfikacji

| Obszar | Wynik | Co sprawdzono |
|---|---:|---|
| Odczyt i zapis zaszyfrowanych notatek | 7/7 | Błędne hasło, uszkodzony plik, przerwany zapis, zamknięta sesja, kopia z 0.4, metadane |
| Format danych i limity | 11/11 | Kopie z 1.1.0, pełne 4 MiB, przekroczenie o bajt, długości, UTF-8, emoji, 500 losowych zestawów |
| Zapis i blokada | 9/9 | Zbieg autozapisu z ręcznym zapisem, starsze odpowiedzi, powtórzenie po awarii, ostatni zapis przed blokadą |
| Wyszukiwanie | 3/3 | Wielkość liter, Unicode, długie podobne ciągi, 2500 porównań z wyszukiwaniem wzorcowym |
| Ekrany na Androidzie 13, API 33 | 9/9 | Robolectric |
| Ekrany na Androidzie 15, API 35 | 9/9 | Robolectric |
| Ekrany na Androidzie 16, API 36 | 9/9 | Robolectric |
| **Łącznie** | **57/57** | **30 testów logiki i 9 scenariuszy interfejsu uruchomionych w trzech konfiguracjach** |

Pierwotne 7 testów przeszło także przed zmianami. Ponownych przebiegów, tak samo jak pomiarów wydajności i kontroli pakietu, nie doliczono do wyniku końcowego.

**Scenariusze ekranowe** obejmują tworzenie notesu, motyw, edycję, przypinanie, wyszukiwanie, kosz i trwałe usunięcie, blokadę po bezczynności i przejściu w tło, zmianę hasła, eksport z porównaniem bajtów, błędne hasło kopii, import po potwierdzeniu, anulowanie, obsługę awarii zapisu i zajęcie całego dostępnego miejsca. Dodatkowo sprawdzono anulowanie wyszukiwania i oczekującej operacji plikowej po blokadzie. Dostawca plików był symulowany.

## Usterki i zmiany w kodzie

| Priorytet | Ustalenie | Wprowadzona zmiana |
|---|---|---|
| Wysoki | Zapis ręczny mógł ponownie skierować do kolejki trwający autozapis tej samej treści. Spóźnione zakończenie mogło dać mylący komunikat. | Edytor czeka na wynik tego samego zapisu. Starsze operacje nie potwierdzają nowszej edycji. Blokada unieważnia wywołania dotyczące poprzedniego ekranu. |
| Wysoki | Edytor sprawdzał długości pól, ale łączny limit sprawdzał dopiero zapis. Przy zamknięciu można było stracić szkic. | Przed przyjęciem zmiany aplikacja liczy rozmiar UTF-8 z wpisami w koszu i narzutem formatu. Za długa zamiana zachowuje dotychczasową treść. |
| Wysoki | Zmiana ustawienia lub operacja na koszu mogła zostawić inny stan w pamięci niż w pliku po błędzie zapisu. | Zmiany tych danych są stosowane po udanym zapisie. Przed przeniesieniem notatki do kosza aplikacja zatwierdza szkic. |
| Średni | Długie, powtarzalne zapytania blokowały ekran. Lista folderów mogła tworzyć tysiące widoków naraz. | Dodano wyszukiwanie liniowe w tle, anulowanie nieaktualnych wyników i ładowanie folderów partiami po 40. |
| Średni | Po zmianie ekranu mógł pozostać poprzedni wybór pliku. Przed importem wykonywano dwie kontrole obecności notesu. | Jedna kontrola decyduje o dalszym ekranie. Kolejna blokada usuwa oczekujące wskazanie pliku. Aplikacja odróżnia nieprawidłową ścieżkę od pierwszego startu. |
| Średni | Minimalna długość nowego hasła była liczona w jednostkach UTF-16. Osiem emoji mogło wypełnić limit 16. | Nowe hasła wymagają co najmniej 16 punktów kodowych Unicode. Wyłączono cofanie w polach hasła i rozszerzono czyszczenie buforów roboczych. Poprzednie hasła są nadal akceptowane przy odczycie. |
| Kompilacja | Wyjściowy Android Lint zgłaszał 5 błędów WrongConstant przy ustawianiu kroju pisma. Numer wersji występował w wielu miejscach. | Użyto stałych Typeface, przeniesiono wskazane teksty do zasobów i powiązano konfigurację Gradle, skrypty oraz nazwy artefaktów z plikiem VERSION. |

## Zgodność i wydajność

- Przygotowano próbki z użyciem niezmienionego kodu wersji 1.1.0 i biblioteki Bouncy Castle 1.84. Wersja 1.2.0 z biblioteką 1.87 otworzyła kopie, w tym z hasłem złożonym z ośmiu emoji. Starszy kod otworzył także nowy przykładowy plik. Testy obejmowały polskie znaki, emoji, folder, przypięcie, kosz i ustawienia. Format pozostaje `.snote v1`.
- W bezpośrednim porównaniu na JVM wyszukanie 255 powtórzeń litery „a” i końcowego „b” w 15 notatkach po 262 144 litery „a” zajęło **1653,8 ms przed zmianą i 103,4 ms po zmianie**. To pojedyncza para pomiarów dla skrajnego przypadku. Wynik zależy od obciążenia i nie przewiduje czasu reakcji telefonu.
- Limit pliku wynosi 4 194 304 bajty. Potwierdzono poprawny zapis i odczyt na granicy oraz odrzucenie danych przekraczających granicę. W teście pełnego notesu próba zastąpienia „ł” przez „🌲” zachowała stary tekst. Zamiana na mieszczące się „Ok” zapisała się poprawnie.

## Kontrola bezpieczeństwa i wydania

| Sprawdzenie | Wynik |
|---|---|
| Nazwa i wersja | SilentNote 1.2.0, kod 10200, bez oznaczenia testowego w nazwie aplikacji |
| Lokalny APK | `pl.silentnote.local`, 153 963 bajty, jeden plik DEX |
| Podpis | APK Signature Scheme v3, klucz lokalny RSA 3072, certyfikat jednorazowy |
| Wariant wydawcy | `pl.silentnote`, zbudowany i sprawdzony bez podpisu produkcyjnego |
| Wymagania Androida | minimum API 33, docelowo API 36 |
| Manifest APK | 0 deklarowanych uprawnień, debugowanie wyłączone, jedyną eksportowaną aktywnością jest MainActivity |
| Prywatność | Wyłączone kopie systemowe i ruch jawnym tekstem. Reguły wykluczeń dla chmury i przenoszenia urządzenia. Plik w noBackupFilesDir. Sprawdzono ustawienie FLAG_SECURE. |
| Zależności aplikacji | Kotlin stdlib 2.2.21, JetBrains annotations 13.0 i bcprov-jdk18on 1.87. Narzędzia testowe nie wchodzą do tego zestawu. |
| Spójność pakietu | Zweryfikowano podpis, wyrównanie i integralność ZIP. 31 z 31 elementów z oddzielnej kompilacji lokalnej bez podpisu ma identyczną zawartość w podpisanym APK. |

**Podpis lokalny nie jest kluczem wydawcy.** Do źródeł nie dołączono kluczy prywatnych. Dla przyszłych wydań korzystaj ze stałego własnego klucza. Przy zmianie podpisu przygotuj przeniesienie przez sprawdzoną kopię. Aplikacji nie opublikowano.

**SHA-256 przekazanego APK**

`11210f1d884db7f89871a4bf3c870dfab17d785fc065bbe38253ae580d2982c3`

**SHA-256 certyfikatu APK**

`c83226f9ad58fff4d57edb7c17adf11b72ce7562bb0118ff542007dae50e4d19`

## Ryzyka pozostające po audycie

1. **Błąd zapisu lub nagłe przerwanie procesu.** Ostatnie niezapisane zmiany mogą przepaść, zwłaszcza gdy urządzenie zostanie zablokowane podczas awarii pamięci. Przy komunikacie błędu pozostań w edytorze, zwolnij miejsce i ponów zapis. Utrzymuj więcej niż jedną sprawdzoną kopię.
2. **Odzyskiwanie danych.** Aplikacja nie resetuje zapomnianego hasła. Starsza poprawna kopia może zastąpić nowsze dane. Zmiana hasła nie unieważnia poprzednich kopii.
3. **Otwarte urządzenie.** Szyfrowanie pliku nie usuwa ryzyka przejęcia tekstu przez klawiaturę, schowek, usługi dostępności lub przejęty system. Testy nie potwierdzają całkowitego czyszczenia pamięci RAM ani wszystkich sposobów przechwytywania obrazu.
4. **Rzeczywiste urządzenia.** Pozostają próby instalacji i uruchomienia APK po R8, pracy z lokalnym i zewnętrznym dostawcą plików, gestów systemowych, klawiatury, zrzutów ekranu i zachowania przy małej ilości pamięci. Nie wykonywano niezależnej certyfikacji bezpieczeństwa ani kontroli każdego składnika narzędzi kompilacji.

## Odtworzenie wyników

Projekt zawiera instrukcję kompilacji w README.md, opis przechowywania w SECURITY.md, kod testów oraz wyniki w katalogu `docs/testy`. W raportach XML Robolectric sufiksy [33] i [35] wskazują odpowiednie poziomy API, a przypadki bez sufiksu w UiTest dotyczą API 36. Komunikat diagnostyczny `Invalid ID 0x00000000` odtworzono też na pustej aktywności Androida podczas tworzenia okna przez Robolectric. Nie powodował błędów asercji.

Testy przeprowadzono na fikcyjnych danych. Użyto Gradle 8.13, Android Gradle Plugin 8.13.2, JDK 17 do kompilacji i JDK 21 do testów ekranów z Robolectric 4.16.1. Dla API 33–34 w kodzie pozostają wywołania starszych metod obsługi pasków systemu, oznaczone przez kompilator jako przestarzałe. Skrypty GitHub Actions przeszły kontrolę składni lokalnie. Nie uruchamiano zdalnego procesu wydania.
