# Analysefortschritt: Time & Sales, Historie und Live-Daten

Stand: 2026-12-15. Fortsetzung der [Marktdatenanalyse](2026-12-15-market-data-analysis.md).

Neu untersucht wurden HistoryManager, HistoryCache, AbstractHistory, TickHistory, AggregateHistory, HistTick, TickDate, ImmutableHistAggregate, HistReply, HistoryListener, LiveTickProvider, FeedableHistory, TimeSalesModel und AiTraderTimeSalesPanel im dev-Branch.

Ergebnisse:
- [Time & Sales](../domain/time-and-sales.md): vorhandene Ereignisidentität, fortgeschriebene Quote-Zustände, mehrere Handelsplätze und bereits implementierter VWAP pro Historie dokumentiert. Entwürfe für unabhängige Eventprojektion und Indikatoren.
- [Historie/Live](../domain/history-live-integration.md): bestehende Live-Referenzzählung, Gap-Fill, Cache und Aggregation sowie Grenzen der Duplikat- und Fehlerbehandlung dokumentiert.

Blocker: Argos meldete Unknown tab t1. Der WebTrader wurde in diesem Durchgang nicht erneut angemeldet. Daher keine neuen verifizierten Web-Befunde für diese beiden Themen; vorhandene Dokumentation als Vergleichsbasis, nicht als Nachweis vollständiger Kompatibilität.

Nächster Fokus: Web-Abgleich von Time & Sales und Historie/Live-Übergang nach regulärer Browseröffnung; bis dahin können die Legacy-Modelle von Depot, Orderhistorie und Alerts weiter untersucht werden. API-Zugang und Datenrechte sind offen. Keine Anwendung geändert, keine Laufzeittests, keine privaten Payloads oder Handelsoperationen.
