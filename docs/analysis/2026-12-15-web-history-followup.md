# WebTrader-Folgeanalyse: Time & Sales und Historie/Live

Stand: 2026-12-15. Fortsetzung von [Legacy-Historienanalyse](2026-12-15-history-live-analysis.md). Der dort dokumentierte Argos-Blocker ist für diesen Durchgang behoben: Nutzer hat den WebTrader erneut regulär geöffnet; Titel PT - Mein Depot, Origin protrader.comdirect.de. Ausschließlich statische JS-Ressourcen ausgewertet, keine persönlichen Depotwerte, Sessiongeheimnisse oder Handelsoperationen.

## Quellen und Nachvollziehbarkeit

- main.db9aada47c70ba74.js: Widget-Registry (timeAndSales, TimeAndSalesWidgetModule), Service-Abstraktion, Zeitrahmen, Subscription-Verarbeitung.
- runtime.48f411818b764e9f.js: Zuordnung des Lazy-Chunks 5051 zum Hash 34d3a9dcf99d05b1.
- 5051.34d3a9dcf99d05b1.js: aus der Modulzuordnung ermittelte statische Ressource, HTTP 200, 10537 Zeichen, Webpack-Modul 95051. Nicht in der anfänglichen Resource-Timing-Liste vorhanden.
- common.2b249813a18cccca.js, Modul 40299: Zeitrahmen-Helfer.
- 8741.e128ffb893535158.js: Chartprojektion, updateList, OHLCV-Vergleich, amCharts-Indikatoren.

## Ergebnisse

- [Web Time & Sales](../domain/time-and-sales-web.md): tatsächlicher Widget-Datenfluss, 2000er Abfragelimit, Zeitrahmen, Tick-Felder und Vergleich mit Legacy.
- [Web Historie/Live](../domain/history-live-web.md): laufende JSON-Subscriptions, Snapshot-Rekonstruktion, Chart-Abgleich, Unterschiede zum HistoryCache und zum Legacy-VWAP.
- [Web: Depot, Orders, Benachrichtigungen – erste Inventur](web-account-order-notice-inventory.md): statische UI-Felder und Modellgrenzen, noch kein vollständiger Legacy-Abgleich.

Der neue Web-Befund ergänzt die vorherigen Dokumente, die den damaligen Stand vor der Wiederöffnung festhalten. Keine Behauptung, dass alle Tick-Typen, Aggressorseiten, Sequenzen oder Fehlerfälle aus der Web-API bekannt sind. Die serverinterne Historie-/Live-Zusammenführung bleibt ungeklärt. Keine unabhängigen API-Aufrufe, keine Build- oder Laufzeittests des AiTrader; ausschließlich Markdown-Dokumentation.

Nächster Fokus: Legacy- und Web-Modelle für Depot, Orderhistorie und Alerts systematisch zuordnen. In allen Bereichen unterstützten API-Zugang und Datenrechte separat klären.
