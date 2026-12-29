# Beraterfiguren bauen

Hier entstehen die 3D-Figuren der Berater (`ai-trader-adapter-avatar/src/main/resources/avatars/<berater>.glb`).
Wie das Programm sie zeigt, steht in [docs/architecture/advisor-figure.md](../../docs/architecture/advisor-figure.md).
Im Programm steht der Berater als Standporträt da; während eines Anrufs (Hörer am Namen des Beraters) steht er als Figur da, nach dem Auflegen wieder als Porträt. Kann ein Rechner die Figur nicht zeichnen, bleibt das Porträt und der Anruf läuft weiter.

## Was hier liegt

| Datei | Inhalt |
| --- | --- |
| `extra_parts.py` | Errechnete Teile, die mehrere Figuren teilen. |
| `portraits.png` | Die drei Zielporträts (Politik links, Handel Mitte, Forschung rechts). |
| `fetch_assets.sh` | Lädt Grundkörper, Formen und Teile nach `work/` (etwa 650 MB, nicht im Repository) und richtet Blender als Python-Modul ein. |
| `mh.py` | Liest die MakeHuman-Formate (Grundkörper, Formen, angepasste Teile, Material). |
| `build_figure.py` | Baut aus einem Rezept die Figur in Blender und schreibt `.glb` und `.blend`. |
| `<berater>.py` | Das Rezept eines Beraters: Form, Gesichtsformen, Teile, Farben, Zutaten wie Schal und Ohrringe. |
| `preview.sh` | Baut, legt die Figur ins Programm und zeichnet sie mit der Engine des Programms neben das Porträt. |
| `<berater>/<berater>.blend` | Die fertige Blender-Datei mit allen Bildern darin, zum Weiterarbeiten von Hand. |
| `<berater>/sheet.png` | Vergleich: Porträt, Ruhe, gedreht, Blinzeln, offener Mund. |

## Bauen und ansehen

```
tools/advisor-figures/fetch_assets.sh            # einmal
tools/advisor-figures/preview.sh politik         # ohne Bildschirm: xvfb-run -a tools/advisor-figures/preview.sh politik
```

Das Ergebnis ist `tools/advisor-figures/politik/sheet.png`. Einzelne Posen:
`./gradlew :ai-trader-adapter-avatar:figurePreview -Pfigure=avatars/politik.glb -Pout=<ordner>`.
Wer nur in Blender arbeitet, öffnet die `.blend`, exportiert als glTF binär nach
`ai-trader-adapter-avatar/src/main/resources/avatars/<berater>.glb` und ruft danach `figurePreview` auf.

## Was eine Figur erfüllen muss

- Eine glTF-Datei (`.glb`), Maße in Metern, y nach oben, Blick nach +z. Büste: Kopf bis etwa Brustmitte.
  Die Ansicht ist 640 x 800, die Figur steht auf dem unteren Rand, Luft bleibt nur über dem Kopf.
- Kopfdrehung: entweder ein Gelenk `HeadPivot` im Skelett (Haut mit weichem Übergang am Hals, so gebaut)
  oder ein Knoten `HeadPivot`, an dem alle Kopfteile hängen.
- Gesichtsformen (Shape Keys) mit genau diesen Namen: `eyeBlink`, `viseme_AA`, `viseme_EE`, `viseme_OO`,
  `viseme_FV`, `viseme_MBP`, `viseme_UH`, wahlweise `jawOpen`. Jedes Teil, das sich mitbewegen soll (Wimpern,
  Zähne), braucht dieselben Namen. Gewicht 0 bis 1.
