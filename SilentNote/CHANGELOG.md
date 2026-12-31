# SilentNote 1.3.0 · 31 grudnia 2026

- Optional strong biometric unlock with device-local Android Keystore key and system prompt; password remains available.
- Version code 10300, unchanged application ID and .snote v1 format.
- Biometric access is off by default and revoked on password change or confirmed restore. No network permissions or trackers added.
- Added encrypted-envelope regression checks and password-only existing notebook UI check.

# SilentNote 1.2.0 · 28 grudnia 2026

- Numer aplikacji, kod Androida i nazwy plików wynikają z pliku VERSION. Ustawienia pokazują bieżącą wersję.
- Ręczny zapis może poczekać na trwający autozapis. Odpowiedź dotycząca starszej treści nie oznaczy nowego szkicu jako zapisanego.
- Ustawienia, przywracanie z kosza i trwałe usuwanie zmieniają widoczny stan po udanym zapisie.
- Edytor przed przyjęciem zmiany sprawdza rozmiar całego pliku w UTF-8. Limit 4 MiB uwzględnia kosz i nagłówki.
- Wyszukiwanie tekstu działa w tle. Zmiana zapytania i blokada anulują wcześniejsze wyszukiwanie. Lista folderów rozwija się partiami.
- Pole hasła ma wyłączoną historię cofania. Nowe hasła mają co najmniej 16 punktów kodowych Unicode.
- Zachowano format .snote v1 i odczyt wcześniejszych kopii. Bouncy Castle zaktualizowano z 1.84 do 1.87.
- Rozszerzono testy logiki, interfejsu i kontroli APK. Usunięto błędy wskazane przez Android Lint.

## 1.1.0 · 24 grudnia 2026

Dodano dwa motywy, ikonę, karty notatek, podgląd treści i zmianę sortowania z zachowaniem wyszukiwanej frazy.
