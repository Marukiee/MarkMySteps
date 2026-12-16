# Reizen volgen zonder account (Android en iOS)

Contract voor de apps. Mark (10 dec 2026): wie de app downloadt kan als gast verder, een link van een
reis openen in de app, en die reis volgen zonder account op de server van de eigenaar. De reis staat in de
app tot je hem via de drie puntjes weghaalt. Ook met een account kun je zo reizen volgen, in een eigen rij.
Gasten mogen liken en reageren zoals op de deelpagina. Bij nieuwe foto's komt er een melding.

Server en web (deeplinks, Open in de app, `/latest`) doet de hoofdsessie. Android en iOS volgen dit
document letterlijk, zodat beide hetzelfde doen.

## 1. Wat een gevolgde reis is

Een **volg** hoort bij het toestel, niet bij een account. Uitloggen of een sessie die verloopt wist hem
niet (Android `wipeSessionData`, iOS het wissen bij uitloggen: de volgopslag en de fotocache van volgen
blijven staan). Meldingen voor volgen werken ook zonder account.

Velden (JSON in de eigen opslag van de app, wachtwoord apart in de veilige opslag die de app ook voor zijn
eigen refresh token gebruikt):

| veld | uitleg |
| --- | --- |
| `key` | de eerste 12 hex-tekens van SHA-256 van `"<base>|<slug>"` |
| `base` | `https://host` (of `http://` voor localhost en 10.0.2.2 bij testen), zonder slash aan het eind |
| `slug` | het stuk na `/s/` in de link |
| `url` | de link zoals hij binnenkwam, om te delen |
| `token` | deel-sessietoken (`POST /api/share/:slug/session`), 7 dagen geldig |
| `tokenAt` | wanneer het token gehaald is |
| `hasPassword` | of de link een wachtwoord heeft |
| `title`, `coverId`, `startDate`, `endDate`, `color` | uit `GET /trip`, voor de kaart op het beginscherm |
| `addedAt` | wanneer gevolgd, voor de volgorde (nieuwste eerst) |
| `seenCount`, `seenTakenAt` | aantal foto's en nieuwste `takenAt` toen je de reis voor het laatst opende |
| `notifiedCount` | aantal foto's waarover al een melding is gegeven |
| `gone` | de link werkt niet meer (401/404 bij vernieuwen) |

**Token vernieuwen:** ouder dan 6 dagen, of een 401 op een verzoek: zonder wachtwoord stil een nieuw
`POST session`; met wachtwoord stil met het bewaarde wachtwoord; lukt dat niet (wachtwoord veranderd), dan
vraagt de reis bij openen opnieuw om het wachtwoord. 404 op `info` of `session`: `gone = true`. Een kaart met
`gone` toont "Deze link werkt niet meer" en kan nog steeds weg via de drie puntjes.

**Reageren als gast:** elk toestel heeft één vaste reactorsleutel (willekeurige UUID, eenmalig gemaakt en
bewaard), meegestuurd als `x-reactor`. De naam voor reacties wordt één keer gevraagd en bewaard (zelfde
vraag als op de deelpagina).

## 2. Ids

- Reis: `follow~<key>`
- Foto: `follow~<key>~<id van de foto op de deellink>`
- Stops, notities en reacties houden hun eigen id; alles wat de app met een reis-id of foto-id doet, gaat
  via deze vorm.

Controleer vóór gebruik dat niets in de app een reis- of foto-id splitst op `~`, of aanneemt dat een id een
UUID is (zoals `DeepLink.parse` voor `/trips/`). Waar dat zo is: gevolgde ids daar netjes overslaan.

## 3. De volg-backend (de kern)

Zoals `LocalBackend` op Android: de centrale verzoekfunctie van de app (`Api.request` op Android, de
`request` in `Api.swift` op iOS) kijkt of het pad een `follow~`-id bevat. Zo ja, dan beantwoordt de
**volg-backend** het, door de deel-API van die volg aan te roepen (`<base>/api/share/<slug>/...`, header
`x-share-token: <token>`) en het antwoord in de vorm te gieten die de app verwacht.

**Fail closed.** Een verzoek met een `follow~`-id dat de volg-backend niet expliciet kent:
- gooit lokaal een fout met de tekst "Dat kan niet bij een reis die je volgt";
- gaat nooit naar de eigen server van de gebruiker en nooit naar `LocalBackend`;
- komt nooit in de offline-wachtrij (Android `Offline.enqueue`, iOS idem als die er is).

