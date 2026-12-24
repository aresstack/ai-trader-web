# Weltlage: die Weltkugel als Mitte des Arbeitsplatzes

Stand: 2026-12-24. Zielbild und erster Schritt. Das Zielbild ist ein Entwurf; umgesetzt ist nur, was
unter „Schritt 1" steht.

## Warum

Der Arbeitsplatz hatte bisher 31 Fenstertypen, jeder nach einer Datenart benannt (Kurse, Nachrichten,
Analysten). Sie teilen sich ein Design, aber keine gemeinsame Bühne: Der Nutzer muss wissen, welches
Fenster seine Frage beantwortet, und öffnet es über „Panel öffnen". Die Weltlage dreht das um. Es
gibt eine Bühne, die Welt, und alles andere zeigt etwas über das, was dort gerade ausgewählt ist.

## Grundsätze

1. **Ein Bild je Ding.** Jedes Objekt (Region, Land, Branche, Unternehmen, Position) hat genau eine
   Bildform, die überall wiederkehrt. Zahlen und Text kommen erst beim Hineingehen. Vorbild ist die
   Multi-Timeframe-Ansicht, die den Charakter einer Aktie auf einen Blick zeigt.
2. **Ein Klick für den Gedanken.** Was man ständig braucht, liegt einen Klick entfernt, was man
   gelegentlich umstellt, zwei. Tiefer wird nichts vergraben; im Zweifel fällt eine Einstellung weg.
3. **Ansehen fragt nicht nach.** Eine Suche lädt sofort den wahrscheinlichsten Treffer; korrigiert
   wird danach. Nachgefragt wird nur, wo Geld bewegt wird.
4. **Grob wählt der Mensch, fein schlägt die KI vor.** Der Nutzer gibt die Richtung vor, die KI
   legt zwei oder drei ausgearbeitete Varianten daneben, der Nutzer wählt.
5. **Eine Uhr.** Alles auf der Bühne hängt an einem Zeitpunkt. Heute ist das „jetzt"; später
   derselbe Regler für Rückblick und Wiederholungslauf.

## Anordnung um die Weltkugel

```
┌──────────────────────────────────────────────────────────────────────┐
│ Lage            ·            Suche (Strg+K)            ·  Kartenmodus  │
│ Zeit, Sitzungen                                          Handelszeiten │
│ Asien / Europa / Amerika                                 Kurse         │
│                                                          Nachrichten   │
│                        ╭─────────────╮                   Termine       │
│  Stab (KI)            │             │                   Eigene Lage    │
│  Lagemeldungen        │  Weltkugel  │                                 │
│  an der Stelle,       │             │        Fokus                    │
│  die sie betreffen     ╰─────────────╯        das Ausgewählte:         │
│                                               Land → Branche →         │
│                                               Unternehmen → Position   │
│ ◀◀  ▶  ▶▶   Zeitleiste: gestern … jetzt … nächste Termine              │
└──────────────────────────────────────────────────────────────────────┘
```

| Zone | Aufgabe | Stand |
|---|---|---|
| Mitte | Weltkugel: drehen, zoomen, auswählen | Schritt 1 |
| Oben links: Lage | Zeit, die drei Sitzungen, Sprung dorthin | Schritt 1 |
| Rechts: Fokus | Was zum Ausgewählten bekannt ist, vom Land bis zur Position | Schritt 1 nur Land und Handelsplätze |
| Oben rechts: Kartenmodus | Dieselbe Kugel nach anderen Daten eingefärbt | offen |
| Unten: Zeitleiste | Pause, Vor- und Zurückspulen, Termine voraus | offen |
| Links: Stab | KI-Meldungen, verortet auf der Kugel | offen |

Die bestehenden Seitenleisten (Watchlist, Nachrichten, Depot, Order) bleiben, wo sie sind. Die
Kugel belegt die Mitte, in der sonst die Chartfenster liegen.

## Zoomstufen

Welt → Region → Land → Branche → Unternehmen → Kurs → Position. Jede Stufe ist eine Auswahl, keine
neue Ansicht: Der Fokus rechts und die angedockten Fenster folgen. Ab „Unternehmen" übernimmt der
flache Chart, weil sich Werte in 3D schlechter ablesen lassen; die Kugel dient der Orientierung.

