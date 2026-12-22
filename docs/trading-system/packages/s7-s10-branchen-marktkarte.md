# S7 und S10: Branchenvergleich und Marktkarte

Stand: 2026-12-22. Einstiegspunkt `demo.ui.fx.research.sectors.SectorsFeature.install`.

## Was es gibt

- **Branchen** (Fenster `SECTORS`, Reiter der Marktübersicht): Sektoren oder Branchen mit Rendite,
  Abstand zum Index, Anteil fallender Titel (Zähler, Nenner), Median und Abdeckung. Darunter alle
  verfügbaren Mitglieder der gewählten Gruppe mit Abstand zur Gruppe in Prozentpunkten,
  Screener-Treffer markiert, nächster Termin. Voreingestellte Reihenfolge der Mitglieder: größter
  Rückstand zuerst; die Spalte „Fallend“ sortiert nach Anteil fallender Titel.
- **Marktkarte** (Fenster `MARKET_MAP`, Reiter der Marktübersicht): eigene Treemap
  Sektor → Branche → Aktie. Fläche = Marktkapitalisierung in einer Währung, Farbe = Rendite auf
  einer um null symmetrischen Skala (3, 6, 10 % je Zeitraum), zweite Palette Orange/Blau,
  Tabellenansicht mit derselben Auswahl. Fehlende Rendite grau schraffiert, fehlende
  Marktkapitalisierung als Liste unter der Karte, Aktiengattungen eines Unternehmens auf einer
  Kachel. Klick auf die Kopfzeile einer Gruppe zoomt, Klick auf eine Aktie wählt sie, „Zurück“
  oder Rechtsklick zoomt stufenweise heraus; der Ausschnitt bleibt beim Wechsel erhalten.
- **Detailbereich** in beiden Fenstern: Aktie neben Branche, Sektor und Index, Herkunft und
  Umfang der Vergleichsrendite, Marktbreite, Median der übrigen Mitglieder, Hinweis auf zu
  prüfende Meldungen, nächstes Ereignis, Sprung zu Chart, Nachrichten und Unternehmen.
- **Aktienüberblick**: Abschnitt „Branchenumfeld“ (Reihenfolge 300) für das gewählte Instrument.
- Universum, Zeitraum, Gruppe und Aktie liegen im gemeinsamen `ResearchFocus`.

## Module

| Modul | Paket | Inhalt |
|---|---|---|
| core | `domain/research/sectors` | `SectorBoard`, `SectorGroup`, `SectorStock`, `PeriodReturn`, `ReturnPeriod`, `ReturnBasis`, `GroupLevel` |
| core | `application/research/sectors` | Port `SectorBoardPort`, `SectorBoards` (letzter gültiger Stand), `MarketFocus`, `MarketUniverse`, `ScreenerHits`, `UpcomingEvents`, `SectorTable` (Tabellenimport) |
| analysis | `analysis/research/sectors` | `RelativePerformance`, `Breadth`, `GroupReference`, `SectorComparison`, `SectorText` |
| analysis | `analysis/research/sectors/map` | `Treemap`, `HeatMap`, `HeatMapLayout`, `ColorScale` |
| adapter-demo | `adapter/demo/research/sectors` | `DemoSectorBoard` (frei erfundenes Beispieluniversum) |
| desktop | `demo/ui/fx/research/sectors` | `SectorsFeature`, `BoardPanel`, `SectorCompareView`, `HeatMapView`, `StockDetailPane`, `SectorBriefingSection`, `TableImportDialog`, `MarketDesk`, `MarketModel`, `JsonSectorBoardStore` |

## Dienste

Bereitgestellt: `SectorBoards`, `MarketModel`.

Bei Bedarf nachgeschlagen, leere Antwort ist erlaubt:

| Dienst | Wozu | Liefert |
|---|---|---|
| `SectorBoardPort` | automatische Quelle für Sektoren, Branchen und Aktien eines Universums | `IndexSectorSource` aus den comdirect-Indexdaten (siehe Nachtrag unten), `DemoSectorBoard` für das Beispieluniversum; ein Finviz-Adapter (`adapter/finviz/groups`) ist weiter offen |
| `ScreenerHits` | Symbole der aktuellen Screener-Treffer zum Markieren | S6 |
| `EventCalendar` | nächster Berichtstermin je Symbol | S8 |

## Datenpfade

