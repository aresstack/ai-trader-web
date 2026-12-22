# Bestand im Code

Stand: 2026-12-22, geprüft gegen `main` `b8b1c9d` (identisch mit dem Arbeitsbranch vor P0).
Status: **vorhanden** (nutzbar wie es ist), **erweitern** (Grundlage da, Funktion fehlt),
**neu** (gab es nicht), **Daten fehlen** (Code möglich, Datenvertrag oder Quelle unbestätigt).
`c.a.a` = `com.aresstack.aitrader`.

## Abweichungen zwischen Dokumentation und Code

- Die `README.md` beschreibt teils einen älteren Demostand. Maßgeblich ist der Code.
- Composition Root ist `demo.ui.fx.AiTraderApplication`; `demo.ui.fx.AiTraderDesktop` ist nur der
  Einstieg mit `main` (startet die JVM bei Bedarf mit den Preview-Flags neu).
- `ai-trader-adapter-demo` enthält weniger als sein Name vermuten lässt: Suche, 36 feste Kerzen,
  zwei Meldungen, Ordermöglichkeiten, LiveTrading-Quotes und `SimulatedOrderBroker`. Eine
  deterministische Uhr, Kursströme, Konto oder Kosten gibt es dort noch nicht.
- Der Informer-Collector für Indizes läuft als Python in GraalPy innerhalb der JVM
  (`PythonRuntime`), nicht als eigener Dienst. Finder und Unternehmensseiten liest Java direkt.

## Stammdaten, Kurse, Historie

| Funktion | Status | Klassen und Pfade |
|---|---|---|
| Instrument, Listing, Handelsplatz getrennt | vorhanden | core `c.a.a.domain.Instrument`, `Listing`, `ListingId`, `Isin` |
| Instrumentsuche, Stammdaten vervollständigen | vorhanden | core `application.SearchInstruments`, `InstrumentMasterData`, Port `InstrumentSearchPort`; tbmx `TbmxInstrumentSearchPort` |
| Kurse (Geld, Brief, Letzter) mit Abo | vorhanden | core `domain.MarketDataSnapshot`, Port `MarketDataPort`; tbmx `TbmxMarketDataPort`, `TbmxSharedSubscriptions` |
| Kursqualität je Feld (Quelle, Verzögerung, Status) | erweitern | bisher nur `MarketDataSnapshot.quality` als Text und `application.exchanges.Freshness`; neu `domain.trading.Sourced`, `QuoteSnapshot` |
| Kerzenhistorie mit Abo | vorhanden | core `domain.Candle`, `HistoricalDataSnapshot`, Port `HistoricalDataPort`; tbmx `TbmxHistoricalDataPort` |
| Unfertige Kerze erkennen, Korrekturen versionieren | erweitern | `HistoricalDataSnapshot.expectedClosingTime`/`lastAggregateEndTime` liegen vor; neu `domain.trading.data.BarSeries` |
| Handelskalender, Handelstage | neu | `domain.trading.data.TradingCalendar` (Wochentage; Feiertage: **Daten fehlen**) |
| Einzelumsätze | vorhanden | core `application.timesales.TimeAndSales`; tbmx `TbmxTickHistoryPort` |
| Markttiefe | vorhanden | core `application.MarketDepthFeed`, `domain.depth.*` |
| Preisraster je Listing | Daten fehlen | Modell in `domain.OrderCapabilities.PriceStep` und neu `PriceGrid`; comdirect liefert `unknown`, bis `createCaps`/`tradeExchanges` bestätigt sind; Demo: `DemoOrderCapabilities` |
| Wechselkurse | Daten fehlen | kein Port vorhanden; neu `TradingData.fxRate` (Quelle offen: Kurs eines FX-Instruments über die Brokersuche) |
| Basiswert eines Derivats | erweitern | Finder kennt den Basiswert der Suche (`DerivativeSearchView`, Parameter `ID_NOTATION_UNDERLYING`); neu `UnderlyingLink` |

## Konto, Orders, Kosten

| Funktion | Status | Klassen und Pfade |
|---|---|---|
| Konten, Depot, Guthaben mit Abo | vorhanden | core Port `AccountDataPort`, `domain.AccountPortfolio`, `AccountPosition`; tbmx `TbmxAccountDataPort`; desktop `account.AccountOverviewController` |
| Depotbewertung | vorhanden | core `application.ValueAccountPositions`, `domain.PositionValuation` |
| Eigene Orders und Ausführungen (eine Quelle) | vorhanden | core `application.OwnOrderFeed`, `OwnOrderBook`, `chart.TradeActivity`, `BrokerOrderActivity`, Port `TradeActivityPort`; desktop `account.OwnOrdersController`, `TradeActivityController` |
| Nichtleere Orderantworten des Brokers | Daten fehlen | nur mit `orders-synthetic.json` getestet; Ordertyp bleibt `null`, bis der Typtext live bestätigt ist |
| Freie und reservierte Stücke | neu | `domain.trading.cost.BrokerOrderState`, `Holdings`, `CostPlanning.holdings` |
| Orderentwurf, lokale Prüfung | vorhanden | core `domain.OrderDraft`, `application.ReviewOrderDraft`, `OrderFormRules`; desktop `OrderPreparationView` |
| Ordermöglichkeiten je Handelsplatz | Daten fehlen | Modell vorhanden (`OrderCapabilities`, `OrderCapabilitiesPort`), comdirect unbestätigt |
| Brokerseitige Kostenauskunft | Daten fehlen | core `application.EstimateOrderCosts`, `domain.CostEstimate`, Port `OrderCostPort`; verdrahtet ist `OrderCostPort.unavailable` (TBMX-`costs`-Vertrag unbestätigt) |
| Tarifregeln, Gebührenstatus, Schwellen | neu | `domain.trading.cost.FeeRule`, `FeeTariff`, `FeeQuote`, `VolumeOperator` |
| Teilverkaufsplanung, Break-even, Restbestand | neu | `SalePlanRequest`, `SalePlan`, `BreakEven`, `CostPlanning` |
| FIFO-Kauflose | neu | `domain.trading.FifoLots` |
| Limits je Basiswert | neu | `RiskLimits`, `Exposure`, `CostPlanning.check` |
| Verbindliche Orders | vorhanden, gesperrt | core `application.trading.ManageOrders`, `TradingGate`, Port `OrderTradingPort`; demo `SimulatedOrderBroker`; tbmx `TbmxReadOnlyGuard`. Bleibt unberührt. |
| LiveTrading-Quote | vorhanden (Demo) | core `application.livetrading.LiveTrading`; demo `DemoLiveTrading`; Annahme deaktiviert |
| Sitzung, Wiederverbindung | vorhanden | core `application.SessionRecovery`; comdirect `ComdirectConnection`, `SessionKeepAlive`; desktop `connection.ConnectionController`. Live-Test offen. |

