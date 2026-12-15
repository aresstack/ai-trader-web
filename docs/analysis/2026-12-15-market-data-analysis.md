# Analysefortschritt: Instrumente, Live-Kurse und Markttiefe

Stand: 2026-12-15. Fortsetzung der [vorherigen Analyse](2026-12-15-use-case-analysis.md).

Neu untersucht wurden Instrument.java, InstrumentExchange.java, MDProvider.java, QSMDProvider.java, SubscriptionLevel.java, TickUpdates.java, TickerListener.java und TickerL2Book.java auf dev sowie die geladenen WebTrader-Bundles main.db9aada47c70ba74.js, 4472.b1fc9e86ba500ea2.js, 1995.016fbb0d66934f30.js, 9554.473c7c04fb5f3e56.js und 2345.741a7f36b5bfe3ac.js.

- [Instrumente – Detailabgleich](../domain/instruments-detail.md): Preisfaktor, Preisstufen, Handelsplatzidentität und Marktdaten-/Handelsfähigkeit.
- [Echtzeitkurse](../domain/market-data.md): Provider-Abstraktion, Lifecycle, Bid/Ask/Last und Tagesdaten.
- [Markttiefe](../domain/order-book.md): identische mathematische Berechnung der kumulierten Mengen und Preise im Legacy- und Web-Client, einschließlich Preis-0-Sonderfall.

Die identische Formel belegt gemeinsame fachliche Logik auf Clientebene, nicht identische Backend-Implementierung oder Wire-Payloads. Alle Web-Befunde beruhen auf statischer Untersuchung der vom regulären Browser geladenen Module. Keine unabhängige Verbindung, keine privaten Payloads, keine Live-Ordertests; ausschließlich Dokumentation geändert.

Nächster Fokus: Time & Sales, HistoryManager und Verbindung von Historie mit Live-Updates; danach Depot, Orderhistorie und Alerts. Unterstützten Zugang und Datenrechte weiterhin klären.
