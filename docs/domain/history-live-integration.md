# Übergang von Historie zu Live-Daten

Stand: 2026-12-15. Statische Legacy-Codeanalyse; keine Ausführungstests.

## Quellen

Unter app/src/main/java/de/xtpro/toolkit/history/:
- HistoryCache.java (627f7b2003f4a3bac856fdc75282b560679ccc75)
- HistoryManager.java (1d0c889bcdf38ae71de0fc238b89f4d6800f5462)
- AbstractHistory.java (9ccf30291dbbbb074b87c24bea21b45b449dacb3)
- TickHistory.java (b9c506c524f5ad3689460b3852b5cb9ad0242b29)
- AggregateHistory.java (c8a1fd72dc22b892128e56208332013357b95238)
- ImmutableHistAggregate.java (5ee9e2890314af2ff59008c9452b32d6ef46f744)
- HistReply.java (dadff5174f9df45027b73046ff592a55321b7b2a)
- HistoryListener.java (29efabc93764502da58aa4d514cd35aaf5feee51)
- LiveTickProvider.java (6aa7856dedca6c1be619e0ff738029d1f9a74cea)

## Befund: historischer Cache mit Live-Anschluss

HistoryCache.requestHistory erzeugt eine FeedableHistory. Für einen Bereich mit Ende NOW erhöht er die Anzahl der Live-Nutzer und meldet beim ersten Nutzer den Cache beim LiveTickProvider an. Wenn noch kein Live-Tick vorliegt, wird die History für den späteren Anschluss vorgemerkt. startChunk fordert historische Abschnitte an; bei schon vorhandenem Live-Feed endet der historische Request am Start dieses Feeds.

addLiveHistTick erzeugt beim ersten Tick eine Live-Tick-History ab dessen TickDate bis NOW. checkDelayed vergleicht das Ende der letzten historischen Quelle mit dem Start der Live-History. Bei positiver Lücke fordert es einen zusätzlichen historischen Abschnitt an (Start gegebenenfalls auf Periodengrenze zurückgesetzt). Bei Überlappung wird eine Warnung geschrieben. Anschließend wird die Live-History als Quelle verbunden.

AbstractHistory verwaltet Quellen und deren Abschluss. Sobald wartende Quellen abgeschlossen sind, übernimmt complete/leechSources deren Einträge. Laufende Quellen bleiben als Listener angebunden; bei EXTENDED und waiting=0 wird der letzte neue Eintrag übernommen. HistReply enthält Daten und lastTime oder einen Fehler. Die Behandlung des letzten historischen Eintrags nutzt lastTime als möglichen Zeitbezug. Der Fehlerpfad loggt und meldet ebenfalls COMPLETED: Abschluss ist damit nicht automatisch fachlicher Erfolg.

releaseHistory reduziert bei offenen Live-Bereichen die Nutzerzahl. Beim letzten Nutzer wird die vorhandene Live-History, soweit möglich, zu einem zeitlich begrenzten Cache-Abschnitt und der Live-Listener entfernt.

HistoryManager koordiniert Provider, Zeitraum, Periode, Ladezustand und Listener. Startzeiten werden auf Periodengrenzen ausgerichtet. Alte History-Instanzen werden freigegeben; der Listener ignoriert Ereignisse, wenn die Quelle nicht der aktuell ausgewählten History entspricht.

## Überlappung und verspätete Daten

TickHistory.add akzeptiert nur angeforderte Typen. Bei einem Bereich, dessen Start nicht NOW ist, werden Einträge vor Bereichsstart oder vor lastDate abgewiesen. Bei identischem TickDate wird in den zuletzt gleichzeitigen Einträgen nach demselben Typ gesucht und bei Treffer ATLAST zurückgegeben. Unterschiedliche Typen zum selben TickDate sind möglich. Eine Endgrenze wird in diesem Pfad geprüft. Für Bereiche mit Start NOW liegt diese Prüfgruppe nicht im ausgeführten Pfad. Die Strategie ist daher kein allgemeiner Deduplicator und keine vollständige Unterstützung verspäteter Ereignisse. Eine Korrektur mit gleichem Zeitstempel und Typ kann unterdrückt werden.

