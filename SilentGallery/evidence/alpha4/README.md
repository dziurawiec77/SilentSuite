# Pochodzenie materiałów alpha4

Pliki JVM.txt, Migration.txt, audit-output.txt oraz alpha4-original-robo.txt dostarczono z oryginałem. Zapis alpha3 → alpha4 w starszej dokumentacji dotyczy poprzedniego wydania.

W trakcie audytu ponowiono kontrolę podpisu, kompilację testów JVM i testy Robolectric. Pliki alpha4-apk.txt, alpha4-jvm.txt, alpha4-robo.txt i alpha4-3api.txt zawierają te wyniki. W pierwszej serii Robolectric na trzech wersjach pojawiły się ostrzeżenia systemowego Surface. W testach bety po każdym scenariuszu zamykana jest aktywność.

AlphaProbe.kt dokumentuje próbę z nieusuwalnym obiektem i uszkodzonym plikiem klucza w katalogu tymczasowym. Oba przypadki widać w alpha4-probes.txt. Wersję poprawioną sprawdza tests/Regression.kt. MakeFixture.kt pochodzi z pierwotnego projektu. Użyto wyłącznie gałęzi programu z argumentem old, uruchomionej z klasami alpha4, aby uzyskać tests/alpha4-sample.sg. Kod archiwalny przechowujemy osobno od bieżących testów aplikacji.
