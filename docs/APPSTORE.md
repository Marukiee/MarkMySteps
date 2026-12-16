# App Store

Alles wat App Store Connect vraagt voor de iPhone-app, klaar om te plakken.
Uploaden staat in [IOS.md](IOS.md). Wachtwoorden en deellinks van het
testaccount staan hier niet in: die vul je alleen in App Store Connect in.

## Gegevens van de app

| Veld | Waarde |
|---|---|
| Naam | MarkMySteps |
| Bundle-ID | `nl.markmaaktmedia.markmysteps` |
| Versie | 2.0 |
| Hoofdtaal | Nederlands |
| Categorie | Reizen, tweede: Leefstijl |
| Prijs | Gratis |
| Apparaten | iPhone, iOS 26 of nieuwer |
| Privacybeleid | https://markmysteps.nl/privacy |
| Support-URL | https://markmysteps.nl/privacy (daar staat het mailadres; GitHub toont geen contact) |
| Marketing-URL | leeg laten, of https://markmysteps.nl |
| Copyright | 2026 Mark Maakt Media |

## Teksten

**Subtitel** (hooguit 30 tekens): `Deel je reis op de kaart`

**Promotietekst** (hooguit 170 tekens):

> Kreeg je een link van iemand op reis? Volg de route, foto's en verhalen op de kaart, zonder account.

**Zoekwoorden** (hooguit 100 tekens):

`reisdagboek,route,volgen,kaart,reisplanner,zelf hosten,roadtrip,treinreis,vakantie,gps,wereldbol`

Geen namen van andere apps of merken (Immich, Interrail): daar keurt Apple op af.

**Beschrijving:**

> Houd je reis bij op de kaart en laat thuisblijvers meekijken.
>
> MEEKIJKEN
> Kreeg je een link van een reis? Open hem in de app en volg de route, de foto's en de dagverhalen. Een account is niet nodig.
>
> JE EIGEN REIZEN
> - Je route op de kaart, ook met het scherm uit, alleen tijdens een reis die je zelf start
> - Stops, vluchten en dagtrips plannen, met de afstanden erbij
> - Foto's bij de dag en de plek waar je ze maakte, uit je eigen Immich
> - Een verhaal per dag, met reacties van je reisgenoten
> - Al je landen en kilometers op een wereldbol
>
> VAN JOU
> Voor je eigen reizen draait MarkMySteps op een eigen server, van jezelf of van iemand die je kent. De code is open source. Geen advertenties, geen analytics, geen tracking voor reclame.

## Privacyvragen (App Privacy)

Antwoord "Ja, we verzamelen gegevens". Voor elk soort hieronder: doel
**App Functionality**, **gekoppeld aan de gebruiker**, **niet voor tracking**.
Dit is gelijk aan `PrivacyInfo.xcprivacy`.

- Location: Precise Location
- Contact Info: Name, Email Address
- Identifiers: User ID
- User Content: Photos or Videos, Other User Content
- Search History

## Andere vragen

- **Leeftijd:** overal "Nee" of "Geen", behalve door gebruikers gemaakte inhoud
  (foto's, verhalen en reacties binnen een reis): "Ja".
- **Versleuteling:** staat al in de app (`ITSAppUsesNonExemptEncryption` is nee:
  alleen gewone https).
- **Inhoud van derden:** "Ja, en ik heb de rechten". De kaart is van Apple,
  plaatsen zoeken gaat via Photon (OpenStreetMap), het weer komt van Open-Meteo.
- **Handelaar (DSA):** moet ingevuld zijn voor de App Store in de EU. Als
  handelaar toont Apple je bedrijfsadres, e-mail en telefoonnummer bij de app.

## Testaccount voor de keuring

De app vraagt een eigen server, dus zonder testaccount keurt Apple hem af.

1. Maak in de app of op het web een gewoon account voor de keuring aan (geen
   beheerder) en laat het toe. Geen tweestapsverificatie.
2. Zet er een voorbeeldreis in met een paar stops en foto's, niets van jezelf.
   Laat de reis nu lopen en pas over een maand of later eindigen: bij een
   afgelopen reis staat "Start tracking" er niet, en dan ziet de keurder niet
   waarvoor de app je locatie op de achtergrond nodig heeft.
3. Maak van die reis een deellink zonder wachtwoord.
4. Vul gebruikersnaam en wachtwoord in bij App Review Information. Voor de
   server is daar geen veld: zet het adres en de deellink in de notitie hieronder.
5. De keurder probeert vaak ook het account te verwijderen. Kijk daarom voor elke
   nieuwe versie of het account en de reis er nog zijn. Maak de deellink vanuit
   een ander account, dan blijft die werken.

## Notitie voor de keuring (Review Notes)

```
MarkMySteps is a client for a self-hosted, open source server
(https://github.com/Marukiee/MarkMySteps), similar to the Immich or Home
Assistant apps. The interface is in Dutch; the button names are given below.

1. FOLLOW A TRIP, NO ACCOUNT NEEDED
On the first screen choose "Als gast" (as a guest), tap "Verder als gast"
(continue as a guest), then "Reis volgen" (follow a trip) and paste this link:
<SHARE LINK>

2. SIGN IN WITH THE DEMO ACCOUNT
On the first screen choose "Met account" (with account).
Server: <SERVER ADDRESS>
Username and password are in the sign-in fields of this form. Two-step
verification is off.

BACKGROUND LOCATION
The app records the route of a trip while the screen is off. To see it, sign in
and open tab "Instellingen" (settings), "Voorkeuren" (preferences), "Start
tracking". It stops with "Stop tracking" in the same place. An organiser can also
switch on "Automatisch tracken" in a trip's settings, to start with the trip. The location goes only to the server the user signed in to.

ACCOUNT DELETION
Tab "Instellingen" (settings), tap your name, then at the bottom "Account
helemaal verwijderen" (delete account completely). It asks for the password.

USER CONTENT
Photos, stories and comments are only visible to people the organiser adds to a
trip or gives a link. The organiser can remove any comment and any member.
Contact: the mail button under "Instellingen", "Over", "Privacy".
```