## Informer, Derivate, Fundamentaldaten

| Funktion | Status | Klassen und Pfade |
|---|---|---|
| Optionsschein- und Zertifikatefinder | vorhanden | core `application.DerivativeFinder`, `domain.finder.*`, Port `DerivativeFinderPort`; comdirect `informer.InformerDerivativeFinder`; desktop `informer.DerivativeSearchView`, `panel.DerivativeFinderPanel` |
| Finder-Treffer als Zahlen (Basispreis, Cap, Laufzeit, Omega) | erweitern | Treffer sind Text je Spalte (`DerivativeHit.cells`); neu `DerivativeTerms`, `DerivativeAnalysis.terms` |
| Produktstammdaten (Bezugsverhältnis, Mindestbetrag, Bewertungstag) | erweitern | Detailseite wird noch nicht gelesen; neu `ProductSheet` |
| Bewertung, Auszahlung, Szenarien, Laufzeitenvergleich | neu | `domain.trading.derivative.*`, `DerivativeAnalysis` |
| Implizite Volatilität | Daten fehlen | nur als Finder-Spalte des Anbieters, sofern angezeigt |
| Unternehmensprofil, Bilanz, Dividende, Prognose, Analysten | vorhanden | core `application.SecurityInformation`, `domain.SecurityFundamentals`, `AnalystOpinions`; comdirect `informer.InformerSecurityInfo`; desktop `informer.CompanyView`, `AnalystView` |
| Index-Katalog und Mitglieder | vorhanden | core `application.IndexDirectory`, `MarketMap`; comdirect `informer.InformerCollector` |

## Analyse und Strategien

| Funktion | Status | Klassen und Pfade |
|---|---|---|
| Indikatoren (EMA, ATR, Bollinger, RSI und weitere) | vorhanden | analysis `indicator.IndicatorEngine`, `Ta4jIndicatorEngine`, `IndicatorType`, `IndicatorSpec` (Ta4j 0.18 gekapselt) |
| Multi-Timeframe, Referenzniveaus | vorhanden | analysis `timeframe.MultiTimeframeAnalysis`, `reference.ReferenceAnalysis` |
| Zeichenwerkzeuge | vorhanden | analysis `drawing.*`; desktop `chart.*` |
| Strategieregister, Regeln, Signale | neu | `domain.trading.strategy.*`, `StrategyAnalysis` |
| Mustererkennung (Swing, Doppeltop, Nackenlinie) | neu | `PatternMatch`, `StrategyAnalysis.patterns` |
| Handelsplan mit These und Versionen | neu | `domain.trading.plan.*`, `TradePlans` |
| Positionsüberwachung, Rangfolge der Ausstiege | neu | `PositionMonitor`, `ExitSignal`, `ExitDecision` |
| Backtesting, Replay, Vergleichsdepot | neu | `domain.trading.history.*`, `Evaluation` |
| Import von Broker-Exporten | neu | `TradeExportReader`, `TradeHistory`; CSV-Schreiben gibt es bereits (`application.export.CsvWriter`) |

## Oberfläche und Ablage

| Funktion | Status | Klassen und Pfade |
|---|---|---|
| Workspace, Perspektiven, verknüpfte Panels | vorhanden | core `application.workspace.*`; desktop `shell.*`, `panel.*`, `workspace.*` |
| Vorlage „Derivate“ | vorhanden | `PerspectiveTemplates` (`derivatives`) |
| Panels des Handelssystems | neu | `PanelKind.TRADE_PLAN`, `PRODUCT_COMPARISON`, `POSITIONS`, `STRATEGIES`, `EVALUATION`; desktop `trading.TradingPanels` |
| Chartmarkierungen eigener Orders | vorhanden | core `application.chart.ChartTradeMarkers`; desktop `chart.TradeMarkerText` |
| Lokale Ablage | erweitern | bisher JSON-Stores im Desktop (`workspace.Json*Store`, `informer.Json*Store`); neu UI-unabhängig `ai-trader-adapter-local` mit `VersionedJsonFile` |
| Launcher mit Java 8 | vorhanden | `ai-trader-launcher` (`Launcher`, `JavaRuntimeFinder`), Prüfung `verifyLauncherInJar` |
