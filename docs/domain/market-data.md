# Echtzeitkurse und Marktdaten

Stand: 2026-12-15. Statische Clientanalyse, keine produktive API-Integration. Quellenkontext: [Analyseübersicht](../analysis/README.md).

## Legacy-Provider und Lebenszyklus

Quellen unter app/src/main/java/de/xtpro/xtpclient/application/core/marketdata/ auf dev:

| Klasse | Blob | Befund |
|---|---|---|
| MDProvider | 4bb81f44d2aaaeeb85fba1c5e72bcc2b99dc79ab | Port für L2-Snapshot, Wechsel der Subscription-Stufe und HistProvider-Erzeugung |
| SubscriptionLevel | fe4c2bc52b2e63954064365272155d483e85725a | NONE, L1, L2 |
| QSMDProvider | 1c685c70325bc3145066030fccb3a6893c8cf1df | Delegiert an QuoteNetHandler; von NONE nach L2 werden L1 und L2 bestellt; von L2 nach L1 nur L2 abbestellt; von L2 nach NONE L1 abbestellt |
| TickUpdates | 7fd6f172e913158019351459edef1854ff4c58b0 | Listing-ID, L1/L2-Completion, Feedstatus, Handelsphase, Tagesvolumen, L1-Ticks, L2-Bid/Ask-Updates, Clear-Flags und separate Snapshot-Maps |
| TickerListener | 6fecc014e2b1ee09d4026038897683945d9e921e | Änderungsmaske für Bid/Ask/Last, Phase, Tagesdaten, L2 und Subscription-Completion; BitSets für veränderte Buchzeilen |

MDProvider ist bereits eine technische Abstraktion, aber an Herstellerklassen gekoppelt. QSMDProvider gibt bei den gezeigten Wechseln true zurück; das ist keine Bestätigung der serverseitigen Freischaltung. Die getrennten Completion-Ereignisse sind daher wichtig. Der von ihm erzeugte QSHistProvider unterscheidet historische Ticks und Aggregate.

## Web-Modell

main.db9aada47c70ba74.js: ticker ist ein JSON-basiertes Abonnement; die UI unterscheidet subTicker und subTickerWithDepth. Letzteres verwendet in der untersuchten Komponente die Markttiefe 10. Das ist eine Client-Vorgabe, kein nachgewiesenes Serverlimit. Tagesstatistiken werden angefordert.

4472.b1fc9e86ba500ea2.js (Watchlist): Das Ticker-Objekt lastValue wird in last, bid, ask, pre, open, high, low, dayTotalSize zerlegt. last, bid und ask liefern jeweils optionale price, size, time; pre/open/high/low werden für die Darstellung über price ausgewertet. Absolute Änderung wird aus last.price minus pre.price berechnet; relative Änderung als 100 mal diese Differenz geteilt durch pre.price. Die UI-Implementierung prüft Existenz der beiden Objekte, nicht explizit einen von null verschiedenen Referenzpreis. AiTrader soll diese Randfälle ausdrücklich modellieren.

1995.016fbb0d66934f30.js: bidBook und askBook befinden sich im Ticker-Objekt. Falls eine Buchseite leer/fehlend ist und ein entsprechender L1-Kurs vorliegt, bildet die UI daraus eine einzelne Zeile. Dies darf nicht als vollständiger L2-Snapshot interpretiert werden. Details siehe [Markttiefe](order-book.md).

## Fachlicher Abgleich

| Legacy | Web-Service-/UI-Modell | AiTrader-Entwurf |
|---|---|---|
| HistTick / Ticker | last, bid, ask mit price, size, time | TradeTick / QuoteSide |
| Tagesdaten | pre, open, high, low, dayTotalSize | DayStatistics |
| InstrumentExchange | kombinierte Instrument-/Handelsplatz-ID | ListingId |
| SubscriptionLevel / Completion | reaktive Ticker-Subscription, optionale Markttiefe | SubscriptionCapabilities, FeedState |
| L2-Snapshot und TickUpdates | bidBook, askBook | MarketDepthSnapshot, MarketDepthChange |

Die Benennung last bedeutet nicht ohne weitere Prüfung zwingend letzter ausgeführter Handel; der Legacy-Listener unterscheidet LAST und LAST_TRADE. Semantik, Zeit-/Mengeneinheiten, Datentypen, Stale-Status und Berechtigungen prüfen.

## Architekturentwurf

LiveMarketDataProvider liefert fachliche Snapshots/Updates und explizite Zustände. Historie bleibt ein separater Port. SubscriptionHandle besitzt einen klaren Lebenszyklus; gemeinsame Abonnements nach Listing, Fähigkeit und Nutzerberechtigung koordinieren. Ein verspäteter Callback darf eine inzwischen geschlossene oder ersetzte Subscription nicht reaktivieren. Keine Kopplung an UI-Thread oder Renderer im Core.

Synthetische Tests: L1/L2-Wechsel, mehrere Verbraucher eines Listings, leere Werte, Preis null, veraltete Kurse, Feed-Ausfall, Wiederverbindung, explizite Completion, veralteter Callback, Tageswechsel und fehlende L2-Rechte. Vollständiges Wire-Schema und reale Delta-/Snapshot-Semantik bleiben ungeklärt.
