# Zuordnung zu den GitHub-Issues

Stand: 2026-12-22. Tickets werden durch diese Arbeit nicht automatisch geschlossen.

| Issue | Thema | Paket | Rolle |
|---|---|---|---|
| #37 | Handelsstrategien, Backtesting, KI-Schnittstelle | P4, P5 | Strategiekatalog und Abdeckungsmatrix (24 Zeilen, davon 21 umgesetzt: S1, S3, S4 und 18 Chartstrategien) in `StrategyAnalysis.coverage()`; Backtest in `Evaluation` |
| #50 | Hypothesengeleitete Investmentanalyse (Epic) | P4 | Handelsplan mit These, Gegenargumenten, Widerlegung und Versionen; UI-unabhängige Anwendungsfälle über `TradingDesk` |
| #32 | Chart- und Candlestick-Muster | P4 | Swing-Hochs und -Tiefs, Doppeltop, Nackenlinie (`PatternMatch`); der übrige Katalog bleibt im Ticket |
| #4, #5 | Indikatoren | P4 | Vorhandene `IndicatorEngine` (EMA, ATR, Bollinger, RSI) wird benutzt, nicht neu gebaut |
| #45 | Fundamentaldaten aus dem Informer | P2 | Vorhandene `SecurityInformation`; Stammdaten der Produkte als `ProductSheet` |
| #8 | Handelsplatzvergleich | P1, P2 | Nettoerlös je Handelsplatz für die benötigte Menge |
| #11 | Depot und Gewinn-/Verlustanzeige | P2, P6 | Kontolesung als `AccountState`; Plan, Restbestand und Gesamt-GuV im Depot |
| #12 | Eigene Orders und Ausführungen | P2 | `OwnOrderFeed` bleibt die eine Quelle; daraus `BrokerOrderState` |
| #13 | Sitzung und Wiederverbindung | P2 | Nach Reconnect erst Kontosnapshot und Ausführungen abgleichen (`AccountState.generation`) |
| #14 | Brokerseitige Kostenschätzung | P1, P2 | `OrderCostPort` bleibt; Tarifregeln und manuelle Kosten ergänzen ihn, bis der Datenvertrag bestätigt ist |
| #15 | Ordermöglichkeiten je Handelsplatz | P1 | Preisraster und Mindestmengen aus `OrderCapabilities` |
| #17 | LiveTrading-Quote | P1 | LiveTrading-Partner als eigener Handelsweg im Tarif |
| #18 | Orders und Ausführungen im Chart | P6 | Markierungen trennen Zeitpunkt der Bestätigung und der Ausführung |
| #16 | Verbindliches Ordermanagement | – | Bleibt getrennt; das Handelssystem ruft keine verbindliche Funktion auf |
| #52 Daytrading, #53 Swing, #56 Trendfolge, #57 Mean Reversion, #58 Breakout, #60 News, #66 Volatilität | Analyseaufträge | P4 | Passende Ergebnisse fließen in S1 bis S5 und E1 bis E6 ein |
| #51, #54, #55, #59, #61 bis #65 | Übrige Analyseaufträge | – | Nicht Teil dieser Lieferung |

## Strategien und Tickets

| Strategie | Tickets |
|---|---|
| S1 Ereignis-Rebound | #50, #60, #53 |
| S2 Rücksetzer im Aufwärtstrend | #56, #52 |
| S3 Rückkehr ins Bollinger-Band | #57, #37 (Bollinger Bands, RSI) |
| S4 Ausbruch mit Rücktest | #58, #37 (Channel Breakout) |
| S5 Einstiegsvergleich | #37 (Vergleich mehrerer Strategien) |
| E1 Teilgewinn | #14 |
| E2, E3 Doppeltop und Nackenlinie | #32 |
| E4 Schutzvarianten | #66 (ATR), #53 |
| E5 These und Frist | #50 |
| E6 Rangfolge | #12, #16 (nur lesend) |