Wat de app moet kunnen, en waar het heen gaat:

| app wil | deel-API | vorm |
| --- | --- | --- |
| de reis (`GET /api/trips/follow~k`) | `GET /api/share/:slug/trip` | zie 3.1 |
| de foto's van de reis | `GET /api/share/:slug/media` | lijst van `{id, userId, assetType, takenAt, takenAtLocal, latitude, longitude, width, height}`; zet `id` om naar `follow~k~id` |
| de stops | `GET /api/share/:slug/stops` | zelfde vorm als de eigen stops van de app |
| de route | `GET /api/share/:slug/route` | FeatureCollection met één lijn (die van de eigenaar), `properties: {userId, displayName, pointCount}` |
| dagverhalen | `GET /api/share/:slug/notes` | `{id, day, title, body, authorName}` (geen `authorId`) |
| reacties | `GET /api/share/:slug/comments` | `{id, mediaId, day, authorName, body, createdAt, traveller}`; `mediaId` omzetten |
| likes | `GET /api/share/:slug/reactions` (+ `x-reactor`) | `{counts: [{target, kind, count}], mine: {target: kind}, names?}`; `target` omzetten |
| reactie op foto | `POST /api/share/:slug/media/:id/comments` `{name, body}` | het nieuwe comment |
| reactie op dag | `POST /api/share/:slug/days/:day/comments` `{name, body}` | het nieuwe comment |
| like op foto | `PUT /api/share/:slug/media/:id/reaction` `{kind}` (null = weg) + `x-reactor` | leeg |
| like op reactie | `PUT /api/share/:slug/comments/:id/reaction` `{kind}` + `x-reactor` | leeg |
| thumbnail / preview / origineel | `GET /api/share/:slug/media/:id/thumbnail?size=thumbnail\|preview\|original&t=<token>` | beeld |
| video | `GET /api/share/:slug/media/:id/video?t=<token>` | video |
| weer en plaatsnamen | zoals nu (eigen relay als je inlogt, anders direct); een volg gebruikt geen relay van de eigen server |

Alles anders voor een gevolgde reis (planner wijzigen, leden, instellingen, delen maken, track, fotoboek,
samenvatting, uploaden, verwijderen) valt onder fail closed. De knoppen daarvoor zijn op een gevolgde reis
verborgen; komt er toch een verzoek, dan gooit de backend de fout hierboven.

### 3.1 De reis

`GET /trip` geeft `{title, description, startDate, endDate, color?, members: [{userId, role, user:
{displayName}}], resolvedCoverId, stats: {distanceKm, countries, days, photoCount, stops}}`. Maak daar de
reis van de app van met: `id = follow~k`, eigen rol = gast/kijker (dus nooit bewerken), `remoteId` leeg of
gelijk aan het id, `coverId = follow~k~<resolvedCoverId>`. De pagina toont een gevolgde reis alleen-lezen:
geen planner-bewerken, geen reisinstellingen, geen personen toevoegen, geen tracking.

## 4. Een link binnen krijgen

Drie wegen, één stroom:
1. **App Link / Universal Link** `https://<host>/s/<slug>` (Android heeft het filter al voor `linkHost`).
2. **Eigen schema** `markmysteps://follow?link=<volledige deellink, url-encoded>` (de knop "Open in de app"
   op de deelpagina).
3. **Plakken** in de app: "Reis volgen", een veld "Link van de reis" (vooraf gevuld als het klembord een
   deellink bevat), knop "Volgen".

De stroom: link ontleden (`base` = schema + host (+ poort), `slug` uit `/s/<slug>`; anders "Dit is geen link
van een reis") → is het een eigen reis (zelfde server als je account en de titel komt overeen, zoals nu op
Android in `ShareLinkPage`)? Dan die openen. → al gevolgd? Dan die openen. → `GET info` (404: "Deze link
werkt niet meer") → `hasPassword`: vraag het wachtwoord ("Deze reis heeft een wachtwoord", veld
"Wachtwoord", knop "Openen"; fout: "Verkeerd wachtwoord") → `POST session` → `GET trip` → volg bewaren →
de reis openen. Bij de eerste volg op dit toestel daarna één keer vragen of meldingen mogen (zie 6).

Android: de huidige `ShareLinkPage` (naar de website) wordt deze stroom. iOS: `onOpenURL` en
`onContinueUserActivity` (Universal Link) roepen dezelfde stroom aan.

## 5. Waar gevolgde reizen staan

