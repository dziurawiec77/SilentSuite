# Biblioteki i licencje

W [zestawieniu archiwów](reports/current/release-artifacts.tsv) są sumy SHA-256 wszystkich 112 plików AAR i JAR ze ścieżki releaseRuntimeClasspath. [Zestawienie licencji](reports/current/release-licenses.tsv) korzysta z lokalnych plików POM wraz z dziedziczeniem. [Pełne drzewo](reports/current/dependencies.txt) zawiera też zależności pośrednie i reguły wyboru wersji. R8 może usunąć niewykorzystane elementy z APK.

W 72 archiwach znaleziono teksty licencji lub informacje o autorach. [Zbiorczy plik](licenses/THIRD-PARTY-NOTICES.txt) zawiera te teksty z usuniętymi powtórzeniami, w tym informacje dla biblioteki protobuf. Znak „-” w ostatniej kolumnie tabel oznacza, że w 40 pozostałych archiwach nie wykryto oddzielnego pliku tego typu. Dla składnika libyuv wymienionego w deklaracji CameraX dołączono [tekst licencji BSD](licenses/libyuv-BSD.txt) z [projektu libyuv](https://chromium.googlesource.com/libyuv/libyuv/+/refs/heads/main/LICENSE).

Poniższa tabela opisuje bezpośrednie zależności z gradle/libs.versions.toml oraz narzędzia. Wersje Compose wybiera BOM. Szczegóły zależności pośrednich i dodatkowe licencje są w wymienionych wyżej plikach.

| Składniki | Wersja deklarowana | Licencja projektu |
|---|---|---|
| AndroidX Activity Compose, AppCompat, Biometric | 1.12.4, 1.7.1, 1.4.0 | Apache 2.0 |
| Core KTX, Core SplashScreen | 1.17.0, 1.2.0 | Apache 2.0 |
| AndroidX ExifInterface | 1.4.2 | Apache 2.0 |
| Compose BOM, Foundation, Material 3, UI, UI Test JUnit4 | 2026.03.00 | Apache 2.0 |
| Lifecycle Runtime Compose, ViewModel KTX | 2.10.0 | Apache 2.0 |
| Navigation Compose | 2.9.8 | Apache 2.0 |
| Room Runtime, Compiler i plugin | 2.8.5 | Apache 2.0 |
| DataStore Preferences | 1.2.1 | Apache 2.0 |
| CameraX Camera2, Lifecycle, View | 1.5.2 | Apache 2.0, libyuv na BSD |
| kotlinx-coroutines-android | 1.10.2 | Apache 2.0 |
| AndroidX Test Ext JUnit, Runner | 1.3.0, 1.7.0 | Apache 2.0 |
| Robolectric (wyłącznie testy JVM) | 4.18.1 | MIT |
| JUnit 4 | 4.13.2 | Eclipse Public License 1.0 |
| Android Gradle Plugin, Compose Compiler plugin, KSP, Gradle | 9.3.3, 2.4.21, 2.3.10, 9.5.0 | Apache 2.0 |

Źródła licencji i informacje o projektach znajdują się w [AndroidX](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt), [Kotlin](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt), [Coroutines](https://github.com/Kotlin/kotlinx.coroutines/blob/master/LICENSE.txt), [KSP](https://github.com/google/ksp), [JUnit](https://github.com/junit-team/junit4/blob/main/LICENSE-junit.txt) i [Gradle](https://github.com/gradle/gradle). Tekst [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

Skrypty kontrolne używają bibliotek hosta, w tym Python cryptography (Apache 2.0 lub BSD), SQLite i OpenJDK. Nie zostały one dołączone do aplikacji. Lista nie nadaje licencji kodowi SilentPocket. Właściciel projektu nie określił warunków jego dalszego rozpowszechniania. Zachowaj wykaz i treść dołączonych licencji przy dystrybucji.

Dołączono lokalny tekst [Apache License 2.0](licenses/Apache-2.0.txt) dla komponentów objętych tą licencją.
