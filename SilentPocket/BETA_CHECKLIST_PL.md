# SilentPocket 1.0.4-beta1 • próba na telefonie

Użyj osobnego telefonu testowego i niepoufnych plików. Zachowaj oryginały w innym miejscu. W tym samym profilu nie instaluj na przemian wersji debug i wydania beta. Starsza 1.0.3 ma inny certyfikat. Jeżeli jest tam ważna zawartość, postępuj według [instrukcji przejścia](USER_GUIDE_PL.md#przejście-z-103).

Zanotuj model, numer wersji Androida, poprawki systemu i używany język. Wpisz wynik w kolumnie tego telefonu. Znak „—” oznacza brak wyniku. Na sprzęcie bez odpowiedniego czujnika wpisz „brak sprzętu”. To karta do wypełnienia. [Raport testów](TEST_REPORT.md) zawiera wyniki wykonanych już kontroli.

| Próba i oczekiwany efekt | Android 13 | Android 15 |
| --- | :---: | :---: |
| Uruchom podpisany APK w trybie samolotowym. Utwórz profil. Po zamknięciu i ponownym otwarciu widzisz ekran odblokowania. | — | — |
| Zapisz notatkę „Zażółć gęślą jaźń” z listą zadań. Odblokuj ponownie, wyszukaj fragment treści. Zachowała się cała notatka. | — | — |
| Włącz maskowanie, blokadę natychmiastową i ochronę zrzutów. Zgaś ekran, następnie otwórz widok ostatnich aplikacji. Treść pozostaje ukryta. Po powrocie wymagane jest odblokowanie. | — | — |
| Włącz biometrię. Anuluj potwierdzenie, użyj prawidłowego odcisku, potem odblokuj PIN-em. Po anulowaniu aplikacja pozostaje zablokowana. | — | — |
| W generatorze odsłoń hasło. Przełącz aplikację i wróć. Po powrocie hasło nie jest widoczne. | — | — |
| Odmów dostępu do aparatu i wróć do notatek. Potem przyznaj dostęp. Zeskanuj dwie strony, obróć jedną i sprawdź obie w zapisanym PDF. | — | — |
| Otwórz zdjęcie z obrotem EXIF, błędny PDF, potem poprawny PDF. Po komunikacie o błędzie kolejne podglądy działają. | — | — |
| Zaimportuj dwa pliki i wyeksportuj kopię. Porównaj treść lub sumę SHA-256. Anuluj następny eksport i sprawdź, czy dostawca dokumentów pozostawił fragment. | — | — |
| Odmów powiadomień. Ustaw przypomnienie i później przyznaj zgodę. Sprawdź również po restarcie i odblokowaniu. Alert nie zdradza tytułu ani treści. Odnotuj opóźnienie. | — | — |
| Włącz większą czcionkę i jasny oraz ciemny motyw. Sprawdź zapis z widoczną klawiaturą i gest cofania. Przyciski nie mogą znikać pod paskami systemu. | — | — |
| Zrób pełną kopię. Zweryfikuj hasło, a na drugim urządzeniu sprawdź odmowę przy błędnym haśle. Scal prawidłową kopię, porównaj tekst, pliki, foldery i kosz. Przypomnienia pozostają lokalne. | — | — |

## Kiedy wstrzymać dystrybucję

Wstrzymaj ją przy utracie danych, nieoczekiwanym odblokowaniu, ujawnieniu treści lub awarii uniemożliwiającej odtworzenie poprawnej kopii. Do zgłoszenia dołącz model telefonu, wersję systemu, kroki, oczekiwany wynik i to, co faktycznie się stało. Używaj danych przykładowych. Nie załączaj kopii sejfu, haseł, kluczy ani zdjęć prywatnych danych.

Próbę aktualizacji na miejscu wykonaj, kiedy dostępne będą dwa podpisane wydania z kodami 7 i wyższym. Najpierw utwórz próbne dane w becie. Zainstaluj kolejne wydanie bez odinstalowania bety, a potem sprawdź odblokowanie, treści i możliwość wykonania kopii.