- Grenzen der jMonkeyEngine-Ansicht (3.8.1):
  - Gesichtsformen beim Export nicht sparsam speichern (`export_try_sparse_sk=False`), sonst bewegt sich nichts.
  - Höchstens etwa fünf Gesichtsformen wirken gleichzeitig auf der Grafikkarte; die Mundformen wechseln sich ab,
    das reicht.
  - Durchsichtiges nur als harter Ausschnitt (Alpha „MASK“). Weich Durchscheinendes verdeckt, was dahinter liegt;
    deshalb fehlt dem Auge die Glasschicht.
  - Kein Umgebungslicht, keine Schatten, keine Haarsträhnen: drei Richtungslichter und ein Grundlicht. Glanz
    kommt nur von diesen Lichtern.
  - Zweiseitige Flächen sind von innen dunkel.
  - Größe: die Politikberaterin hat etwa 7 MB und 30.000 Punkte; das läuft auch ohne Grafikkarte flüssig.

## Bausteine und Lizenzen

| Baustein | Herkunft | Lizenz |
| --- | --- | --- |
| Grundkörper, Formen (`targets`) | MakeHuman, aus dem Quelltext von MPFB (`makehumancommunity/mpfb2`) | CC0 |
| Augen, Zähne, Wimpern, Haut „middleage caucasian female“ | Paket `makehuman_system_assets_cc0` | CC0 |
| Gesichtseinheiten (Blinzeln, Lächeln) | Paket `faceunits01` | CC0 |
| Mundformen | Paket `visemes02` | CC0 |
| Haarkappe `culturalibre_hair_02` | Paket `hair01_cc0` | CC0 |
| Blazer `toigo_female_suit` | Paket `suits01_cc0` | CC0 |
| Schal, Ohrringe, Rückwand des Mundes, Haarform | hier im Rezept errechnet | wie das Repository |
| Gesichtsfarbe | aus dem eigenen Porträt (`portraits.png`) | eigenes Bild |
| Blender als Python-Modul (`bpy`), MPFB | nur Werkzeug, nichts davon wird ausgeliefert | GPL |

Die Pakete stammen von `files.makehumancommunity.org`. MakeHuman stellt klar, dass damit gebaute Figuren ohne
Auflagen verwendet werden dürfen. Pakete mit Namensnennung (etwa `hair02`, `hair03`) sind bewusst nicht benutzt.

## Stand der drei Figuren (29.12.2026)

Alle drei ausgelieferten Dateien (`avatars/politik.glb`, `handel.glb`, `forschung.glb`) entstehen aus ihrem Rezept
auf demselben Weg, `./preview.sh <name>` baut sie ohne weiteren Schalter (das Rezept nennt mit `STAGE = 'figure'`
seine Bauweise). Die frühere, von Hand in Blender nachgearbeitete Fassung der Politikberaterin steht nur noch in
der Historie.

1. **Formvorlage:** TRELLIS erzeugt aus der Frontalansicht (`reference/<name>/000_frontal.png`) ein starres Modell
   mit Punktfarben, ausgedünnt auf 120.000 Flächen: `reference/<name>/vorlage-frontal-farbe.ply`
   (Einrichtung und Aufruf: `trellis/README.md`, `reference/TOOLCHAIN.md`).
2. **Bewegliches Gesicht:** Der MakeHuman-Kopf wird auf die Haut der Vorlage gelegt (grob, dann mit einer
   nicht starren Anpassung) und trägt Augen, Zähne, Mundraum, Blinzeln und alle Mundformen.
3. **Haar und Kleidung** sind die Vorlage selbst, als starres Teil `Shell`, das mit dem Kopf dreht. Haut der
   Vorlage, die über dem beweglichen Gesicht läge, wird entfernt; die Schnittkanten werden geglättet.
4. **Farbe:** Das Gesicht trägt das Bild der Person (von vorn aufgelegt und eingebacken), die `Shell` ein
   gemaltes Bild aus den Punktfarben der Vorlage; vorn liegt im Haar die Frontalansicht selbst, sonst laufen
   errechnete feine Strähnen vom Wirbel herab.

Was ein Rezept dafür einstellt: `TEMPLATE`, `SHELL_LOOK` (Haarbild, Haarton, `beard`, `flat_goes`, `fringe_stays`,
`cloth_back`, `neck_to`, `skull_top` und weitere, jeweils an der Stelle in `build_figure.py` erklärt),
`TEMPLATE_SKIN`, `TEETH_NARROW`, `TEETH_CUT_BELOW`, `LID_FORWARD`, `shell_extras` (Teile, die die Vorlage nicht
mitbringt, etwa die Brille der Forscherin) und im Hautbild `thin_lines_out` (gemalte Brillenränder weichen).
Zwischenstufen in Grau: `STAGE=head|clay|shell ./preview.sh <name>`.

