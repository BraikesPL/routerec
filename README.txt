ROUTE RECORDER (Fabric, Minecraft 1.21.4, Java 21)

Klawisze (zmienisz w Ustawienia > Sterowanie > Route Recorder):
  F8 - teleport na X4.303 Y104 Z-7.434 i start nagrywania
  F9 - koniec nagrywania (zapis do config/routerec_route.txt)
  F6 - teleport na start i odtworzenie trasy
  F7 - stop odtwarzania

Nagrywa: ruch WSAD, bieg (sprint), skok, skradanie, prawy i lewy przycisk myszy, obrót kamery, slot hotbaru.

Teleport na start działa przez komendę /tp, więc wymaga cheatów (singleplayer z włączonymi cheatami / OP).

BUDOWANIE:
 1. Wejdź na https://fabricmc.net/develop/template/ , wybierz 1.21.4, pobierz szablon.
 2. Skopiuj z niego folder gradle/ oraz gradlew i gradlew.bat do tego projektu
    (albo po prostu zainstaluj Gradle 8.12 i użyj 'gradle build').
 3. Uruchom: ./gradlew build
 4. Gotowy mod: build/libs/routerec-1.0.0.jar -> do folderu mods (wymaga Fabric Loader + Fabric API 1.21.4).
