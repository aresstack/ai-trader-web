# TBMX Shared Worker – verifizierter Transport-Lebenszyklus

Quelle: vom Nutzer exportierter Quellcode tbmx-shared-worker.js.7992650f35cbbb6f.js, 9638 physische Zeilen (403463 Zeichen), 2026-12-15. Statische Analyse, keine echten WebSocket-Frames aufgezeichnet. Kein Herstellerbundle, keine Zugangsdaten, keine Konto- oder Orderdaten übernommen.

## Befunde

- Zeilen 4829–4886: Der Connector besitzt eine explizite Verbindungsphase, standardmäßig disconnected, connecting, connect-sent, ready, disposed. WebSocket wird im Worker aufgebaut. Angeforderte Protokollversion 79; binaryType arraybuffer.
- Zeilen 4976–4990: Textnachrichten direkt, ArrayBuffer mittels TextDecoder verarbeitet; kein Beleg für Protobuf.
- Zeilen 5008–5040: Verbindungsverlust löscht die vorherige Textbasis jedes Abonnements. Bereits gesendete One-Shot-Requests erhalten einen Fehler; dauerhafte Subscriptions werden beim Erreichen von ready erneut angemeldet. Nicht mit serverseitig garantierter Exactly-once-Verarbeitung verwechseln.
- Zeilen 5067–5168: Vollständige Werte, Deltas, Abschluss und Fehler sind separate Nachrichtenarten. Delta-Rekonstruktion arbeitet auf der vorherigen Zeichenkette, nicht auf einem JSON-Objektbaum; sie prüft die konsumierte Länge. Anschließend erfolgt typabhängige Deserialisierung als Text, Zahl oder JSON. Ohne Ausgangswert ist ein Delta ein Fehler.
- Zeilen 4925–4948: Latenzprobe im 10-Sekunden-Takt mit separater Latenzberichterstattung.
- Zeilen 9110–9218: Worker verwaltet pro UI-Instanz die Zuordnung zwischen UI- und Worker-Subscription-IDs. Inaktive Instanzen puffern je Subscription das letzte Update sowie Abschluss/Fehler; keine vollständige Ereignishistorie. Heartbeat jede Sekunde, Entfernung bei ausbleibender Antwort länger als fünf Minuten.
- Zeilen 9390–9417: Wenn keine Instanz aktiv ist, kann der Worker eine verzögerte Trennung planen; aktive Instanzen und Verbindungslebenszyklus getrennt betrachten.
- Zeilen 9510–9638: Management- und Subscription-Ereignisse werden an die zuständigen UI-Instanzen weitergereicht. Einstellungen verfügen über separate Subscription und Speicherung. Worker-Einstieg über onconnect.

## Auswirkungen auf AiTrader

Brokerneutrale ConnectionState, SubscriptionLifecycle, Snapshot/Delta-Decoder, EventDispatcher und RequestOutcome getrennt halten. Für lesende Abonnements Wiederherstellung und neue Ausgangswerte berücksichtigen. Ein Verbindungsfehler nach einer mutierenden Anfrage bedeutet nicht, dass die Aktion serverseitig nicht ausgeführt wurde; niemals automatisch wiederholen. Synthetische Tests für Snapshot, ungültiges Delta, Disconnect, Wiederverbindung, parallele Abonnements, Abschluss und unbekannten Request-Ausgang vorsehen.

## Grenzen

Edge und Firefox zeigten im jeweiligen Netzwerkmonitor keine WebSocket-Verbindung. Der Nutzer bestätigte den laufenden Shared Worker über die Edge-Inspect-Ansicht und stellte den statischen Quellcode bereit. Ursache des fehlenden Netzwerkmonitor-Eintrags nicht abschließend verifiziert. Laufzeitprotokoll, tatsächliche Antwortschemata, unterstützter externer API-Zugang und Datenrechte bleiben offen. Keine Order nötig, keine Änderungen am Anwendungscode. Weiterführende Implementierung zunächst mit synthetischen Testdaten und offiziell unterstütztem Adapter.
