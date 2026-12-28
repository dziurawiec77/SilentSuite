**Made by Maxi and Dżipiti Kapela**

Oficjalne wydanie 1.2.0 (Android 13+). Lokalny, szyfrowany notes. Pierwsze wydanie stałej linii `pl.silentnote` podpisane kluczem wydawcy. SHA-256 certyfikatu: `6c49f79ed08bcb7327d118e149d83f9fb7de05cad86ce0400645b12b01f3a338`.

Pobierz APK i otwórz go na urządzeniu. Wcześniejszy APK lokalny `pl.silentnote.local` oraz beta mają osobne identyfikatory lub podpisy. Wyeksportuj sprawdzoną kopię `.snote` ze starej aplikacji i przywróć ją w nowej, nie usuwając starego notesu przed weryfikacją. Kolejne wydania z tym samym identyfikatorem i certyfikatem oraz wyższym kodem wersji można aktualizować w miejscu.

Pierwotny audyt Astry: 57/57 testów. W tej kompilacji, po dodaniu autorstwa, ponowiono 30 testów JVM: 30/30 zaliczonych. Gradle nie rozwiązał wtyczki AGP 8.13.2 na stanowisku; APK zbudowano lokalnie z Kotlin 2.2.21, Android SDK 36, aapt2 i R8 z Build Tools 36.0.0. Nie powtarzano testów Robolectric, lint ani prób na telefonie; wyłącznie statyczna weryfikacja manifestu, podpisu, integralności ZIP i wyrównania.
