# Roadmap

Wensen die nog gebouwd moeten worden. Een punt gaat er pas af als het op
echte toestellen gezien is.

## Native apps: feedback van Mark (stap voor stap)

Elke opmerking van Mark komt hier als punt. [x] = gebouwd en op de Oppo
gezet, Mark kijkt nog; een punt gaat er pas helemaal af na zijn akkoord.
De iPhone-kolom zegt of het ook in de iOS-app zit.

### Open

- [ ] iPhone: overgezet en gebouwd (twee delen samengevoegd); nog zelf
      nalopen op de simulator. Nog open op iPhone: lijn in het gat bij slepen,
      dagpil die een pin kan bedekken (Mark beslist), routes per
      reiziger.
- [ ] iPhone: alle animaties nalopen, gelijk aan Android en mooi (in het
      werk, twee delen: reispagina/kaart/viewer en de rest).
- [ ] Webversie van de app: nieuw ontwerp gebouwd en samengevoegd (menu's,
      panelen, homepage, navigatiebalk, planner, inloggen, reizigers,
      reisinstellingen, reispagina, fotokaart, viewer met strip). Bouwt;
      nog visueel nalopen in de browser (kon niet: het venster was dicht).
- [ ] Stijlgids voor andere Android-apps in deze stijl (PixelPlayer en
      MarkMySteps): docs/STIJLGIDS.md, bijhouden bij elke nieuwe opmerking.
- [ ] Kwaliteitsronde: een kwaliteitsagent loopt de iPhone- en Android-app
      langs en legt alle punten aan Mark voor, met screenshots en een
      voorgestelde oplossing per punt.
- [ ] Release op 23 november (Mark gaf toestemming): alles als nieuwe
      release en update, met fotoboek en samenvatting erbij.
