# Arbeitspakete und Dateizuständigkeit

Stand: 2026-12-22. Gilt für die parallele Umsetzung der Pakete P1 bis P6 und die Integration P7.
Alle Pakete sind umgesetzt und auf `main`; die Regeln gelten für Folgearbeiten weiter.

## Regeln

1. Jedes Paket ändert nur Dateien in seinen eigenen Verzeichnissen (Tabelle unten). Neue Dateien
   dort sind frei.
2. **Eingefrorene Verträge**: Dateien unter `ai-trader-core/.../domain/trading/**` und die
   Service-Schnittstellen unter `ai-trader-core/.../application/trading/**`, die der P0-Commit
   angelegt hat, ändert nur die Integration (P0/P7). Wer dort etwas braucht, meldet es der
   Koordination; bis dahin im eigenen Paket weiterarbeiten (eigener Typ, eigene Hilfsklasse).
   Eigene neue Dateien in diesen Verzeichnissen sind erlaubt, wenn sie im Unterpaket des eigenen
   Arbeitspakets liegen (z. B. P1 in `domain/trading/cost`).
3. **Einhängepunkte**: Jedes Paket hat Fabrikklassen mit fester Signatur (`*Module`, `*Storage`,
   `DemoTradingData`, `ComdirectTradingData`, `ComdirectExports`, `TradingPanels`). Das Paket
   ersetzt deren Rumpf durch seine Implementierung; die Signatur bleibt. So muss niemand den
   Composition Root anfassen.
4. **Integrationsdateien** ändert nur die Integration (P0/P7):
   `settings.gradle`, alle `build.gradle`, `.github/**`,
   `ai-trader-desktop/.../AiTraderApplication.java`, `TradingDeskAssembly.java`,
   `workspace/DesktopContext.java`, `panel/PanelFactory.java`, `shell/**`, `MainWindow.java`,
   `menu/FxHamburgerMenu.java`, `workspace/JsonWorkspaceStore.java`, `theme/**`,
   `resources/demo/ui/fx/aitrader.css`, `theme-*.css`,
   `ai-trader-core/.../application/workspace/**` (PanelKind, PerspectiveTemplates, PanelSettings),
   `ai-trader-core/.../application/shortcut/**`, `docs/README.md`, `README.md`,
   `docs/trading-system/**` außer der eigenen Paketdatei (siehe 7).
5. Bestehende Fachklassen außerhalb der eigenen Verzeichnisse (z. B. `OrderDraft`,
   `OwnOrderFeed`, `IndicatorEngine`, TBMX-Ports) werden benutzt, nicht geändert. Ausnahme: das
   in der Tabelle genannte Paket.
6. Tests arbeiten gegen synthetische Fixtures: gemeinsame in
   `ai-trader-adapter-demo/.../adapter/demo/trading/TradingFixtures.java` (P0, eingefroren),
   paketeigene im eigenen Unterpaket daneben oder im eigenen Testverzeichnis.
7. Jedes Paket schreibt seinen Stand nach `docs/trading-system/packages/<paket>.md`
   (geänderte Module, ausgeführte Befehle, Testergebnisse, Demo-Klickpfad, Einschränkungen,
   je Datenpfad „Live belegt“, „nur Fixture“, „unverifiziert“ oder „fehlt“).
8. Branch je Paket, Pull Request gegen `develop`, vorher `develop` einmischen. Voller Build mit
   JavaFX-Tests grün, dann selbst zusammenführen.
9. Keine verbindliche Brokerfunktion aufrufen (`OrderTradingPort.place/change/cancel`,
   `ManageOrders.confirm`, `QuoteAcceptancePort`). `TbmxReadOnlyGuard` und `TradingGate` bleiben
   unverändert.
10. Nichts Persönliches ins Repository: keine echten WKN aus eigenen Geschäften, keine Mengen,
    Kurse, Kontonummern oder Exportdateien. Fixtures tragen erkennbar synthetische Namen
    (`DEMO…`, `TEST…`).

## Pakete

Pfade relativ zu `src/main/java` bzw. `src/test/java` des Moduls; `c.a.a` steht für
`com/aresstack/aitrader`.

