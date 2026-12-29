# SilentGallery 1.0 beta 1 — audyt i wyniki testów

**Stan z 29.12.2026, 01:04 CET.** Wersja do testów na Androidzie 13, 15 i 17. Beta instaluje się obok alpha4. Poprawiono dwa błędy alfy związane z tworzeniem kopii i usuwaniem plików. Zachowaj alfę, niezależną kopię .sg i oryginalne multimedia. Podczas testów pozostaw wyłączone usuwanie oryginałów.

**Wynik.** Na trzech emulatorach AOSP zainstalowano ten sam APK. Na każdym zakończyły się powodzeniem próby interfejsu, schowka i sterowania odtwarzaczem. Przeszło także 31 z 31 testów Robolectric. Pozostała weryfikacja na fizycznych telefonach, zwłaszcza obrazu, dźwięku i współpracy z systemowymi dostawcami plików.

## Jak przejść z alpha4

1. Pozostaw alfę na telefonie. W jej ustawieniach zapisz plik .sg w miejscu dostępnym także poza aplikacją.
2. Zainstaluj APK bety. Przy pierwszym otwarciu wybierz **Przywróć zaszyfrowaną kopię** przed utworzeniem nowego schowka. Podaj hasło użyte w alfie.
3. Porównaj albumy, notatki i liczbę plików. Otwórz kilka zdjęć i filmów. Zapisz osobną kopię z bety. Odtworzenie jej w pustym schowku to najlepsze potwierdzenie, że masz użyteczny plik.
4. Zmiana hasła w becie dotyczy jej schowka. Starsze kopie i zainstalowana alfa działają nadal z wcześniejszym hasłem.

## Zakres sprawdzenia

| Android | API | Robolectric | Schowek w ART | Instalacja i start | Interfejs | Odtwarzacz |
| --- | --- | --- | --- | --- | --- | --- |
| 13 | 33 | 11/11 | zaliczono | zaliczono | zaliczono | zaliczono |
| 15 | 35 | 10/10 | zaliczono | zaliczono | zaliczono | zaliczono |
| 17 | 37 | 10/10 | zaliczono | zaliczono | zaliczono po powtórzeniu | zaliczono |

**31/31** obejmuje powtórzenia scenariuszy na różnych poziomach API. Robolectric użył klas aplikacji, zasobów i skompilowanego manifestu. Wyboru plików dokonywał test z lokalnym dostawcą dokumentów. Osobna próba Android Runtime (ART) uruchamia na emulatorze kod schowka zbudowany z Vault.kt. Sprawdza odtworzenie kopii alpha4, tekst notatki, album, bajty zdjęcia i ponowne utworzenie identycznej kopii.

**Instalacja.** Na każdym systemie sprawdzono podpis i odczytano sumę SHA-256 pliku base.apk po instalacji. Zgadzała się z sumą udostępnionego APK. Menedżer pakietów potwierdził wersję 1.0-beta1 i kod 5. We wszystkich trzech przypadkach aplikacja wystartowała od zera.

**Interfejs.** Test zainstalowanej bety obejmuje tworzenie schowka, zapis, edycję i usuwanie notatki, blokadę, sortowanie, motywy, import dwóch testowych zdjęć z MediaStore, powiększenie, przejście między zdjęciami, EXIF oraz zmianę hasła. W tym scenariuszu wynik wyboru plików przekazano programowo. Na nowym emulatorze Androida 15 cały scenariusz z poprawionym gestem przeszedł bez ręcznej interwencji. Wersja aplikacji pozostała ta sama. Na Androidzie 17 powtórzono test po ponownym utworzeniu ekranu przez system. Szczegóły obu przebiegów znajdują się poniżej.

**Systemowy wybór pliku.** W osobnym teście na Androidzie 15 aplikacja otworzyła systemowy selektor DocumentsUI. Po zamknięciu ostrzeżenia interfejsu systemowego przyciskiem „Czekaj” skrypt anulował wybór. Zdjęcie nie pojawiło się w schowku. Po ponownym otwarciu selektora skrypt wybrał przygotowany JPEG. Aplikacja wyświetliła jego miniaturę, a suma SHA-256 oryginału pozostała taka sama. Na końcu skrypt usunął jedynie utworzony przez siebie plik źródłowy. Wynik zapisano w `evidence/picker-35.txt`.

**Odtwarzanie.** Po zmianie hasła ponownie otwarto schowek. Dla filmu H.264 i ścieżki ciszy AAC sprawdzono start, postęp odtwarzania, pauzę, wznowienie i zwolnienie odtwarzacza. Te wyniki opisują stan odtwarzacza. Nie rozstrzygają o jakości obrazu ani dźwięku.

