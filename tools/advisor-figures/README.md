# Beraterfiguren bauen

Hier entstehen die 3D-Figuren der Berater (`ai-trader-adapter-avatar/src/main/resources/avatars/<berater>.glb`).
Wie das Programm sie zeigt, steht in [docs/architecture/advisor-figure.md](../../docs/architecture/advisor-figure.md).
Im Programm ist das Standporträt voreingestellt; die Figur erscheint nur mit `-Daitrader.advisor.figure=true`.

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

## Stand der Politikberaterin

Die ausgelieferte `politik.glb` ist seit dem 29.12.2026 die zweite Fassung von ChatGPT: auf der hier gebauten
Figur aufgesetzt, Kopfhaar, Haaransatz, lose Strähnen, Schal und Halsabdeckung in Blender neu modelliert, die
Haarstruktur aus dem eigenen Porträt übertragen. `politik/politik.blend` ist diese Fassung,
`politik/README-chatgpt-v2.md` ihre Beschreibung. Gemessen in der Ansicht des Programms (ohne Grafikkarte):
erstes Bild nach 2,1 s, 20 Bilder je Sekunde, etwa 60.000 Punkte, 10 MB; Kopfdrehung, Blinzeln und alle
Mundformen laufen. Die hier aus dem Rezept gebaute Fassung ist der Vorgänger (Historie von
`avatars/politik.glb`); `preview.sh politik` baut sie nur noch mit `FORCE=1`, weil sie die von Hand
fertiggestellte Datei ersetzen würde (Marke `politik/HAND_FINISHED`).

Offen an dieser Fassung: Das Haar sitzt noch wie eine Haube und ist auf einer Seite gestreift, die Lidkante ist
beim Blinzeln gezackt, der Hals ist kurz, hinten am Blazer fehlt Fläche.

## Wie die Politikberaterin aus dem Rezept entsteht (Vorgänger)

1. Form: Mischung aus junger und alter Frau, betonte Wangenknochen, leichtes Lächeln, schmalere Augen; Kopf
   9 % breiter, Schultern schmaler.
2. Gesicht: Das Porträt wird von vorn auf den Kopf gelegt (angepasst an beiden Augen und am Mund) und in das
   Hautbild eingebacken. Die Augen im Porträt werden vorher mit Haut übermalt, Haar wird ausgeschlossen, die
   übrige Haut bekommt den Hautton des Porträts, unter dem Haaransatz dunkelt sie zu den Haarwurzeln ab.
3. Haar: die eng anliegende Kappe, verfeinert, vom Schädel abgehoben und per Formel gewellt; die helle Strähne
   ist ein zweites Material.
4. Schal, Ohrringe: Schläuche entlang errechneter Bahnen (`extras` im Rezept).

## Handel und Forschung

Beide entstehen auf demselben Weg (`handel.py`, `forschung.py`); gemeinsame errechnete Teile (Haarform, Rückwand
des Mundes, Brille) stehen in `extra_parts.py`. Zusätzliche Bausteine, alle CC0: Haut „middleage caucasian
male“, Haar `short01` (Handel) und `short04` (Forschung) aus `makehuman_system_assets_cc0`, Anzug
`toigo_male_suit_3` aus `suits01_cc0`. Die Brille der Forscherin ist errechnet.

Ihre eigenen Schwächen: Der Marktanalyst trägt Hemd und Krawatte statt Pullover, sein Gesicht übernimmt den
Schatten des Porträts auf seiner linken Seite, und das Haar ist glatter als die Locken im Porträt. Bei der
Forscherin ist das Porträt leicht zur Seite gedreht und das Haar fällt in die Stirn; deshalb ist die Stirn nur
getönte Haut, die gemalte Brille des Porträts liegt unter der echten, und Jacke mit Stehkragen fehlt.

## Bekannte Schwächen

- **Haar:** eine geschlossene Fläche, keine Strähnen; die Kante an der Stirn ist hart, die helle Strähne hat
  eine sichtbare Grenze, das Volumen und der Schwung des Porträts fehlen.
- **Stoff:** Schal ohne Stoffbild und mit steifem Faltenwurf; der Blazer ist nur dunkel eingefärbt, das Revers
  des Porträts fehlt.
- **Mund:** Offen zeigt er nur Dunkel. Der Grundkörper hat hinter den Lippen einen eigenen Beutel, der die Zähne
  verdeckt; ihn zu entfernen reißt Löcher ins Kinn, wenn man die Flächen nicht nach Blickrichtung auswählt
  (`MOUTH_OPEN_BACK`).
- **Schatten unter dem Kinn:** Zwischen Kinn und Schal sieht man dunkles Nackenhaar und Hals im Schatten.
- **Gesicht:** Die Farbe stimmt nur von vorn; an Schläfen und Wangen geht sie in die allgemeine Haut über. Die
  Lider tragen verwischte Farbe aus dem Porträt.
- **Augen:** ohne Glanzschicht, wirken matt.
