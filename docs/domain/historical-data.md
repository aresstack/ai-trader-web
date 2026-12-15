# Kurshistorie und Chart-Daten

Stand: 2026-12-15. Statische Clientanalyse und Modellvorschlag.

## Legacy

QuoteConnector, QuoteNetHandler und Toolkit-History-Klassen unterscheiden Einzelereignisse (HistTick) und Aggregate (HistAggregate / ImmutableHistAggregate). QuoteConnector verarbeitet in handleHistoryReply LAST/BID/ASK sowie Zeit, Preis und Menge; handleAggregateReply liest Startzeit, Open, Close, High, Low und Volume. Historische Abfrage-ID und Abschluss werden getrennt von Datenwerten verwaltet. HistoryPeriod und AbsoluteHistoryRange bilden Granularität und Zeitraum ab. Quelle: de/xtpro/toolkit/QuoteConnector.java, insbesondere requestHistory, handleHistoryReply, handleAggregateReply.

## Web

main.db9aada47c70ba74.js enthält tickHistory und aggregateHistory als getrennte JSON-Subscriptions. Die fachlichen Parameter unterscheiden bei Ticks den Zeitraum und eine Begrenzung, bei Aggregaten Zeitraum und Periode. ticker ist ein separater Live-Kurs-Service; Markttiefe und Tagesstatistik sind fachliche Optionen.

8741.e128ffb893535158.js, Chart-Widget: Quelle kombiniert ausgewähltes Instrument, Handelsplatz, Zeitrahmen und Periode. Änderungen führen zu einer neuen reaktiven Historienabfrage. Das Ergebnis wird aus lastValue übernommen und um symbol, period bzw. lokale UI-Metadaten ergänzt. Die Chartkomponente verwendet aggregates und liest deren time-Wert zur Zoomsteuerung. Die amCharts-Serien werden mit time, open, high, low, close und volume konfiguriert. Damit ist das OHLCV-Modell auf der UI-/Servicegrenze nachgewiesen, jedoch nicht die vollständige rohe WebSocket-Antwort.

Auch Rendererwahl (Linie, Candlestick, Hollow Candles, OHLC) ist in der Chartkomponente sichtbar. Renderer und Indikatoren sind von der Datenbeschaffung getrennt zu modellieren. Die amCharts-Konfiguration ist keine Vorgabe für AiTrader.

## Zuordnung

| Legacy | Web-Client | AiTrader-Entwurf |
|---|---|---|
| HistAggregate.starttime | aggregates[].time | Candle.startTime |
| Open, High, Low, Close | open, high, low, close | Candle OHLC |
| volume | volume | Candle.volume |
| HistoryPeriod | period | AggregationPeriod |
| AbsoluteHistoryRange | range | TimeRange |
| Instrument + Exchange | instrumentExchangeId | ListingId |
| HistTick (LAST/BID/ASK) | tickHistory | HistoricalTick |

Zuordnungen sind semantische Kandidaten. Zeitformat/-einheit, Intervallgrenzen, Preispräzision, Volumeneinheit, Tick-Typen und Adjustierungen sind noch nicht verifiziert.

## Entwurf

HistoricalDataProvider als lesender Port, getrennt von LiveMarketDataProvider. Use Cases LoadCandles, LoadHistoricalTicks und SubscribeLiveQuotes. Chartzustand (Renderer, Periode, Zoom) ist nicht Bestandteil einer Candle. Fachliche Zeit/Preis-/Mengentypen unabhängig von JavaFX, JFreeChart oder React.

Testfälle mit synthetischen Daten: leere Historie, Handelspausen, Tageswechsel, Zeitumstellung, unvollständiges letztes Aggregat, verspätete Updates, Wechsel von Listing und Periode. Abruf-/Update-Semantik und serverseitig erlaubte Zeiträume/Perioden noch prüfen.
