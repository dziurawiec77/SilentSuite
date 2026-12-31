# Historia projektu SilentPocket

## 1.0.4-beta1 · 29–30 grudnia 2026

- Pierwsza beta do wydania w SilentSuite z docelowym certyfikatem SilentPocket. Identyfikator pozostaje taki sam, versionCode wzrósł do 7. Instalacje testowe mają inny podpis.
- Pełna kopia czeka na rozstrzygnięcie sprawy niezapisanego szkicu. W ratunkowej szkic zwiększa licznik pominięć. Ręczne sprawdzenie wyraźnie oznacza kopię ratunkową.
- Zastąpienie sejfu usuwa daty kopii poprzedniego zestawu w tej samej transakcji co dane. Anulowanie odtwarzania przywraca poprzedni stan.
- Import zbiorczy odrzuca cały nieprawidłowy wybór przed zapisem. Kopiowanie i eksport wymagają pełnej długości pliku.
- Eksport zgłasza nieusunięty fragment i odróżnia zakończony zapis od przerwania. Odmowa otwarcia pliku nie powoduje żądania jego usunięcia.
- Generator ponownie ukrywa hasło po wstrzymaniu ekranu aplikacji. Maskowanie obejmuje także nazwę i identyfikator w komunikacie o problemie z kopią.
- Dodano ponowne sprawdzenie powiadomień po udzieleniu zgody, tekst autorstwa oraz testy regresji i kontrolę certyfikatu APK.

## 1.0.3 — 27 grudnia 2026

- Zaszyfrowany szkic odzyskiwania zapisu notatki i wybór odzyskania oryginału lub osobnej kopii.
- Rygorystyczna pełna kopia, osobna kopia ratunkowa z licznikami, ponowny odczyt pliku po zapisie i ręczne sprawdzanie bez odtwarzania.
- Zachowanie lokalnych ustawień ochrony przy odtwarzaniu, ponowna autoryzacja zmian biometrii oraz czyszczenie pól sekretów.
- Informacja o przerwaniu długiej operacji, rozróżnienie stanu zatwierdzenia i ostrzeganie o nieusuniętym fragmencie.
- Ograniczony czas otwierania i renderowania PDF, AndroidX ExifInterface, usuwanie pustych folderów.
- Kod wersji 6, minSdk 33, format pełnej kopii v1, schemat Room v2. Próby urządzeniowe i zgodność podpisu opisano osobno w TEST_REPORT.md.


## 1.0.2 · domknięcie wersji testowej (27 grudnia 2026)

- Kod wersji 5, API 33–37. Zachowano identyfikator, schemat Room v2 i format kopii.
- Pełny czas oczekiwania po błędnej próbie jest liczony od zakończenia weryfikacji. Próby nadal są zliczane przed kosztownym wyprowadzaniem klucza.
- Dodano symulowane próby konfiguracji i zmiany poświadczeń, ponownego odblokowania, rozszerzony test kopii sejfu. Testowy magazyn kluczy w pamięci nie wchodzi do APK; aplikacja nadal używa Android Keystore.
- Wydzielono osobny podpis testowy release. Nowy certyfikat nie pozwala zastąpić poprzednich wydań debug bez migracji.

## 1.0.1 · Android 13 i nowsze

- Minimalne API 33, kod wersji 4. Zachowano identyfikator pakietu, bazę Room v2 i format kopii.
- Usunięto obsługę starszego wariantu ochrony ekranu. Ochrona widoku ostatnich aplikacji działa niezależnie od ustawienia zrzutów.
- Dodano testy Robolectric dla API 33 i 35.

## 1.0.0 · kontynuacja testów

- Poprawiono przekazanie funkcji onSelect przy zmianie języka. Zamiast niedostępnego w publicznym SDK O_DIRECTORY zastosowano O_NOFOLLOW i kontrolę typu otwartego katalogu przed fsync.
- Przerwanie sesji jest sprawdzane przy kolejnych porcjach kopii pobieranej do odtworzenia. Zmieniono angielskie liczniki na neutralne gramatycznie.
- Weryfikator bada teraz także izolację usługi PDF, prywatność odbiornika przypomnień i brak ProfileInstallReceiver. Lint zgłosił MissingClass w dyrektywie usuwającej ten ostatni komponent. Obecność klasy sprawdzono w AAR profileinstaller 1.4.0, a jej usunięcie z manifestu w raporcie scalania. Wyjątek Lint ograniczono do tej jednej dyrektywy.


## 1.0.0 · Etap 3 · 26 grudnia 2026

- Jednorazowe przypomnienia lokalne, wybór wielu notatek i plików, maskowanie list, generator i kontrola kopiowania.
- Izolacja podglądu PDF, limity podglądu zdjęć, walidacja wyników wyboru dokumentów, czytelniejsze opisy dostępności i ograniczenie kosztu przetwarzania długich notatek oraz ścieżek.
- Wariant release z R8, podpis warunkowy i skrypt weryfikacji. Przegląd źródeł, testy kontrolne i materiały sklepu. Wydanie źródłowe bez kompilacji Androida.

## 0.2.0 · Etap 2

Migracja Room z wersji 1 do 2. Szyfrowane pliki, systemowy wybór dokumentów i zdjęć, skaner offline, PDF, eksport, pamięć i przenośne kopie.

## Etap 1

Szkielet aplikacji Kotlin i Compose, szyfrowany notatnik, poświadczenia i biometria, motywy, lokalizacja oraz blokada sesji.