- **Als gast** (inlogscherm): de pil die nu "Zonder server" heet, heet op beide platforms **"Als gast"**.
  Android: start de bestaande lokale modus (eigen reizen op de telefoon) en daarnaast gevolgde reizen.
  iOS heeft geen lokale opslag: daar is gast alleen volgen. Het iOS-alert "werkt nog niet zonder server"
  verdwijnt: "Als gast" opent het beginscherm in gastmodus. Uitleg onder de knop of in een korte zin op het
  lege beginscherm: "Volg reizen die met je gedeeld zijn, zonder account."
- **Beginscherm:** een eigen rij **"Gevolgd"** met dezelfde reiskaarten als de andere rijen (omslag, titel,
  data), nieuwste volg eerst, direct na "Aankomend & onderweg" en vóór de afgelopen reizen. Een kaart met
  nieuwe foto's sinds je de reis het laatst opende krijgt een badge **"<n> nieuw"**. Naast de titel van de
  rij een kleine knop **"Reis volgen"** (plakken). Een gast zonder volgen ziet een lege staat met de zin
  hierboven en de knop "Link plakken".
- **Drie puntjes op de kaart:** "Link delen" (de `url`) en **"Niet meer volgen"** (meteen weg, met de
  bekende verdwijn-animatie van de app; geen bevestiging nodig, want de link opnieuw openen zet hem terug).
- **Gastmodus verlaten:** in Instellingen "Inloggen" (Android: de bestaande weg uit de lokale modus);
  gevolgde reizen blijven.

## 6. Meldingen

Een achtergrondtaak (Android: de bestaande `NotifyJob`-opzet met JobScheduler, ongeveer elk uur; iOS: de
bestaande `BGAppRefreshTask` uit `Tracking.swift`) loopt ook als je niet bent ingelogd zodra er minstens één
volg is. Per volg (niet `gone`): `GET /api/share/:slug/latest` → `{count, latestTakenAt}`; bij 404 (oudere
server) `GET /media` en zelf tellen. Is `count > notifiedCount` én `count > seenCount`: een melding met de
titel van de reis en "<n> nieuwe foto's" (1: "1 nieuwe foto"); tik opent de app op die reis. Daarna
`notifiedCount = count`. Openen van de reis zet `seenCount`/`seenTakenAt`.

Toestemming (Android 13+ `POST_NOTIFICATIONS`, iOS `UNUserNotificationCenter`) wordt één keer gevraagd na
de eerste volg, met de zin "Wil je een melding als er nieuwe foto's zijn?".

## 7. Teksten (Nederlands, geen gedachtestreepjes)

| sleutel | NL | EN |
| --- | --- | --- |
| login pil | Als gast | As a guest |
| uitleg gast | Volg reizen die met je gedeeld zijn, zonder account. | Follow trips shared with you, without an account. |
| rij | Gevolgd | Following |
| volgen | Reis volgen | Follow a trip |
| veld | Link van de reis | Link to the trip |
| knop | Volgen | Follow |
| leeg | Link plakken | Paste link |
| wachtwoord titel | Deze reis heeft een wachtwoord | This trip has a password |
| wachtwoord veld | Wachtwoord | Password |
| wachtwoord knop | Openen | Open |
| fout ww | Verkeerd wachtwoord | Wrong password |
| geen link | Dit is geen link van een reis | This is not a link to a trip |
| weg | Deze link werkt niet meer | This link no longer works |
| menu | Link delen | Share link |
| menu | Niet meer volgen | Stop following |
| badge | {n} nieuw | {n} new |
| melding | {n} nieuwe foto's / 1 nieuwe foto | {n} new photos / 1 new photo |
| niet toegestaan | Dat kan niet bij een reis die je volgt | That is not possible on a trip you follow |
| toestemming | Wil je een melding als er nieuwe foto's zijn? | Do you want a notification when there are new photos? |

iOS gebruikt Nederlandse teksten direct in de code, zoals de rest van de iOS-app.

## 8. Testen

- Nep-server: `PORT=3000 PHOTOS=<map met jpg's> node tools/share-mock.mjs`; geeft voor elke slug een
  reis met stops, route, notities en reacties en een foto per jpg. `EXTRA=3` voegt drie nieuwere foto's
  toe, om de melding en de badge te testen. Reacties en likes worden gelogd en onthouden. Schrijven (likes, reacties) alleen
  tegen deze mock, nooit tegen een echte deellink op Marks server.