Dafür muss die Auswahl mehr tragen als heute. `Selection` kennt Instrument und Handelsplatz; künftig
kommt ein Fokus davor (Region, Land, Branche), dem Fenster wie Nachrichten, Screener, Branchen und
Marktkarte folgen können. Das ist die eigentliche Verbindung der Fenster untereinander und der
nächste Architekturschritt.

## Kartenmodi

Ein Kartenmodus ist eine Funktion „Land → Farbe" (später auch Marker und Linien). `WorldTexture`
nimmt sie bereits entgegen. Geplante Modi: Kursentwicklung der Leitindizes, Nachrichtenhäufung,
anstehende Termine, eigene Positionen nach Land. Eigene Modi sollen sich später als Python-Skript
(GraalPy) schreiben lassen; damit ist jeder Handelsstil ein Modus und keiner fest eingebaut.

## Schritt 1 (umgesetzt)

- Neuer Fenstertyp `WORLD` „Weltlage" und Perspektive „Weltlage" (über das Plus bei den
  Perspektiven), in der die Kugel die Mitte füllt.
- Kugel aus Ländergrenzen (Natural Earth 1:50m, gemeinfrei) im Stil einer Lagekarte, mit Maus
  drehbar und zoombar. Ohne 3D-Unterstützung erscheint dieselbe Karte flach.
- Tag und Nacht nach dem tatsächlichen Sonnenstand; die Grenze wandert mit der Uhr.
- 15 Handelsplätze mit Zustand (offen, Mittagspause, geschlossen) nach Ortszeit, offene pulsieren.
- Lage oben links: Zeit und je Sitzung die Zahl offener Plätze; ein Klick fliegt in die Region.
- Klick auf ein Land hebt es hervor und zeigt rechts seine Handelsplätze mit nächstem Wechsel.

Aufbau: `domain.world` (Ort, Sonnenstand, Handelsplatz mit Sitzung) und
`application.world.MarketCentres` im Kern; `demo.ui.fx.world` in der Oberfläche. Geometrie, Karte
und Texte sind dort ohne JavaFX-Toolkit testbar, `GlobeView` ist die einzige JavaFX-Klasse.

## Grenzen

- Handelszeiten sind die regulären Zeiten der Hauptbörse. Halbe Handelstage und einmalige
  Schließungen fehlen.
- Feiertage sind nur für Frankfurt, London, Paris, Zürich und New York hinterlegt. Die übrigen
  Plätze gelten nur am Wochenende als geschlossen; die Anzeige weist darauf hin.
- Die Kugel ist noch nicht mit Kursen oder der Instrumentauswahl verbunden. Meldungen und
  Branchen liegen als Schichten darauf (siehe unten).
- Bestehende Profile bekommen die Perspektive nicht von selbst; sie wird über das Plus angelegt.
- Lieferketten und Umsatz nach Regionen gibt es frei nur lückenhaft (Geschäftsberichte, SEC).

## Schichten: Meldungen und Branchen (umgesetzt)

Die Länder tragen wahlweise eine von mehreren Schichten; die Auswahl steht im Lagefeld oben links.

- **Meldungen:** Ein Land leuchtet, je mehr über es berichtet wird; die Karte des gewählten Landes
  listet seine neuesten Meldungen. Quelle sind die zusätzlichen Nachrichtenquellen, verortet über
  `places.tsv`.
- **Branchen:** Jedes Land in der Farbe seiner stärksten Branche, mit Legende.
- **Eine Branche allein:** Je mehr Unternehmen ein Land in der Branche hat, desto kräftiger ihre
  Farbe. So sieht man, wo eine Branche in der Welt sitzt.

Die Branchen-Schichten stammen aus dem, was das Programm schon hat: den Unternehmen der gesammelten
Indizes (`WorldSectors` aus `MarketMap`). Gezählt werden Unternehmen, nicht ihre Größe; das Land ist
das der ISIN, die Branche die der Branchenindizes. Ein Land mit wenigen gelisteten Unternehmen
wirkt dadurch schwächer, als es ist, und eine Holding zählt dort, wo sie gelistet ist.

## Das größere Bild: Schichten, Ressourcen, Warenströme

Festgehalten nach den Worten des Nutzers (24.12.2026); noch nicht gebaut, soweit nicht oben genannt.

