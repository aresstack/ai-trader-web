# Laufzeitnachweis: Historische OHLCV-Daten und Candlestick-Overlay

Stand: 2026-12-15. Regulär angemeldeter WebTrader, Argos t1. Ergänzung zur Laufzeitanalyse der Marktdaten (2026-12-15-live-market-data-proof-of-concept.md). Der Nutzer hat ausdrücklich die Erweiterung des bestehenden temporären Overlays um einen eigenen Candlestick-Chart gewünscht.

## Beobachtete Ergebnisse

- Historische Aggregatdaten über den bereits vorhandenen lesenden Connector des ChartWidgets abgerufen; dieselbe Instrument-/Handelsplatzkombination wie im Kursdaten-Overlay (Deutsche Telekom, Frankfurt).
- Zeitraum mithilfe der vorhandenen Zeitraumlogik auf drei Kalendertage und Periodenlänge fünf Minuten gesetzt. Der tatsächlich generierte Zeitraum begann am 2026-12-11T23:00:00Z und endete bei now.
- Antwort enthält aggregates, expectedClosingTime, lastAggregateEndTime und period. Die Semantik der beiden zusätzlichen Zeitfelder ist noch nicht geprüft.
- aggregates enthielt 22 Einträge. Jeder verwendete Eintrag enthielt time, open, high, low, close und volume. time ist als Unix-Epoch-Millisekunden interpretierbar. Preise weisen in den beobachteten Werten Gleitkommaartefakte auf; Anzeige auf zwei Nachkommastellen gerundet, keine Änderung der empfangenen Daten.
- Erster Aggregatzeitpunkt 2026-12-14T07:00:00Z, letzter 2026-12-14T18:50:00Z. Keine künstlichen Kerzen für nicht gelieferte Intervalle erzeugt. Nicht abschließend geprüft, ob das Fehlen einzelner Intervalle grundsätzlich auf ausbleibende Umsätze oder andere Datenlücken zurückzuführen ist.
- Das eigene SVG-Overlay wurde innerhalb der vorhandenen AiTrader-Kursanzeige eingebaut. Sichtbarkeit, 22 Candlesticks und 22 Volumenbalken im DOM verifiziert. Kerzen zeigen Open, High, Low und Close; native SVG-Tooltips enthalten Zeit und OHLCV. Zeitachse komprimiert fehlende Intervalle; dies wird ausdrücklich gekennzeichnet.
- Historienabonnement nach erstem Datenstand beendet. Der historische Chart ist eine Momentaufnahme. Eine fortlaufende historische Aggregataktualisierung und Intervallwechsel wurden noch nicht getestet. Kein Auftrag und keine Handelsfunktion ausgelöst.

## Architekturfolgerung

HistoricalMarketDataProvider sollte vollständige Aggregatantworten inklusive Perioden- und Zeitmetadaten modellieren. Die Projektion in Chartdaten bleibt getrennt vom Provider. Preispräzision, Lückenbehandlung und Zeitzonen sind explizite Darstellungs- bzw. Domänenentscheidungen. Echte Zeitachsen und komprimierte Handelszeitachsen dürfen nicht verwechselt werden. Tests mit synthetischen OHLCV-Daten für Doji, steigende/fallende Kerzen, Lücken, Nullvolumen und fehlerhafte Daten sind vorzusehen.

Der Browser-Prototyp ist keine öffentliche API und kein eigenständiger Java-Client. Er verwendet die bestehende Anwendung. Keine Zugangsdaten, personenbezogenen Depotdaten oder vollständigen Kursdatensätze im Repository gespeichert. Unterstützte externe Schnittstelle und Datenrechte bleiben zu klären. Keine dauerhafte Installation im Browser.
