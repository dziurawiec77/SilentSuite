# SilentSuite

**Made by Maxi and Dżipiti Kapela**

Rodzina niezależnych aplikacji na Androida, rozwijana hobbystycznie. Każda aplikacja ma własny kod, instrukcję budowania i niezależną historię wersji. Nie wymagamy konta użytkownika; SilentNews korzysta z sieci w celu pobierania kanałów, pozostałe opublikowane aplikacje działają lokalnie.

## Aplikacje

| Aplikacja | Wersja | Android | Opis |
| --- | --- | --- | --- |
| [SilentNote](SilentNote/) | 1.2.0 | 13+ | Lokalny szyfrowany notes z folderami, wyszukiwaniem i kopiami .snote. Oficjalna wersja. [Pobierz podpisany APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNote-v1.2.0). |
| [SilentMonitor](SilentMonitor/) | 1.0-alpha2 | 12+ | Lokalne informacje o urządzeniu, baterii i narzędzia diagnostyczne. Wydanie alfa po audycie. [Pobierz podpisany APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentMonitor-v1.0-alpha2). |
| [SilentNews](SilentNews/) | 1.0-alpha2 | 12+ | Czytnik RSS/Atom, ręczne pobieranie, zakładki i przenośne listy OPML. Wydanie alfa po audycie. [Pobierz podpisany APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentNews-v1.0-alpha2). |
| [SilentGallery](SilentGallery/) | 1.0-beta1 | 12+ | Prywatny szyfrowany schowek zdjęć, filmów, audio, plików TXT i notatek. Beta po audycie, podpisana kluczem wydawniczym. [Pobierz podpisany APK](https://github.com/dziurawiec77/SilentSuite/releases/tag/SilentGallery-v1.0-beta1). |

**[Wszystkie wydania (Releases)](https://github.com/dziurawiec77/SilentSuite/releases)**

Pobierz APK i zainstaluj. Klucz prywatny nie jest potrzebny na telefonie. Przy migracji z wersji testowej najpierw zabezpiecz dane; kolejne aktualizacje zachowują dane pod warunkiem zgodnego podpisu i identyfikatora oraz wyższego kodu wersji.

## Kolejne aplikacje

- SilentPocket — odrębny notes i sejf; publikacja poza pierwszą partią. Nie włączono kodu ani APK.

## Wydania, bezpieczeństwo i licencje

Każda aplikacja ma własny identyfikator i niezależny klucz wydawniczy. Repozytorium zawiera kod, nie klucze prywatne ani hasła. Pierwsze wydania podpisane docelowym kluczem mogą wymagać migracji z wcześniejszych testowych instalacji. Przed zmianą instalacji sprawdź kopię danych.

Przed dystrybucją instalatorów zbuduj i przetestuj każdą aplikację, zweryfikuj podpis i zwiększ versionCode w przyszłych wydaniach. Testy automatyczne nie zastępują prób na telefonie.

Biblioteki zachowują własne warunki licencyjne. Właściciel nie ustalił jeszcze wspólnej licencji własnego kodu; publiczny dostęp do źródeł nie oznacza nadania licencji open source.

## Organizacja projektu

Każdy folder jest samodzielny. Instrukcje są w README.md aplikacji. Workflow SilentNote przechowywane w jego katalogu są szablonami z odrębnego repozytorium; GitHub Actions nie uruchomi ich automatycznie w monorepo. Przed włączeniem należy dostosować ścieżki oraz ochronę gałęzi. Nie skonfigurowano sekretów GitHub.
