# SilentPocket — dokumentacja techniczna

## Moduły aplikacji

| Obszar | Odpowiedzialność |
|---|---|
| `ui` | Compose i Material 3, nawigacja, ViewModel, stan odblokowanej sesji i edytora |
| `data` | Room, kodowanie rekordów, migracja 1→2, operacje notatnika i ustawienia w DataStore |
| `vault` | Szyfrowane metadane, strumienie plików, import, eksport, podgląd i informacje o pamięci |
| `backup` | Przenośne szyfrowane kopie, sprawdzenie integralności, scalanie i zastępowanie |
| `scan` | Obracanie, kadrowanie, kontrast, szyfrowane strony robocze i generowanie PDF |
| `security` | AES-GCM, PBKDF2, Android Keystore, opakowania klucza, sesja i limit prób |
| `MainActivity` i `SilentPocketApp` | Start, cykl życia, język Androida, okno, BiometricPrompt i inicjalizacja komponentów |

Projekt korzysta z Kotlin DSL i centralnego katalogu wersji. Room używa SQLite Androida. Aplikacja nie wprowadza własnych bibliotek z kodem natywnym ani filtrów ABI.

## Klucze, sesja i odblokowanie

1. Pierwsza konfiguracja generuje 32 losowe bajty klucza danych przy użyciu `SecureRandom`. Notatnik potrzebuje odblokowanej sesji zawierającej ten klucz.
2. PIN lub hasło wyprowadza 256-bitowy klucz za pomocą PBKDF2-HMAC-SHA-256, 600 000 iteracji i 16-bajtowej losowej soli. AES-256-GCM opakowuje klucz danych kluczem wyprowadzonym z poświadczenia. Android Keystore szyfruje to opakowanie drugim kluczem AES-256-GCM. Obie warstwy wiążą format, metodę dostępu i sól w AAD.
3. PIN lub hasło są alternatywnymi metodami lokalnego dostępu ustawianymi pojedynczo. Zmiana wymaga obecnego poświadczenia. Tworzy świeżą sól i nowy klucz opakowujący w Keystore, zapisuje aktualne opakowanie w jednej transakcji DataStore i usuwa wcześniejszy alias. Dane pozostają czytelne z tym samym kluczem danych.
4. Biometria tworzy osobny klucz Keystore wymagający silnej biometrii przy każdym użyciu. Aktywny `Cipher` przechodzi przez `BiometricPrompt.CryptoObject` podczas zapisania lub odczytania opakowanego klucza danych. Zmiana zarejestrowanej biometrii może unieważnić ten klucz. Ręczne odblokowanie pozwala ponownie skonfigurować biometrię.
5. Limit prób zapisuje próbę w DataStore przed weryfikacją. Od trzeciej nieudanej próby czas oczekiwania wzrasta od dwóch sekund do pięciu minut. Licznik używa zegara monotonicznego i identyfikatora rozruchu Androida. System Android osobno ogranicza próby biometryczne.
6. Ręczna blokada, wyłączenie ekranu lub upływ ustawionego czasu zamykają sesję. Blokada natychmiastowa działa po opuszczeniu aplikacji. Przy dłuższym czasie aplikacja mierzy również bezczynność na pierwszym planie. Blokada czyści stan edytora i sesji oraz unieważnia identyfikatory poprzedniego odblokowania. Rozpoczęty zapis i ostatnia przechwycona zmiana mogą zostać dokończone po ukryciu ekranu w ramach zakończenia sesji.

[Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [Biometria Androida](https://developer.android.com/identity/sign-in/biometric-auth) · [Parametry PBKDF2 według OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)

## Dane oraz zapis

- Room przechowuje identyfikatory rekordów i szyfrogramy. Nagłówki notatek obejmują tytuł, podgląd, daty, przypięcie, ulubione, kosz i przynależność do folderu. Właściwa treść ma osobny szyfrogram. Nazwa i rodzic folderu są szyfrowane.
- Format szyfrogramu zawiera bajt wersji, 12-bajtowy nonce, dane i 128-bitowy tag GCM. Dodatkowe dane uwierzytelniane wiążą pole oraz identyfikator rekordu. Dane są dekodowane po weryfikacji tagu.
- DataStore atomowo rezerwuje dla klucza danych bloki po 128 wartości licznika. Górna granica zapisywana jest przed pierwszym użyciem, więc kolejna sesja procesu pomija niewykorzystane wartości poprzedniego bloku. Po wyczerpaniu przestrzeni licznika operacja zapisu jest odrzucana. Klucze opakowujące Keystore są osobne dla każdego nowego opakowania i używają nonce dostawcy kryptograficznego.
- Automatyczny zapis normalnie uruchamia się po 350 ms od ostatniej zmiany. Zapis przy wyjściu z edytora i przy blokadzie opróżnia oczekującą zmianę. Nagłówek i treść są zapisywane razem. Wymuszone zakończenie procesu w trakcie edycji może przerwać ostatni zapis.
- Po odblokowaniu aplikacja przetwarza w pamięci odszyfrowane nagłówki. Wyszukiwanie pełnej treści pobiera potencjalne trafienia partiami, uwierzytelnia dane przed odczytem i nie tworzy trwałego indeksu.
- Odczyt uszkodzonej treści zgłasza błąd. Uszkodzone nagłówki i foldery są pomijane z widoczną informacją o liczbie nieczytelnych rekordów. Usunięcie z kosza to operacja logiczna SQLite.

## Granice ochrony

- Dostęp jest związany z instalacją i urządzeniem. Po utracie klucza urządzenia dane można odtworzyć z wcześniej utworzonej kopii i jej hasła. Aktywna biometria może umożliwić odblokowanie mimo utraty PIN-u lub hasła. Do zmiany PIN-u lub hasła potrzebne jest obecne poświadczenie.
- Systemowe kopie i migracja są wyłączone. Jawne dane nie trafiają do plików tymczasowych, logów ani mechanizmu zapisywania stanu interfejsu. Aplikacja wyłącza autouzupełnianie i przekazuje klawiaturze sygnał ograniczenia uczenia. Odszyfrowane ciągi tekstu są potrzebne w pamięci aktywnej sesji i podlegają zarządzaniu przez środowisko uruchomieniowe.
- Zawartość powstaje przy założeniu poprawnego działania piaskownicy Androida i Keystore. Liczba rekordów i przybliżony rozmiar danych wynikają z rozmiaru szyfrogramów. Ochrona Keystore zależy od implementacji urządzenia.
- Podgląd ostatnich aplikacji jest wyłączony. Android 13 i nowsze pozwalają dodatkowo wybrać blokowanie zwykłych zrzutów podczas odblokowanej sesji.
- Rozmiar pojedynczej notatki jest ograniczony do 180 jednostek UTF-16 w tytule i 65 536 w treści. Formatowanie obejmuje nagłówki, pogrubienie, kursywę, listy punktowane oraz przełączane zadania w podglądzie.

[Ochrona podglądu ostatnich aplikacji](https://developer.android.com/reference/android/app/Activity#setRecentsScreenshotEnabled(boolean)) · [Reguły backupu Androida](https://developer.android.com/identity/data/autobackup)

## Sejf i format plików

Migracja Room 1→2 dodaje tabele `vault_files`, `vault_folders` i `vault_state`. Dotychczasowe tabele notatnika i sposób opakowania klucza pozostają kompatybilne. Klucz danych odblokowanej sesji uwierzytelnia metadane oraz opakowuje oddzielne klucze AES-256 generowane dla poszczególnych plików. Room przechowuje identyfikatory oraz zaszyfrowane nazwy, typy, rozmiary, daty i związki z folderami. Zawartość zapisuje się jako niezmienne szyfrogramy w prywatnym katalogu `noBackupFilesDir`.

Format strumienia ma pole wersji, porcje do 256 KiB i 128-bitowe tagi GCM. Nonce zawiera stałą domenę i kolejny numer porcji. Dane dodatkowo uwierzytelniane wiążą kontekst, numer i długość porcji. Osobna końcowa porcja o zerowej długości potwierdza pełną zawartość, także pustego pliku. Pozycja, długość i ciągłość są sprawdzane przed udostępnieniem danych. Niejawny jest sam klucz pliku. Liczbę plików i przybliżony rozmiar można wywnioskować z rozmiaru szyfrogramów.

Import i kopiowanie zapisują wyłącznie szyfrogramy. Dane są zamykane, synchronizowane i publikowane atomową zmianą nazwy przed transakcją Room. Widoczność pliku wynika z obecności jego rekordu w bazie. Anulowanie sprząta obiekty bez opublikowanego rekordu. Przy następnym uruchomieniu aplikacja porównuje katalog z Room i usuwa pozostałości przerwanego zapisu. Trwałe usunięcie zatwierdza usunięcie rekordu przed usunięciem związanego z nim szyfrogramu. Pamięć flash może zachować fizyczne pozostałości.

Eksport i podgląd sprawdzają cały szyfrogram z uwzględnieniem rekordu końcowego, a dopiero później udostępniają zweryfikowaną zawartość. PDF otrzymuje lokalny, odczytowy deskryptor z losowym dostępem przez `StorageManager.openProxyFileDescriptor`. Systemowy `PdfRenderer` zwraca stronę do pamięci. Podgląd obrazu dekoduje próbkę o ograniczonej rozdzielczości. JPEG, PNG, WEBP i PDF mogą być przechowywane również wtedy, gdy podgląd danego egzemplarza jest niedostępny, na przykład przy haśle dokumentu PDF.

Wybór dokumentów działa przez Storage Access Framework, z preferencją źródeł lokalnych. Zdjęcia wybiera Photo Picker, gdzie dostępność dostawców zależy od konfiguracji Androida. SilentPocket korzysta z przyznanych URI i nie implementuje komunikacji z usługami zewnętrznymi. Ustawiona blokada aplikacji działa również przy przejściu do systemowego okna wyboru. Po odblokowaniu można dokończyć wcześniej zainicjowaną operację. Eksport jawny wymaga potwierdzenia i docelowej lokalizacji. Dostawca plików może odmówić sprzątnięcia nowego, nieukończonego eksportu po awarii.

[Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files) · [Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker) · [Losowy dostęp do deskryptora](https://developer.android.com/reference/android/os/storage/StorageManager) · [PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer)

## Skanowanie

CameraX przechwytuje obraz w pamięci. Uprawnienie `CAMERA` jest wymagane po wybraniu aparatu w skanerze. Aparat nie jest obowiązkową cechą urządzenia. Użytkownik może przyciąć krawędzie, obrócić stronę i zmienić kontrast. Zaakceptowane strony robocze trafiają wyłącznie do szyfrowanej przestrzeni tymczasowej. Generator odczytuje je kolejno i kieruje PDF do szyfrowanego strumienia sejfu. Sesja skanowania obejmuje do 12 stron. Anulowanie, blokada lub wznowienie po przerwaniu procesu usuwają strony robocze. Zapisany PDF staje się zwykłym dokumentem sejfu.

[Przechwytywanie zdjęć w CameraX](https://developer.android.com/media/camera/camerax/take-photo)

## Format `.spbackup` i transakcja odtwarzania

Plik zaczyna się od identyfikatora, wersji i losowej 16-bajtowej soli. Hasło kopii o długości od 12 do 128 znaków wyprowadza klucz przez PBKDF2-HMAC-SHA-256 w 600 000 iteracji. Nagłówek jest częścią danych uwierzytelnianych. Notatki, pliki, foldery, kosz, metadane i ustawienia są wewnątrz szyfrowanego strumienia. Kopia zawiera motyw, czas blokady i ustawienie zrzutów. Hasło kopii, lokalne poświadczenia i klucze urządzenia nie są zapisywane w archiwum.

Przywracanie zapisuje wybrany plik w prywatnej przestrzeni roboczej w jego zaszyfrowanej postaci. Weryfikuje pełny strumień przed rozpoczęciem zapisu danych. Następnie sprawdza strukturę, długości, duplikaty oraz referencje folderów. Przywracane rekordy i pliki dostają nowe identyfikatory i są szyfrowane kluczem bieżącej instalacji. Scalenie tworzy niezależne kopie, również przy ponownym odtworzeniu tego samego archiwum. Zastąpienie usuwa stare rekordy w tej samej transakcji, która dodaje nowe. Przy błędzie stare dane pozostają widoczne. Szyfrogramy starych plików są usuwane po zatwierdzeniu bazy. Przywrócenie wymaga miejsca na plik kopii i nowe szyfrogramy do chwili zakończenia transakcji.

Motyw jest zapisywany jako oczekująca operacja w transakcji Room. Zapis do DataStore następuje po zatwierdzeniu. W razie przerwania jest ponawiany przy następnym odblokowaniu. Od 1.0.3 czas blokady, ochrona zrzutów i maskowanie list nie są importowane; po ręcznym sprawdzeniu kopii można zmienić je samodzielnie w ustawieniach. Dane oraz preferencje odblokowania sejfu nowej instalacji pozostają niezależne od starego urządzenia. Błędne hasło i uszkodzenie pierwszego uwierzytelnianego rekordu wywołują ten sam komunikat. Uszkodzenie dalszych porcji i nieobsługiwana wersja mają osobne komunikaty.

## Zmiany w wersji 1.0.0

Schemat Room pozostaje w wersji 2. Nowe operacje zbiorcze szyfrują zmienione nagłówki albo metadane plików, po czym jedna transakcja DAO zapisuje wybrany zestaw. Zmiana liczby zaktualizowanych wierszy powoduje wycofanie transakcji. Kosz usuwa powiązane alarmy. Długie ścieżki wyświetlają ostatnich 12 poziomów. Podgląd sformatowanych notatek tworzy widoczne wiersze na żądanie. Ekran pamięci pobiera same nagłówki notatek jednym zapytaniem.

### Przypomnienia

W vault_state klucz reminder/n/UUID lub reminder/f/UUID identyfikuje rekord. Osobny klucz reminder/backup oznacza kopię. Wartość bezwzględna zawiera czas UTC w ms, znak ujemny wskazuje zgłoszenie powiadomienia systemowi. Rodzaj, powiązanie, czas i stan są jawne wewnątrz prywatnej bazy, dzięki czemu odbiornik nie potrzebuje odszyfrowywać danych. Nazwy pojawiają się w widoku po odblokowaniu. Starszy alarm nie oznaczy nowego terminu jako zgłoszonego, ponieważ aktualizacja porównuje pierwotną wartość.

AlarmManager ustawia jeden najbliższy alarm przybliżony. Nieeksportowany odbiornik obsługuje także restart, przestawienie zegara i aktualizację pakietu. Brak stałej usługi w tle. Notyfikacja jest wspólna dla zaległych zdarzeń i prowadzi do listy za blokadą. Przypomnienia są lokalne. Zweryfikowana pełna kopia usuwa przypomnienie o jej wykonaniu, zastąpienie danych usuwa wszystkie przypomnienia, scalenie zachowuje dotychczasowe. Maskowanie list jest lokalną preferencją DataStore. Pełna kopia pozostaje zgodna z wersją 1; kopia ratunkowa korzysta z osobnego znacznika zawartości i wymaga 1.0.3 lub nowszej.

### Ochrona widoku i schowka

Generator wybiera znaki równomiernie przez SecureRandom.nextInt. Sekret ma 12–64 znaki i pozostaje w stanie remember okna z SecureOn. Opcja ukrywania zastępuje tekst list przed wyświetleniem i utworzeniem opisów zaznaczania. Użytkownik może nadal otworzyć element, szczegóły lub dialog wyboru folderu. Przycisk kopiowania wymaga potwierdzenia. Adaptery Compose obsługują też typowe kopiowanie i wycinanie tekstu. Kontrolowane wpisy schowka mają flagę wrażliwości i losowy identyfikator. Po 30 sekundach albo przy zamknięciu sesji aplikacja porównuje identyfikator przed próbą czyszczenia. Ponawia ją po odzyskaniu fokusu, jeżeli odczyt był niedostępny. Brak gwarancji po zabiciu procesu.

### Podgląd plików

PdfRenderer działa w tymczasowej usłudze izolowanej przez bindIsolatedService. Interfejs AIDL przekazuje deskryptor tylko do odczytu po weryfikacji szyfrogramu oraz zwraca stronę w postaci współdzielonej bitmapy. Nie przekazuje ścieżki, hasła ani klucza. Dłuższy bok strony wynosi maksymalnie 1600 px. Błąd usługi kończy podgląd. Wiązanie ma limit 8 s, wywołanie otwarcia lub renderowania 12 s po stronie klienta; watchdog izolowanego procesu kończy proces po 10 s zablokowanego wykonania. Wywołania klienta są odwoływalne, a deskryptory zamykane. Orientację zdjęć odczytuje AndroidX ExifInterface. Podgląd obrazów sprawdza typ z dekodera, wymiary do 65 535 px i 120 megapikseli, następnie stosuje próbkowanie do ok. 2000 px. Ograniczenia podglądu nie zmieniają zasady importu plików dowolnego typu.

[Izolacja usługi](https://developer.android.com/guide/topics/manifest/service-element) · [Uprawnienie do powiadomień](https://developer.android.com/develop/ui/compose/notifications/notification-permission) · [AlarmManager](https://developer.android.com/reference/android/app/AlarmManager) · [Schowek](https://developer.android.com/privacy-and-security/risks/secure-clipboard-handling)

## Zmiany 1.0.4-beta1

Pełna kopia i zastąpienie danych sprawdzają dziennik szkicu pod wspólną blokadą zapisu. Sprawdzenie czytelności rekordów poprzedza otwarcie strumienia docelowego. W trybie ratunkowym oczekujący szkic jest pomijany i liczony. W trybie REPLACE daty LAST_BACKUP i LAST_VERIFIED_BACKUP są czyszczone wewnątrz transakcji. MERGE zachowuje istniejące daty. W obu trybach ustawienia ochrony pozostają lokalne.

Eksport zgłasza zapis dopiero po zamknięciu strumienia przez dostawcę. Próba usunięcia niedokończonego pliku zachodzi tylko po otwarciu strumienia wyjściowego. Zakończenie eksportu nie gwarantuje jego późniejszej dostępności u dostawcy. Aplikacja ponownie sprawdza przypomnienia po wznowieniu sesji oraz zgodzie na powiadomienia.

## Zmiany 1.0.3

Schemat bazy Room v2 zachowany. DraftJournal używa AtomicFile, szyfrowania AEAD i istniejącego alokatora nonce; zapis i ponowny odczyt następują przed transakcją zapisu notatki. Szkic z błędem zapisu da się odzyskać w istniejącej notatce lub jako nową. Nie gwarantuje odzyskania zmian sprzed zapisu na dysk. BackupValidation jest niezależnym parserem dla weryfikacji docelowego pliku oraz wczytania. Kopia ratunkowa pomija nieczytelne rekordy, a czytelne elementy z niespójną hierarchią przenosi do głównego folderu; liczniki są uwierzytelnione. Nie może zastąpić istniejącego sejfu. Pusty folder jest usuwany dopiero po sprawdzeniu również kosza i podfolderów. Operacje blokowane rozróżniają przerwę przed zatwierdzeniem bazy od zatwierdzenia i ostrzegają o nieusuniętym fragmencie pliku.

## Zmiany 1.0.2

Interfejs DeviceKeyStore rozdziela implementację przechowywania kluczy od mechanizmu poświadczeń. W produkcji AppServices tworzy DeviceKeys oparty na AndroidKeyStore; jedynie kod testów JVM posiada implementację w pamięci. AuthStore zapisuje licznik i czas przed sprawdzeniem poświadczenia, a po niezgodności odświeża czas bez zwiększania licznika. Zapobiega to skracaniu opóźnienia przez koszt PBKDF2. Bez zmian formatu danych.

Testy JVM plików używają rzeczywistego FileChannel.force na katalogu hosta, ponieważ emulacja libcore w Robolectric nie otwiera katalogów. Na Androidzie nie ma ścieżki zastępczej: nadal wykonywane są Os.open z O_NOFOLLOW, fstat i fsync, a błąd przerywa operację.
