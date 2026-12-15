# Fachdomäne und Modellzuordnung

Stand: 2026-12-15. Entwurf, keine fertige Domänenspezifikation.

## Leitgedanke

Fachliche Konzepte sind langlebiger als Clienttechnologie und Transport. Alte Java- und neue Web-Modelle sind Informationsquellen, nicht automatisch AiTrader-Domainklassen. Ein Anti-Corruption Layer übersetzt Anbietermodelle in eigene Typen.

| Fachlicher Bereich | Legacy-Konzept | Web-Konzept (beobachtet) | AiTrader-Entwurf |
|---|---|---|---|
| Instrumente | Instrument, InstrumentExchange | instrument, instrumentExchange | Instrument, TradingVenue, Listing |
| Marktdaten | Ticker, QuoteEntry | ticker | Quote, Tick, Trade |
| Markttiefe | L2Tick, QSMDProvider | ticker / marketDepth | MarketDepth, PriceLevel |
| Historie | HistTick, HistAggregate, HistoryPeriod | tickHistory, aggregateHistory | HistoricalTick, Candle, TimeRange |
| Nachrichten | NewsListener, News | newsItems, newsItem, newsBody | NewsHeadline, NewsArticle, NewsSource |
| Depot | Portfolio, Account | portfolio, accountIds, cash | Portfolio, Position, Account |
| Orders | Order, OrderExec, OrderState | order, orders | Order, Execution, OrderStatus |
| Benachrichtigungen | Alerts / Events | monitor, notice | Alert, Notification |
| Analyse | Chart-Aggregation, Indikatoren | Chart-Ansicht | Indicator, TimeSeries |
| Watchlist | Quote-Tabellen | Watchlist-Widget | Watchlist, WatchlistEntry |

Zuordnungen sind Kandidaten; insbesondere Listing-ID, ISIN, Instrument-ID und Handelsplatz-ID dürfen nicht als austauschbar vorausgesetzt werden. Markt-Orderbuch und eigene Orderhistorie getrennt modellieren.

## Nachrichten als erstes Beispiel

| Legacy-Feld | Web-Feld | Bewertung |
|---|---|---|
| headline | headline | Namensgleichheit, Typ noch zu verifizieren |
| modified | modifiedTime | plausible semantische Zuordnung |
| source | sourceId | Zuordnung und Auflösung offen |
| country | countryIds | Kardinalität unterschiedlich |
| isins | instrumentIds | keine bestätigte Identität |

Erstellungsdatum und Änderungsdatum trennen; Zeitzonen, Provider-IDs, Textformat und Rechte prüfen. Artikeltext und Überschrift getrennt abrufen; leere Liste, Laden, Fehler und Erfolg sind unterschiedliche Zustände.

## Modellierungsprinzipien

- Fachliche Grenzen erst anhand Use Cases, Invarianten und Datenverantwortung validieren; Tabelle ist kein Nachweis fertiger Bounded Contexts.
- Geld/Preise, Währung, Mengen, Zeit und Identitäten explizit modellieren. Präzision und Einheiten pro Provider prüfen.
- Datenabonnement ist ein eigener Lebenszyklus, kein UI-Detail. Snapshot, Updates, Verbindungszustand und Fehler unterscheiden.
- Brokerfähigkeiten und Einschränkungen über Ports/Capabilities ausdrücken, nicht die kleinste gemeinsame Schnittmenge erzwingen.
- Eigene Orderzustände erst anhand dokumentierter Zustandsübergänge und unterstützter Testumgebungen modellieren.