**Warunki prób.** Pierwszą próbę instalacji na Androidzie 15 podjęto przed zakończeniem rozruchu. Usługa pamięci masowej nie była jeszcze gotowa. Log zachowano w `evidence/installation-35-before-boot.txt`. Wszystkie zaliczone próby instalacji odbyły się po pełnym rozruchu.

### Scenariusze interfejsu w Robolectric

- Import dwóch zdjęć, ponowne odblokowanie, sortowanie, powiększanie, przesuwanie między zdjęciami, wymiary i model aparatu z EXIF.
- Tworzenie, edytowanie i usuwanie notatek, 25 notatek na dwóch stronach, zmiana hasła z zachowaniem notatki i obrazu.
- Maska hasła, flaga zabezpieczenia okna, wyłączenie ekranu, przedawnienie sesji, odrzucenie kliknięcia z poprzedniego widoku.
- Nieprawidłowy rozmiar, powtórzony wybór, anulowanie importu, nierozpoznawane adresy oraz różnice zawartości przed prośbą o usunięcie oryginału.
- Eksport zdjęcia z porównaniem bajtów, zapis i odtworzenie .sg, wykrycie skrócenia pliku przez dostawcę do trzech bajtów oraz dostępność oryginalnego schowka po błędzie.
- Nawigacja Wstecz, odstępy od pasków systemowych i klawiatury.

**Uwaga do Androida 13.** Pierwszy rozszerzony przebieg całego zestawu dał 26/27. Robolectric na API 33 odczytał w ApplicationInfo wyłączoną obsługę nowego gestu, mimo że aapt2 potwierdził ustawienie w binarnym manifeście. Skrypt sprawdza teraz tę wartość w APK, a scenariusz nowego gestu ustawia ją w symulacji przed startem aktywności. Dodatkowy test sprawdza starszą ścieżkę onBackPressed. Obie przeszły. Pełny wynik obejmuje także dodane później próby stronicowania.

## Ustalenia i poprawki

| Priorytet | Odtworzony problem lub ryzyko | Zmiana w becie i wynik |
| --- | --- | --- |
| Wysoki | Po skróceniu pliku key w otwartej sesji alpha4 zgłosiła udaną kopię, której nie dało się odtworzyć. | Schowek sprawdza zgodność z odblokowanym plikiem klucza. Testy skrócenia i zmiany jednego bajtu przerwały zapis przed pierwszym bajtem kopii. |
| Wysoki | Podczas wymuszonego błędu usuwania w alfie wpis znikał z indeksu, choć obiekt pozostał na dysku. | Beta sprawdza typ obiektu i wynik usunięcia. W razie niepowodzenia próbuje przywrócić indeks. Próba z nieusuwalnym obiektem zachowała wpis i zgłosiła błąd. |
| Wysoki | Otwarta sesja mogła kontynuować eksport po blokadzie. | Transfer kontroluje stan sesji między blokami. Uszkodzenie końcówki pliku wykrywane jest przed wysłaniem jawnych danych. Zapisany wcześniej fragment może pozostać u dostawcy. |
| Średni | Dostawca może zwrócić mniej bajtów, niż deklaruje, lub nie utrwalić pełnej kopii. | Import sprawdza dostępną długość. Po eksporcie lub zapisie kopii aplikacja próbuje odczytać plik i porównać SHA-256. Brak zgody na odczyt oznacza brak potwierdzenia. |
| Średni | Jedna ścieżka Wstecz nie wystarcza po podniesieniu docelowego SDK. Duże listy tworzyły wiele widoków. | Dodano OnBackInvokedDispatcher od API 33, zachowano starszą metodę i ograniczono listy notatek i albumów do 24 pozycji na stronę. |

### Pozostałe testy

- W kontrolnym przebiegu alpha4 uzyskała 12/12 w pierwotnych czterech testach powtórzonych na trzech poziomach API. Dwie dodatkowe próby poza tym zestawem ujawniły opisane wyżej problemy. Kopia wzorcowa pochodzi z oryginalnego kodu alpha4 i zawiera wyłącznie dane syntetyczne.
- Testy JVM objęły m.in. odmowę nadpisania, nieprawidłowe hasło, przerwaną zmianę hasła, odrzucenie starego hasła po zmianie, polskie znaki, uszkodzone dane, końcowe nadmiarowe bajty, odczyt losowy, zgodność zawartości po migracji, odtwarzanie poprzedniej kopii oraz sprzątanie po anulowaniu.
- Dodatkowa próba na JVM ze stertą ograniczoną do 192 MiB objęła 1000 notatek, plik o długości 67 108 987 bajtów i 10 pozycji odczytu. Po wymuszeniu błędu wyjścia schowek zachował wszystkie wpisy. Powtórzone tworzenie kopii, przywrócenie i porównanie SHA-256 eksportu zakończyły się powodzeniem.
- Po ponownej kompilacji źródeł wypakowanych z projektu porównano classes.dex, AndroidManifest.xml, resources.arsc i skompilowaną ikonę. Wszystkie cztery elementy były identyczne bajt po bajcie. Cały APK zawiera też podpis i metadane archiwum.

