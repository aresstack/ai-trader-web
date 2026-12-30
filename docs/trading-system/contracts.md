# Gemeinsame Verträge (Version 1.1.0)

Stand: 2026-12-22. Die Version steht in `com.aresstack.aitrader.domain.trading.TradingContracts`
und wird in jede gespeicherte Datei geschrieben.

## Aufbau

```
Desktop (JavaFX)  ──►  TradingDesk  ──►  TradingData        (P2: Kurse, Kerzen, Konto, Stammdaten)
Tests, später MCP        │              CostPlanning       (P1: Gebühren, Ausstieg, Bestand, Limits)
                         │              DerivativeAnalysis (P3: Bewertung, Szenarien, Vergleich)
                         │              StrategyAnalysis   (P4: Katalog, Signale, Muster)
                         │              TradePlans, PositionMonitor (P4)
                         └────────────► TradeHistory, Evaluation    (P5: Import, Replay, Vergleichsdepot)
```

`TradingDesk` (core, `application.trading.desk`) ist die einzige Stelle, über die Oberfläche,
Tests und später ein Assistent die Anwendungsfälle erreichen. `DesktopContext.trading()` liefert
ihn; ohne Verdrahtung ist es `TradingDesk.unavailable()`.

## Module

| Modul | Rolle im Handelssystem |
|---|---|
| `ai-trader-core` | Wertobjekte (`domain.trading`), Service-Schnittstellen und Ports (`application.trading`), Kostenplanung, Pläne |
| `ai-trader-analysis` | Strategien, Muster, Derivatebewertung, Replay; hängt von core ab, nie umgekehrt |
| `ai-trader-adapter-comdirect` | Live-Datenversorgung über die bestehende Sitzung und den Informer, Export-Leser |
| `ai-trader-adapter-demo` | Deterministische Demo-Daten und die gemeinsamen Fixtures |
| `ai-trader-adapter-local` (neu) | Lokale JSON-Dateien: Tarife, Pläne, Historie, Läufe |
| `ai-trader-adapter-finviz`, `ai-trader-adapter-sec`, `ai-trader-adapter-feeds` | Marktrecherche: Finviz-Tabellen und Kalenderseiten, Meldungen aus SEC EDGAR, RSS-Feeds; kein Teil des `TradingDesk` |
| `ai-trader-desktop` | Panels und Verdrahtung (`TradingDeskAssembly`, für die Marktrecherche `ResearchAssembly`) |
| `ai-trader-launcher` | unverändert, Java 8, keine Fachlogik |

Start mit Demo-Daten: `--demo` stellt die ganze Anwendung um ([../demo-modus.md](../demo-modus.md)),
Desk, Suche, Chart und Depotfenster lesen dann dieselben Demo-Daten. `-Daitrader.trading=demo` stellt
nur den `TradingDesk` um; Suche, Chart und Depotfenster bleiben dabei am Broker. Die Planauswahl des
Handelsplans bietet im Demo-Modus Demo-Basiswert und Demo-Produkt direkt an.

## Gemeinsame Wertobjekte (`domain.trading`)

| Typ | Zweck |
|---|---|
| `Money` | Betrag mit Währung, exakt; verschiedene Währungen lassen sich nicht verrechnen |
| `Sourced<T>`, `DataQuality` | Wert mit Zeit, Quelle, Verzögerung und Status; „nicht verfügbar“ trägt keinen Wert |
| `Finding` | Erklärter Befund mit stabilem Code; `BLOCKING` stoppt den geprüften Schritt |
| `TradingMode` | Demo, Simulation, Live; Ergebnisse verschiedener Modi werden nie addiert |
| `Verification` | Live belegt, nur Fixture, unverifiziert, fehlt (je Datenpfad) |
| `PlanId`, `UnderlyingId`, `ObservationId`, `RunId`, `InstrumentRef` | Identitäten; Basiswert, Derivat und Handelsplatz bleiben getrennt |
| `FifoLots` | Die eine FIFO-Zuordnung von Verkäufen auf Kauflose |

## Verträge je Bereich

