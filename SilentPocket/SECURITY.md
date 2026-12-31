# Przegląd bezpieczeństwa SilentPocket 1.0.4-beta1

29 grudnia 2026. Przegląd wykonawczy, nie certyfikat bezpieczeństwa ani niezależny audyt penetracyjny. Wnioski z testów są rozdzielone w TEST_REPORT.md na testy JVM, symulowane API i próby urządzeniowe.

## Przegląd projektu

| Obszar | Mechanizm | Ograniczenia |
| --- | --- | --- |
| Poświadczenia | PBKDF2-HMAC-SHA-256 (600 000 iteracji), losowa sól, AES-256-GCM i dodatkowa warstwa Android Keystore. Licznik jest zapisywany przed próbą, a pełne opóźnienie liczone od niepowodzenia. | PIN ma mniejszą przestrzeń niż długie hasło. Keystore i odporność na cofnięcie stanu wymagają dalszych prób na urządzeniach. |
| Pliki i notatki | Zaszyfrowane pola Room, uwierzytelnione porcje plików, osobne klucze plików, unikalne nonce; zapis plików przez plik przejściowy i atomowe przeniesienie, fsync katalogu. | Baza nie jest zaszyfrowana w całości: identyfikatory, część stanu technicznego i terminy przypomnień pozostają widoczne w piaskownicy. GCM nie wykrywa usunięcia całego wiersza lub cofnięcia całej bazy. |
| Sesja | Identyfikator sesji nie jest kluczem; wyzerowanie kontrolowanych buforów, blokada czasowa i ręczna, FLAG_SECURE na ekranie blokady i w tle. | Nie można zagwarantować wyzerowania wszystkich kopii tekstu w środowisku zarządzanym, klawiaturze czy pamięci natywnej. Niezatwierdzone pola poświadczeń są czyszczone po przejściu do tła. Przy blokadzie może zakończyć się wcześniej autoryzowany zapis notatki. Szyfrowany szkic nie gwarantuje odzyskania tekstu sprzed jego trwałego zapisu ani przy braku miejsca. |
| Biometria | BIOMETRIC_STRONG, CryptoObject związany z kluczem autoryzowanym przy każdym użyciu; zmiana konfiguracji biometrii wymaga aktualnego PIN-u/hasła. | Sprzętowy Keystore i biometria nie są zastępowane implementacją testową w APK; testy z kluczami w pamięci nie potwierdzają działania sprzętu. |
| PDF/zdjęcia | Odrębny izolowany proces PDF bez eksportowanej usługi; limity rozmiaru oraz czasu otwarcia i renderowania; AndroidX ExifInterface. | Izolacja nie eliminuje kosztu CPU ani ryzyka błędu platformy. Wymaga prób urządzeniowych, zwłaszcza błędnych PDF i dużych obrazów. |
| Kopie | Osobne hasło, uwierzytelnianie strumienia, walidacja rekordów, scalanie albo zastępowanie transakcyjne. | Eksport przez dostawcę dokumentów może pozostawić niedokończony fragment. Hasło kopii nie jest odzyskiwane. Pełna kopia jest ponownie odczytywana i walidowana; ratunkowa jest oznaczona jako niepełna. Odtworzenie nie zmienia lokalnej ochrony okna ani czasu blokady; motyw może się zmienić. |
| Prywatność | Brak uprawnień sieciowych i reklamowych, brak konta, eksport tylko na życzenie. Systemowe kopie i transfer są wyłączone. Powiadomienia ogólne, schowek oznaczony jako wrażliwy. | Dostawca wybrany przez użytkownika, klawiatura i system mają własne zasady prywatności. Usuwanie schowka nie jest atomowe; nadpisanie pamięci flash nie jest gwarantowane. |
| Wydanie | R8, usuwanie zbędnych zasobów, release bez debugowania; osobny klucz wydawniczy dla SilentPocket. | Wydanie 1.0.3 używało innego klucza. Kopie klucza i hasła wydawcy pozostają poza repozytorium. |

## Zmiany 1.0.4-beta1

Zapis pełnej kopii i zastąpienie danych są blokowane, gdy pozostał nierozstrzygnięty szkic. Przy błędzie eksportu aplikacja informuje, jeśli nie udało się usunąć częściowo zapisanego pliku. Taki fragment może ujawniać treść. Generator ukrywa hasło po wstrzymaniu aktywności, a komunikat o uszkodzonym rekordzie respektuje maskowanie nazw.

Podpis wydawcy i klucze danych użytkownika pełnią odrębne funkcje. Odcisk certyfikatu wydawcy można porównać z signer.sha256. Starsze instalacje testowe wymagają przeniesienia danych z wykorzystaniem zweryfikowanej kopii. Nie udostępniaj prywatnych danych ani kluczy w publicznym zgłoszeniu.

## Zmiany 1.0.3

Dziennik szkicu jest szyfrowany kluczem sesji w prywatnym katalogu noBackupFilesDir. Atomowy zapis, synchronizacja i kontrola odczytu poprzedzają zapis Room. Po sukcesie szkic jest usuwany. Niezależny parser kopii sprawdza wszystkie rekordy, uwierzytelniony koniec strumienia, identyfikatory i hierarchię. Zmiany ochrony nie są automatycznie importowane, również gdy w Room pozostała starsza oczekująca operacja.

## Zmiana 1.0.2

Wcześniejszy czas oczekiwania był liczony od początku weryfikacji. Na wolnym urządzeniu koszt PBKDF2 mógł zużyć część lub całość tego czasu. Po poprawce niepoprawne poświadczenie odświeża znacznik czasu bez resetowania licznika. Test regresyjny sprawdza upływ pięciu sekund podczas próby i powstrzymanie kolejnej próby przez pełne opóźnienie.

Testy na hostach nie zmieniają mechanizmów Androida: w APK nie ma implementacji FixtureKeys ani funkcji synchronizacji katalogu hosta. Rzeczywista aplikacja nadal używa AndroidKeyStore i systemowych operacji Os.

## Zakres dalszego sprawdzenia

- Rzeczywiste telefony ARM64, restart, utrata dostępu do klucza urządzenia, biometria i aktualizacja kluczem o zgodnym certyfikacie.
- Odtworzenie kopii na drugim urządzeniu, uszkodzony PDF, skaner, duże pliki, ograniczenie pamięci, uprawnienia i praca offline.
- Niezależny przegląd ochrony danych przed publikacją. Nie przechowywać ważnych danych wyłącznie w wydaniu testowym.
- OCR celowo pominięto do wyboru i sprawdzenia całkowicie lokalnego silnika oraz licencji.

Wyniki kompilacji, Lint, kontroli artefaktów i testów: TEST_REPORT.md oraz reports/current/.