- Android-emulator bereikt de Mac op `http://10.0.2.2:3000`, de iOS-simulator op `http://localhost:3000`.
  Cleartext alleen voor `10.0.2.2` en `localhost` toestaan (Android network security config, iOS
  `NSAllowsLocalNetworking`).
- Deeplink testen: `adb shell am start -a android.intent.action.VIEW -d "markmysteps://follow?link=http%3A%2F%2F10.0.2.2%3A3000%2Fs%2Fdemo"`
  en `xcrun simctl openurl booted "markmysteps://follow?link=http%3A%2F%2Flocalhost%3A3000%2Fs%2Fdemo"`.

## 9. Wat Mark zelf moet doen (de apps mogen hier niet op breken)

- **Android App Links:** de server geeft `/.well-known/assetlinks.json` uit env (`ANDROID_CERT_SHA256`,
  de SHA-256 van de release-sleutel). Zolang die leeg is, vraagt Android bij een link welke app.
- **iOS Universal Links:** de Associated Domains-entitlement staat alleen in de build als de build-instelling
  `MMS_LINK_HOST` gezet is (anders geen entitlement, zodat ondertekenen niet faalt). Mark zet Associated
  Domains aan voor de App ID in het Apple-portaal en geeft de Team ID voor `apple-app-site-association`
  (env `APPLE_APP_ID` op de server, vorm `TEAMID.nl.markmaaktmedia.markmysteps.next`).

## 9b. Deellinks op een eigen domein (12 dec)

- **Server:** `SHARE_URL` (bijvoorbeeld `https://markmysteps.nl`) zet nieuwe deellinks op dat adres; zonder
  blijft het het pad `/s/slug` op het eigen adres. `SERVER_URL` is het vaste adres van de server (het adres
  dat altijd blijft); de server geeft het mee als `server` bij `GET /api/share/:slug/info` en
  `POST /api/share/:slug/session`. Zet ze samen, en pas als het nieuwe domein echt werkt.
- **Apps:** volgen gaat via `server` uit dat antwoord (`FollowLink.home` op Android, `FollowLogic.home` op
  de iPhone), niet via het adres van de link. Valt het deeldomein ooit weg, dan blijft een gevolgde reis
  werken. Een link die al via het vaste adres gevolgd wordt, telt als dezelfde reis.
- **Android App Links:** het intent-filter kent `linkHost` en `shareHost` (standaard `markmysteps.nl`, aan
  te passen in `local.properties`). Op de iPhone komen Universal Links pas met de Associated Domains (9).

## 10. Ronde 2 (Mark, 10 dec, na de eerste screenshots)

1. **Inlogscherm: de keuze bovenin.** Direct onder het logo en de zin een verbonden knoppengroep met drie
   keuzes, zoals de tabs Tijdlijn/Routeplanner op de reispagina: **Inloggen**, **Account maken**, **Als
   gast**. De gekozen keuze heeft de kleur (primary met onPrimary, zoals de actieve tab), de andere het
   rustige vlak. Eronder wisselt de inhoud mee, met een soepele overgang (inhoud blijft staan, alleen het
   nieuwe komt in beeld):
   - Inloggen: het bestaande inlogvak.
   - Account maken: het registratieformulier op dezelfde plek (de bestaande velden en knop), niet als
     losse pagina die eroverheen schuift.
   - Als gast: een kaart met een icoon, de titel "Als gast", de zin "Volg reizen die met je gedeeld zijn via
     een link, zonder account." (Android voegt toe: "Je eigen reizen blijven op je telefoon.") en een
     hoofdknop **"Verder als gast"**. Android mag de bestaande lijst (werkt gewoon / heeft een server
     nodig) eronder tonen.
   De oude pillen onder het inlogvak verdwijnen.
2. **Paneel "Link plakken" mooier**: hetzelfde opbouw als de lege staat "Nog geen reizen" van de app:
   een icoon (link) in een tonaal rondje, een vette titel **"Volg een reis"**, de zin "Kreeg je een link van
   een reis? Plak hem hier en volg de reis, zonder account." en de hoofdknop "Link plakken" met
   link-icoon. Zelfde vlak, hoeken en marges als de buren.