### Powtórzenie testów po rozpakowaniu projektu

Na świeżo rozpakowanym archiwum sprawdzono sumy plików i tożsamość dołączonego APK. Powtórzono testy JVM, cztery przerwania procesu, test multimediów oraz próbę z dużym plikiem. Manifest, zasoby, kod DEX i obie próbki mediów po ponownym zbudowaniu pakietu testowego były identyczne z odpowiednimi plikami w drugiej wersji testu. Log znajduje się w `evidence/recheck-archive.txt`.

### Zgodność multimediów po odtworzeniu kopii

Test JVM objął czterosekundowy film MP4 z ruchomą planszą kontrolną H.264 (480 × 270, 24 kl./s), plik M4A z ciszą AAC stereo oraz tekst UTF-8 z polskimi znakami i emoji. Po imporcie, utworzeniu kopii i przywróceniu do osobnego schowka sprawdzono albumy, nazwy, odczyt w różnych miejscach strumienia oraz koniec pliku. Wszystkie trzy eksporty były identyczne z oryginałami. FFmpeg odczytał film i dźwięk bez błędów. Sumy wszystkich 96 zdekodowanych klatek wideo i 173 ramek audio były zgodne. Test nie mierzy płynności odtwarzania w Androidzie. Szczegóły są w `evidence/media.txt`.

### Nagłe zakończenie procesu

W czterech niezależnych procesach JVM przerwano przywracanie archiwum, zapis indeksu z nową notatką, import po zapisie pliku oraz zmianę hasła tuż przed podmianą pliku klucza. Po każdym przerwaniu udało się otworzyć poprzedni schowek dotychczasowym hasłem. Notatka, album, eksport JPEG i ponowna kopia zgadzały się ze wzorcem. Ponowne przywrócenie, import, zmiana hasła i zalogowanie nowym hasłem też się powiodły.

**Ograniczenie dotyczące miejsca na dysku.** Po czterech przerwaniach pozostały katalog roboczy odtwarzania, dwa pliki .part i jeden obiekt poza indeksem. Zajmują miejsce. W tej wersji nie dodano automatycznego kasowania takich pozostałości. Po awarii sprawdź obecność ostatnio dodawanych plików i zachowaj ich oryginały. Nie czyść danych aplikacji bez odtworzonej kopii. Szczegóły próby zawiera `evidence/restart.txt`.

### Powrót do pełnego zdjęcia przed zmianą kadru

Po powiększeniu pierwszego zdjęcia test próbował od razu przesunąć galerię. Przy powiększeniu ruch palca służy do przesuwania obrazu. Pierwsze dodatkowe przesunięcie nie zmieniło zdjęcia. Po wysłaniu przez ADB podwójnego stuknięcia i gestu w lewo aplikacja pokazała drugie zdjęcie, a test potwierdził dane EXIF. Te dodatkowe gesty są częścią wyniku i zapisano je w `evidence/swipe-35.txt`. Pierwsza próba na Androidzie 15 wymagała więc interwencji podczas nawigacji. Wersja aplikacji pozostała bez zmian.

Po tej próbie zmienił się sam test interfejsu. Odczytuje skalę po geście powiększenia i w razie potrzeby wykonuje podwójne stuknięcie. Przed przesunięciem sprawdza powrót do skali początkowej. Obie wersje kodu testowego są poza APK użytkownika. W folderze `evidence` zachowano dane kompilacji i różnicę obu wariantów testu.

Na Androidzie 13 i 17 test sam wykonał podwójne stuknięcie po powiększeniu, potwierdził powrót do skali 1× i przeszedł do drugiego zdjęcia. Odczytał też model aparatu z danych EXIF. Nie były potrzebne dodatkowe gesty z ADB.

Na nowym emulatorze Androida 15 ponowiono test z poprawionym gestem. Przeszedł bez sterowania z zewnątrz. Oba przebiegi dokumentują `evidence/instrumentation-35.txt` oraz `evidence/instrumentation-35-repeat.txt`. Powtórzono też z powodzeniem próbę sterowania odtwarzaczem.

