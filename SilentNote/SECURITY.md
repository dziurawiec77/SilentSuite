# Ochrona i granice

Celem jest poufność i wykrycie zmian po uzyskaniu przez osobę trzecią pliku zamkniętego notesu lub kopii. Rozmiar i czas zapisu są widoczne. Brak ochrony przed podstawieniem starszej poprawnej wersji, zniszczeniem pliku, słabym hasłem, przejętym systemem, złośliwą klawiaturą, usługami dostępności czy dostępem do otwartej sesji. Odblokowany tekst może trafić do schowka przez działania użytkownika. Nie ma gwarancji usunięcia kopii w RAM, na flash ani zablokowania każdej metody przechwytywania. Wariant debug dopuszcza dostęp debugera.

## Przechowywanie i sesje

- Aplikacja deklaruje wyłącznie `android.permission.USE_BIOMETRIC` (bez uprawnienia do internetu). Dla całego okna ustawia `FLAG_SECURE` i wyłącza zrzut dla widoku ostatnich zadań. Nie zapisuje tekstu pól w stanie aktywności, wyłącza autouzupełnianie oraz prosi klawiaturę o pominięcie uczenia. W polach haseł wyłącza historię cofania. Ustawienie motywu znajduje się w prywatnych preferencjach poza zaszyfrowanym plikiem.
- `NotebookModel` zleca operacje na jednej kolejce dyskowej. Nowa edycja odkłada autozapis o 450 ms. Ręczne zatwierdzenie czeka na trwający zapis tej samej treści. Po błędzie zatwierdzenia szkic zostaje w edytorze do ponowienia operacji lub zamknięcia sesji.
- Po przejściu do tła, wyłączeniu ekranu lub upływie limitu aplikacja usuwa widoki, anuluje wyszukiwanie i zamyka sesję. Ostatni zapis trafia przed zamknięcie klucza. Odpowiedź z poprzedniej sesji nie może otworzyć notesu ponownie. Operacje już zlecone, w tym potwierdzony import albo zmiana hasła, mogą zakończyć się po blokadzie.
- W prywatnym katalogu `noBackupFilesDir` plik `notes.new` zawiera szyfrogram. Po synchronizacji zawartości następuje atomowe przeniesienie do `notes.bin`. Brakuje osobnej synchronizacji katalogu po zmianie nazwy. Nagłe przerwanie procesu, awaria pamięci lub zablokowanie aplikacji przy błędzie zapisu może spowodować utratę ostatnich zmian. Aplikacja nie ma dziennika odzyskiwania szkiców.
- Plik ma limit 4 MiB razem z narzutem 124 bajtów. Wewnątrz są 12 bajtów metadanych notesu oraz 22 bajty na każdy wpis oprócz tekstu. Maksymalnie 2048 wpisów wraz z koszem. Tytuł, treść i folder mają odpowiednio 256, 262144 i 128 jednostek UTF-16. Edytor dodatkowo sprawdza długość kodowania UTF-8 całego notesu. Przetwarzanie nadal wymaga pamięci na cały plik i bufory robocze.
- Hasło nowego notesu lub nowe hasło po zmianie wymaga co najmniej 16 punktów kodowych, do 256 jednostek UTF-16. Otwieranie wcześniejszych kopii zachowuje zgodność z poprzednią regułą. Po użyciu aplikacja czyści tablicę znaków hasła i roboczą tablicę UTF-8. Kopii utrzymywanych przez środowisko wykonawcze, bibliotekę lub klawiaturę nie można wykluczyć.

## Opcjonalna biometria (od 1.3.0)