| Bereich | Wertobjekte | Service |
|---|---|---|
| Kosten (`cost`) | `FeeRule`, `FeeSchedule`, `FeeTariff`, `VolumeOperator`, `FeeRequest`, `FeeQuote`, `FeeStatus`, `PriceGrid`, `OrderIntent`, `PlannedOrder`, `BrokerOrderState`, `Holdings`, `SalePlanRequest`, `SaleLeg`, `SalePlan`, `BreakEven`, `EntrySizing`, `RiskLimits`, `Exposure` | `CostPlanning`, Port `FeeTariffSource` |
| Daten (`data`) | `Bar`, `BarSeries`, `QuoteSnapshot`, `AccountState`, `UnderlyingLink`, `ProductSheet`, `TradingCalendar`, `DataPath` | `TradingData` |
| Derivate (`derivative`) | `ProductType`, `DerivativeTerms`, `MarketInputs`, `Valuation`, `Scenario`, `ScenarioResult`, `ValuationProfile`, `ProductCandidate`, `ProductAssessment`, `ProductComparison` | `DerivativeAnalysis` |
| Plan (`plan`) | `Thesis`, `ThesisState`, `Direction`, `PlanVersion`, `TradePlan`, `PlanChange`, `ExitSignal`, `ExitDecision`, `PositionStatus` | `TradePlans`, `PositionMonitor`, Port `TradePlanStore` |
| Strategie (`strategy`) | `StrategyIds`, `StrategyDefinition`, `StrategyParameter`, `StrategySpec`, `StrategyContext`, `Observation`, `StrategySignal`, `StrategyEvaluation`, `PatternMatch`, `CoverageRow` | `StrategyAnalysis` |
| Historie (`history`) | `ImportSource`, `ImportedTrade`, `ImportPreview`, `PositionGroup`, `RunSpec`, `SimulationRun`, `VirtualFill`, `SimulatedTrade`, `PerformanceReport`, `ShadowPosition` | `TradeHistory`, `Evaluation`, Ports `TradeExportReader`, `TradeHistoryStore`, `RunStore` |

## Festlegungen, auf die sich alle verlassen

- **Unbekannt ist nicht null.** Fehlende Gebühr: `FeeQuote.unknown`, Nettowerte bleiben leer.
  Fehlender Bestand: `Holdings` ohne freie Stücke. Fehlender Kurs: `Sourced.unavailable`.
- **Schwellen.** `VolumeOperator.GTE` ist „ab“, `GT` ist „über“. Mindestmenge: aufgerundet
  Schwelle durch Preis bzw. abgerundet plus eins. Mit Dezimalzahlen, ohne Vorabrundung.
- **Preisraster.** `PriceGrid` prüft und sucht gültige Preise; ohne Raster bleibt ein Vorschlag
  ungeprüft. Ein Limit des Nutzers wird gemeldet, nie stillschweigend geändert.
- **Entwurf, Order, Bestand.** `PlannedOrder` reserviert nichts. Reserviert sind nur Restmengen
  arbeitender Verkaufsorders laut Broker (`BrokerOrderState.reserved`). Eine Stornoanfrage gibt
  nichts frei. Freie Stücke gibt es nur bei `Holdings.Status.RECONCILED`.
- **Risikoverkäufe.** `OrderIntent.riskReducing()` darf durch Kostenhinweise, Mindestvolumen oder
  Kauflimits nie blockiert oder verzögert werden, nur durch drohenden Überverkauf.
- **Rangfolge der Ausstiege.** `OrderIntent.priority()`: Produktende, Risiko, These, Zeit,
  Chartsignal, Teilgewinn, Gewinnziel, manuell. Höchstens eine aktive Verkaufsabsicht für dieselben Stücke.
- **Kerzen.** Nur `BarSeries.closedCandles()` darf ein Signal bestätigen. `BarSeries.until(t)`
  schneidet für Replays alles ab, was zu `t` noch nicht bekannt war.
- **Beobachtungen.** `Observation.idFor(...)` leitet die ID aus Strategie, Parametern, Listing,
  Plan, Startkerze und Generation ab. Dieselbe Beobachtung erzeugt nach Reconnect, Tick oder
  Neustart keinen zweiten Entwurf.
- **Parameter- und Regelversion.** `StrategySpec.parameterVersion()` und
  `StrategyDefinition.ruleVersion()` stehen in jedem Lauf und jedem Export. Geänderte Parameter
  ergeben eine neue Lauf-ID.
- **Pläne.** `TradePlan` wächst nur durch neue `PlanVersion`; frühere bleiben lesbar.
  `versionAt(t)` liefert, was damals galt.
