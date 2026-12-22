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
| `SectorBoardPort` | automatische Quelle für Sektoren, Branchen und Aktien eines Universums | Finviz-Adapter (`adapter/finviz/groups`), noch offen |
| `ScreenerHits` | Symbole der aktuellen Screener-Treffer zum Markieren | S6 |
| `EventCalendar` | nächster Berichtstermin je Symbol | S8 |

## Datenpfade

| Pfad | Stand |
|---|---|
| Beispieluniversum „Demo-Universum“ | nur Fixture, in der Oberfläche als frei erfunden gekennzeichnet |
| Tabellenimport (eingefügter Text oder CSV-Datei, je Universum gespeichert unter `research/sectors/sector-imports.json`) | umgesetzt, mit synthetischen Tabellen getestet; mit einer echten Finviz-Tabelle unverifiziert |
| Automatischer Abruf Finviz Groups und Screener-Zeilen | fehlt; der Zugriff im Free-Tarif ist aus der Build-Umgebung nicht prüfbar (finviz.com nicht erreichbar) |
| Zuordnung Finviz-Ticker → comdirect-Instrument | über ISIN, sonst Namenssuche mit genau einem Treffer; live unverifiziert |

Zugriffsart je Modul: S7 und S10 derzeit **Tabellenimport**, automatischer Abruf offen. Kein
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

## Offen

- Automatische Quelle (Finviz Groups, Screener-Zeilen mit Sektor, Branche, Marktkapitalisierung,
  Performance) im Modul `ai-trader-adapter-finviz`, Unterpaket `groups`.
- Wechselkursumrechnung für gemischte Währungen: solche Werte stehen bis dahin in der Liste
  „nicht auf der Karte“.
- Weitere Universen (Nasdaq 100, DAX, MDAX) sind wählbar, haben aber ohne Quelle oder Import keine Daten.
- Vom S6-Ergebnis aus fehlen die Spalten „Branche“ und „Abstand zur Branche“; `SectorComparison.stock`
  liefert die Werte dafür.