Die Welt ist nicht nur in Länder geteilt, sondern auch in Branchen, die wie Schichten übereinander
liegen. Jede Branche hat ihre Farbe und handelt in ihrer eigenen Schicht, greift aber in andere,
weil sie Zulieferer braucht. Branchen hängen an Ressourcen: Landwirtschaft an Saatgut, Dünger und
Pflanzenschutz, also an Chemie und an Phosphat; Elektromotoren an seltenen Erden; Reifen an
Kautschuk und damit an Erdöl; fast alles an Energie. Aktiengesellschaften stehen meist am Ende
dieser Ketten und verarbeiten Erzeugnisse, nicht Rohstoffe.

Daraus folgen vier Bausteine, in dieser Reihenfolge:

1. **Ressourcenleiste** wie in einem Strategiespiel, oben über der Kugel. Anders als im Spiel
   besitzt man die Ressourcen nicht; die Leiste zeigt ihre Preise und deren Veränderung. Energie
   zuerst, dann Metalle, Dünger, Agrar.
2. **Abhängigkeiten** Branche → Ressource und Branche → Branche als eigene, von Hand gepflegte
   Tabelle (wie `places.tsv`), klar als Annahme gekennzeichnet. Ein Klick auf eine Ressource
   färbt die Branchen und Länder, die an ihr hängen.
3. **Warenströme** zwischen Ländern als Bögen auf der Kugel: was in welcher Menge wohin geht.
4. **Bewegung**: Schiffe und Frachtflugzeuge als lebendige Schicht.

### Datenquellen, geprüft am 24.12.2026

| Baustein | Quelle | Stand der Prüfung |
|---|---|---|
| Ressourcenpreise | Weltbank „Pink Sheet“ | Monatlich als XLS, ohne Schlüssel; Energie, Nahrung, Rohstoffe, Dünger, Metalle, Edelmetalle. Lizenz laut Verweis CC BY. Für eine Leiste mit Monatswerten brauchbar, nicht für Tageskurse. |
| Ressourcenpreise, täglich | Kurse des Brokers | Nicht geprüft: ob comdirect Rohstoffe als Instrumente mit Kursen liefert, lässt sich nur verbunden feststellen. |
| Warenströme | UN Comtrade | Nicht geprüft. Nach bisheriger Kenntnis braucht die Schnittstelle einen kostenlosen Schlüssel aus einem Konto; das Konto anzulegen ist Sache des Nutzers. |
| Schiffe | AISHub | Nur für Betreiber eines eigenen AIS-Empfängers: Der Schlüssel setzt eine eigene Station mit mindestens 10 Schiffen in Reichweite und 90 % Betriebszeit voraus. Ohne Empfänger nicht nutzbar. |
| Schiffe | aisstream.io | Stellt den Dienst am 31.12.2026 ein und vergibt keine Schlüssel mehr. Scheidet aus. |
| Schiffe | MarineTraffic | Kostenpflichtig; nicht weiter geprüft. |
| Flugzeuge | OpenSky Network | Ohne Konto nutzbar: 400 Einheiten am Tag, eine weltweite Abfrage kostet 4, also rund 100 Abfragen täglich, Auflösung 10 Sekunden. Mit Konto 4000 Einheiten täglich, Anmeldung über OAuth2. Was eine Maschine geladen hat, steht nicht in den Daten. |
| Häfen, Terminals | Overpass (OpenStreetMap) | Nicht geprüft. |

Folgerung: Die Ressourcenleiste lässt sich mit den Monatswerten der Weltbank ohne jedes Konto
bauen. Frachtflüge gehen ohne Konto in kleinem Umfang. Für lebendige Schiffe gibt es derzeit
keinen freien Weg ohne eigenen Empfänger; die Entscheidung zwischen eigenem Empfänger, bezahltem
Dienst oder Verzicht liegt beim Nutzer.

## Nächste Schritte

1. Fokus in die Auswahl aufnehmen; Marktübersicht, Nachrichten und Branchen folgen dem Land.
2. Ressourcenleiste mit den Monatswerten der Weltbank; danach die Tabelle der Abhängigkeiten.
3. Kartenmodus Leitindex je Land, eingefärbt nach Tagesverlauf (braucht die Verbindung zum Broker).
4. Suche lädt den besten Treffer sofort; leere „Kein Instrument ausgewählt"-Fenster entfallen in
   den Vorlagen.
5. Zeitleiste mit Terminen aus dem Ereigniskalender.
6. Stab: Die Berater bekommen Werkzeuge für Kurse, Meldungen und die Kugel (siehe `berater.md`).
