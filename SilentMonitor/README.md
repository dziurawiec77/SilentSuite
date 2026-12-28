# SilentMonitor 1.0-alpha2

**Made by Maxi and Dżipiti Kapela**

[Pobierz podpisany APK w Releases](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentMonitor-v1.0-alpha2).

Lokalne pomiary urządzenia i narzędzia diagnostyczne. Brak uprawnienia INTERNET.

Pulpit, sprzęt, bateria i narzędzia. Pomiary 1, 2 lub 5 s; 360 w aktywnej sesji, 1800 w zapisanej historii. Błędne wiersze CSV są pomijane, zachowywana jest poprawna część oraz kopia uszkodzonego pliku przy pierwszym doprowadzeniu historii do poprawnego stanu. Historia nie jest szyfrowana aplikacyjnie. Raport uproszczony jest domyślny; szczegółowy świadomie dodaje dane urządzenia. Moc jest szacunkiem netto po stronie baterii, a nie mocą ładowarki.

Android 12+ (minSdk 31), targetSdk 35. Aplikacja w języku polskim. Stan: wydanie alfa po audycie, nie wydanie produkcyjne.

## Budowanie

Linux x86_64, JDK 21, Bash, curl, unzip, zip, sha256sum, Python 3 (testy). Skrypt prepare.sh pobiera narzędzia oraz zależności o ustalonych sumach kontrolnych. Sprawdź warunki licencji SDK przed pobraniem.

```bash
export SG="$PWD/sg-tools"
bash prepare.sh
bash build.sh
(cd tests && python3 fetch.py && bash run.sh)
```

### Podpis wydawcy

Stały identyfikator: `com.silentsuite.silentmonitor`; alias: `silentmonitor-release`. Odcisk certyfikatu SHA-256: `31a221e6ea48f1ac8c17384e1d71991a78a5f8bb7f5a8bf3ed721149bade534f`. Skrypt `build.sh` bez klucza tworzy APK bez podpisu, a z kluczem sprawdza jego certyfikat i odrzuca każdy inny. Klucz jest przechowywany offline poza repozytorium. Przekaż `SIGNING_KEYSTORE`, `SIGNING_ALIAS` i `SIGNING_PASSWORD` z prywatnego magazynu.

Pierwszy podpis tym kluczem rozpoczyna nową linię dystrybucyjną. Dotychczasowe APK .preview mają osobne identyfikatory i dane; wcześniejszy podpis pakietu podstawowego nie jest zgodny z nowym. Nie odinstalowuj starej aplikacji przed zabezpieczeniem danych. Nie publikujemy niepodpisanego APK jako instalatora.


## Prywatność i testy

Informacje o dotychczasowym audycie i ograniczeniach: [PUBLICATION.md](PUBLICATION.md). Brak testów na fizycznym telefonie. Nie deklarujemy bezbłędności ani pełnego audytu bezpieczeństwa. Katalog licenses/ zachowuje licencje zależności. Wybór licencji samego projektu i ewentualna publikacja na GitHubie należą do właściciela.
