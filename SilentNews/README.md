# SilentNews 1.0-alpha2

**Made by Maxi and Dżipiti Kapela**

[Pobierz podpisany APK w Releases](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNews-v1.0-alpha2).

Czytnik RSS/Atom, ręczne pobieranie domyślnie, miniatury domyślnie wyłączone.

Zakładki odrębnych GUID pozostają rozdzielone. Aktualizuje się schemat SQLite v1→v2 bez usuwania zapisanego artykułu. Adres Niebezpiecznika wskazuje bezpośrednio HTTPS FeedBurner (dostawca zewnętrzny). OPML jest jawnym XML z adresami; pozwala zachować stan aktywności i gwiazdki dzięki atrybutom SilentNews, importuje do 300 wpisów i nie zawiera artykułów. Znaczniki wygasłych wpisów: 90 dni, do 50 000. Strony listy: 25 grup, do 100 publikacji w grupie (wyłącz grupowanie, aby zobaczyć wszystkie).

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

Stały identyfikator: `com.silentsuite.silentnews`; alias: `silentnews-release`. Odcisk certyfikatu SHA-256: `b5c9a182f68e031d35470da9b040883c27c6bcacc75a16f1d4a3133be3ba5e6b`. Skrypt `build.sh` bez klucza tworzy APK bez podpisu, a z kluczem sprawdza jego certyfikat i odrzuca każdy inny. Klucz jest przechowywany offline poza repozytorium. Przekaż `SIGNING_KEYSTORE`, `SIGNING_ALIAS` i `SIGNING_PASSWORD` z prywatnego magazynu.

Pierwszy podpis tym kluczem rozpoczyna nową linię dystrybucyjną. Dotychczasowe APK .preview mają osobne identyfikatory i dane; wcześniejszy podpis pakietu podstawowego nie jest zgodny z nowym. Nie odinstalowuj starej aplikacji przed zabezpieczeniem danych. Nie publikujemy niepodpisanego APK jako instalatora.


## Prywatność i testy

Informacje o dotychczasowym audycie i ograniczeniach: [PUBLICATION.md](PUBLICATION.md). Brak testów na fizycznym telefonie. Nie deklarujemy bezbłędności ani pełnego audytu bezpieczeństwa. Katalog licenses/ zachowuje licencje zależności. Wybór licencji samego projektu i ewentualna publikacja na GitHubie należą do właściciela.