Gemessen in der Ansicht des Programms ohne Grafikkarte: erstes Bild nach gut einer Sekunde, 8 bis 17 Bilder je
Sekunde, Dateien 6 bis 7 MB.

## Büste und Bildausschnitt

Die Vorlage endet kurz neben dem Kopf und knapp unter dem Kragen. Beim Bau wird sie außerhalb des Kragens auf die
Breite echter Schultern gezogen und nach unten verlängert (`SHELL_LOOK['bust_to']` = halbe Breite und Tiefe unter
dem Kragen, für alle Figuren in denselben Einheiten). Die Haut des Halses läuft hinter Kragen und Hemd weiter
(`chest_to`), damit im Ausschnitt Haut liegt und keine dunkle Kante. Das Programm zeichnet die Figur quadratisch und
so groß wie das Porträt: Schultern und Brust laufen aus dem Bild, der Rand der Büste ist nie zu sehen.

## Ohren

Die Ohren gehören dem beweglichen Kopf. `SHELL_LOOK['ears_clear']` nimmt weg, was von der Vorlage auf, vor oder
unter ihnen steht (ihr eigenes Ohr, Haarsplitter, ein als Klumpen geratener Ohrring) und hält die Schattierung der
Kopfhaut vom Ohr fern, die sonst als dunkle Zacken am Rand liegt. `ears_clear_upto` und `ears_clear_front` lassen
Haar stehen, das über das Ohr fällt, `ears_clear_behind` stellt bei kurzem Haar auch die untere Ohrhälfte hinten
frei, `ear_studs` hängt eigene Ohrringe an die Ohrläppchen. Die Seiten immer mit `figurePreview` in den Ansichten
`round-270`, `turned-left`, `turned`, `round-90` prüfen.

## Haaransatz

Wo das Gesicht der Vorlage aus ihrem Haar geschnitten ist, endet das Haar an einer Schnittkante. Mit
`SHELL_LOOK['hair_thins_out']` (Breite in Augenabständen) läuft es dort Strähne für Strähne verschieden lang aus: das
Bild der Hülle bekommt eine Deckkraft und wird bei der Hälfte hart geschnitten (glTF `MASK`, keine durchscheinenden
Schichten). Das gilt nur an langen Rändern, die auf der Haut liegen (`hair_thins_on_skin`), nicht an abstehenden
Locken, nicht um kleine Löcher und nicht unterhalb der Ohren (`hair_thins_below`). Einzelne Haken, die der Schnitt vor
einem Ohr stehen lässt, nimmt `hair_goes` mit Kästen von Hand weg; `DUMP_SHELL=<datei.npz>` schreibt die Hülle mit
ihren Maßen heraus, um die Kästen zu finden.

## Schläfe, Ohr und Hals

- **Haar an der Schläfe:** Liegt im Porträt Haar flach über Schläfe und oberem Ohr, darf der Schnitt es nicht als
  „liegt auf der Haut“ entfernen, sonst steht dort die rohe Seite des Grundkopfs als Delle und Wulst.
  `SHELL_LOOK['side_hair_stays']` (Grenze für den Farbanteil) lässt es stehen, die Haut wird darunter eingezogen
  (`side_hair_sink`), die Wange bis vor das Ohr folgt der Fläche der Vorlage, `ears_closer` legt die Ohren an.
- **Gefüllte Löcher:** Blenders Füllen schließt kleine Löcher der Hülle. Überspannt es dabei eine große Öffnung
  (Gesicht, Halsausschnitt), entstehen lange schwarze Flächen; neu gefüllte Dreiecke mit langer Kante fallen weg.