| Paket | Aufgabe | Eigene Verzeichnisse | Einhängepunkt (Rumpf ersetzen) |
|---|---|---|---|
| P1 Kosten | Tarifregeln, Preisraster, Teilverkaufsplanung, Reservierung, Break-even, Limits je Basiswert | core `c.a.a/application/trading/cost/**`, core `c.a.a/domain/trading/cost/**` (nur neue Dateien), adapter-local `c.a.a/adapter/local/cost/**` samt Ressourcen `fees/**`, adapter-demo `c.a.a/adapter/demo/trading/cost/**` | `CostModule.create`, `CostStorage.tariffs` |
| P2 Daten | Web-ProTrader, Informer, Konto, gemeinsame Feeds, Kursqualität, Kostenadapter, Reconnect | adapter-comdirect `c.a.a/adapter/comdirect/trading/**`, adapter-comdirect `informer/**` (bestehend, erweitern), adapter-tbmx `**` (nur belegte Felder), adapter-demo `c.a.a/adapter/demo/trading/data/**` und `DemoTradingData.java`, core `c.a.a/application/trading/data/**` (nur neue Dateien) | `ComdirectTradingData.create`, `DemoTradingData.create` |
| P3 Derivate | Stammdaten, Bewertung, Auszahlung, FX, Stress, Laufzeitenvergleich | analysis `c.a.a/analysis/derivative/**`, core `c.a.a/domain/trading/derivative/**` (nur neue Dateien), adapter-demo `c.a.a/adapter/demo/trading/derivative/**` | `DerivativeModule.create` |
| P4 Strategien | Katalog (#37), Indikatoren, Muster, S1 bis S5, E1 bis E6, Handelsplan, Positionsüberwachung | analysis `c.a.a/analysis/strategy/**`, analysis `c.a.a/analysis/pattern/**`, analysis `c.a.a/analysis/indicator/**` (bestehend, erweitern), core `c.a.a/application/trading/plan/**`, core `c.a.a/application/trading/strategy/**`, core `c.a.a/domain/trading/plan/**` und `strategy/**` (nur neue Dateien), adapter-local `c.a.a/adapter/local/plan/**`, adapter-demo `c.a.a/adapter/demo/trading/strategy/**` | `StrategyModule.create`, `PlanModule.plans`, `PlanModule.monitor`, `PlanStorage.plans` |
| P5 Historie | CSV-Import, FIFO-Zuordnung, Positionsgruppen, Simulation, Vergleichsdepot, Kennzahlen | analysis `c.a.a/analysis/evaluation/**`, core `c.a.a/application/trading/history/**` (`TradeHistoryStore`, `RunStore` gehören P5), core `c.a.a/domain/trading/history/**` (nur neue Dateien), adapter-comdirect `c.a.a/adapter/comdirect/history/**`, adapter-local `c.a.a/adapter/local/history/**`, adapter-demo `c.a.a/adapter/demo/trading/history/**` | `EvaluationModule.history`, `EvaluationModule.evaluation`, `ComdirectExports.readers`, `HistoryStorage.trades`, `HistoryStorage.runs` |
| P6 Desktop | Panels, Handelsplan, Kosten- und Szenariovorschau, Auswertung, UI-Tests | desktop `demo/ui/fx/**` außer den Integrationsdateien aus Regel 4; neu vor allem `demo/ui/fx/trading/**` und `resources/demo/ui/fx/trading.css`; bestehende Ansichten (`OrderPreparationView`, `informer/DerivativeSearchView`, `PortfolioView`, `HistoricalChartView`, `LiveNewsView`, `toolwindow/Icons.java`) erweitert nur P6 | `TradingPanels.create`, `TradingPanels.icon` |
| P7 Integration | Verdrahtung, Regression, Dokumentation, Abnahme | Integrationsdateien, `docs/**` | `TradingDeskAssembly` |

`FifoLots`, `Money`, `Sourced`, `Finding`, `PriceGrid`, `VolumeOperator` und `TradingCalendar`
sind fertige gemeinsame Bausteine. Es gibt genau eine FIFO-Implementierung; P1 und P5 benutzen sie.

## Was wo landet, wenn es unklar ist

| Frage | Festlegung |
|---|---|
| Wer rechnet Limits je Basiswert und freie Stücke? | P1 (`CostPlanning.check`, `CostPlanning.holdings`). Die Kontolesung dafür liefert P2 als `AccountState`. |
| Wer löst WKN auf einen Basiswert auf? | P2 (`TradingData.underlying`). Mehrdeutig bleibt mehrdeutig; P1 gibt dann nichts automatisch frei. |
| Wer liest Produktstammdaten? | P2 liefert die Seite wörtlich als `ProductSheet`, P3 deutet sie zu `DerivativeTerms`. |
| Wer führt Pläne und Planversionen? | P4 (`TradePlans`, `TradePlanStore`). |
| Wer entscheidet zwischen gleichzeitigen Ausstiegssignalen? | P4 (`PositionMonitor.decide`), Rangfolge aus `OrderIntent.priority()`. |
| Wer simuliert Füllungen? | P5 (`VirtualFill`), Gebühren über P1, Produktwerte über P3, Signale über P4. |
| Wer speichert was? | Jedes Paket seinen eigenen Store in `adapter-local`, auf Basis von `VersionedJsonFile` (Schema-Nummer, Migration, Sicherung, atomares Schreiben). Datenverzeichnis: `~/.ai-trader/trading/`. |
| JavaFX in Fachmodulen? | Nein. Core, Analysis und Adapter bleiben frei von JavaFX; Ta4j bleibt hinter `IndicatorEngine` bzw. im Analysis-Modul. |
| Neue Abhängigkeit oder neues Gradle-Modul nötig? | Der Koordination melden; die Integration trägt es ein. |

## Nachträge: Marktrecherche (Screener, Branchen, Kalender, Nachrichten, ETF, Kursquellen)

Diese sechs Pakete laufen neben P1 bis P6. Für sie gelten dieselben Regeln. Ihre Anschlussstellen
sind vorbereitet, damit keines die Integrationsdateien (`PanelKind`, `PanelFactory`,
`PerspectiveView`, `DesktopContext`, `AiTraderApplication`, `ThemeManager`, Gradle-Dateien)
ändern muss. Fehlt doch etwas, an die Integration (P7) melden.

| Paket | Eigene Verzeichnisse | Einstiegspunkt (Rumpf ersetzen) | Fenster | Styles |
|---|---|---|---|---|
| S6 Screener | core `c.a.a/application/research/screener/**`, `c.a.a/domain/research/screener/**`, `c.a.a/application/research/history/**` (Tageskurse für alle, Dienst `DailyHistory`); analysis `c.a.a/analysis/research/screener/**`; adapter-finviz `c.a.a/adapter/finviz/screener/**` und `…/finviz/shared/**`, `ai-trader-adapter-finviz/build.gradle`; desktop `demo/ui/fx/research/screener/**` | `ScreenerFeature.install` | `SCREENER` | `research-screener.css` |
| S7, S10 Branchen und Marktkarte | core `…/research/sectors/**`; analysis `…/analysis/research/sectors/**`; adapter-finviz `…/finviz/groups/**`; desktop `demo/ui/fx/research/sectors/**` | `SectorsFeature.install` | `SECTORS`, `MARKET_MAP`, Abschnitt „Branchenumfeld“ | `research-sectors.css` |
| S8 Ereigniskalender | core `…/research/events/**` (Ereignismodell); analysis `…/analysis/research/events/**`; adapter-finviz `…/finviz/calendar/**`; desktop `demo/ui/fx/research/events/**` | `EventsFeature.install` | `EVENT_CALENDAR`, Abschnitt „Ereignisse“ | `research-events.css` |
| S9, S12 Nachrichten und Insider | Modul `ai-trader-adapter-sec`; core `…/research/news/**`, `…/research/insider/**`; analysis `…/analysis/research/news/**`; adapter-finviz `…/finviz/news/**`, `…/finviz/insider/**`; desktop `demo/ui/fx/research/news/**` sowie die Filter im bestehenden `NewsPanel` | `NewsFeature.install` | `INSIDER_TRADES`, Abschnitte „Nachrichten“, „Insidergeschäfte“ | `research-news.css` |
| S11 ETF-Screener | core `…/research/etf/**`; analysis `…/analysis/research/etf/**`; adapter-comdirect `…/comdirect/etf/**`; desktop `demo/ui/fx/research/etf/**` | `EtfFeature.install` | `ETF_SCREENER` | `research-etf.css` |
| Datenquellen | core `c.a.a/application/sources/**`; desktop `demo/ui/fx/research/sources/**` | `DataSourcesFeature.install` | `DATA_SOURCES` | `research-sources.css` |
| P8 Kursquellen | core `…/research/quotes/**`; analysis `…/analysis/research/quotes/**`; adapter-comdirect `…/comdirect/quotes/**`; desktop `demo/ui/fx/research/quotes/**` | `QuotesFeature.install` | `QUOTE_SOURCES`, Abschnitt „Kursquellen“ | `research-quotes.css` |

`c.a.a` steht für `com/aresstack/aitrader`, core-Pfade jeweils unter `application/` und, für
reine Fachtypen, unter `domain/`. Abweichend von der Tabelle liegen Ereignisse, Nachrichten und
Insidergeschäfte im core direkt unter `application/events`, `application/news`,
`application/insider` und `domain/events`, `domain/news`, `domain/insider` (ohne `research/`),
die Kursquellen von P8 dort, wo `packages/p8-kursquellen.md` sie nennt.

### So hängt sich ein Paket ein

1. **Einstiegspunkt.** `demo.ui.fx.research.<paket>.<Paket>Feature.install(ResearchSetup setup)`
   wird beim Start einmal aufgerufen (`ResearchAssembly`). Die Signatur bleibt, nur der Rumpf
   ändert sich. Wirft `install`, wird das protokolliert und alle anderen Pakete sowie die
   Brokerfunktionen laufen weiter.
2. **Dienste.** Jedes Paket definiert seine Dienst-Interfaces im eigenen core-Paket und meldet sie
   mit `setup.services().provide(MeinDienst.class, implementierung)` an. Ein anderes Paket holt
   sie mit `services.find(MeinDienst.class)` in dem Moment, in dem es sie braucht, und kommt mit
   einer leeren Antwort zurecht. Niemand verlässt sich auf die Installationsreihenfolge.
   Panels erreichen die Dienste über `context.research()`.
3. **Fenster.** `setup.views().panel(PanelKind.X, (state, context, workspace) -> …)` registriert
   das Fenster einer Art. Die Arten sind bereits angelegt und im Menü „Panel öffnen“ sichtbar;
   ohne Registrierung zeigen sie einen Hinweis. `SCREENER`, `SECTORS`, `MARKET_MAP` und
   `EVENT_CALENDAR` erscheinen zusätzlich automatisch als Reiter der Marktübersicht (in dieser
   Reihenfolge, neben „Indizes“), gebaut vom selben Builder.
4. **Aktienüberblick.** `setup.views().section(id, titel, reihenfolge, builder)` hängt einen
   Abschnitt in das Fenster `STOCK_BRIEFING` („Aktienüberblick“). Reihenfolge: Nachrichten 100,
   Ereignisse 200, Branchenumfeld 300, Insidergeschäfte 400, Kursquellen 500. Das Fenster ist an
   ein Instrument gebunden und übernimmt wie die übrigen Instrumentfenster das Instrument im Fokus.
5. **Gemeinsamer Fokus.** Es gilt das Wertpapier im Fokus der Arbeitsfläche. Screener, Branchen und
   Marktkarte lesen es über `FocusedShare` (hinter einem Optionsschein die Aktie) und merken sich
   Markt und Einstellungen in `ViewMemory`. Einen eigenen Fokus der Recherche gibt es nicht mehr.
6. **Daten.** Jedes Paket speichert unter `setup.folder("<paket>")`
   (`~/.ai-trader/research/<paket>/`), über `VersionedJsonFile` aus `ai-trader-adapter-local`.
   Uhrzeit nur über `setup.environment().clock()`.
7. **Finviz.** Das Modul `ai-trader-adapter-finviz` gehört S6. Abruf, Abrufbudget, Tabellenlesen
   nach Spaltenüberschrift und Zahlen-/Einheitenparser liegen in `…/finviz/shared/**` und werden
   von S6 bereitgestellt; die anderen Pakete nutzen sie und legen nur ihr eigenes Unterpaket an.
   Braucht ein Paket dort eine Erweiterung, bevor S6 sie liefert, legt es sie im eigenen
   Unterpaket an und meldet die Dopplung der Integration.
8. **Zusammenspiel mit dem Handelssystem.** Kosten kommen von `context.trading().costs()` (P1),
   Kurse und Basiswertauflösung von `context.trading().data()` (P2). Terminhinweise an Positionen
   verdrahtet `ResearchAssembly` über `PlanModule.watchEvents`. Beobachtungen für den Handelsplan
   (Quelle, Datenstand, damals bekannter Termin) liest das Fenster „Handelsplan“ selbst aus den
   Diensten der Pakete (`PlanObservationSources`).

Keine echten WKN, Kontodaten oder kopierten Finviz-Tabellen mit Echtdaten im Repository;
Tests laufen mit synthetischen Tabellen.
