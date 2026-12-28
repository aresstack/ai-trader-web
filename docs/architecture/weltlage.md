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

### Zeichnung und Bedienung (Stand 2026-12-28)

- Die Kugel wird an die kleinere Seite des Fensters angepasst; was größer ist als das Fenster
  (herangezoomte Kugel, Lichtrand), endet am Fensterrand.
- Namen der Handelsplätze weichen den Tafeln und einander aus (vier Seiten am Marker) oder entfallen.
- Gedreht wird schrittweise in Bildschirmkoordinaten und nur nach einem Druck auf die Kugel selbst.
  So ändert weder eine Größenänderung des Fensters noch das Mausrad bei gedrückter Taste die Lage,
  und ein Zug am Fensterrand dreht die Kugel nicht mit.
- Im Ruhezustand wird die 3D-Szene nicht neu gezeichnet. Der Puls offener Plätze ist ein flacher
  Ring über der Szene (rund 12 Bilder je Sekunde, nur solange das Fenster angezeigt wird); die
  Beschriftung wird einmal je Bild gesetzt, nicht je Mausereignis.
- `GlobeViewTest` prüft das mit echter 3D-Szene, wo OpenGL vorhanden ist (unter Linux Mesa).

## Grenzen

- Handelszeiten sind die regulären Zeiten der Hauptbörse. Halbe Handelstage und einmalige
  Schließungen fehlen.
- Feiertage sind nur für Frankfurt, London, Paris, Zürich und New York hinterlegt. Die übrigen
  Plätze gelten nur am Wochenende als geschlossen; die Anzeige weist darauf hin.
- Die Kugel ist noch nicht mit Kursen, Nachrichten oder der Instrumentauswahl verbunden.
- Bestehende Profile bekommen die Perspektive nicht von selbst; sie wird über das Plus angelegt.
- Lieferketten und Umsatz nach Regionen gibt es frei nur lückenhaft (Geschäftsberichte, SEC).

## Nächste Schritte

1. Fokus in die Auswahl aufnehmen; Marktübersicht, Nachrichten und Branchen folgen dem Land.
2. Erster Kartenmodus mit echten Daten: Leitindex je Land, eingefärbt nach Tagesverlauf.
3. Suche lädt den besten Treffer sofort; leere „Kein Instrument ausgewählt"-Fenster entfallen in
   den Vorlagen.
4. Zeitleiste mit Terminen aus dem Ereigniskalender.
5. Stab: KI-Lagemeldungen an Ländern und Branchen.
