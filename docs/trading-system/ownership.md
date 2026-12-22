# Arbeitspakete und Dateizuständigkeit

Stand: 2026-12-22. Gilt für die parallele Umsetzung der Pakete P1 bis P6 und die Integration P7.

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
