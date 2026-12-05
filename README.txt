HAZARD - mod kliencki Fabric 1.21.4 (kasyno / ruletka)

JAK ZBUDOWAC .JAR (bez instalowania czegokolwiek):
1. Wejdz na github.com, zaloguj sie (konto jest darmowe) i kliknij New repository. Nazwa dowolna, np. hazardmod. Create.
2. W nowym repo kliknij "uploading an existing file".
3. Rozpakuj ten ZIP i przeciagnij do okna WSZYSTKO z rozpakowanego folderu (foldery src i .github oraz pliki build.gradle, gradle.properties, settings.gradle). Commit changes.
   Jesli folder .github sie nie wgral: Add file > Create new file, wpisz nazwe .github/workflows/build.yml i wklej tresc z pliku build.yml.
4. Zakladka Actions > workflow "build" - poczekaj ok. 3-5 min na zielony znaczek.
5. Wejdz w ten przebieg > na dole Artifacts > HazardMod - pobierz ZIP, w nim jest hazardmod-1.0.0.jar.
6. Wrzuc .jar do folderu mods razem z Fabric Loader i Fabric API (1.21.4).

UZYTKOWANIE:
J = ruletka, U = ustawienia (oba mozna zmienic w Sterowanie > Hazard).
W ustawieniach kliknij linijke scoreboarda z Twoja kasa - mod sam ustawi jej nazwe.
Mod zalicza wplate, gdy przyjdzie wiadomosc "Otrzymano $X od Nick" ORAZ saldo na scoreboardzie wzrosnie o X.

VPLN I INNE WALUTY:
- Mod bierze kase TYLKO z linijki scoreboarda, ktora wskazesz (U > kliknij linijke). Prawy czerwony wynik scoreboarda jest ignorowany.
- Linijki ze slowami z pola "Pomijaj linijki ze slowami" (domyslnie: vpln) sa zawsze pomijane.
- Auto-linia: gdy przelew nie pasuje do wybranej linijki, mod sam znajdzie ta, ktora wzrosla dokladnie o kwote z przelewu.

WIADOMOSC O PRZELEWIE (/pay):
- Auto-/pay: gdy saldo wzrosnie, a mod nie rozpoznal wiadomosci, sam znajdzie wiadomosc z ta kwota i nickiem gracza online i zapamieta jej wyglad.
- Recznie: U > zakladka "Wiadomosci" > kliknij wiadomosc o przelewie.