- Domyślnie wyłączona. Włączenie wymaga otwartego notesu, ponownego potwierdzenia jego hasła i kryptograficznego uwierzytelnienia w systemowym BiometricPrompt. Używane są tylko silne biometrie klasy 3; kod blokady telefonu nie jest zamiennikiem hasła notesu.
- Android Keystore tworzy oddzielny klucz AES-256-GCM z autoryzacją każdej operacji (`AUTH_BIOMETRIC_STRONG`, czas 0). Nowa rejestracja biometrii unieważnia klucz zgodnie z kontraktem Android Keystore. Szczegóły sprzętowego przechowywania kluczy zależą od urządzenia.
- Prywatny plik `biometric.bin` w katalogu no-backup zawiera jedynie wersjonowany szyfrogram klucza danych, nonce oraz SHA-256 nagłówka oryginalnego sejfu. Nagłówek jest AAD szyfrogramu. Nie zawiera hasła ani szablonu biometrycznego. Weryfikacja dokumentu odbywa się nadal przez AES-GCM i dekodowanie Book.
- Zmiana hasła, potwierdzony import lub wyłączenie biometrii usuwają dostęp biometryczny. Niepowodzenie konfiguracji nie zmienia pliku notesu. Blokada, wygaszenie ekranu i przejście do tła anulują prompt i odrzucają spóźnione odpowiedzi. Hasło pozostaje dostępne po anulowaniu lub awarii biometrii.
- Eksport .snote nigdy nie zawiera koperty ani klucza Keystore. Nie można odzyskać hasła za pomocą biometrii. Przed zmianą telefonu zachowaj sprawdzoną kopię i hasło. Zmiana formatu .snote nie była potrzebna.

## Format .snote v1

Liczby są zapisane w porządku big endian. Zakresy bajtów w tabeli obejmują obie granice.

| Bajty | Zawartość |
|---|---|
| 0–19 włącznie | SNOT, następnie cztery int32 dla wersji 1, 19456 KiB, 2 przebiegów, 1 wątku |
| 20–35 | losowa sól Argon2id v1.3, hasło UTF-8 bez normalizacji, wyjście 32 B |
| 36–47 | losowy nonce klucza |
| 48–95 | zaszyfrowany losowy klucz danych 32 B i tag 16 B, AAD pierwsze 48 B |
| 96–107 | świeży losowy nonce danych |
| od 108 | zaszyfrowany Book z tagiem 16 B, AAD pierwsze 108 B |

Obie warstwy używają AES-256-GCM. Nonce generuje SecureRandom, bez rejestru kolizji. Sprawdzany jest cały stały prefiks przed KDF. Wewnętrzny format ma trzy int32 (rozmiar tekstu, sekundy, liczba wpisów), następnie dla każdego wpisu trzy pola UTF-8 z int32 długości w bajtach (tytuł, tekst, folder), czas Unix w ms jako int64 i dwa bajty logiczne przypięcia i kosza. Zmiana hasła wymienia też klucz danych. Eksport kopiuje szyfrogram, dostęp SAF nie jest utrwalany. Import zatwierdza dopiero zweryfikowany plik po decyzji użytkownika. Błąd eksportu może pozostawić niekompletny plik docelowy.

## Zależności i weryfikacja

W konfiguracji `releaseRuntimeClasspath` znajdują się Kotlin stdlib 2.2.21, JetBrains annotations 13.0 i bcprov-jdk18on 1.87. Kod aplikacji używa lekkiego interfejsu Bouncy Castle do Argon2id, a do AES-GCM standardowego interfejsu JCA. Zależności testowe JUnit 4.13.2, Hamcrest Core 1.3 i opcjonalny Robolectric 4.16.1 są oddzielone od pakietu aplikacji. Warianty Gradle release korzystają z R8. Alternatywny skrypt bez Gradle uruchamia D8 na pełnych bibliotekach.

Plik `ci/jvm.sha256` zawiera oczekiwane sumy JAR do kompilacji ręcznej. Plik `ci/wrapper.sha256` pozwala sprawdzić wrapper, jego konfigurację i skrypty startowe. Gradle 8.13 weryfikuje sumę dystrybucji zapisaną w konfiguracji wrappera. Weryfikacja sum względem plików z tego samego archiwum służy wykrywaniu zmian względem znanej wersji. Nie potwierdza samodzielnie tożsamości wydawcy.

Przed publikacją przechowuj stały klucz podpisu poza repozytorium i sprawdź odcisk certyfikatu przez niezależny kanał. Dołączony lokalny APK ma oddzielny identyfikator i podpis jednorazowy. Projekt nie zawiera prywatnego klucza do tej kompilacji.

## Materiały referencyjne

- [Ochrona okna aplikacji w Androidzie](https://developer.android.com/security/fraud-prevention/activities)
- [Podpisywanie aplikacji i zgodność aktualizacji](https://developer.android.com/studio/publish/app-signing)
- [Wersjonowanie aplikacji na Androida](https://developer.android.com/studio/publish/versioning)
- [Bouncy Castle Java 1.87](https://www.bouncycastle.org/resources/new-release-bouncy-castle-java-1-87/)