- **Hals hinter der Kleidung:** Endet der Hals der Vorlage über einem tiefen Ausschnitt, zeigt sich darunter das
  hohle Innere als schwarzer Spalt. `TEMPLATE_SKIN['neck_down']` lässt die Haut ein Stück weiter hinter die Kleidung
  laufen; Hautstreifen der Vorlage über dem Ausschnitt fallen dann weg.
- **Eingerollter Schalrand:** Zeigt der Rand eines Schals am Hals seine Rückseite, bleibt er von vorn beleuchtet
  schwarz. `SHELL_LOOK['rim_inside_goes']` nimmt diese Flächen weg, wo nichts der Vorlage davor steht.

- **Haut neben dem Kragen:** Unter dem Hals läuft die Haut des Grundkörpers in die Schultern aus und kam neben einem
  eng anliegenden Kragen heraus. Sie wird beim Auseinanderziehen der Schultern nicht mitgezogen;
  `SHELL_LOOK['neck_half_width']` hält sie dort so schmal wie den Hals.
- **Schläfe ohne Strähnenenden:** `hair_thins_not_beside` lässt das Haar seitlich in einer klaren Linie enden
  (einzelne Strähnenenden wirken dort in Fenstergröße wie Stiche); `cheek_side_even` glättet die Haut vor dem Ohr,
  `neck_inside_tone` tönt das Innere der Vorlage neben dem Hals wie Haut im Schatten.

## Bekannte Schwächen

- **Haarform:** Sie ist die der Vorlage, ein geschlossener Körper mit kleinen Löchern, keine einzelnen Strähnen.
  An Schläfe und Ohr sitzt sie dicker als im Bild, das Ohr liegt meist darunter.
- **Politikberaterin:** Der zweite Ohrring fehlt (ein errechneter saß nicht am Ohrläppchen und kam wieder heraus),
  im Profil bleibt am Schal ein dunkler Fleck, Unterlippe im O und Lidrand sind leicht uneben.
- **Marktanalyst:** Der Rücken des Sakkos ist fast schwarz, am Kragen stehen kleine Kerben.
- **Forscherin:** Brille ist errechnet, am Ausschnitt steht ein dunkler Streifen zwischen Hals und Shirt, an der
  Schulter schaut ein kleiner Hautfleck hervor (die Brust schmaler zu schneiden, `bust_half_width`, schneidet auch
  die Wange an), das Haar ist hinten heller als im Bild. Ihre Vorlage braucht die
  Größe aus dem Rezept (`TEMPLATE_SKIN['scale']`): Brille und Pony täuschen die Einpassung, frei eingepasst wurde
  die Vorlage zu klein und das Gesicht ein Viertel zu groß (breit, ohne Kinn).
- **Augen:** ohne Glanzschicht, wirken matt.

## Versucht und verworfen: eigener Haarkörper

Das Haar der Vorlage ist eine dünne Haut mit Löchern und losen Fetzen. Versucht wurde, daraus einen geschlossenen,
glatten Körper zu machen (in Blender aus kleinen Würfeln um diese Haut neu aufgebaut, 0,03 Einheiten, danach
geglättet). Ergebnis: mehr Löcher als vorher und eine knotige Oberfläche, weil eine offene dünne Haut kein Innen
und Außen hat, aus dem sich ein Körper bilden ließe. Frühere Versuche mit einer errechneten Haarkappe und mit
Strähnenkarten waren ebenfalls schwächer als das Haar der Vorlage. 
Ebenfalls versucht: ein eigener TRELLIS-Lauf nur für das Haar der Politikberaterin (`trellis/hairmask.py` schneidet
das Haar aus der Frontalansicht frei, `trellis/one.py` erzeugt daraus das Modell). Das Ergebnis ist geschlossen und
ohne Löcher, aber gröber als das Haar der vollständigen Vorlage: zerknitterte Falten statt Wellen, hinten glatt mit
Strahlen, und TRELLIS denkt sich ein Puppengesicht in die Perücke. Damit ist das Haar der vollständigen Vorlage der
Endstand; besser würde es nur von Hand in Blender.