| Pfad | Stand |
|---|---|
| Beispieluniversum „Demo-Universum“ | nur Fixture, in der Oberfläche als frei erfunden gekennzeichnet |
| Tabellenimport (eingefügter Text oder CSV-Datei, je Universum gespeichert unter `research/sectors/sector-imports.json`) | umgesetzt, mit synthetischen Tabellen getestet; mit einer echten Finviz-Tabelle unverifiziert |
| Automatischer Abruf Finviz Groups und Screener-Zeilen | fehlt; der Zugriff im Free-Tarif ist aus der Build-Umgebung nicht prüfbar (finviz.com nicht erreichbar) |
| Zuordnung Finviz-Ticker → comdirect-Instrument | über ISIN, sonst Namenssuche mit genau einem Treffer; live unverifiziert |

Zugriffsart je Modul: S7 und S10 füllen sich für die comdirect-Indizes **automatisch** aus den
vorhandenen Indexdaten (siehe Nachtrag unten); für Finviz-Universen bleibt es beim
**Tabellenimport**, ein automatischer Finviz-Abruf ist offen. Kein
externer Link als Ersatz, keine Screenshots, kein eingebettetes Finviz-Login.

## Regeln der Rechnung

- Relative Performance = Rendite minus Vergleichsrendite in Prozentpunkten, nur bei gleicher
  Sitzung, gleichem Zeitfenster, gleicher Renditebasis und gleicher Währung. Sonst steht die
  Ursache da.
- Gruppenrendite: geliefertes Aggregat mit dem Umfang, den die Quelle nennt; ohne Aggregat
  kapitalgewichtet aus den Mitgliedern des Universums berechnet und so bezeichnet.
- Marktbreite und Median immer aus allen verfügbaren Mitgliedern, nie aus der Trefferliste.
  Der Median der übrigen Mitglieder ist getrennt von der gelieferten Gruppenrendite ausgewiesen.
- Fehlende Werte bleiben „k. A.“ und werden nie als 0 % gelesen.
- Eine Quelle, die ausfällt oder leer antwortet, ersetzt den letzten gültigen Stand nicht; die
  Ansicht warnt und bleibt bedienbar.

## Abnahme

| Test | Nachweis |
|---|---|
| T01 | `SectorComparisonTest.t01_*`: −3,5 und +0,5 Prozentpunkte; verschiedene Sitzungen ergeben keinen Wert, sondern die Ursache |
| T02 | `SectorComparisonTest.t02_*`: 3 von 10 = 30 %, während der Screener nur zwei Verlierer zeigt |
| T08 | `HeatMapTest.t08_*` und `BoardPanelTest.t08_*`: Karte und Tabelle wählen dieselbe Aktie; fehlend ist von 0 % unterscheidbar |
| T14 (Anteil) | `SectorBoardsTest.t14_*` und `BoardPanelTest.t14_*`: Ausfall der Quelle wird erklärt, Nachbarreiter und übrige Ansichten bleiben bedienbar |

Befehle: `./gradlew :ai-trader-core:test :ai-trader-analysis:test :ai-trader-adapter-demo:test`,
Oberfläche mit `AITRADER_FX_TEST=1` unter Xvfb: `./gradlew :ai-trader-desktop:test --tests '*BoardPanelTest*'`.

Klickpfad: Menü „Panel öffnen“ → „Marktübersicht“ → Reiter „Branchen“ oder „Marktkarte“ →
im Feld „Aktienuniversum“ „Demo-Universum“ wählen (oder „Beispieldaten ansehen“).

## Nachtrag: automatische Quelle aus vorhandenen comdirect-Daten

`IndexSectorSource` (core) füllt Branchen und Karte ohne Import: Mitglieder aus den gesammelten
Indexzusammensetzungen der Marktübersicht, Branche aus der Mitgliedschaft in den
comdirect-Branchenindizes, Renditen aus Tagesschlusskursen über die Brokerverbindung
(`BrokerClosePrices`, desktop).

- Angeboten werden DAX, MDAX, SDAX, TecDAX, EURO STOXX 50, Dow Jones, S&P 100 und Nasdaq 100,
  sofern ihre Mitglieder gesammelt sind und es höchstens 120 sind. Die Ansichten öffnen von selbst
  auf dem ersten dieser Universen, wenn das bisher gewählte keine Daten hat.
- Schonung der Quelle: je Mitglied eine Instrumentsuche (für die Sitzung gemerkt) und ein Abruf
  von Tageskerzen, aus dem Tag (1 Sitzung), Woche (5) und Monat (21) entstehen; Abrufe
  nacheinander mit kurzer Pause; ein Stand wird drei Minuten wiederverwendet und für den nächsten
  Start gespeichert (`research/sectors/sector-boards.json`). Große Indizes: siehe Nachtrag 2.
- Abdeckung: Mitglieder ohne Kurse bleiben mit „k. A.“ in der Liste, Mitglieder ohne
  Branchenindex stehen unter „Ohne Branchenindex“.
