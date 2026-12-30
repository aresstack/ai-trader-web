# Bestand im Code

Diese Inventur beschreibt die **Ausgangslage vor dem Handelssystem** (`main` `b8b1c9d`,
2026-12-22). Die Spalte „Status“ sagt, was es damals gab: **vorhanden** (nutzbar wie es war),
**erweitern** (Grundlage da, Funktion fehlte), **neu** (gab es nicht), **Daten fehlen** (Code
möglich, Datenvertrag oder Quelle unbestätigt). Was daraus geworden ist, steht im folgenden
Abschnitt und im [Abnahmenachweis](abnahme.md). `c.a.a` = `com.aresstack.aitrader`.

## Stand nach der Umsetzung

Alle mit **neu** oder **erweitern** markierten Zeilen sind umgesetzt und auf `main`. Für die
Zeilen mit **Daten fehlen** gilt:

| Funktion | Heutiger Stand | Nachzulesen |
|---|---|---|
| Handelskalender, Feiertage | Feiertage und Handelszeiten als feste Regel für Xetra und Frankfurt; andere Plätze melden „Feiertage unbekannt“ | `packages/p2-daten.md` |
| Preisraster je Listing | fehlt weiter live (Ordermöglichkeiten unbestätigt); im Demo-Modus vorhanden | `packages/p2-daten.md` |
| Wechselkurse | ein Dienst für alle (`CurrencyRates`): laufender Kurs der Verbindung, sonst Referenzkurs der EZB, auch für vergangene Tage | `docs/domain/waehrungen.md` |
| Basiswert und Produktstammdaten | Produktblatt wird aus dem Informer gelesen und gedeutet, live unverifiziert | `packages/p2-daten.md`, `packages/p3-derivate.md` |
| Nichtleere Orderantworten des Brokers | unverändert nur mit synthetischer Antwort getestet | `packages/p2-daten.md` |
| Brokerseitige Kostenauskunft | fehlt weiter; Ersatz sind bestätigte Tarifregeln | `packages/p1-kosten.md` |
| Implizite Volatilität | wird aus Geld und Brief abgeleitet; Zinsen aus öffentlichen Kurven (EUR, USD), Dividenden aus Kalender und Unternehmensdaten | `packages/p3-derivate.md` |

Seit der Inventur hinzugekommen und unten nicht aufgeführt: Marktrecherche (Screener, Branchen,
Marktkarte, Ereigniskalender, Nachrichten aus mehreren Quellen, Insidergeschäfte, ETF-Screener,
Kursquellen) mit den Modulen `ai-trader-adapter-finviz`, `ai-trader-adapter-sec` und `ai-trader-adapter-feeds`;
siehe `ownership.md`, Abschnitt „Nachträge“, und die Paketdateien. Außerdem der anwendungsweite
Demo-Modus (`../demo-modus.md`), die Schlüsselverwaltung über KeePass (`../zugangsdaten.md`), der
selbst berechnete Screener, 18 Chartstrategien des Katalogs und die Fälligkeit von Derivaten im
Wiederholungslauf.

## Abweichungen zwischen Dokumentation und Code (Stand der Inventur)

- Composition Root ist `demo.ui.fx.AiTraderApplication`; `demo.ui.fx.AiTraderDesktop` ist nur der
  Einstieg mit `main` (startet die JVM bei Bedarf mit den Preview-Flags neu).
- `ai-trader-adapter-demo` enthielt damals nur Suche, 36 feste Kerzen, zwei Meldungen,
  Ordermöglichkeiten, LiveTrading-Quotes und `SimulatedOrderBroker`. Heute liegen dort zusätzlich
  die Demo-Daten des Handelssystems (`adapter.demo.trading`: feste Uhr, Kurse, Konto, Tarif,
  Produktblätter, Fixtures).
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
| Wechselkurse | vorhanden | core `application.currency.CurrencyRates`; `TradingData.fxRate` antwortet über denselben Dienst |
| Basiswert eines Derivats | erweitern | Finder kennt den Basiswert der Suche (`research.finder.CriteriaView`, Parameter `ID_NOTATION_UNDERLYING`); neu `UnderlyingLink` |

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
| Optionsschein- und Zertifikatefinder | vorhanden | core `application.DerivativeFinder`, `domain.finder.*`, Port `DerivativeFinderPort`; comdirect `informer.InformerDerivativeFinder`; desktop `research.finder.CriteriaView`, `panel.DerivativeFinderPanel` |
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
| Panels des Handelssystems | neu | `PanelKind.TRADE_PLAN`, `POSITIONS`, `STRATEGIES`, `EVALUATION`; desktop `trading.TradingPanels`. `PRODUCT_COMPARISON`: desktop `research.finder.ComparisonView` |
| Chartmarkierungen eigener Orders | vorhanden | core `application.chart.ChartTradeMarkers`; desktop `chart.TradeMarkerText` |
| Lokale Ablage | erweitern | bisher JSON-Stores im Desktop (`workspace.Json*Store`, `informer.Json*Store`); neu UI-unabhängig `ai-trader-adapter-local` mit `VersionedJsonFile` |
| Launcher mit Java 8 | vorhanden | `ai-trader-launcher` (`Launcher`, `JavaRuntimeFinder`), Prüfung `verifyLauncherInJar` |