- **Wechselkurs.** `MarketInputs.fxRate` und `TradingData.fxRate(basis, quote)`: Einheiten der
  Basiswertwährung je Einheit der Auszahlungswährung, z. B. USD je EUR. Beträge in der
  Basiswertwährung werden durch den Kurs geteilt; ein Mindestbetrag in der Auszahlungswährung wird
  nicht noch einmal umgerechnet.
- **Modellwerte.** Nie als Brokerkurs ausgeben; `Valuation.calibration` nennt die Modellgüte.
  Szenarien sind bedingte Rechnungen, keine Wahrscheinlichkeiten.
- **Simulation.** `VirtualFill.Certainty.INDETERMINATE` statt Wunschfüllung. Reale und simulierte
  Ergebnisse haben getrennte Berichte (`PerformanceReport.Origin`).
- **Kontowechsel und Reconnect.** `AccountState.generation` zählt hoch; Antworten zu einer älteren
  Generation werden verworfen.

## Einhängepunkte

| Klasse | Modul | Paket |
|---|---|---|
| `application.trading.cost.CostModule` | core | P1 |
| `adapter.local.cost.CostStorage` | adapter-local | P1 |
| `adapter.comdirect.trading.ComdirectTradingData` | adapter-comdirect | P2 |
| `adapter.demo.trading.DemoTradingData` | adapter-demo | P2 |
| `analysis.derivative.DerivativeModule` | analysis | P3 |
| `analysis.strategy.StrategyModule` | analysis | P4 |
| `application.trading.plan.PlanModule` | core | P4 |
| `adapter.local.plan.PlanStorage` | adapter-local | P4 |
| `analysis.evaluation.EvaluationModule` | analysis | P5 |
| `adapter.comdirect.history.ComdirectExports` | adapter-comdirect | P5 |
| `adapter.local.history.HistoryStorage` | adapter-local | P5 |
| `demo.ui.fx.trading.TradingPanels` | desktop | P6 |

`demo.ui.fx.TradingDeskAssembly` ruft sie in Abhängigkeitsreihenfolge auf: Daten, Kosten,
Derivate, Strategien, Pläne, Überwachung, Historie, Auswertung.

## Oberfläche

Neue Panel-Arten (bereits registriert, über „Panel öffnen“ erreichbar): Handelsplan
(`TRADE_PLAN`), Positionsüberwachung (`POSITIONS`), Strategien (`STRATEGIES`), Auswertung
(`EVALUATION`). `TradingPanels.create` baut sie. Der Produktvergleich (`PRODUCT_COMPARISON`) gehört
zur Suche nach Optionsscheinen und Zertifikaten (`panel.ProductComparisonPanel`).
Eigene Styles in `trading.css`; es wird nach `aitrader.css` geladen.

Panel-Arten der Marktrecherche: Screener (`SCREENER`), Branchen (`SECTORS`), Marktkarte
(`MARKET_MAP`), Ereigniskalender (`EVENT_CALENDAR`), ETF-Screener (`ETF_SCREENER`),
Insidergeschäfte (`INSIDER_TRADES`), Kursquellen (`QUOTE_SOURCES`), Aktienüberblick
(`STOCK_BRIEFING`). `ResearchPanels.create` baut sie; die ersten vier sind zusätzlich Reiter der
Marktübersicht.

## Änderungen

- **1.1.0** `BrokerOrderState` trägt zusätzlich `limit` (Limit der Order, sonst ihr Stop, sonst
  `null`). Der bisherige Konstruktor mit sieben Argumenten bleibt. Neu: `open()` und
  `reservedValue()` (gebundener Betrag einer offenen Kauforder; leer, wenn kein Preis bekannt ist).
  Neu für die Marktrecherche: `ResearchServices`, `ResearchFocus` (seit Dezember 2026 entfallen), acht weitere Panel-Arten,
  Modul `ai-trader-adapter-finviz`; siehe `ownership.md`.
  Ohne Versionssprung ergänzt: `ProductType.tariffGroup()` und `ProductType.tariffGroupOf(text)`
  als die eine Zuordnung von Produkttyp zu Tarifgruppe (Optionsschein, Zertifikat, Aktie); Modul
  `ai-trader-adapter-sec`.
