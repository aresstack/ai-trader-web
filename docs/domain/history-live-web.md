# WebTrader – fortlaufende Historien-Subscriptions und Chartprojektion

Stand: 2026-12-15. Ergänzung zu [Legacy-Historie/Live](history-live-integration.md) und [Chart-Daten](historical-data.md). Statische Codeanalyse der in der [Folgeanalyse](../analysis/2026-12-15-web-history-followup.md) genannten Bundles.

## Datenstrom

Im Hauptbundle nutzen tickHistory und aggregateHistory dieselbe shareableJson-Abstraktion. Diese ist als fortlaufendes, teilbares Abonnement konfiguriert (oneShot=false). Gemeinsame fachliche Topics werden über eine Sharing-Komponente verwaltet; die nicht teilbare Variante nutzt RefCount-Semantik mit Reset beim letzten Verbraucher. Die empfangenen Werte werden nach erfolgreicher Rekonstruktion als lastValue an die UI weitergegeben.

Die Kommunikationsschicht unterscheidet vollständige Werte und Text-Deltas. Ein Delta wird zunächst auf die zuvor gespeicherte Textrepräsentation angewendet und danach als fachlicher Wert des erwarteten Typs verarbeitet (z.B. JSON). Fehlt die Basis oder ist das Delta fehlerhaft, entsteht ein Protokollfehler. Bei Verbindungsverlust wird die gespeicherte Basis verworfen. Ein Transport-Delta ist folglich nicht automatisch ein fachliches Trade- oder Candle-Ereignis. Keine unabhängige Verbindung oder Rekonstruktion realer Netzwerkpayloads durchgeführt.

## Chart

8741.e128ffb893535158.js kombiniert Instrument/Handelsplatz, Zeitrahmen und Aggregationsperiode. Die Chartkomponente abonniert aggregateHistory, übernimmt lastValue.aggregates und ergänzt lokale Symbol-/Perioden-/Topic-Information. Bei geänderter lokaler Topic-ID wird die amCharts-Instanz verworfen. Die UI erhält vollständige fachliche Aggregatlisten nach der Transport-Rekonstruktion.

updateList synchronisiert die vorhandene Preis- und Volumenserie mit der neuen Aggregatliste:
- Initial leere Serie oder kürzere Eingangsliste: vollständige Ersetzung.
- Andernfalls ältere Anfangselemente anhand time entfernen, vorhandene Elemente positionsweise prüfen, abweichende ersetzen, weitere anhängen.
- Gleichheit vergleicht time, open, high, low, close und volume.
- Dieselbe Listenabgleichslogik wird für Preis- und Volumenserie verwendet.

Das Widget führt dabei keine neue Candle aus einzelnen Live-Trades zusammen und addiert kein empfangenes Aggregatvolumen auf das bestehende. Wie genau der Anbieter die Aggregate serverseitig erzeugt und ob er alle Live-Ereignisse lückenfrei berücksichtigt, ist nicht nachgewiesen. Die konkrete Listenabgleichsschleife sollte auch nicht ungeprüft übernommen werden (z.B. beim Entfernen mehrerer Anfangselemente).

## Abgleich mit Legacy

Legacy HistoryCache verbindet explizite historische Abschnitte mit einem lokalen LiveTickProvider und fordert bei Bedarf eine Lücke nach. Der Web-Chart nutzt dagegen ein laufendes Aggregat-Abonnement als eine Datenquelle für die Darstellung. Beim Time-&-Sales-Widget wird entsprechend ein laufendes Tick-Abonnement verwendet. Die beiden Konzepte sind für AiTrader unterschiedliche Providerfähigkeiten, nicht zwei verpflichtend zu kombinierende Wege.

Vorschlag: HistoricalDataProvider unterstützt optional fortlaufende aktualisierte Historien-Snapshots. HistoryLiveCoordinator wird nur benötigt, wenn ein Anbieter getrennte Quellen tatsächlich zusammenführen lässt. Provider-Snapshots ersetzen ihren abgedeckten Bereich; nur verifizierte fachliche Inkremente dürfen addiert werden.

## VWAP: zwei unterschiedliche Varianten

Legacy TimeSalesModel verarbeitet LAST-Ereignisse mit Preis und ausgeführter Menge und akkumuliert über die geladene Historie.

Das Web-Chartbundle enthält einen amCharts-VWAP-Indikator mit konfigurierbarem Preisfeld und Periode. Die beobachteten Theme-Vorgaben sind hlc/3 und 30 Perioden. Die Implementierung verwendet Preiswert der Chartserie und zugehöriges Volumen sowie eine rollierende Summe (älteste Beiträge werden nach Ablauf der Periode entfernt). Das ist ein aggregatbasierter Indikator mit konfigurierbarem Fenster, nicht automatisch ein exakter tickbasierter VWAP. Die tatsächliche Nutzerkonfiguration wurde nicht gelesen.

AiTrader soll TickVwap und CandleBasedVwap unterscheiden, Preisbasis, Fenster und Datenabdeckung explizit dokumentieren. HLC/3 ist der typische Preis aus High, Low und Close; er ist nicht zwingend der tatsächliche volumengewichtete Preis aller Trades einer Candle.

## Noch offen

Vollständiges Antwortschema, Zeit-/Sequenzauflösung, Servergrenzen, Fehler-/Reconnect-Verhalten und Vollständigkeit der Daten bei einem laufenden Historienabonnement. Statische Clientbefunde ersetzen keine verifizierte unterstützte Schnittstelle.