### Pierwszy rozruch Androida 17

Pierwsza instalacja na Androidzie 17 i start głównej aktywności zakończyły się powodzeniem. Przy jednoczesnej pracy dwóch emulatorów pamięć hosta stała się ograniczeniem. Po zapisaniu wyniku startu zamknięto emulator Androida 17 przed zakończeniem instalacji pakietu testowego. W systemach testowych wystąpiły też opóźnienia usług telefonu i programu uruchamiającego. Po uruchomieniu Androida 17 jako jedynego emulatora instalacja obu pakietów powiodła się. Zainstalowany ponownie APK zachował tę samą sumę SHA-256 i numer wersji. Próby dotyczyły wyłącznie danych testowych.

### Ponowne utworzenie ekranu w Androidzie 17

Po naciśnięciu „Utwórz” system zniszczył i ponownie utworzył aktywność. Aplikacja wróciła do formularza z dwoma polami hasła. Test nadal odwoływał się do poprzedniego ekranu i czekał na widok notatek. Zatrzymano tę próbę poleceniem ADB i uruchomiono test na tej samej instalacji bez czyszczenia danych. Komunikat `Process crashed` w logu pierwszego przebiegu pojawił się po wymuszonym zatrzymaniu procesu testowego. Log nie potwierdza samocznej awarii aplikacji. Zdarzenia systemowe i wynik przerwanej próby zawiera `evidence/relaunch-37.txt`.

Ponowiona próba zakończyła się wynikiem PASS. Utworzenie schowka, edycja i usunięcie notatki, import obu zdjęć, gesty, EXIF oraz zmiana hasła i odblokowanie przeszły na tym samym APK. Po ponownym utworzeniu ekranu sprawdź, czy aplikacja prosi o odblokowanie, czy znów pokazuje formularz tworzenia. Przerwana operacja może wymagać powtórzenia. Przebieg z tworzeniem pustego schowka nie sprawdza odtwarzania interfejsu w trakcie importu ani zmiany hasła.

### Obraz i dźwięk na emulatorze

Na Androidzie 13, 15 i 17 odtwarzacz potwierdził postęp odtwarzania, rozmiar wideo, pauzę, wznowienie i zwolnienie odtwarzacza. Logi emulatorów zawierają ostrzeżenia o buforze grafiki, niedostępnym dekoderze sprzętowym i braku klatki H.264. Wybrane komunikaty są w plikach `evidence/renderer-33.txt`, `evidence/renderer-35.txt` i `evidence/renderer-37.txt`. Ten wynik nie potwierdza poprawnego wyświetlenia każdej klatki ani słyszalnego dźwięku. Ścieżka AAC zawierała ciszę.

### Warunki prób instalacyjnych

Emulatory AOSP x86_64 działają z programową emulacją procesora. W jednej z prób na Androidzie 15 systemowy Watchdog zrestartował proces systemowy po 79 sekundach blokady wątku głównego. Zdarzenie poprzedziło instalację aplikacji. Skrócony log znajduje się w `evidence/system-35-boot.txt`. W kolejnej konfiguracji zegar emulatora zależy od liczby wykonanych instrukcji. Próby mają ocenić działanie funkcji. Czasy uruchomienia i reakcji w tym środowisku nie opisują wydajności na telefonie.


Na świeżym emulatorze Androida 15 przy powtórzeniu prób system zgłosił opóźnienia procesów telefonu (`com.android.phone`) i interfejsu systemowego (`com.android.systemui`). Zarejestrowane w trakcie rozruchu komunikaty ANR dotyczą tych usług systemowych. Zdarzenia z rozruchu są w `evidence/boot-35-repeat.txt`. Wersję 1.0-beta1 i zgodną sumę SHA-256 po ponownej instalacji potwierdza `evidence/package-35-repeat.txt`. Polecenie startu zwróciło wynik poprawny, ale w momencie sprawdzania na pierwszym planie był jeszcze kreator konfiguracji emulatora. Sam ten wynik nie potwierdza obsługi interfejsu.

### Okno systemowe w trakcie próby selektora

Na Androidzie 15 przy pierwszym otwarciu DocumentsUI ostrzeżenie z procesu `com.android.systemui` zasłoniło selektor. Po sprawdzeniu aktywnego okna poleceniem ADB wybrano „Czekaj” w tym ostrzeżeniu. Dalsze anulowanie wyboru i sprawdzenie powrotu do galerii wykonał skrypt. Interwencja dotyczyła oddzielnej próby selektora, już po zakończeniu automatycznego testu gestów i odtwarzania. Dokumentują ją `evidence/systemui-35.png` i `evidence/picker-focus-35.txt`.