- [ ] Kwaliteitsrapport, Marks keuzes (23 nov):
      - [x] 4 overal "Cover" (Android, iPhone, web)
      - [x] 6 rond potlood naast de dagkop voor verhaal schrijven (iPhone nu ook)
      - [x] 11 rijen beter laden: een ophaalactie per foto, zichtbare tegels eerst
      - [x] 12 gezichten: reisgenoten inclusief jij, eigenaar eerst, geen gasten;
            zelfde kleur per persoon op Android, iPhone en web
      - [x] 13 iPhone-menu: grootte als gewone menuregels met vinkje
      - [x] 14 maand voluit in de rij, titel hooguit 2 regels met beletselteken
      - [ ] 3 iPhone: "Foto's van dit toestel" hoeft nog niet; offline kaart en
            tracking in reisinstellingen nog bekijken
      - [x] 15 kleurovergangen naar dezelfde kleur met alpha 0 (Android)
      - [x] 16 kaartstijlnamen per taal (Licht & minimaal / Light & minimal);
            iPhone-paneel als Android: Kaartinstellingen, foto's, dan Kaartstijl.
            Routes op de kaart op de iPhone hangt aan routes per reiziger (open)
      - [x] 17 "Geldt voor alle kaarten op dit apparaat." weg (Android, web)
      - [x] 19 "Organisator" overal (iPhone zei Eigenaar)
      - [x] 21 gekleurde cijfertegels bij Reizigers: iPhone en web, Androids tonen
      - [x] 22 landen-chips: Mark koos B, dieper beige (Android, iPhone had het al, web)
      - [x] 23 iPhone-startscherm beige (donker #14181D) met oranje kompas
      - Blijven zo: 2 (regel "Deze reis is afgelopen"), 7, 9, 10, 18, 20
- [x] Reispagina: cijfers rollen niet meer bij openen; wat de pagina in de
      eerste 4 seconden te weten komt staat er gewoon (Android en iPhone).
- [x] Plaatsen (stop-tegels): op locatie, niet op datum (Android en iPhone);
      plekken met minstens 4 foto's ver van elke stop worden een eigen plaats,
      met de naam van Photon. Laadt de eerste foto niet, dan de volgende. Lange
      namen breken af met een streepje (Saltsjöba-den), ook op iPhone en web. Gränna (tussenstop) heeft geen foto, Stockholm ontbreekt
      helemaal terwijl je er was en fotografeerde.
- [x] Fotostrip in de viewer stopt altijd op een foto (het terugglijden
      annuleerde zichzelf).
- [x] ⋯-menu dat naar boven uitklapt: onderkant op de knop, groeit vanuit de
      knop (begon in de bovenhoek van het menu).
- [x] Routeplanner slepen (op emulator gemeten en opgenomen): bovenste twee
      wisselen zonder terugflip, een gelijkmatige lijn van heen tot terug. Was: de
      lijn tussen de stops is soms doorzichtig en soms vol: tijdens slepen
      doorzichtig, en een doorlopende lijn van heenreis tot terugreis die niet
      afgekapt wordt als je de bovenste versleept.

- [ ] Volgende release (gebundeld, Mark 23 nov): vervoerspil klapt in met
      hetzelfde stevige tikje als uitklappen, Weergave noemt Taal, web: het
      menu dat naar boven uitklapt komt uit zijn knop, de fotokolom op de
      reispagina is standaard bijna de helft van het scherm, kaartknoppen
      licht met een fijne rand (hover donkerder, iconen groeien niet), de
      dagstip van 13 px met de lijn precies door het midden
      (branch claude/mode-close-haptic), samen met de fotoboekpunten van de
      fotoboeksessie: meer foto's per pagina en zelf te kiezen, dagbalk springt
      in een keer, terug vanuit fotoboek of samenvatting naar Mensen en delen.

### Gebouwd, wacht op Marks akkoord

- [x] Een reis die je al eens opende staat er meteen, ook zonder verbinding
  (17 dec, Mark: foto's laadden niet altijd; uitgebracht op zijn verzoek).
  De foto's stonden al op de telefoon, de lijst van welke foto's bij de reis
  horen niet. Nu blijven foto's, stops en dagverhalen van een reis bewaard
  zoals de server ze het laatst gaf, op Android en iPhone. Wat niet geladen
  kon worden, ook een losse lege foto, komt vanzelf zodra er weer verbinding
  is. Na uitloggen blijft er niets van over.
- [ ] Zonder verbinding: de routeplanner en de gereden lijn op de kaart
  wachten nog wel op de server.
- [x] Web: lukt het laden van de fotolijst niet, dan staat dat er nu met
  Opnieuw erbij, in plaats van "Nog geen foto's" (zelfde branch). Zonder
  verbinding gaat de website zelf niet open.
- [x] Android: een portretfoto lag op zijn kant zodra de HDR-versie in de
  fotospeler kwam (17 dec, Mark; uitgebracht op zijn verzoek, v296). Ook goed bij
  het bijsnijden van je profielfoto en in het fotoboek voor print.
- [x] Android: route bijhouden stond stil na een update van de app of een
  herstart van de telefoon, terwijl de app zei dat het aan stond (16 dec;
  uitgebracht in v296). Nu gaat het verder zodra de app opengaat,
  en een melding zegt dat het stilstaat.
- [x] Android en iPhone: lukte het versturen van een punt een keer niet, dan
  bleef het wachten tot je meer dan 40 meter verder was (16 dec, na de
  herstart van de server; Android in v296). Nu gaat het bij de volgende
  plaatsbepaling mee, ook als je stilstaat. Web deed dat al.
- [ ] iPhone: dezelfde melding na een update of herstart. Openen van de app
  zet het bijhouden daar al weer aan.
- [x] Inzoomen op een foto is scherp tot op zijn eigen pixels (17 dec, Mark: "kan ik mn 100mp fotos beter tot zn recht
      laten komen?"), op Android, iPhone en web. Alleen het stuk in beeld komt uit het originele bestand. Een foto van
      100 MP gaat tot 16 keer (staand) of 21 keer (liggend), kleine foto's blijven 6 keer. Het web haalt het origineel pas
      op bij inzoomen; in een telefoonbrowser is 100 MP daar 25 MP, voor het geheugen. HEIC op het web alleen in Safari.
      Getest met gemaakte foto's van 100 MP (3 tot 21 MB).
- [x] Inzoomen wacht niet meer op het bestand (17 dec, Mark): meteen zo diep als de foto gaat, eerst wazig, dan in een
      keer scherp, op alle drie. Een klein rondje naast de puntjes, in de kleur van de knoppen, laat zien hoeveel er binnen is. Android en iPhone bewaren
      originelen ook na een herstart en halen die van de foto ernaast vast op. Getest met gemaakte foto's en een trage lijn.
- [x] Twee vingers bladeren nooit meer naar de volgende foto, en dubbeltikken om uit te zoomen eindigt zonder schokje
      (17 dec, Mark).
- [x] Wereldbol: geen lange lijn meer onder de vlucht door (27 dec, Mark, reis naar Jerevan). De telefoon van een
      medereiziger mat door in de lucht en gaf twee keer kort een oude plek door, het vliegveld van vertrek; daardoor bleef
      de vlucht in de lijn staan. Zulke losse punten rond een vlucht tellen nu niet mee. Ook foto's uit het vliegtuig
      vallen weg bij een reis zonder volgpunten. Alleen de server, dus zonder update van de apps.
- [x] Uitzoomen met een dubbeltik loopt altijd helemaal af, ook als je meteen verder veegt, en die veeg bladert (26 dec,
      Mark). Een foto die je onder 1,15 keer loslaat gaat ook terug. De knoppen blijven bij een dubbeltik staan; een enkele
      tik toont of verbergt ze na 0,3 seconde. Op alle drie. Alleen de Android-app bleef hangen; knipperen deden ze alle drie.
- [x] HDR sneller (17 dec, Mark: "kan dat korter?"): het origineel komt nu tegelijk met de kleine versie, niet erna.
- [ ] HDR nog sneller: alleen het stukje met de lichtkaart uit het origineel halen en dat op de kleine versie leggen. De
      server moet daarvoor een deel van een origineel kunnen geven.
- [x] Web op een telefoon of tablet: de foto vult het scherm en beweegt zoals in de Android-app (17 dec, Mark: "pijltjes weg
      en fotos volledig in beeld"): de volgende schuift mee met je vinger, omlaag trekken volgt je duim, geen rand en geen
      ronde hoeken. Knoppen staan waar ze stonden, in het lichte van de app. Op een computer blijft het kader met pijltjes.
- [ ] Web: de foto groeit nog niet uit zijn tegel en vliegt er bij het sluiten niet in terug, zoals de app doet.
- [x] Deelpagina: het tijdsverschil achter de klok daar, "01:35 daar (+3 uur)" (17 dec, Mark). De apps hebben die klok niet.
- [ ] Android: app stopt soms als je terugkomt en er stond nog een foto open (17 dec, Mark). Niet kunnen nadoen. Wel
      gedaan: op de achtergrond geeft de app geheugen terug, de open foto komt terug als Android de app had gestopt, en
      Instellingen, Over, "Crashlog delen" zegt wat er misging. Wacht op een log van Mark.
- [x] Vlucht is alleen de stippellijn (16 dec, Mark; op de server gezet met
  zijn akkoord op 17 dec): een punt of foto die tijdens een vlucht
  uit het plan is vastgelegd, telt niet mee voor de lijn en de kilometers.
  Het punt blijft bewaard. Zit in de server, dus meteen goed in alle apps.
- [x] Verhaaltje bij een foto (16 dec, akkoord en uitgebracht; Mark: zoals de notities in Google
  Photos), op alle drie: te lezen onderin de foto (drie regels, tik voor
  alles), schrijven met het potlood rechtsonder (organisator en
  reisgenoten), een icoontje met drie streepjes op de foto in de tijdlijn.
  Volgers en de deellink lezen mee. Blijft bestaan als Immich het bestand
  vervangt. Vraagt een databasewijziging op de server (`install.sh`).
- [x] Lijn in de tijdlijn (16 dec, Mark): loopt op de laatste dag door tot
  onder de laatste foto en nergens meer een gaatje bij het bolletje.
- [x] Opnieuw bij "Kan de server niet bereiken" (16 dec, Mark: slecht
  contrast): vol oranje op alle drie. Op Android haalt de knop nu ook de
  foto's opnieuw op en staat er niet meer "Nog geen foto's" als ze alleen
  niet te lezen waren.
- [ ] Verhaaltjes bij foto's, later: ook in de back-up en het fotoboek.
- [ ] Hartjes en reacties als labeltje op de foto's in de iPhone-tijdlijn
  (Android en web hebben ze wel).
- [x] Android: de telefoon draaien sluit de open foto niet meer (v299, 18 dec
  op een testtoestel nagelopen, ook ingezoomd op een grote foto) en een half
  verhaaltje bij een foto of een dag blijft staan (19 dec). Website ook
  nagelopen: de foto blijft open.
- [x] Android: de melding "Geen verbinding met de server" lag in de fotospeler
  over het kruisje en de datum. Nu niet over iets schermvullends; bij het
  sluiten komt hij terug (19 dec). Web lag er al onder, iPhone heeft hem niet.
- [x] UI-jacht 14 dec (branch claude/ui-fouten, nog niet samengevoegd):
      Android: één toetsenbordmodel (adjustResize), velden en zoeklijsten
      boven het toetsenbord, draaien sluit niets meer, voorspellend terug
      op elke laag en elk menu (ook samenvatting en wachtscherm), snel
      vegen over de kalender scrollt, puntjes bij lange titels en namen,
      geen lege stopstegel, datums meteen na een nieuwe stop, nieuwe
      reisgenoot meteen in de lijst, deellinkknoppen heel, herstellink
      vrij. iPhone: datums volgen een nieuwe stop, "1 reis", landen op
      naam. Web: nieuwe stop voor de terugreis, nummers vanaf 1, datums
      zonder jaar en het weer op een eigen regel, kalender en deelmenu in
      beeld, ongedaan-pil heel, "Kies dag", "reizigers", "1 reis".
      Nagelopen op een eigen emulator, de gedeelde iPhone-simulator (eigen
      testapp) en de browser, tegen een lokale testserver.
- [x] UI-jacht, Marks keuzes (14 dec, zelfde branch): heel ledenmenu wit
      (Android), "Ongedaan maken" in warme perzik met gelijke ruimte tot de
      rand, web-uitleg leiblauw en @gebruikersnaam warm bruin, kompas bij
      "onderweg" in plaats van het knipperende bolletje (Android en web,
      woord optisch in het midden), terugknop bij de 2FA-stap op Android.
      Waas onder de statusbalk en Annuleren blijven zoals ze zijn.
- [ ] Nieuw ontwerp, wacht op Marks akkoord: "Route bijhouden?" als kaart
      in de reispagina boven Tijdlijn en Routeplanner (neutraal vlak, Later
      goed leesbaar; web dezelfde kleuren), en de 2FA-code als zes vakjes
      op Android en web (doorschuiven, wissen terug, plakken in elk vakje
      vult alle zes, autofill, herstelcode via de knop eronder) bij inloggen,
      aan- en uitzetten, vernieuwen en de beheerdersbevestiging.
- [x] Een reis van één dag toont één datum, ook op de omslag van de website, de deelpagina en in het fotoboek (19 dec).
      Android en iPhone deden dat al.
- [x] Inloggen zonder www (20 dec, Mark): lukt een getypt serveradres niet, dan probeert de app het één keer met
      of zonder www. Wie via een deellink een reis volgt, krijgt bij inloggen en account maken het adres van die
      deelpagina vooraf ingevuld (Mark). Ook na downloaden via de deelpagina en de app daarna zelf openen: de
      deelpagina zet de link op het klembord en het inlogscherm leest die één keer (Mark koos het klembord, 20 dec;
      iPhone vraagt dan om plakken toe te staan). Een vast adres staat nooit in de code (Mark): Android leest defaultServer
      uit local.properties of het geheim MMS_DEFAULT_SERVER, iPhone het niet bijgehouden bestand
      Resources/default-server.txt. Zonder deellink en zonder die waarde begint het veld leeg, zoals eerst.
- [x] Crash in de fotospeler (21 dec, Mark): een foto kort naar beneden vegen en terug laten springen sloot de Android-app. Naar de volgende foto vegen ook, als de duim een beetje omlaag begon. De veer van de hoekafronding schoot even onder nul en Android weigert een negatieve hoek. Dezelfde soort fout voorkomen bij de ruimte boven een reis op de beginpagina. iPhone en web hebben deze veer niet.
- [x] Laadring bij inzoomen (21 dec, Mark), alleen Android: de ring stond vol zolang er nog niets binnen was, en leek dus klaar. Nu draait hij tot de server begint, vult hij zich, en gaat hij weg zodra de foto binnen is. Een foto waar je al voorbij bent, houdt de wachtrij niet meer bezet als de server nog moet antwoorden. iPhone en web tonen geen volle ring voor het begin.
- [x] Panelen lopen onder de navigatiebalk door (21 dec, Mark), alleen Android: in Mensen en andere panelen met een lange lijst stopte de lijst boven de streep, met een kale strook eronder. Nu loopt hij door zoals op de reispagina, met pas onderaan de lijst ruimte. Korte panelen blijven zoals ze zijn.
- [ ] Kilometerpagina (13 dec, branch claude/km-dagen-ontwerp): tik op de
      kilometers, de route wordt een rechte lijn naar een echte stad, daarna
      de cirkel van alles op die afstand. Vlag in het paneel, steden op de
      cirkel aantikken, de kaart rond de wereld vegen, Amsterdam altijd boven
      zijn bolletje, labels houden hun kant. Terug zonder haperen (99e
      percentiel 34 ms). Android, iPhone en web gebouwd en nagelopen
      (openen, stad aantikken, vegen, terug, donker, 100.000 km). iPhone:
      tabbalk weg op de km-pagina, kaart staat er meteen bij het inzoomen.
- [x] Vlaggen op de iPhone (13 dec): zo'n honderd vlaggen tekenden
      verkeerd of leeg (China zonder sterren, Tanzania, Japan,
      Zuid-Afrika, EU). tools/ios-svg-fix.py zet ze om naar gewone vormen.
      China heet nu overal China, niet "China, vasteland".
- [x] Km-pagina na Marks eerste test (13 dec), op alle drie: land van
      Europa, Azie en Afrika viel weg na een veeg (vanaf Reykjavik lag die
      vorm een wereld te ver); pillen houden hun kant en schuiven mee in
      plaats van te verspringen of te verdwijnen; een stad op de rand
      (Ulaanbaatar) bleef weg; de lijn draait naar een andere stad niet meer
      over de pool maar langs de cirkel over de kaart.
- [x] Kilometers zonder vluchten (13 dec, Mark): de kilometers van een reis
      zijn wat je over de grond aflegde. Een sprong in de gps-lijn telt niet
      als hij past bij een geplande vlucht, sneller ging dan 250 km/u of
      langer is dan 660 km. Server (reislijst, reispagina, statistieken) en
      de lokale webmodus. IJsland rondom in de demo: 2.596 km.
- [x] Steden op de cirkel dichterbij (13 dec, Mark: 170 km ernaast is bij
      een korte reis te veel): hooguit 2,5% van de afstand, 15 tot 150 km.
      De lijst bekende steden van 161 naar 413, op alle drie gelijk.
- [x] Citytrip toont km van huis (13 dec): alle stops binnen 60 km van de
      stop met de meeste nachten en thuis (eerste thuisvliegveld) minstens
      100 km weg. De tegel zegt dan bijvoorbeeld "1.853 km van huis" en de
      km-pagina trekt de lijn van de stad naar huis, met de steden die even
      ver van huis liggen. Op alle drie.
- [x] Meer steden op de cirkel (13 dec, Mark: bij Noorwegen, Finland en
      Rusland stond het leeg): 1.024 steden, elk met zijn land (Aken kreeg
      eerst een Belgische vlag). Tot tien op de cirkel, 26 graden uit elkaar.
      De 413 bekendste gaan voor, ook aan het eind van de lijn (Riga, niet
      Tartu); de rest vult de gaten (Lofoten, Joensuu, Smolensk). Op alle
      drie gelijk.
- [x] Km-kaart ook omhoog en omlaag (13 dec, Mark): slepen en doorglijden
      gaat nu alle kanten op, zo ver als de wereld gaat. Op de iPhone sluit
      omlaag slepen over de kaart de pagina niet meer; de terugknop, de
      veeg vanaf de rand en trekken aan het paneel wel.
- [x] Preciezere procenten (13 dec, Mark): onder 1% staat er een cijfer dat
      telt, zoals 0,5% of 0,009%, in plaats van "<1%".
- [x] Deellink in de nieuwe stijl (13 dec, Mark): het scrollrondje en het
      datumlabel ernaast in de tint van de reis, zoals op Android, met de dag
      als "wo 8 apr"; de knop naar boven zoals de kaartknop ernaast. Ook de
      reispagina op het web en het datumlabel op een breed scherm. Daarna
      (Mark): het rondje precies als de knop naar boven, zonder rand en zonder
      oranje tijdens het slepen, op het web en op Android. Op het web hebben
      het rondje, het datumlabel en de datumknop op een breed scherm nu
      dezelfde zachte schaduw als de knop naar boven; op Android alle drie
      geen, zoals de rest van de app.
- [x] Routeplanner (14 dec, Mark, op branch claude/dagtrip-kies-dag): zoeken
      naar een dagtrip of nieuwe stop zet de kaart net onder de bovenbalk zodra
      het toetsenbord er is, en daarna blijft hij staan terwijl je typt; de
      plaatsen staan eronder, boven het toetsenbord. Tik op een dagtrip en
      "Welke dag?" klapt uit, nog een tik klapt in: een dagtrip die bij 0
      nachten op de eerste dag kwam, schuif je zo naar een andere dag. De pil
      "Ongedaan maken" staat laag in beeld, of net boven het toetsenbord, en
      glijdt mee als het toetsenbord opkomt of zakt. Het nachtenblokje in licht
      in een levendiger tint van de omslag, zodat het afsteekt tegen de beige
      kaart; in donker zoals het was (Mark: daar goed te lezen). Het paneel "Terug naar" blijft schermvullend zodra
      je typt (Android). Na een wijziging in de planner toont de tijdlijn hem
      meteen, en de planner houdt hem vast als je van tab wisselt. De
      statistieken onder de omslag staan er meteen alle vier (vanaf de tweede
      keer openen). Android, iPhone en web. Getest op een lokale testserver
      (14 dec): dag van een dagtrip verzetten, stop toevoegen en verwijderen,
      tab wisselen; de server houdt het goed bij.
- [x] Mark test zelf (14 dec, Android en iPhone op een lokale testserver):
      - Welkomstschermen (alleen Android heeft ze; het web toont daar een
        plaatje): bij "Deel met thuisblijvers" nu een schuin vliegtuigje,
        iets naar linksonder zodat het in het midden oogt (Mark koos A).
      - Wereldbol, alle drie: vluchtlijnen lopen over de rand door en gaan
        achter de bol vaag verder in plaats van af te breken.
      - 16 dec, Mark: dat fletse stuk leek dwars door de aarde te gaan. Nu vervagen de lijnen langzaam over de
        horizon en zijn ze achter de aarde weg, op Android, iPhone en web.
      - Wereldbol, alle drie: het naamkaartje kiest zijn kant op de plek waar
        de camera heen gaat, met zijn echte maat, zodat het niet op de route
        staat (Japan). Kaartje en route staan samen in het midden, 16 dp van
        de rand en de profielfoto (Interrail). Het kaartje opent pas als de
        camera er is, niet halverwege de draai (tik op een andere reis).
      - Reispagina: het aantal landen staat er meteen (de reizenlijst stuurt
        de landcodes mee) en rolt als het na het laden anders blijkt. Geen
        lege fototegel meer bij een reis zonder foto's.
      - Trackingbalk: "Later" zonder pil eronder (slecht contrast).
      - Slepen van een stop: de stop schuift over "Terugreis toevoegen" heen.
      - Wereldbol op Android en iPhone: van ver weg (Oost-Azie) wisselden land
        en zee in een wig van kleur. Land dat achter de bol verdwijnt, sluit nu
        langs de korte kant van de rand. Het web (d3) had dit niet.
- [ ] iPhone (14 dec, Mark): laadscherm draait niet (Android wel), keuzebubbel
      bij inloggen heel bouncy, wisselen naar gast met open toetsenbord niet
      soepel, "Gevolgd" valt onder de kaart van een gevolgde reis, naar
      beneden trekken op het beginscherm veert niet goed terug, Instellingen
      opent als gast een Account-pagina. Een iPhone-foutenjacht loopt.
- [x] Na "Stop toevoegen" blijft het toetsenbord open op Android (iPhone sluit
      het wel), uit de foutenjacht van 14 dec (punt 12). Was al opgelost op 14 dec (17bccc05).
- [x] Inloggen (13 dec, Mark): een tik op een veld zet de hele kaart boven
      het toetsenbord, de knop en "Account maken" erbij, op Android en iPhone.
      Bij de code staat nu kort "Herstelcode gebruiken" en "Code uit de app
      gebruiken".
- [x] Account helemaal verwijderen (12 dec, Apple-eis): onderaan Account op
      Android en iPhone, onderaan Profiel op het web. Vraagt je wachtwoord;
      eigen reizen, routes en reacties gaan weg, een gedeelde reis gaat naar
      de reisgenoot die er het langst op staat. De laatste beheerder kan het
      niet. Server `POST /api/users/me/delete`. Rode randknop leest nu ook in
      donker op het web.
- [x] Deellinks op markmysteps.nl (12 dec, docs/VOLGEN.md 9b): `SHARE_URL`
      en `SERVER_URL` op de server; apps volgen via het vaste serveradres.
      Mark: domein in Cloudflare, tunnel erbij, dan de twee regels in .env.
- [x] Admin maken vraagt bevestiging (13 dec): de code uit je eigen
      authenticator-app (of een herstelcode), zonder tweestapsverificatie je
      wachtwoord. Server `POST /api/admin/users/:id/role` met `code` of
      `password`; een misser telt mee voor dezelfde blokkade als inloggen.
      Android, iPhone en web.
- [x] Instellingen samengevoegd (13 dec): Eigen locatie hangt onder Globe,
      het mailadres onder Je rechten (privacy), accentkleur onder Thema.
      Polarsteps.com is een link naar hun instellingen.
- [x] Drie-puntjesmenu (Android, 13 dec): scrollen naast het menu sluit het
      en scrolt meteen; terug sluit eerst het menu.
- [x] Taal wisselen op het web (13 dec): geen wit scherm meer (thema staat
      al in index.html), en de pagina komt in een keer terug zonder
      animaties (lib/quietStart.ts).
- [x] Globe: het naamlabel gaat naar de kant met de minste eigen lijnen
      (13 dec). Routelijn en kilometers van een reis met meerdere reizigers
      volgen nu de reiziger met de langste route: alle punten door elkaar op
      tijd gaven een zigzag (Afrikatrip, Marrakesh naar Rabat en terug) en
      telden kilometers dubbel. Kilometers kunnen daardoor lager uitvallen.
      De vier queries zijn op een echte PostGIS getest (13 dec).
- [x] Android-icoon licht met oranje kompas, zoals de iPhone (Mark, 13 dec),
      en het hele logo past binnen de rand (tools/make-icons.swift). Favicon
      met open wijzer.
- [x] Korte teksten in alle instellingen (13 dec): twee regels die zeggen
      wat iets is, niet wat uit doet, onder wat ze uitleggen. Route-tracking
      zonder uitleg. Privacyverklaring blijft volledig.
- [x] Tik naast een open menu sluit alleen het menu (Android); vegen sluit
      en scrolt (13 dec).

- [x] Deelpagina opgeknapt (10 dec): zelfde omslagkaart en tegels in de
      omslagkleur als de reispagina, kaart met fotopins en stops (die
      ontbraken: pins werden nooit gezet, stopstijlen stonden alleen bij de
      planner), warme ondergrond en terugknop in de tint. Nieuw: Nieuwste
      foto's bovenaan met een stip op wat nieuw is, en tijdens de reis een
      tegel Nu onderweg met plek, dag, lokale tijd en weer. Fade bij Plaatsen
      schuift soepel in en zit in de marge. Taal blijft die van de bezoeker.
- [x] Reizen volgen zonder account (10 dec, docs/VOLGEN.md): Als gast in de
      apps, link openen of plakken, eigen rij Gevolgd met badge, Niet meer
      volgen via de drie puntjes, liken en reageren als gast, melding bij
      nieuwe foto's. Android en iPhone gebouwd en getest tegen een nep-server
      (de melding alleen op Android; op de iPhone niet op het toestel
      getest). Op Android is gast de lokale modus plus volgen, op de iPhone
      alleen volgen. Mark: release-vingerafdruk in ANDROID_CERT_SHA256, en
      voor de iPhone Associated Domains aanzetten, MMS_LINK_HOST zetten en
      APPLE_APP_ID geven.
- [ ] Startpagina van een gast (10 dec): wereldbol met de gevolgde reizen, ingezoomd
      op de reis over land (zonder foto's op de bol); Nu onderweg als grote
      reiskaarten zoals je eigen reis op de startpagina ("3 / van de 5 dagen /
      onderweg", wie waar is, aantal foto's, drie nieuwste als rondjes in een
      rand in de omslagkleur). Android uit in de release van 10 dec, iPhone volgt.
      Instellingen van een gast: een knop Inloggen of account maken, geen
      Gast-rij. Kaarten zonder knipperbolletje (ook je eigen kaart). Wereldbol:
      alleen een reis die nog moet beginnen is gestippeld.
- [x] Likes en dagboek (10 dec): wie het leuk vond als "Sanne, Mark en 1 ander"
      met een pijltje naar de hele lijst; een naam van een bezoeker met een
      wereldbolletje; bezoekers sturen de naam van hun reactie mee. Geen
      reacties meer op de dagboektekst (deelsite en apps).
- [x] Deelsite (10 dec): kaart in de kleur van de reis, plaatsnamen in de taal van
      de bezoeker; Nu onderweg en een knop naar de nieuwste foto's onder de kaart;
      breed scherm: grote omslag met de cijfers als kolom, datum bij de
      scrollbalk; venster met de app in een tik (APK of TestFlight, QR op een
      computer), ook achter Open in de app. Mark: APP_TESTFLIGHT_URL op de server
      zetten zodra de openbare TestFlight-link er is.
- [x] Deelsite openen (11 dec): de pagina komt in een keer binnen in plaats van
      stukje voor stukje: hij wacht onzichtbaar op de reis, de omslag, de kleur
      ervan en de kaart (met de tegels), hooguit anderhalve seconde na de reis.
      Geen laadscherm meer tussendoor, de kaart springt meteen naar de reis, het
      weer bij een dag komt zacht in beeld. Tik naast het reactiepaneel of de likes-kiezer in
      de viewer sluit alleen dat, niet de viewer (de apps deden dat al goed).
- [x] Fotogroepen op de kaart (11 dec): een groep staat op de plek waar de meeste
      foto's zijn, niet waar de eerste genomen is (99 foto's bij het treinraam die
      bijna allemaal in Granada bleken). Web, Android en iPhone.
- [x] Licht op de wereldbol als vroeger (12 dec): de apps volgen de volgorde van
      de reis die de server stuurt, zoals het web (de Afrikatrip vloog eerst naar
      Marokko en trok daarna een streep vanaf Schiphol). Een stip die het licht
      bereikt zwelt op en geeft een ring, na een landing even later en zolang het
      licht er staat; een vliegtuig in de lucht vliegt door als je een andere reis
      kiest. Licht en ringen: Android en iPhone (het web deed dit al). De rand
      om gezichten op een kaart heeft de lichte kleur van de lijn, op web,
      Android en iPhone.
- [x] Wereldbol, ronde 2 (12 dec): bij een landing gaat alleen de stip af waar
      het vliegtuig neerkomt (Sicilië: Palermo, niet ook Agrigento), en zolang
      het licht wacht ringt alleen de dichtstbijzijnde stip. Na de laatste stop
      vliegt het vliegtuig weer naar huis, ook als de opname bij de gate stopte
      (Afrikatrip); de server zet die vlucht nu ook zelf in de reis. Een reis van
      de server met een plek heeft een stip (Istanbul had er twee: vliegveld en
      stad). Web, Android, iPhone en server.
- [x] Web, nieuwe reis (12 dec): Wanneer en Van/Tot op een lijn met Titel; de
      kalender hangt over de pagina in plaats van de kaart te laten groeien.

- [x] Kaart in de kleur van de omslag (8 dec): de ondergrond leunt licht naar
      de tint van de omslag, warmer bij geel, koeler bij blauw; knoppen en
      labels blijven gelijk. Web, Android en iPhone (daar klein effect).
- [x] Android: schaduw van Hele reis en de vergrootknop werd bij scrollen
      recht afgesneden; opgelost.
- [x] iPhone: vluchtlijnen en andere stippellijnen dun en scherp in plaats
      van wazig en drie keer te dik. Stippelroute van een komende reis nog
      niet gezien op de simulator.
- [x] Naamkaart op de wereldbol kleiner, zonder puntje, met een punt naar de
      stip en nooit meer over de stip. iPhone, Android en web.
- [x] Pen bij de dag midden naast titel en vlag, notitie-editor uitgelijnd
      met de titel (web), kruisje in de routeplanner rechts in de rij zoals
      bij de vlucht (web), reisfoto als plaatje bij plaatsen in de planner en
      geen kaartplaatjes van Wikipedia meer (web).

- [x] Kleur in plaats van donkerder (5 dec): cijfertegels, ronde
      icoonknoppen, chips en tweede knoppen in een lichte, levendige tint met
      diepe inkt, niet meer donker beige. Een reispagina draagt de tint van
      haar omslag (één tint, Marks keuze), ook de vaste balk bovenin en zijn
      knoppen. De omslagkleur is nu overal de levendige kleur van de foto.
      Android, iPhone en web. Nog na te lopen op de echte telefoon.
- [x] Kaartknoppen met warme zachte schaduw, de groep rechtsboven werpt één
      schaduw. Op een reispagina in de tint van de omslag (6 dec), elders
      crème (keuze D). Android en web; iPhone houdt glas.

- [x] Aftelkaart: "dagen" en "tot vertrek" dichter op elkaar, "tot vertrek"
      op de basislijn van het getal (niet de onderkant van de g). Android,
      iPhone en web.
- [x] Web: muiswiel zoomt alleen boven de bol zelf (vierkant eromheen),
      naast de bol scrolt de pagina gewoon.
- [x] Plaatsenrij alleen met de stops en dagtochten die Mark zelf invulde
      (geen Rauma en Lesja meer op weg naar Åndalsnes). Android en iPhone; het
      web deed dit al.
- [x] Fotodag in de tijdzone waar de foto genomen is (server bewaart Immich
      localDateTime, migratie voegt alleen een kolom toe). De lokale dag voegt
      alleen foto's toe; sync en inkorten halen niets weg dat er al stond.
      Android, iPhone, web en server. Nog open: kaart per dag gaat op UTC-dag.
- [x] Android: mislukt laden van foto's is niet meer "Nog geen foto's", de
      app probeert het tot drie keer opnieuw.
- [x] Restpunten logicacontrole: heen/terug alleen op exacte naam (een stop
      "Heenvliet" blijft een plaats), stopdatums op Android van de server zoals
      iPhone en web, "foto's komen zodra de reis begint" niet meer tijdens de
      reis, Reizigers offline en lokale modus tellen landen en plaatsen als de
      server.
- [x] Plaatsfoto's op locatie: elke foto hoort bij de dichtstbijzijnde plaats
      (Granada en Monachil hadden dezelfde foto), de foto het dichtst bij het
      hart van de plaats wint, een zelfgekozen cover (viewer › Cover van ...)
      blijft altijd staan. Viewer biedt de plek aan waar de foto echt genomen
      is. Android, iPhone en web.
- [x] Kaartstijl: nog twee stijlen, Licht & minimaal (standaard) en Satelliet;
      Bright en Classic weg (oude keuze wordt Licht & minimaal). Kaartstijl
      bovenaan in de kaartinstellingen. Android, iPhone en web.
- [x] Routelijn: dunner als je uitzoomt, even dik als eerst vanaf stadsniveau;
      op satelliet geen witte rand meer. Android, iPhone en web.
- [x] Kaartknoppen: na perzik, paginakleur, wit, mint en beige met rand voor
      nu effen beige zonder rand (Android en web; iPhone houdt echt glas).
- [ ] Cijfertegels onder de omslag en het potlood: Mark vindt ze grauw. Keuze
      nog open (reiskleur, omslagkleur fris, wit); hij wil geen felle kleur.
- [x] Updatekaart: controleert bij elke keer openen (ook terug uit de
      achtergrond), hooguit eens per 2 minuten.
- [x] Planner web: lijn tussen de stops loopt nu tot de kaart erboven; Spoor
      tekenen heeft een spooricoon (rails met dwarsliggers).
- [x] Reisplanner web in app-stijl: tripkleur, lijn tussen de stops, ronde
      kaarten, nummer linksboven, × bij Heen/Terug schuift de rij op in plaats
      van over de pil, Spoor tekenen direct na de vervoerspil (telefoon: alleen
      icoon), + Terugreis als app-knop, dagtrips zonder takken.
      Nog open: formulier Nieuwe stop en vlucht-/plaatsvenster in app-stijl.
- [x] iPhone: ⋯ op de reiskaart 40 pt (was veel te groot), 14 pt van de rand.
- [x] iPhone: cijfers van een reis onthouden en meteen goed bij openen.
- [x] Navigatiebalk: een vaste animatie (geen veer meer die snelheid meenam
      naar de volgende tik), oranje vervaagt zonder bruin, geen grijze ripple.
      iPhone: nee
- [x] Reis openen: de cijfers (stops, foto's) die de pagina vorige keer telde
      staan meteen goed (de lijst telde dagtrips mee: 8 werd 5); verandert er
      later iets, dan rolt het getal na een moment naar de nieuwe waarde.
      iPhone: nee
- [x] Homepage-globe: de naam en de stip van een reis staan waar de reis
      begint, niet op Schiphol waar de GPS al aanstond; alle thuisvliegvelden
      tellen als thuis. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Routeplanner slepen: alleen de stop gaat mee (het lijntje erboven
      blijft), bovenste stop kan omlaag, buren schuiven mooi opzij, geen
      heen-en-weer springen. iPhone: nee
- [x] Vervoerspil: ook een tikje bij het inklappen. iPhone: nee
- [x] ⋯ menu: de ronde hoeken van de regels lopen nog niet gelijk met de hoek
      van het menu (gemeten: 21 dp in plaats van 24, nu als echte afgeronde
      rechthoek getekend). iPhone: nee
- [x] ⋯ menu: bij het dichtgaan springt de kleur van het rondje in een keer
      terug naar het doorzichtige glas; nu een overvloei. iPhone: nee
- [x] ⋯ menu op de kleine reiskaart: daar kwam een rondje terug dat er niet
      hoort (de knop heeft geen vlak). iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Reizigers: geen grijze blokjes als plek voor de cijfers, leeg laten tot
      de cijfers met hun animatie komen. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Auto/Large/Small in het reismenu: gelijke ruimte boven en onder. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Fotomap: groepen voegen soepel samen en vallen uit elkaar bij in- en
      uitzoomen (zoals Hiero). Goedgekeurd. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Fotogroep op de kaart openen: viewer met fotostrip onderin, huidige foto
      in het midden, tikjes bij wisselen, terugveeg sluit rustig. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Fotostrip ook in de gewone viewer, stopt altijd op een foto. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Panels openen met de beweging van PixelPlayers Connect device.
      Goedgekeurd. iPhone: nee
- [x] Routeplanner: nachtenknop als verbonden Material-knoppen, lijn gaat mee
      bij slepen, vervoerspil klapt uit (ook naar boven, en klapt in bij
      scrollen). iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Reispagina: cijfers met lege plek tijdens laden, kaart zoomt verder in
      op de reis, plaatsen springen naar de juiste stad, plaatsen-tegels
      kleiner zonder vervaging, scrollpositie blijft bij terug. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Madrid knipperde: valt nu terug op de volgende foto die wel laadt. Mark: knippert niet meer (akkoord). iPhone: nee
- [x] Foto's een keer laden: bewaarde foto's eerst van de telefoon. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] View requests opent de instellingen; updatekaart in de
      ontwikkelaarsinstellingen werkt en staat hoger. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Inlogscherm opnieuw ontworpen (geen wereldbol, korter, demo-link weg).
      iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Onboarding: licht/donker kiezen werkt, Skip en Get started springen niet.
      iPhone: nee
- [x] Kaartinstellingen: alles aan/uit kan terug naar de eerdere keuze. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Dag op de kaart: nieuw ontwerp, datum niet dubbel, ronde hoeken gelijk
      met het panel, kleuren beter te onderscheiden. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Groot/klein wisselen op de homepage: rustiger veer. iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] Reisinstellingen: kop zoals de omslag van de reispagina, zonder gezichten.
      iPhone: ja (gebouwd, nog niet door Mark gezien)
- [x] ⋯ menu groeit uit zijn knop, donker in de viewer, gelijke randen van 11 px.
      iPhone: nee
- [x] Viewer: hartje opent en sluit, tikken op de foto reageert meteen, geen
      hapering bij vegen. iPhone: ja (gebouwd, nog niet door Mark gezien)

## Controle 2026-12

Codecontrole van 6 december 2026: vier reviews (API, web, Android, iPhone), elke ernstige vondst zelf
nagelezen in de code, echte fouten gefixt met een test die zonder de fix faalt. Commits op branch
`claude/controle-2026-12`: API 9b841b4, 22c54e2, e16bd2b; web 104729d; Android 9c36365; iPhone 88e7fc2.
Tests: API 191 (was 144), web 49 (was 15), Android 11 nieuwe unittests, iPhone 17. Ernst: hoog, middel, laag.

### Gefixt

API (apps/api)
- [x] hoog: rate limits waren te omzeilen met een verzonnen Bearer-token per verzoek (inloggen,
      registreren, deellink-wachtwoord). Nu alleen een echt geldig token als sessie, anders per adres.
      `common/throttler`, 9b841b4, test session-throttler.guard.spec.
- [x] hoog: een Immich-stroom die halverwege afbrak liet de hele server vallen; een vertrekkende bezoeker
      stopte de download niet; lange downloads werden na 15 of 60 s afgekapt. `common/pipe-upstream`,
      `immich-client`, 22c54e2, tests pipe-upstream.spec, immich-client.service.spec.
- [x] hoog: Polarsteps-zip met een ingang die grootte 0 opgaf werd zonder grens uitgepakt (geheugen vol).
      Nu zelf uitgepakt met een plafond. `import/polarsteps-import`, e16bd2b, test "claims to unpack to nothing".
- [x] hoog (deels): deellink-sessies bleven 7 dagen geldig na een nieuw wachtwoord; geen slot per link.
      Nu vervalt een sessie bij een nieuw of verwijderd wachtwoord, en 10 fouten zetten de link 15 min op
      slot. Bestaande bezoekers met wachtwoord moeten na de update 1 keer opnieuw. `share/share.service`,
      9b841b4, test share.service.spec.
- [x] middel: afgewezen of verwijderd account hield toegang tot het token verliep; nu binnen 30 s dicht.
      `auth/guards/jwt-auth.guard`, 9b841b4.
- [x] middel: races bij verversen, goedkeuren of weigeren van een verzoek en registreren. 9b841b4.
- [x] middel: lid verwijderen liet zijn foto's in de reis (zoals bij gast maken nu ook weg). 22c54e2.
- [x] middel: sync die van Immich niets terugkreeg wiste alle foto's met reacties en commentaar. Nu blijven
      ze staan en staat de reden bij de sync-fout. 22c54e2, test immich-sync.service.spec.
- [x] middel: samenvattingspagina's en avatars werden opgeslagen met het type dat de upload opgaf (SVG
      met script, of een type dat elke latere weergave liet falen). Nu alleen png, jpeg, webp of gif,
      gelezen uit de bytes. e16bd2b, tests image-type.spec, summaries.service.spec.
- [x] middel: KML-import bouwde miljoenen treffers voor de puntengrens gold. e16bd2b.
- [x] middel: een herhaald verzoek om een stop te maken (zelfde id, eerste antwoord kwijt) gaf een 500 en
      blokkeerde de offline wachtrij van de apps. Nu wordt het herkend. e16bd2b, test stops-create.spec.
- [x] laag: Immich achter een subpad (https://host/immich/) werkte niet. 22c54e2.

Web (apps/web)
- [x] hoog: reisinstellingen verlaten binnen 0,7 s na typen stuurde een lege titel en lege datums; in de
      lokale modus verdwenen daarmee titel, datums en alle foto's van de reis. 104729d, test localBackend.test.
- [x] middel: dagverhalen opslaan werkte niet in de lokale modus, en een back-up terugzetten liet alle
      verhalen vallen (PUT tegenover POST). 104729d.
- [x] middel: een verwijderde of verboden reis blokkeerde voorgoed het versturen van trackpunten. 104729d,
      test tracker.test.
- [x] middel: offline wachtrij werd gewist bij een verlopen sessie; uitloggen liet cache, wachtrij,
      tracking en punten staan voor de volgende gebruiker. Nu: zelf uitloggen wist alles, een sessie die
      de server beeindigt bewaart wachtrij en punten voor dezelfde persoon. 104729d, test sessionCleanup.test.
- [x] middel: Stop op een reis met automatisch tracken gold maar tot de volgende start. 104729d.
- [x] middel: back-up terugzetten schreef ook sessie-, server- en wachtrijsleutels terug en telde mislukte
      stappen als gelukt. 104729d, test backup.test.
- [x] middel: reispagina hield bij het wisselen van reis de oude gegevens; routes konden in de verkeerde
      volgorde binnenkomen. 104729d, test latest.test.
- [x] laag: POST herhaald bij een 502/504 (dubbele reacties of links), concept dagverhaal overschreven
      tijdens typen, deellink leeg na verlopen token, dubbel tikken maakte twee links of reizen, datums een
      dag te vroeg ten westen van Greenwich, fotoduimpjes op de kaart niet vrijgegeven. 104729d, tests
      client.test, shareFetch.test, colors.test.

Android
- [x] hoog: een verversing van de login die mislukte door geen bereik of serverstoring logde je uit en
      wiste offline wachtrij en ongeposte punten. Nu alleen bij een echte weigering. 9c36365, test SessionRulesTest.
- [x] hoog: offline wachtrij gooide wijzigingen weg bij een verlopen sessie en liep vast op een herhaalde
      serverfout. 9c36365, test SessionRulesTest.
- [x] middel: punten van reis A konden bij reis B terechtkomen; een punt tijdens het versturen ging
      verloren; een geweigerde batch blokkeerde alles; automatisch tracken startte ook voor gasten.
      9c36365, test TrackBatchesTest.
- [x] middel: planner verlaten binnen de 7 s ongedaan maken of de nachtenwachttijd verloor de wijziging. 9c36365.
- [x] middel: een servernaam die met "http" begint liet het inloggen crashen. 9c36365, test SessionRulesTest.
- [x] laag: laatste positie en logboek bleven na uitloggen in beeld; server-id kon buiten de map schrijven;
      weercache niet threadveilig. 9c36365.

iPhone
- [x] middel: punten van reis A konden bij reis B terechtkomen; een geweigerde batch blokkeerde alles;
      tracking liep door na verwijderen of verlaten van de reis. 88e7fc2.
- [x] middel: een verversing die nog liep bij uitloggen zette een nieuwe sessie terug in de sleutelhanger;
      een herhaling na een serverwissel stuurde het oude token naar de nieuwe server; een lading na
      uitloggen toonde het oude account. 88e7fc2.
- [x] middel: plaatsnaam van een foto werd met de exacte positie bij Komoot opgezocht; nu afgerond (ongeveer
      1 km). 88e7fc2.
- [x] laag: kleuren van de app konden buiten de hoofdthread crashen; servernaam met "http"; meldingen boven
      de vijf nooit getoond; routebuffer in back-ups; NaN-boog bij tegenovergestelde vliegvelden. 88e7fc2.

### Ronde 2 (6 dec, na Marks keuzes)

- [x] Reisgenoot toevoegen is een uitnodiging: pas na Meedoen toegang, en pas dan haalt de sync foto's
      binnen. Pop-up of blad met Nee en Meedoen op Android, iPhone en web; ledenlijst toont
      "uitgenodigd, nog geen antwoord". Server, web, Android, iPhone.
- [x] Deellink toont geen planningsnotities meer; alleen reisgenoten maken samenvattingen; een gebruiker
      verwijderen draagt zijn reizen met anderen over aan de langst zittende reisgenoot.
- [x] Reisdagen op de dag waar je bent (tracking-einde, aankomend), ook op de server.
- [x] Track wissen: schakelaar "Ook handmatige punten wissen", standaard uit.
- [x] Weer en plaatsnamen via je eigen server (met cache), terugval op zelf opzoeken. Alle platforms.
- [x] Aarde: het licht loopt bij een stop door tot in de stop en dooft uit, in plaats van te blijven
      hangen. Alle platforms.
- Beslist zo te laten: deellink-wachtwoord blijft minimaal 4 tekens; lid verwijderen haalt zijn foto's weg.

### Voor Mark (niet gebouwd: ontwerp of keuze)

- [x] hoog: iedereen op de server kan een ander zonder toestemming als reisgenoot toevoegen; de sync haalt
      dan diens Immich-foto's binnen voor datums die de toevoeger kiest. Dicht met een accepteerstap voor de
      uitgenodigde (nieuw scherm). `trips.service.ts` addMembersByUsername.
- [x] Deellink-wachtwoord mag 4 tekens zijn; 8 als minimum?
- [x] Gasten mogen samenvattingen maken (tot 96 MB per keer): zo laten of alleen reisgenoten?
- [x] Gedeelde link toont ook de planningsnotities van stops (boekingscodes): bedoeld?
- [x] Een gebruiker verwijderen wist al zijn reizen, ook met andere leden erop: weigeren of overdragen?
- [ ] Tijdelijk wachtwoord van een beheerder wordt niet afgedwongen op de server (alleen in de app).
- [x] Reisdagen voor tracking en "aankomend" gaan op UTC-dagen, niet op de dag waar je bent.
- [x] Track wissen wist ook handmatige punten terwijl de uitleg zegt dat die blijven: wat is bedoeld?
- [x] Weer (Open-Meteo) en plaatsen (Komoot) gaan van de telefoon of browser naar derden; via je eigen
      server laten lopen?
- [x] Een verlopen sessie wist de wachtende routepunten (Android en iPhone) en de wachtrij van de planner (Android)
      niet meer (19 dec). Ze blijven met van wie ze zijn; weer inloggen op hetzelfde account op dezelfde server
      stuurt ze, een ander account gooit ze eerst weg. Zelf uitloggen wist ze zoals altijd.

### Open (laag, later)

- [ ] Android: dienst kan stoppen voor hij zichtbaar is (crashrisico, alleen op een toestel te testen);
      kapotte reis in de lijst kan het laden breken; oude refresh-token niet ingetrokken bij serverwissel;
      volgorde van planner-wijzigingen online; updatecode: controlesom optioneel (in de updater zelf
      melden, nooit in de app wijzigen).
- [ ] iPhone: Immich-link blijft na accountwissel, bestandsnaam ".." bij delen, kleine dataraces in de
      fotocache, downloads niet geannuleerd bij wegscrollen, terugzetten telt mislukte stappen, reactie
      terugdraaien overschrijft nieuwere, "toevoegen als gast" kan stil reisgenoot laten, reisinstellingen
      sturen alle velden mee, avatar-cache bij lege id.
- [ ] Web: InvitePopup markeert alle uitnodigingen als gezien, blob-URL's van GPX-export en avatar,
      gelijktijdig starten van tracking, oude PlanPage-route opruimen.
- [ ] API: foto vergeten bij de eerste 404 van Immich, queryparameters die een 500 geven, oude tokens en
      meldingen nooit opgeruimd, commentaar en reacties op een deellink zonder plafond, eerste account
      wordt beheerder (setup-token).

## Open lijst voor een grote ronde

- [ ] **Website markmysteps.nl**: een showcase in de stijl van de app, gehost
      op Bunny. Plan in [WEBSITE.md](WEBSITE.md).
- [ ] **Bestemmingen als stop of dagtrip** (Mark, 16 dec; later, nog niet bouwen): niet alleen plaatsen kunnen
      kiezen, maar ook een pretpark, museum of natuurgebied, zoals Energylandia. Het zoekveld vraagt Photon nu met
      `osm_tag=place`, en dat geeft alleen plaatsen. Plaatsen blijven bovenaan, bestemmingen eronder met een eigen
      icoon en de plaats waar ze liggen. Bij stops en dagtrips, op Android, iPhone en web.

## Website markmysteps.nl

Gevraagd op 27 oktober 2026. Niet de webversie van de app, maar een echte
showcase met screenshots, in dezelfde kleuren, letters en iconen. Mark heeft
het domein markmysteps.nl. Hosting op Bunny (Storage plus Pull Zone, Bunny
DNS), bouw met Astro in `apps/site`. Begint met de beslissingen onderaan
WEBSITE.md.

## iPhone UI-jacht (december 2026, branch claude/ios-ui-fouten)

Opgelost op iOS, waar nodig ook op Android en web: zie het rapport van de fixsessie.
Gekozen door Mark en gebouwd op iOS: 17b (zachte rand onder de klok), 22b (witte plus), accountpagina B
(velden met naam erboven, knop eronder), profielfoto zoals Android (camera op de foto, naam en
@gebruikersnaam ernaast), Hernoemen en Reis volgen als klein zwevend paneel boven het toetsenbord.
Ook gebouwd: tweestapscode in zes vakjes op iOS (inloggen, tweestaps aan- en uitzetten; plakken in elk vakje),
en voor gasten alleen Reis volgen bovenaan, de lege kaart legt alleen uit (iOS en Android; web heeft die kaart niet).
De routebalk "Route bijhouden?" bestaat op iOS niet; Android en web doet de ui-fix-sessie.
Acties als echte knoppen (Mark, 15 dec): inloggen met code heeft een rond terugknopje linksboven zoals
Instellingen (Ander account uit de kaart), Herstelcode gebruiken is een tweede knop. Tweestaps, Accounts en
Diensten: tekstregels zijn nu knoppen (hoofd vol, tweede in Routeplanner-stijl, Uitzetten en Verbreken rood).
Herstelcodes staan elk op een regel in een tegel, zoals Android.
16 dec, op de branch en nog niet uitgebracht:
- Hernoemen en Reis volgen hebben de maten van het Android-voorstel: hoeken 28, 12 ruimte opzij en boven het
  toetsenbord, titel 26, Annuleren en Opslaan even breed. Het paneel schuift als een geheel met het toetsenbord mee.
- De overige tekstacties zijn knoppen: back-up, Polarsteps, route-bestanden, foto-cache,
  foto's syncen, bolletje op de globe, tracking starten en stoppen, kaartkeuzes wissen, Genereer, Toelaten, Kopieer.
- Herstelcode gebruiken is een onderstreepte link: bij het inloggen in de kaart onder de hoofdknop, bij Account onder
  het veld. Gelijk aan Android en web.
- Het groene bolletje voor "Actief voor ..." is weg, en het is "1 reiziger" in plaats van "1 reizigers".
- Wisselen tussen code en herstelcode, en tussen wachtwoord en code, gaat zonder teksten door elkaar.
- Account maken en Inloggen op het inlogscherm blijven onderstreepte links (Mark), geen knoppen. Geldt ook voor Android.
- Uitloggen en Account helemaal verwijderen zijn echte knoppen (Mark). Geldt ook voor Android.
- Rode knoppen hebben het rood van Android (donkerder in licht, zachtroze in donker) met een rand in plaats van een bleke
  vulling: Uitzetten, Verbreken, Stop tracking, Wissen en Account verwijderen. Foutmeldingen hebben hetzelfde rood.
- Uitnodiging opnieuw gemaakt: de omslag van de reis groot in beeld (zonder foto een kleurvlak met het kompas) met de naam
  en wie je uitnodigt erop, een korte regel uitleg, Afwijzen en Meedoen eronder, en een kruisje rechtsboven in plaats van
  Later. Met veel uitnodigingen scrollen de reizen onder de titel door. Android en web nog niet.
- Uitnodiging: Afwijzen als losse tekst zonder vlak, en zonder foto de eigen kleur van de reis (als de server die
  meestuurt).
- Nieuwe reis: met het toetsenbord open schuift "Naam" niet meer onder de kop.
- Vragen zoals Uitloggen, Reis verlaten en Profielfoto verwijderen zijn overal een gewone pop-up in het midden met
  Annuleren, geen ballonnetje meer aan de knop (Mark).
- Profielfoto zoals Android: het menu heeft ook Foto bekijken en Foto bijsnijden, en een gekozen foto zet je eerst zelf in
  de cirkel (slepen en knijpen).
- Een nieuwe profielfoto staat er meteen: de oude bleef tot een uur staan, ook na opnieuw opstarten.
- Naamkaartje op de wereldbol smaller, zoals Android en web (Mark): een regel van hooguit 27 tekens en daarna puntjes,
  kleinere letters, en het wisselt niet meer van kant terwijl de camera de reis vasthoudt.
- Na Hernoemen staat de nieuwe naam ook meteen op de wereldbol; daar bleef de oude tot je de app opnieuw opende.
- Grens aan namen die je typt (NameLimit.swift): reisnaam 40, gebruikersnaam 20, je naam en de naam van een gast 30.
  Typen stopt daar; pas als er meer wordt getypt of geplakt staat onder het veld "Maximaal 20 tekens", geen teller (Mark).
  Een oude langere naam blijft en kan alleen korter. Controle: `apps/ios-native/Tests/run-name-limit.sh`.
- Namen tonen hooguit twee regels; op de omslag van een reis wordt een lange naam eerst kleiner, zodat 40 tekens op de
  smalste iPhone heel blijven.
- Als gast reageren: je naam wordt gevraagd in hetzelfde paneel als de rest in plaats van een systeemmelding.
- Wereldbol: de reis zelf staat zo dicht mogelijk bij het midden, het naamkaartje gaat tot de rand van het logo.
- Naamkaartje op de wereldbol: blijft altijd aan zijn stip, ook als de bol nog draait, kapt een lange naam eerder af, en
  de reis staat met het kaartje in het midden onder het logo. Android en web hebben dezelfde rekenfout nog.
- De accountpagina bleef leeg als je hem direct na het inloggen opende.
- Paneel voor een gekopieerde link opnieuw gemaakt (Mark: "nog lelijk"): kop links, kruisje rechtsboven, een brede
  plakknop en geen lege ruimte. Het kwam ook terug na een vraag van iOS of na je eigen deellink; dat is opgelost.
- Uitleg voor een toestemming (locatie, meldingen) heeft een enkele knop "Verder" en komt alleen voordat iOS het vraagt,
  zoals Apple wil.

Nog open:
- 2: keuzeknoppen: systeemknop met glazen bel, of overal een eigen rustige pil.
- 25: vluchtbogen over klok, logo en gezichtje: nog geen variant gemaakt.
- 17b op Android: klaar. Doorzichtige blur onder de klok, variant A (kort), op alle pagina's.
- Voor-beelden van de zes vakjes en de gastkaart op Android: nog maken.
- 1: kompas bij opstarten kan op iOS niet bewegen (startscherm is altijd een vast plaatje).
- iOS met de grootste tekst op de smalste iPhone: "reizigers" breekt af in de cijfers op de reispagina.
- De grenzen voor namen (reis 40, gebruikersnaam 20, naam 30) moet Mark nog bevestigen.
- Foutmeldingen van de server staan op iOS in het Engels, zoals "Current password is incorrect" bij Tweestaps uitzetten.
  Het web vertaalt ze al; Android nakijken.

## Knoppen, links en zwevende panelen (16 december 2026, branch claude/ui-fouten)

- [x] Android: Reis volgen, wachtwoord bij volgen, Hernoemen, naam voor reacties en Samenvatting
      hernoemen zweven als kaart boven het toetsenbord. Reis volgen en Hernoemen staan op dezelfde plek.
      Naam voor reacties en Samenvatting hernoemen nog niet op het scherm gezien.
- [x] Android: Uitloggen en Account helemaal verwijderen zijn echte knoppen. Herstelcode gebruiken is een
      onderstreepte link, bij inloggen in de kaart. Bewaar bij de samenvatting is beige.
- [x] Web: tweestaps met een leesbare pil en knoppen op eigen regels, terug als rond knopje linksboven,
      Reis verlaten als knop, Overslaan naast Volgende.
- [x] Uitnodiging op Android en web: de omslag van de reis op een grotere tegel, en zonder foto's de kleur
      van de reis met het witte kompas, zoals de reiskaart (server stuurt `color` mee). Paneel breder, naam op hooguit
      twee regels, Afwijzen en Later als kale tekst, een lange lijst scrollt. iPhone doet de iPhone-sessie. Mark kijkt nog.
- [x] Web: alle losse tweede knoppen (ongeveer 60 plekken, zoals Profiel opslaan) beige, net als in
      bevestigingen. Een deelpagina met omslagfoto houdt de tint van die foto. Gekozen door Mark.
- [x] Web: Herstelcode gebruiken bij tweestaps uitzetten is een onderstreepte link, zoals overal.
- [x] Android en web: een grens aan elke naam die je typt, en lange oude namen overal op hooguit twee regels
      (docs/DESIGN.md, Namen). Geen tellertje (Mark): pas bij te veel tekens staat er "Maximaal 40 tekens"
      onder het veld. iPhone doet de iPhone-sessie.
- [x] Web: een reiskaart met aftelling groeit mee met een naam van twee regels en met het veld om te hernoemen.
- [x] Android: de routeplanner van een reis zonder stops bleef laden, dus een eerste stop toevoegen kon niet.
- [x] Wereldbol op Android en web, zoals iPhone (3c048082): de route zelf staat in het midden en het naamkaartje mag tot
      de rand. Op het web ligt een lang kaartje niet meer over zijn eigen stip.
- [x] Android en web: het naamkaartje op de wereldbol is veel smaller (Mark): een regel van hooguit 27 tekens, genoeg voor
      "ZomerZwedenVakantie 2026", langer eindigt op puntjes. iPhone ook (2ca2335a).
- [x] Uitnodiging op Android en web zoals de iPhone (Mark, 16 dec 2026: "ja doe de uitnodiging met kruisje overal zo"):
      grote omslag met de naam erop, rond kruisje rechtsboven in plaats van Later, Afwijzen als tekst naast Meedoen.
- [x] Android: het venster na een gekopieerde link is een laag paneel met kruisje en een brede knop Volgen, zoals de
      iPhone (Mark). Een link van een eigen reis roept het niet meer op. Het web leest het klembord niet.
- [x] Android: de vraag "Wil je een melding als er nieuwe foto's zijn?" na het volgen is een laag paneel met kruisje
      (Niet nu) en een brede knop Meldingen aan (19 dec).
- [x] Web: de nieuwe uitnodiging en de smalle naamkaartjes op de wereldbol op het scherm nagekeken.
- [ ] De titel van een dagverhaal (grens 60) heeft in geen van de drie een veld; de iPhone toont hem alleen. Nieuw
      ontwerp, eerst aan Mark vragen of hij het wil.
- [x] Een nieuwe samenvatting heet "reisnaam · Hele reis" (Android: "reisnaam · 4 t/m 7 dec") zolang dat in 40 past,
      anders alleen wat hij beslaat (19 dec). Android gebruikt nu ook de middenpunt zoals het web.

## Knop naar de nieuwste foto's en nakijkronde (21 december 2026, branch claude/nieuwste-fotos)

- [x] Tijdens een reis staat boven Tijdlijn en Routeplanner een knop "Naar de nieuwste foto's" (Mark, 21 dec); de
      volgorde van de reis blijft zoals hij is. Android, iPhone en web, ook op een gevolgde reis. Hij komt alleen de eerste
      keer dat je de reis opent en daarna als er foto's bij zijn sinds je vorige bezoek (per toestel onthouden).
- [x] Een nieuwe omslag wordt opgehaald in plaats van de oude te blijven tonen.
- [x] Sessie verlopen of server even weg: wachtende routepunten blijven staan, ook als je als gast verdergaat, en gaan
      pas weg als er een ander account inlogt. Als gast verder stopt de tracking (Android en iPhone).
- [x] Gedeelde link met een nieuw wachtwoord: de app probeert het oude een keer en vraagt dan om het nieuwe. De server
      telt hetzelfde foute wachtwoord niet dubbel, dus ook een oudere app sluit de link niet meer af.
- [x] Android: tracking starten na het einde van de reis laat de app niet meer crashen; foto's houden minder geheugen vast.
- [x] iPhone: "vandaag" is de dag waar de telefoon is, niet die in Londen.
- [x] iPhone: vlak na het bladeren met twee vingers inzoomen zoomt in, en bladert niet door naar de volgende foto.
- [x] Web: de knop naar boven staat in de hoek zoals in de apps, de eerste tik na het scrollen werkt op een iPhone, en
      inloggen met een kort bestaand wachtwoord kan.
- [x] Android en iPhone: verandert het wachtwoord van een gevolgde reis terwijl die open staat, dan komt de vraag meteen
      op de reis zelf en vullen de lege foto's zich na het goede wachtwoord.
- [ ] `GET /trips` leest bij elke keer openen de punten en foto's rond geplande vluchten (`flown-fixes.ts`): meten bij een
      grote reis.
