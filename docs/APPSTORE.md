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
| Support-URL | https://github.com/Marukiee/MarkMySteps |
| Marketing-URL | leeg laten, of https://markmysteps.nl |
| Copyright | 2026 Mark Maakt Media |

## Teksten

**Subtitel** (hooguit 30 tekens): `Deel je reis op de kaart`

**Promotietekst** (hooguit 170 tekens):

> Kreeg je een link van iemand op reis? Volg de route, foto's en verhalen op de kaart, zonder account.

**Zoekwoorden** (hooguit 100 tekens):

`reisdagboek,route,volgen,kaart,reisplanner,immich,zelf hosten,roadtrip,interrail,vakantie,gps`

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

1. Maak in de app of op het web een account voor de keuring aan en laat het toe
   als beheerder. Geen tweestapsverificatie.
2. Zet er een voorbeeldreis in met een paar stops en foto's, niets van jezelf.
3. Maak van die reis een deellink zonder wachtwoord.
4. Vul server, gebruikersnaam en wachtwoord in bij App Review Information, en de
   deellink in de notitie hieronder. Laat alles staan tot de app is goedgekeurd,
   en ook daarna: Apple kijkt bij elke update opnieuw.

## Notitie voor de keuring (Review Notes)

```
MarkMySteps is a client for a self-hosted, open source server
(https://github.com/Marukiee/MarkMySteps), similar to the Immich or Home
Assistant apps. The interface is in Dutch; the button names are given below.

1. FOLLOW A TRIP, NO ACCOUNT NEEDED
On the first screen choose "Als gast" (as a guest), tap "Reis volgen" (follow a
trip) and paste this link:
<SHARE LINK>

2. SIGN IN WITH THE DEMO ACCOUNT
On the first screen choose "Met account" (with account). Server, username and
password are in the sign-in fields of this form. Two-step verification is off.

BACKGROUND LOCATION
The app records the route of a trip while the screen is off. This only starts
when the user taps "Start tracking" on a trip that is under way, and stops with
"Stop tracking". The location goes only to the server the user signed in to.

ACCOUNT DELETION
Tab "Instellingen" (settings), tap your name, then "Account helemaal
verwijderen" (delete account completely).

USER CONTENT
Photos, stories and comments are only visible to people the organiser adds to a
trip or gives a link. The organiser can remove any comment and any member.
Contact: the mail button under Instellingen, Privacy.
```