## Ograniczenia i próby przed wydaniem stabilnym

W archiwum znajduje się lista prób `Testy-telefon.md` z oczekiwanymi wynikami. Sprawdzenia na fizycznych telefonach pozostają otwarte.

1. Na docelowych urządzeniach sprawdź powrót z systemowego selektora, obrót ekranu, wycięcie ekranu, powrót z tła oraz działanie przy małej ilości pamięci i miejsca na dysku.
2. Warto przetestować długie nagrania, odtwarzanie i pauzę, realne kodeki, pliki HEIC oraz wideo o wysokiej rozdzielczości. Test dużego strumienia sprawdza operacje na bajtach.
3. Nie zatwierdzano usuwania prywatnych zdjęć. Sprawdzenie kwalifikacji do usunięcia używało symulowanego MediaStore. Do próby zgody i odmowy w systemowym oknie użyj wyłącznie zbędnych kopii. Dostawca może ukrywać metadane. Oryginał może też ulec zmianie po porównaniu.
4. Kopia .sg ujawnia rozmiary bloków i nie rozpoznaje podstawienia starszej prawidłowej kopii. Przywracanie wymaga pustej instalacji. Nagłe odcięcie zasilania, awaria nośnika oraz jednoczesna awaria zapisu i wycofania zmian pozostają poza sprawdzonym zakresem.
5. Aplikacja nie deklaruje uprawnień, w tym INTERNET. Nie zawiera natywnych bibliotek .so. Miejsce docelowe wybrane w Androidzie może synchronizować pliki z chmurą. Eksport multimediów tworzy jawną kopię. Kontrola kodu, pakietu i testy regresji nie stanowią certyfikacji bezpieczeństwa.

## Identyfikacja wydania

| Pole | Wynik |
| --- | --- |
| Pakiet i wersja | pl.silentgallery.beta1 · 1.0-beta1 · versionCode 5 |
| SDK | minSdk 31 · compileSdk 37 · targetSdk 37 |
| Zależności aplikacji | Kotlin 2.1.21 · Tink Android 1.24.0 · Bouncy Castle 1.87 |
| APK | 94 694 bajty · podpis testowy v3 · zipalign i kontrola sumy DEX poprawne |
| SHA-256 APK bety | `7ecac71c59b13b8cb9796679b6c5f3dc7c2a64f08ef4a325658de2524cd32ec3` |
| SHA-256 certyfikatu bety | `b491ad917734abcf5531190084eebd1f4c73f7f13d1efd7e9b7f49b223bac1ae` |
| SHA-256 ZIP alpha4 | `e9f9f5acabe597cb227d91f71dc5ce97bb391af3dc1d8307826a56ad9adb76dc` |
| SHA-256 APK alpha4 | `4ec5033f153f07b5d3e233d267da6c96ffbe4025901622711d685e33e0353646` |

Brak prywatnego klucza podpisującego alfę uzasadnia odrębny pakiet. Beta jest podpisana kluczem testowym, którego nie umieszczono w archiwum. Aktualizacja w miejscu wymaga zgodnego podpisu. Przy kolejnych kompilacjach z innym podpisem zachowaj sprawdzoną kopię .sg.

Pliki z wynikami są w katalogu evidence. README.md zawiera instrukcję powtórzenia testów. Kompilator zgłosił przestarzałą metodę układu okna używaną na starszych API oraz powtarzające się metadane module-info w zależnościach. Oba ostrzeżenia są widoczne w logu.

## Dokumentacja Androida wykorzystana przy ocenie

- [Dostęp do dokumentów przez selektor systemowy](https://developer.android.com/training/data-storage/shared/documents-files)
- [MediaStore i potwierdzanie usuwania](https://developer.android.com/reference/android/provider/MediaStore#createDeleteRequest(android.content.ContentResolver,java.util.Collection%3Candroid.net.Uri%3E))
- [Nawigacja Wstecz](https://developer.android.com/guide/navigation/custom-back/predictive-back-gesture)
- [Zmiany układu okna w Androidzie 15](https://developer.android.com/about/versions/15/behavior-changes-15)
- [Android 17 i ograniczenia pamięci oraz dźwięku](https://developer.android.com/about/versions/17/behavior-changes-all)
- [Zmiany dla aplikacji kierowanych na Androida 17](https://developer.android.com/about/versions/17/behavior-changes-17)
