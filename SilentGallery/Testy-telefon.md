# SilentGallery 1.0 beta 1 • próba na telefonie

To lista do weryfikacji na sprzęcie. Wyniki z emulatorów opisuje plik Audyt.md. Wykonaj próby na zbędnych kopiach plików. Nie czyść danych aplikacji, nie usuwaj alfy i nie testuj usuwania na jedynym egzemplarzu zdjęcia.

## Zanim zaczniesz

- Zanotuj model telefonu, wersję Androida, wersję aplikacji i ilość wolnego miejsca.
- Przygotuj dwa zdjęcia, krótki film z dźwiękiem, nagranie i plik tekstowy z polskimi znakami. Jeśli telefon zapisuje w HEIC, dodaj taki plik.
- Zdecyduj przed pierwszym uruchomieniem, czy odtwarzasz kopię z alpha4, czy tworzysz pusty schowek. Przywracanie działa tylko do pustej instalacji. Do osobnej próby odtworzenia użyj drugiego pustego profilu lub urządzenia testowego.
- W ustawieniach pozostaw wyłączone usuwanie oryginałów po imporcie.

## Sprawdzenie

| Próba | Co zrobić | Oczekiwany wynik |
| --- | --- | --- |
| Uruchomienie | Otwórz betę i obróć telefon. Wysuń klawiaturę. | Pola oraz przyciski są dostępne. Można je przewinąć ponad klawiaturę i paski systemowe. |
| Wybór plików | Otwórz selektor, anuluj, potem zaznacz dwa zdjęcia i zatwierdź. | Po anulowaniu lista się nie zmienia. Po zatwierdzeniu są dwie miniatury, a oryginały pozostają dostępne. |
| Galeria | Powiększ zdjęcie, przesuń obraz, stuknij dwukrotnie i przesuń w bok. | Przy powiększeniu przesuwa się obraz. Po powrocie do 1× można przejść do kolejnego zdjęcia. Sprawdź orientację i dostępne EXIF. |
| Notatki | Zapisz „Łódź • próba”, edytuj, zablokuj i ponownie otwórz schowek. | Zapisana zmiana przetrwała. Niezapisane poprawki mogą zostać utracone przy blokadzie. |
| Film i dźwięk | Otwórz film z dźwiękiem i osobne nagranie. Sprawdź obraz, głośnik, pauzę, wznowienie, przejście w tło i powrót. | Obraz jest czytelny i zsynchronizowany z dźwiękiem. W tle odtwarzanie zostaje wstrzymane. Po powrocie można je wznowić po ewentualnym odblokowaniu. |
| Prywatność | Zapisz notatkę, wyłącz ekran, włącz go i otwórz aplikację. Powtórz po przekroczeniu ustawionego czasu w tle. | Do powrotu do zawartości jest potrzebne hasło. |
| Eksport | Wyeksportuj testowe zdjęcie do nowego pliku. | Plik otwiera się poza schowkiem. Porównaj jego wielkość i, jeśli to możliwe, sumę SHA-256 z oryginałem. Eksport tworzy jawną kopię. |
| Kopia i hasło | Zachowaj starszą kopię, zmień hasło, zapisz nową kopię pod inną nazwą. Odtwórz ją w osobnej, pustej instalacji testowej. | Nowa kopia działa z nowym hasłem. Widoczne są albumy i notatki, a zdjęcia oraz nagrania otwierają się. Poprzednia kopia zachowuje poprzednie hasło. |

## Jak opisać problem

Zapisz model i wersję systemu, kroki, typ i przybliżony rozmiar pliku, oczekiwany wynik oraz rzeczywisty komunikat. Zaznacz, czy problem występuje po ponownym otwarciu. Nie dołączaj haseł, prywatnych zdjęć ani kopii schowka.
