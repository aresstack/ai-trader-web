# Weltlage: die Weltkugel als Mitte des Arbeitsplatzes

Stand: 2026-12-30. Zielbild, erster und zweiter Schritt, dazu das Fenster, wie es heute aussieht („Bedienelemente").
Das Zielbild ist ein Entwurf; umgesetzt ist, was unter „Schritt 1", „Schritt 2" und „Bedienelemente" steht.

## Warum

Der Arbeitsplatz hatte bisher 31 Fenstertypen, jeder nach einer Datenart benannt (Kurse, Nachrichten,
Analysten). Sie teilen sich ein Design, aber keine gemeinsame Bühne: Der Nutzer muss wissen, welches
Fenster seine Frage beantwortet, und öffnet es über „Fenster öffnen". Die Weltlage dreht das um. Es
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
| Oben links: Lage | Zeit, die drei Sitzungen, Sprung dorthin | seit 2026-12-30 am Fensternamen, nicht mehr auf der Kugel |
| Rechts: Fokus | Was zum Ausgewählten bekannt ist, vom Land bis zur Position | Land: Handelsplätze, Leitindex, Termine, Vorgänge, Branchen und Firmen |
| Titelleiste: Kartenmodus | Dieselbe Kugel nach anderen Daten eingefärbt | Vorgänge, Kurse, Termine, Branchen |
| Unten: Zeitleiste | Zeitpunkt wählen, Termine voraus | Schritt 2, ohne Abspielen |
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
- Lage: Zeit und je Sitzung die Zahl offener Plätze; ein Klick fliegt in die Region (heute am Fensternamen).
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

## Schritt 2 (umgesetzt, 2026-12-28)

Unter der Kugel liegt eine Leiste: links der Kartenmodus, daneben die Zeitleiste. Sie ist die eine
Uhr der Bühne. Tag und Nacht, Handelsplätze, Kurse, Meldungen und Termine zeigen denselben Zeitpunkt.

- **Kurse.** Je Land steht ein Leitindex (`lead-indexes.tsv`, 33 Länder). Aufgenommen sind nur
  Indizes, die die Indexübersicht des Brokers führt; wo er den bekannten Index nicht hat, steht ein
  Ersatz mit Hinweis (Großbritannien, Italien, China). Gefärbt wird nach der Veränderung des letzten
  Handelstags bis zum gezeigten Tag gegenüber dem Handelstag davor, grün aufwärts, rot abwärts, ab
  zwei Prozent in voller Farbe. Ein Schluss, der älter als sechs Tage ist, zählt nicht.
- **Meldungen.** Schlagzeilen des Brokers und der Zusatzquellen aus den drei Tagen vor dem gezeigten
  Zeitpunkt, verortet über Namen im Titel, die Quelle und, wo der Broker ISO-Codes mitgibt, dessen
  Länderkennzeichen.
- **Termine.** Wirtschaftsdaten, Notenbanken und Politik aus dem Ereigniskalender für die sieben Tage ab dem gezeigten Tag,
  so benannt und zusammengefasst wie dort (`WorldEvents`): ein Eintrag je Termin, auf Deutsch und in deutscher Zeit. Der
  Länderkasten nennt die wichtigsten zuerst; ein Klick schlägt den Termin im Kalender auf. Ein Termin des Euroraums steht bei
  jedem Mitglied. Unternehmenstermine liegen nicht auf der Kugel, weil der Kalender Unternehmen ohne Land kennt.
- Was auf einem Land steht, gehört zum Kartenmodus: Zahl der Vorgänge, Bewegung des Leitindex, Zahl der Termine.
- Ein Modus ohne Daten lässt sich nicht wählen. Was je Datenart vorliegt und von welchem Tag die Kurse sind,
  steht am Fensternamen; warum ein Modus blass ist, sagt der Tooltip seines Knopfes.
- Die Zeitleiste reicht 30 Tage zurück und 14 Tage voraus; „Jetzt" führt zur laufenden Uhr zurück.
  Für die Zukunft gibt es weder Kurse noch Meldungen, nur Handelszeiten und Termine.
- Die Farben des Kartenmodus leuchten auf der Nachtseite abgeschwächt durch, damit Asien während
  des europäischen Tages lesbar bleibt.

Aufbau: `application.world` hält `LeadIndexes`, `WorldMarkets` (Tagesschlüsse und Bewegung je Land),
den Port `WorldMarketSource`, `WorldEvents` und `WorldNews` mit Zeitfenster. In der Oberfläche liefert
`HistoryWorldMarkets` die Schlüsse aus der gemeinsamen Tageshistorie (`DailyHistory`, Ablage unter
`research/history/index`), sodass die Kugel schon vor der Anmeldung den letzten Stand zeigt; im
Demo-Modus liefert `DemoWorldMarkets` erfundene Verläufe. `WorldPanel` rechnet je Zeitpunkt und
reicht der Kugel Farben und Karteninhalt (`showColours`, `showFacts`).

## Politik-Kalender (2026-12-30)

Zinsentscheide, Wahlen, Gipfel und Fristen für Zölle und Haushalte liefert kein Anbieter kostenlos. Sie stehen deshalb von Hand
gepflegt in `application/world/politics-dates.tsv`, jede Zeile mit dem Satz, worum es geht, den Vorgängen, zu denen sie gehört,
und der Seite, auf der der Tag steht (Stand 30.12.2026, 75 Zeilen für 2027). Der Kopf der Datei erklärt die Spalten.

- **`WorldDates`** liest sie und ist eine Quelle des Ereigniskalenders. So erscheinen die Termine dort, auf der Kugel, im
  Tagesbericht und bei den Beratern, ohne dass jemand davon wissen muss. Wird ein Tag in der Datei geändert, verschwindet der
  alte von selbst.
- **Ohne festen Tag** (`2027-02-01..2027-03-31`) steht etwas nicht im Kalender, denn dort hätte es einen erfundenen Tag. Es
  steht am Vorgang („voraussichtlich im Februar oder März“) und in `world_events` unter „Noch ohne festen Tag“.
- **`CaseDates`** sagt, worauf ein Vorgang zuläuft: aus der Datei, und aus dem Kalender die Zahlen, die `topics.txt` in der
  Zeile `termine` nennt (zur Inflation der nächste Preisbericht). Es fragt keine Quelle und nimmt, was der Kalender schon weiß.
- **Pflegen:** Die Liste reicht bis Dezember 2027 und muss für 2028 erneuert werden. `WorldDatesTest` prüft jede Zeile: lesbar,
  mit Quelle, Vorgänge vorhanden, Land auffindbar.

Im Demo-Modus erfindet `DemoWorldDates` Termine, die mit dem Tag mitwandern.

## Branchen auf der Kugel (2026-12-30)

Der vierte Kartenmodus zeigt, wofür die Länder stehen. Ohne gewählte Branche trägt jedes Land bis zu drei
Branchenzeichen; mit einer (Filter „Branche", oder ein Klick auf einen Balken im Länderkasten) sind die Länder umso
heller, je mehr ihrer großen Firmen zu ihr gehören, und tragen die Bewegung dieser Aktien am letzten Handelstag, wo
Kurse vorliegen. Der Länderkasten nennt die Branchen als Balken, die eigenen Werte und die größten Firmen; ein Klick
auf eine Firma öffnet ihren Chart. Die Auswahl engt auch die Vorgänge ein: Übrig bleiben die, die eine Branche der
Auswahl treffen oder eine Firma daraus nennen.

- **Grundlage** (`application.impact.CountryIndustries`): je Land die Mitglieder seines Index, die die Anwendung ohnehin
  kennt, sonst eine eigene Liste großer Firmen (`world-companies.tsv`, 55 Länder; `company-lists.tsv` sagt, welche).
  Die Branche einer Aktie kommt aus `StockSectors`; `industry-groups.tsv` fasst sie zu 27 Gruppen mit einem Zeichen
  zusammen (`IndustryIcons`). Börsenwerte liegen nicht vor: Eine Firma zählt nach ihrer groben Größe (8, 4, 2 oder 1),
  und so steht es im Tooltip.
- **Wofür ein Land bekannt ist:** Branchen mit deutlich mehr Gewicht als im Durchschnitt der Länder (1,3-fach) und
  mindestens drei Firmen, zwei bei kurzen Listen, oder einer der größten Firmen der Welt.
- **Nichts wird geschätzt:** Ein Land ohne Liste ist dunkelgrau und sagt es. Eine Bewegung steht nur da, wo Tageskurse
  gespeichert sind; der Tag ist der neueste, den mindestens die Hälfte der Firmen mit Kurs hat (`IndustryDay`).
- **Licht:** In diesem Modus gibt es keinen Tag und keine Nacht und keine Handelsplätze (`MapLayer.atlas`): Dieselbe
  Farbe bedeutet überall dasselbe. Licht und Farben wechseln im selben Bild.
- **Aufbau:** Was ein Modus zeigt, sagt eine `MapLayer`: Farbe, Zeichen, Hinweis unter der Maus, Bedeutung der Farben.
  `GlobeSigns` setzt die Zeichen; welche Form Platz hat (alle Zeichen, nur das erste, keines), hängt nur am Zoom, damit
  sich beim Drehen nichts umbaut. `CountryCard` ist der Länderkasten; eine Zeile, die bleibt, behält ihren Knoten.
- **Firmen ohne ISIN** (viele außerhalb Europas und der USA) sucht erst der Klick beim Broker über den Namen.
- **Berater** lesen dasselbe mit `world_industries`, auch ohne offenes Fenster.
- **Demo-Modus:** Die echten Firmen stehen da, weil sie die Länder ausmachen, haben aber keine Kurse und keinen Chart;
  die erfundenen stehen als kleinste daneben.

## Verknüpft mit Marktübersicht und anderen Listen (2026-12-30)

Die Weltkugel nimmt an der zweiten Stufe der Verknüpfung teil ([Arbeitsfläche](workspace-and-commands.md), „Ort und
Branche"): Ein Land, eine Region oder eine Branche gilt für alle Listen mit derselben Kette, gleich wo man sie wählt.

- **Von der Kugel aus:** Ein Klick auf ein Land zeigt sofort dessen Vorgänge und engt die Marktübersicht darauf ein. Ein
  Klick ins Meer hebt es auf, hier wie dort.
- **Zur Kugel hin:** Eine Region, ein Land oder ein Index der Marktübersicht dreht die Kugel dorthin. Ein Index steht
  für das Land, dessen Leitindex er ist, sonst für die Länder seiner Mitglieder; im Titel bleibt der Name, den man
  gewählt hat. Eine Branche schaltet die Karte auf „Branchen".
- **Zu einer einzelnen Aktie** zeigt das Fenster die ganze Welt, ohne den anderen Listen ihre Wahl zu nehmen: Ihr Schild
  im Titel ist dann grau und sagt es.
- **Aufbau:** `WorldScope` (Kern) übersetzt zwischen den Orten und Branchen der Kugel und `MarketScope`; `LinkedScope`
  (Oberfläche) sagt den anderen, was neu ist, und hört, was sie wählen. Während eine eigene Wahl unterwegs ist, zählt
  nichts, was von außen kommt: Es könnte noch die Wahl davor sein. Ort und Branche merkt sich die Arbeitsfläche, nicht
  mehr das Fenster.
- **Die Liste der betroffenen Werte** verhält sich wie jede Liste (`ListPick`): Ein Klick zeigt rechts die Begründung,
  ein Doppelklick gibt den Wert an die verknüpften Fenster.

## Von einer Aktie aus (2026-12-30)

Der Weg zurück: Welche Weltlage betrifft diesen Wert? Drei Stellen führen dorthin, alle zeigen dasselbe.

- **Aktienüberblick:** Die Karte „Weltlage“ sagt fett, wohin die laufenden Vorgänge die Firma ziehen („Eher Gegenwind: 2 von 4
  Vorgängen schaden ihr“), nennt bis zu vier davon und darunter, wo die Firma verkauft und einkauft. Ein Klick auf einen
  Vorgang schlägt ihn hier auf.
- **Rechtsklick auf einen Wert** in jedem Fenster: „Weltlage zur Aktie“ (`WorldOfShare`). Bei einem Schein gilt die Aktie dahinter.
- **Filter „Betrifft“** in der Weltlage: ein einzelner Wert oder „Wert im Fokus“.

Geht es um eine Aktie, zieht die Kugel Bögen von ihrem Sitz in die Länder ihres Geschäfts (`GlobeArcs`): durchgezogen, wohin
sie verkauft, gestrichelt, woher sie einkauft, je breiter, desto größer der Anteil. Am Ende steht Land und Anteil. Ohne eine
gewählte Aktie erscheint kein Bogen.

- **Verkauf und Einkauf im selben Land** liegen nicht aufeinander: Der eine Bogen weicht nach Norden aus, der andere nach Süden.
- **Der Blick** richtet sich so ein, dass möglichst alle Länder der Firma zugleich zu sehen sind (`GlobeGeometry.overlook`). Liegen
  zwei zu weit auseinander, fällt das kleinste weg, nicht der Sitz. Gedreht wird nur, wenn eine andere Aktie gefragt ist.
- **Auf einer kleinen Kugel** gehen die Namen der Firma und ihrer Länder vor, die Handelsplätze stehen dann ohne Namen.
- **Aufbau:** `WorldAround` (Kern, `application.briefing`) ist, was der Aktienüberblick über die Welt weiß; `AroundCompany`
  (`application.impact`) füllt es aus derselben Kette, die das Fenster zeigt. `WorldDesk.Question` trägt Firma und Vorgang zum
  Fenster, auch wenn es erst aufgeht.

Woher die Anteile kommen, steht in [Wirkungskette](wirkungskette.md#umsatz-und-einkauf-nach-land).

## Ruhe beim Bedienen

Die Steuerung geht vor. Was die Kugel dafür einhält:

- Die Karte (4096 Pixel breit) wird nur gemalt, wenn sich die Farbe eines Landes oder die Auswahl
  ändert, und immer nur eine zur Zeit. Mehrere Änderungen eines Augenblicks ergeben ein Bild. Fertig
  wird sie auf dem Arbeitsthread; die Oberfläche legt sie nur noch auf. Solange die Maustaste die Kugel
  hält, wartet eine fertige Karte bis zum Loslassen.
- Beim ersten Lesen kommen die Leitindizes einzeln an. Die Kugel wird dabei höchstens alle anderthalb
  Sekunden nachgeführt, nicht je Index.
- Namen, Ringe und Zahlen werden zu Beginn jedes Bildes für genau die Drehung gesetzt, mit der die
  Kugel in diesem Bild gezeichnet wird (`placeOverlay`), ohne Layoutanforderung an das Fenster.
- Die Karte eines Landes und die Zahlen auf der Kugel vergleichen den neuen Stand mit dem gezeigten: Gleiches bleibt unberührt, ein geänderter Text ändert nur sein Feld, und nur bei
  anderen Zeilen werden diese fertig gebaut und in einem Schritt getauscht.
- Steht die Zeitleiste nicht auf jetzt, steht der gezeigte Zeitpunkt unten links auf der Kugel, weiß
  mit dunkler Kontur und für die Maus durchlässig. Auf jetzt steht dort nichts.

### Die Kugel ordnet sich selbst an

Eine Layoutanforderung wandert durch alle Flächen bis zum Fenster und kann unterwegs verloren gehen.
Die Folgen waren: ein gerade sichtbar gemachtes Länderfenster ohne Größe, ein Ortsname ohne Text, ein
Kasten in der Größe des vorigen Textes, eine Beschriftung der vorigen Ansicht. Deshalb verlangt jede
Layoutanforderung an die Kugel auch das nächste Bild (`requestLayout` → `nextFrame`), und dieses Bild
wendet zu Beginn Stil und Layout auf den eigenen Inhalt an (`arrange`). Namen, Zahlen und der Hinweis
unter der Maus sind keine verwalteten Kinder und werden dort einzeln angeordnet. `GlobeViewTest` stellt es
mit einem Fenster nach, das Anforderungen verwirft.

Die Regel von JavaFX dahinter: Eine Fläche gibt eine Anforderung nicht nach oben weiter, solange die Fläche
über ihr selbst gerade anordnet. Hat diese den Teil schon erledigt, wartet er auf einen Durchgang, der nicht
kommt, und jede Anforderung eines frei platzierten Knotens darunter endet an ihm. Im Demo-Betrieb ließ sich
an der Kugel und den Flächen über ihr kein solcher Zustand finden; gefunden wurden wartende Teile in anderen
Fenstern (eine Knopfreihe in der Titelleiste des Charts, Tabellen, ein Suchfeld). `LayoutWatch` sucht deshalb
alle paar Sekunden in den offenen Fenstern nach einem sichtbaren Teil, der wartet, während die Fläche über ihm
nichts davon weiß, und schreibt ihn einmal mit seinem Ort ins Diagnoseprotokoll („Layout request lost: …").

Das Länderfenster steht mit dem Klick da und sagt, was noch gelesen wird („Kurs wird geladen …",
„Meldungen werden geladen …"). Vor einer solchen Zeile dreht sich ein kleines Ladezeichen (jede Zeile
des Länderfensters, die auf „geladen …" endet); es verschwindet mit dem Text und steht still, wenn die Zeile
nicht mehr im Fenster ist. „kein Kurs" steht erst da, wenn das Lesen beendet ist, bei einem Fehler
mit dessen Grund.

## Bedienelemente

- Kartenmodus: je Modus ein quadratischer Knopf in der Mitte der Titelleiste (`headerCentre`), in
  Graustufen wie die Taskleiste; genau einer ist gedrückt, ein Modus ohne Daten ist blass und nicht
  wählbar, sein Tooltip nennt den Grund, und solange die Daten unterwegs sind, dreht sich ein Ring um ihn.
  Der Name steht im Tooltip. Dieselbe Wahl steht im Fenstermenü.
- Fenstername: Ruht die Maus auf „Weltlage", klappt darunter auf, was man nur ab und zu wissen will: Uhrzeit, offene
  Börsen je Region (ein Klick dreht dorthin) und je Datenart eine Zeile mit dem Zeichen ihres Kartenmodus
  (`WorkspacePanel.titleCard`, `WorldStatus`). Auf der Kugel steht davon nichts.
- Schlagzeilen: Über den Filtern läuft ein Band wie im Fernsehen (`NewsTicker`): je laufendem Vorgang die neueste
  Meldung, der meistgemeldete zuerst, danach Meldungen ohne Vorgang; Filter und gewähltes Land gelten auch hier. Die
  Maus hält es an, ein Klick öffnet den Vorgang mit dieser Meldung und dreht die Kugel dorthin. Es verschiebt nur
  einen fertig gesetzten Streifen und steht, solange das Fenster verdeckt oder minimiert ist. Abschaltbar im
  Fenstermenü; in sehr niedrigen Fenstern entfällt es.
- Karte eines Landes: Der Pfeil rechts neben dem Namen klappt sie bis auf den Namen zu. So bleibt sie für jedes
  weitere Land und nach einem Neustart, bis der Nutzer sie wieder öffnet; ruht die Maus darauf, steht sie für diese
  Zeit ganz da (`HoverIntent`).
- Kugel allein: Der Knopf links in der Filterzeile gibt der Kugel das ganze Fenster und holt die Vorgänge zurück. Die
  Karte eines Landes nennt dann seine laufenden Vorgänge; ein Klick darauf öffnet die Seite neben oder unter der Kugel.
- Hat ein Land keinen Kurs, nennt seine Karte den Grund für genau diesen Index. `HistoryWorldMarkets` fragt den Broker
  nach einem solchen Index immer seltener (4 Minuten bis 2 Stunden) und schreibt ihn einmal mit Grund ins Protokoll.
- Legende unten rechts und Zeitpunkt unten links stehen auf der Kugel, auf derselben Zeile mit
  gleichem Randabstand. Die Legende ist nur der Farbbalken; was die Farben in der gezeigten Ansicht
  bedeuten, sagt sein Tooltip. Ziehen und Mausrad über dem Balken bewegen die Kugel trotzdem. Reicht
  die Breite nicht für beide, rückt die Legende eine Zeile höher.
- Die Leiste unter der Kugel hält nur die Zeitleiste mit ihren Pfeilen und „Jetzt".

## Weltlage für die Berater (2026-12-29)

Die Berater erreichen die Daten der Weltlage ohne das Fenster. `WorldSituation` (Kern,
`application.world`) liest dasselbe wie die Kugel: die Meldungen aus dem Bestand des Fensters „Nachrichten“
(`WorldHeadlines`, siehe [Ein Bestand für alle Nachrichten](nachrichten-bestand.md)), den Ereigniskalender und die
Kurshistorie der Leitindizes. Eine Frage lädt keine Meldungen nach. Eine Quelle, die ausfällt, lässt den letzten Stand
stehen und wird mit ihrem Grund genannt.

| Werkzeug | liefert |
|---|---|
| `world_overview` | offene Handelsplätze, stärkste und schwächste Leitindizes, Länder mit den meisten Meldungen, Wirtschaftstermine der nächsten 7 Tage |
| `world_news` | geladene Meldungen nach `place`, `topic`, `from`, `to`: kurzer Name für `data_article`, Zeit, Verlag und Quelle, Überschrift, Länder, Link; weiter zurück aus den gespeicherten 90 Tagen |
| `world_events` | Wirtschaftstermine nach `place`, `topic`, `from`, `to`: Zeit am Ort des Nutzers, Land, Werte, Status, Quelle |
| `world_markets` | Leitindex je Land: letzter Kurs, Veränderung, Tag des Kurses, was fehlt |

`place` ist ein Land (deutscher Name oder ISO-Code), ein Teil der Welt (Asien-Pazifik, Südostasien,
Nahost, Euroraum, EU …), ein Seeweg (Straße von Hormus, Suezkanal …, gemeint sind die Länder daran) oder
leer für die Welt; `WorldCountries` löst das auf (`countries.tsv`, `areas.tsv`, dazu die Namen aus
`places.tsv`). Bündnisse, deren Mitglieder wechseln (OPEC, BRICS), stehen bewusst nicht darin: Ein Berater
nennt ihre Länder. Eine leere Antwort sagt, was durchsucht wurde. Überschriften gelten als Inhalt fremder
Quellen, nicht als Anweisung; die Antwort und der Auftrag der Berater sagen das.

Fenster und Werkzeuge lesen dieselbe `WorldSituation`.

### Berater bedienen die Kugel (2026-12-30)

`world_show` (Desktop, `GlobeTools`) tut, was der Nutzer mit der Maus tut, und sagt danach in Worten, was zu sehen
ist, samt der ganzen Karte des Landes. Das Fenster öffnet sich dabei von selbst.

| Angabe | Wirkung |
|---|---|
| `place` | dreht zu einem Land (jedes der Welt), einem Teil der Welt, einem Seeweg oder mehreren Ländern zusammen und hebt sie hervor |
| `choose` | klickt den Ort an: Die Vorgänge daneben sind dann auf ihn eingegrenzt; `Welt` nimmt das zurück |
| `zoom` | nah, ganz, näher, weiter |
| `map` | Vorgänge, Kurse, Termine, Branchen |
| `industry` | färbt, wo eine Branche zu Hause ist; `alle` nimmt die Auswahl zurück |
| `event` | wählt einen laufenden Vorgang, nach Kennung oder in Worten |
| `share` | zieht die Bögen einer Aktie und stellt die Vorgänge daneben, die sie treffen; `alle` nimmt das zurück |

- **Hervorheben ist kein Klick.** Ein Land bekommt seine Karte, mehrere Länder bekommen einen hellen Rand, und die
  übrige Welt tritt zurück; ein Seeweg bekommt Ring und Namen (`GlobePins`). Die Vorgänge bleiben, wie der Nutzer sie
  eingegrenzt hat. Der nächste Klick des Nutzers nimmt das Gezeigte weg.
- **Auch bei Nacht zu sehen:** Gewählte und hervorgehobene Länder leuchten auf der Nachtseite (`WorldTexture.glow`).
- **Abstand:** Ein einzelnes Land erscheint ganz und mit seiner Umgebung, eine Region so groß, wie sie hineinpasst.
- **Namen:** `GlobePlaces` findet jedes gezeichnete Land zuerst nach seinem genauen Namen, dann über `WorldCountries`,
  zuletzt über einen eindeutigen Anfang. Kennt es von mehreren Orten einen nicht, sagt es das, statt die Hälfte zu zeigen.
- Die allgemeinen Werkzeuge (`view_set`, `view_point`) kennen dieselben Länder, Regionen und Seewege und die Filter
  unter ihren kurzen Namen: Thema, Region oder Land, Branche, Betrifft, Karte.


## Grenzen

- Handelszeiten sind die regulären Zeiten der Hauptbörse. Halbe Handelstage und einmalige
  Schließungen fehlen.
- Feiertage sind nur für Frankfurt, London, Paris, Zürich und New York hinterlegt. Die übrigen
  Plätze gelten nur am Wochenende als geschlossen; die Anzeige weist darauf hin.
- Live nicht geprüft: ob der Broker jeden Leitindex über die ISIN findet und Tageskerzen liefert, ob
  der laufende Tag darin steht und in welcher Form er Länderkennzeichen an Nachrichten gibt.
- Ohne Leitindex beim Broker und damit ungefärbt: unter anderem Schweden, Dänemark, Singapur,
  Südafrika, Mexiko, Taiwan.
- Bestehende Profile bekommen die Perspektive nicht von selbst; sie wird über das Plus angelegt.
- Umsatz und Einkauf nach Ländern gibt es frei nur lückenhaft; hinterlegt ist, was in einem Bericht nachzulesen war.

## Nächste Schritte

1. Auch der Screener folgt dem Land (`PanelKind.narrowedBy()`), so wie Nachrichten und Ereigniskalender.
2. Fokus des Landes an die Meldungen weitergeben (Klick auf die Zahl öffnet die Meldungen des Landes).
3. Suche lädt den besten Treffer sofort; leere „Kein Instrument ausgewählt"-Fenster entfallen in
   den Vorlagen.
4. Zeitleiste abspielen; Kartenmodus „Eigene Positionen nach Land".
5. Stab: KI-Lagemeldungen an Ländern und Branchen. Auf der Kugel zeigen können die Berater, was sie erklären, schon heute.