AggregateHistory akzeptiert für lokale Tick-Aggregation ausschließlich LAST. Innerhalb des aktuellen Aggregationsintervalls wird ein Tick nur bei strikt neuerem TickDate hinzugefügt. Open bleibt unverändert, High/Low werden aktualisiert, Close wird auf den letzten akzeptierten Preis gesetzt und Volumen addiert. Ein Tick im nächsten Intervall erzeugt ein neues Aggregat. Bei historischen Aggregaten mit gleichem Start kann ein neuerer Stand das letzte Aggregat ersetzen; ein nachfolgendes nicht überlappendes Teilaggregat innerhalb des Intervalls kann hinzugerechnet werden. Zeitgrenzen sind kalender-/periodenabhängig.

Die Legacy-Implementierung schützt bestimmte Überlappungsfälle, garantiert aber weder vollständige Lückenfreiheit noch Korrektheit bei beliebig verspäteten oder korrigierten Ereignissen. Die Endgrenzenprüfungen in TickHistory und AggregateHistory sind zudem nicht identisch. Keine Übernahme als allgemeiner fachlicher Vertrag ohne Tests.

## Vorschlag für AiTrader

Getrennte Bausteine: HistoricalDataProvider, LiveMarketDataProvider, HistoryLiveCoordinator, EventIdentityPolicy, CandleAggregator und HistoryProjection. Die Provider bleiben austauschbar; Merge-Strategien sind abhängig von verifizierten Anbieterfähigkeiten. Eine UI bekommt Snapshots und fachliche Änderungen, nicht die Verantwortung für die Zusammenführung.

Vorgeschlagener Ablauf:
1. Live-Feed abonnieren und frühe Ereignisse puffern.
2. Historischen Bereich bis zu einer belegbaren Übergabemarke beziehen.
3. Überlappung anhand verlässlicher Identität oder providerdefinierter Grenzsemantik behandeln; gegebenenfalls Lücke nachladen.
4. Historische und gepufferte Daten in deterministischer Reihenfolge verarbeiten.
5. Live-Updates weitergeben; Zustand und Datenqualität explizit markieren.
6. Bei Verbindungsverlust resynchronisieren und bekannte Lücken offen ausweisen.

Eine garantierte lückenfreie Übergabe setzt passende Serverdaten (z.B. konsistenten Snapshot, Replay oder Sequenz) voraus; rein clientseitig nicht immer erreichbar. Aggregat-Feed und lokales Tick-Aggregat dürfen nicht unkontrolliert zusammenaddiert werden. Korrekturstrategie für späte Ticks ausdrücklich festlegen (z.B. bounded reorder buffer, Neuberechnung oder Qualitätswarnung). Kein Volumen doppelt zählen.

## Zu prüfende Risiken

- AbstractHistory.histReceived meldet auch Fehler als COMPLETED; explizite Success/Error-Unterscheidung im Core.
- TickHistory behandelt gleiche Zeit/Typ als Duplikat im genannten Pfad, ohne vollständigen Feldvergleich.
- HistoryManager beendet waiting bei Änderungen der aktuellen History; Completion und Datenverfügbarkeit sind getrennte Zustände.
- ImmutableHistAggregate.compareTo verengt die Differenz zweier long-Zeiten auf int; Überlauf bei größeren Abständen möglich.
- TickDate.compareTo subtrahiert uniquifier-Werte als int; bei Extremwerten Überlaufrisiko.
- Tests für Snapshot/Updates, Abbruch, Listenerfreigabe, Datenlücken und Tages-/Periodengrenzen fehlen in dieser Untersuchung.

## Web-Gegenüberstellung

Vorherige Befunde in historical-data.md: tickHistory/aggregateHistory, lastValue, aggregates und OHLCV-Felder; Chart-UI wechselt den Datenstrom bei Listing-/Zeitraum-/Periodenwechsel. Ob das Web-Backend selbst Historie und Live-Daten konsistent zusammenführt oder der Web-Client weitere Merge-Regeln hat, bleibt offen. Der Argos-Tab war bei dieser Untersuchung nicht mehr verfügbar. Keine Rohpayloads erfasst und keine unabhängigen API-Anfragen vorgenommen.
