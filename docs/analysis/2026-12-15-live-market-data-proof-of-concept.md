# Laufzeitnachweis: Instrumente, Kursdaten und Browser-Overlay

Stand: 2026-12-15. Regulär angemeldeter WebTrader im Argos-Tab t1. Ergänzt den Laufzeitnachweis für Nachrichten (2026-12-15-live-news-proof-of-concept.md). Quellen: main.db9aada47c70ba74.js, ChartWidget 8741.e128ffb893535158.js, vorhandene ChartWidget-Instanz und deren Connector. Keine unabhängige Anmeldung, keine neuen WebSocket-Verbindungen, keine Konto- oder Orderdaten gelesen oder verändert.

## Verifizierte lesende Funktionen

- Instrumentensuche mit einer bekannten ISIN ergab eine Liste mit der Instrument-ID als String.
- Instrumentenservice lieferte Stammdaten mit u.a. id, wkn, name, exchangeIds, priceFactor, cfi, legacyTypeChar, shortName, homeSymbol, homeNsin, volatilityPercent1M, volatilityPercent30D, typeId, industry, sector, countryId, country, company, marketCap und lastDividend. Die Existenz dieser Felder in einer Antwort belegt nicht deren allgemeine Pflicht oder vollständige Semantik.
- Das gesuchte Instrument Deutsche Telekom war an mehreren Handelsplätzen verfügbar, einschließlich Frankfurt. Die vorhandene Anwendung bildet die Listing-ID aus Instrument und Handelsplatz mittels ihres eigenen Hilfsverfahrens. Für dieses Beispiel resultierte eine punktgetrennte ID. Dies nicht ungeprüft als universelle Identitätsregel behandeln.
- Der Listing-Service lieferte exchangeId, instrumentSymbol, exchange, currency und priceSteps; currency enthielt id und name.
- Der Ticker-Service lieferte die Felder qualityId, pre, last, bid, ask, open, high, low, dayTotalSize. Die beobachteten Quote-Einträge enthielten jeweils time (Epoch-Millisekunden), price (Number) und size (Number). Bid, Ask und Last besaßen unterschiedliche Zeitstempel. qualityId war realtime; dies bedeutet nicht, dass zu jeder Uhrzeit ein aktueller Umsatz vorhanden ist.
- Bei der Betrachtung außerhalb der Handelszeit enthielt die Antwort einen älteren letzten Umsatz. Datenempfangszeit, Kurszeit und Qualitätskennzeichen getrennt behandeln.

## Browser-Prototyp

Auf Nutzerwunsch wurde ein temporäres, als AiTrader-Demo gekennzeichnetes Overlay in die bestehende Seite eingefügt. Es zeigt Instrument, Handelsplatz, Währung, letzten Kurs, relative Veränderung gegenüber pre, Bid, Ask, Open, High, Low, Tagesvolumen, Umsatzzeit und Datenqualitätskennzeichen. Die angezeigte prozentuale Veränderung wurde aus last/pre berechnet. Es handelt sich nicht um eine verifizierte allgemeine Definition der Tagesperformance.

Die sichtbare Existenz des Overlays und der empfangene Datenstand wurden im Browser geprüft. Eine Subscription aktualisiert die Anzeige; sie wird nach fünf Minuten, beim Schließen des Overlays, dessen Entfernung oder beim Verlassen der Seite beendet. Eine zweite Kursaktualisierung wurde nicht beobachtet. Das Overlay enthält keine Handelsfunktionen, keine dauerhafte Installation und keine Änderung der ProTrader-Einstellungen.

## Architektur und Grenzen

Die regulär angemeldete Anwendung stellt für Marktdaten einen nutzbaren Laufzeit-Datenservice bereit. Zugriff über produktionsspezifische Angular-Interna ist versionsabhängig und keine bestätigte öffentliche API. Ein unabhängiger Java-Client, externe Zugriffserlaubnis, Datenlizenz und Wire-Protokoll bleiben offen. Keine vollständigen Herstellerobjekte oder historischen Kurswerte ins Repository übernommen. Nächste lesende Laufzeittests: historische OHLCV-Aggregate und Tick-Historie, Markttiefe, beobachtete Aktualisierungen und deren Zeitbezug. Kein realer Handel erforderlich.