3. **Gekopieerde link meteen herkennen.** Komt de app naar voren en staat er een nieuwe deellink op het
   klembord (die nog niet gevolgd is en waar je nog geen "Niet nu" op zei), dan vraagt de app meteen of je
   de reis wilt volgen:
   - Android: alleen lezen als het klembord veranderd is sinds de vorige keer (ClipDescription-tijdstempel),
     zodat de systeemmelding "geplakt uit klembord" niet bij elke keer openen komt. Dan `info` ophalen en een
     laag paneel onderaan: "Link gekopieerd?", "Dit is de reis <naam>.", een brede knop **"Volgen"** (dan de
     volgstroom) en een rond kruisje. Kruisje, ernaast tikken en terugvegen zijn allemaal "Niet nu".
   - Android: nooit vragen bij een link van een eigen reis. Wat je in de app zelf kopieert wordt onthouden, en een
     link van elders die naar een reis van jezelf leidt telt ook niet.
   - iOS: niet zelf het klembord lezen (dat geeft de systeemvraag "Plakken toestaan?"). Wel kijken of er
     een link op staat zonder te lezen (`UIPasteboard.general.hasURLs` of `detectPatterns`) en dan een laag
     paneel tonen: kop **"Link gekopieerd?"**, "Plak hem om de reis te volgen.", een kruisje rechtsboven en
     de plakknop van het systeem over de hele breedte; daarna de volgstroom, of "Dit is geen link van een
     reis". Alleen bij het starten en na echt weggeweest te zijn. Wat bij het weggaan al op het klembord
     stond (ook je eigen deellink uit de app) telt niet als nieuw.
   - Android krijgt hetzelfde paneel in plaats van de dialoog (Mark, 16 dec; ui-fix-sessie).
4. **Reiskaarten met een bijna grijze omslag** (Mark: "te donker"): de rijen kleuren met een tint van de
   omslag, en een grijze omslag gaf een grauw, donkerder vlak. Overal waar een reiskaart de omslagtint
   gebruikt: een bijna grijze omslag (verzadiging onder 0,12) valt terug op de reiskleur (zoals
   `Vibe.toneOf`), en de tint krijgt een vaste lichtheid voordat hij gemengd wordt, zodat een donkere
   omslag het vlak nooit donkerder maakt. Kleur, niet donkerder.
5. **Alleen Android:**
   - **Welkomstreeks** (lokale modus, `onb_*`): een nieuwe pagina direct na het welkom: titel **"Volg een
     reis van een ander"**, tekst "Kreeg je een link van een reis? Open hem, of plak hem in de app, en volg
     de reis zonder account." (EN: "Follow someone else's trip" / "Got a link to a trip? Open it, or paste
     it in the app, and follow the trip without an account."), met een passend icoon zoals de andere
     pagina's.
   - **Updatekaart** (markupdate blijft ongewijzigd, alles in de app): in `MmsUpdateCard` een
     MaterialTheme eromheen met de lettertypen van de app (titels Outfit, tekst Inter, labels Outfit) en
     kleuren zodat Later het tonale knoppenpaar van de app is (`cs.button` met `cs.onButton`), niet grijs op
     lichtgrijs. Het sterretje linksboven wordt het kompas van de app: een drawable
     `markupdate_ic_sparkle` in de app zelf overschrijft die van de module (zelfde naam), met het
     kompasicoon van de app.
6. **Waar Gevolgd staat (Mark, 10 dec):**
   - **Zonder account (gast)** ziet het beginscherm alleen **Gevolgd**: de titel met de knop "Reis volgen",
     de gevolgde reizen of de lege staat (10.2), en daaronder een kaart **"Zelf reizen bijhouden?"** met
     "Maak een account om je eigen reizen te tracken." en de knop **"Account maken"** (opent het
     inlogscherm met Account maken gekozen). Geen eigen-reizen-blok, geen Afgelopen/Gedeeld, geen
     Reizigers-tab. Gast is daarmee op beide platforms alleen volgen.
     Android: "Als gast" start dus niet meer de lokale modus maar deze gastmodus zonder account. De lokale
     modus blijft bestaan voor wie hem al gebruikt, en blijft te kiezen via een kleine tekstknop op de
     gastkaart van het inlogscherm: "Liever je eigen reizen zonder server? Zonder server beginnen" (de
     bestaande uitleg en welkomstreeks).
   - **Met account** staat Gevolgd niet meer als eigen rij op de reizenpagina, maar bovenaan het tabblad
     **Gedeeld** (naast Afgelopen reizen): een kopje "Gevolgd" met de knop "Reis volgen", de gevolgde
     reizen, en daaronder de gedeelde reizen zoals nu. Het getal op het tabblad telt de gevolgde mee.