- Keine Marktkapitalisierung: Die Gruppenrendite ist dann das gleichgewichtete Mittel und so
  bezeichnet, die Karte zeigt alle Kacheln gleich groß und sagt das.
- Vergleichsindex ist der Kursindex, wo es einen gibt (DAX, MDAX); bei abweichender Renditebasis
  nennt die Ansicht die Ursache statt eines Abstands.
- Ohne Brokerverbindung erklärt die Ansicht das und lädt nach der Anmeldung von selbst.
- Eine bereitgestellte `SectorBoardPort` (z. B. Finviz) hat für ihre Universen Vorrang.

Unverifiziert, weil nur live prüfbar: ob die Tageskerzen den laufenden Tag enthalten, ob Indizes
über ihre ISIN beim Broker gefunden werden, und die Ladezeit für 100 Mitglieder. Bei mehreren
Branchenindizes je Unternehmen zählt der erste.

## Nachtrag 2: Marktkapitalisierung, Branche und große Indizes ohne Finviz

- **Marktkapitalisierung und Branche** kommen aus den Unternehmensdaten, die die Anwendung schon
  speichert (Informer-Stammdaten, `StoredMasterData`). Die Branchenindizes bleiben die obere
  Ebene (Sektor), die Branche laut Stammdaten ist die untere.
- **Nachladen im Hintergrund** (`MasterDataTopUp`): Für die Mitglieder des gezeigten Universums
  werden fehlende oder über 30 Tage alte Unternehmensdaten nachgeholt, ein Unternehmen nach dem
  anderen mit sechs Sekunden Pause, höchstens 700 je Sitzung, mit Abbruch für die Sitzung nach
  fünf Fehlschlägen in Folge. Es folgt der Einstellung für automatische Unternehmensdaten: Bei
  „nur manuell“ wird nichts nachgeladen. Zusätzlich abschaltbar mit
  `-Daitrader.sectors.masterdata=off`. Neue Stammdaten werden eingeblendet, ohne die Kurse neu
  abzurufen.
- **Übergang**: Solange weniger als 80 % der Werte eine Marktkapitalisierung haben, bleiben die
  Kacheln gleich groß und die Gruppenrendite gleichgewichtet, beides beschriftet. Danach gilt die
  Marktkapitalisierung; Werte ohne stehen in der Liste neben der Karte.
- **Große Indizes**: S&P 500, HDAX und STOXX Europe 600 sind dabei (Grenze 600 Mitglieder). Ein
  Ladevorgang stellt höchstens 80 Kursabrufe, die Ansicht lädt von selbst weiter und zeigt, wie
  viele Mitglieder noch gelesen werden. Kurse je Mitglied gelten drei Minuten; nach einem
  Verbindungsabbruch bleiben die zuletzt gelesenen stehen.

Unverifiziert, weil nur live prüfbar: Format und Währung der Marktkapitalisierung auf echten
Seiten außerhalb des Beispiels im Test, Dauer und Verträglichkeit des Nachladens für 500
Unternehmen, und ob US-Werte im Informer eine Marktkapitalisierung in Euro oder Dollar tragen
(bei gemischten Währungen stehen die abweichenden Werte neben der Karte).

## Nachtrag 3: gemeinsamer Kursspeicher

Die Kurse der Indexmitglieder kommen aus dem gemeinsamen `DailyHistory` der Marktrecherche
(`SharedHistoryPrices`), damit Screener, Branchenvergleich und Karte dieselben Historien nutzen
und sie nur einmal beim Broker holen. US-Indizes lesen die US-Heimatbörse, alle anderen Xetra
bzw. ein Euro-Listing. Der Vergleichsindex und der Fall ohne `DailyHistory` gehen weiter direkt
über den Broker (`BrokerClosePrices`). Der Kursspeicher verwendet einen Stand 20 Minuten wieder;
so alt können die Renditen in Branchen und Karte untertags sein.

## Offen

- Automatische Quelle (Finviz Groups, Screener-Zeilen mit Sektor, Branche, Marktkapitalisierung,
  Performance) im Modul `ai-trader-adapter-finviz`, Unterpaket `groups`.
- Wechselkursumrechnung für gemischte Währungen: solche Werte stehen bis dahin in der Liste
  „nicht auf der Karte“.
- Weitere Universen (Nasdaq 100, DAX, MDAX) sind wählbar, haben aber ohne Quelle oder Import keine Daten.
- Vom S6-Ergebnis aus fehlen die Spalten „Branche“ und „Abstand zur Branche“; `SectorComparison.stock`
  liefert die Werte dafür.
