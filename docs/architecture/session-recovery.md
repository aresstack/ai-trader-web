# Sitzungsstabilität und Wiederverbindung

Stand: 2026-12-19 (Ticket #13). Ergänzt den Keep-alive aus f4417e7.

## Trennungsursachen

`DisconnectReason` (core, `application.port`) unterscheidet, warum eine Brokersitzung endet:

| Ursache | Erkennung (TBMX/comdirect) | Folge |
| --- | --- | --- |
| `USER_REQUESTED` | `close()` durch den Benutzer | keine Wiederverbindung |
| `TRANSPORT_ERROR` | Transportfehler, unbeantwortete Latenzprobe, Close-Code 1001/1006/1011–1013, Handshake HTTP 5xx | automatische Wiederaufnahme mit der bestehenden Anmeldung |
| `AUTHENTICATION_EXPIRED` | Handshake HTTP 401/403, Close-Code 1008/4401/4403 oder Grund mit „auth/login/expired“, Keep-alive leitet zur Anmeldung um | neue Anmeldung durch den Benutzer |
| `SERVER_CLOSED` | jeder andere Close des Servers, z. B. Code 1000 „Session closed by User“ | neue Anmeldung durch den Benutzer; die bewusst beendete Sitzung wird nicht umgangen |

Der Close-Grund des Servers wird nur zur Einordnung gelesen und nie protokolliert.

## Ablauf

`SessionRecovery` (core, ohne Threads und UI) entscheidet nach einem Verlust:
Transportfehler werden nach 2, 5, 15, 30 und 60 s erneut versucht, danach ist eine Anmeldung
nötig. Jede andere Ursache führt sofort zu „Bitte neu anmelden“.

`BrokerSessionPort.resume()` öffnet nur einen neuen WebSocket mit den Cookies der laufenden
Anmeldung (`TbmxSnapshotClient.reconnect()`). Kein Browser, keine Zugangsdaten, keine
Wiederholung früherer Anfragen. Orders werden nie automatisch wiederholt; Order-Topics blockiert
`TbmxReadOnlyGuard` ohnehin. Stellt der Keep-alive eine abgelaufene Websitzung fest, verwirft
`ComdirectConnection` die Cookies und stoppt sich selbst, sodass kein Versuch mehr läuft.

`ConnectionController` (desktop) hat den Zustand `RECONNECTING`:

- Die Ansichten (Nachrichten, Chart, Mehrfach-Zeitraum, Kurse, Watchlist, Order-Kurs, Depot)
  behalten die letzten Werte, blenden sie über die CSS-Klasse `stale` ab und zeigen
  „Verbindung wird wiederhergestellt · angezeigte Daten veraltet“.
- Gelingt die Wiederaufnahme, wechselt der Zustand genau einmal auf `CONNECTED`. Jede Ansicht
  beendet dann ihre alten Abonnements und abonniert einmal neu; `TbmxSharedSubscriptions`
  ersetzt fehlgeschlagene Streams, daher entstehen keine Duplikate.
- Scheitert sie endgültig, gibt der Controller die Sitzung frei (`close()`: Keep-alive,
  Heartbeat, Dispatcher, Callback-Threads) und wechselt auf `DISCONNECTED`. Die Anmeldung startet
  erst nach Klick des Benutzers.
- „Wiederverbindung abbrechen“ (Statusleiste oder Hamburger-Menü) beendet den Vorgang sofort.

Der Timer in der Statusleiste misst die Anmeldesitzung: Er läuft während einer Wiederaufnahme
weiter und friert bei endgültigem Verlust auf den Zeitpunkt des Verlusts ein. Der Tooltip zeigt
die Zahl der Unterbrechungen in dieser Anmeldung.

## Diagnose

`~/.ai-trader/logs/aitrader-0.log` enthält je Verlust „Connection lost after … reason …“, je
Versuch „Resume attempt n/5 in …“, danach „Session resumed after …; interruptions …“ oder
„Disconnected at … after …; reason …“. Keine Cookies, Header oder Kontodaten.

## Tests

- `SessionRecoveryTest` (core): Wiederholungen, Abbruch nach dem Budget, keine Wiederholung bei
  abgelaufener Anmeldung oder Serverende.
- `TbmxReconnectTest` (adapter-tbmx, lokaler WebSocket-Server): Einordnung der Close-Codes und
  eines 401-Handshakes, Wiederaufnahme mit denselben Headern, genau ein Server-Abonnement nach
  der Wiederaufnahme, keine Nicht-Lese-Frames, keine verbleibenden Sitzungs-Threads.
- `ConnectionControllerTest` (desktop, JavaFX): Zustandsfolge bei Wiederaufnahme
  (`CONNECTED` genau einmal, Timer bleibt), Freigabe ohne Wiederholung bei abgelaufener Anmeldung,
  Aufgeben nach dem Budget, Abbruch durch den Benutzer.

## Praxistest (offen, braucht eine freigegebene Sitzung)

Der mehrstündige lesende Test mit echter Anmeldung steht aus. Vorgehen:

1. Anmelden, Nachrichten, Chart, Watchlist und Depot öffnen. Keep-alive aktiv (Standard 4 min).
2. Mindestens 3 h laufen lassen, davon mindestens 1 h ohne Bedienung.
3. Einmal kurz das Netzwerk trennen (WLAN aus, 20 s): Erwartet „Wiederverbindung …“, abgeblendete
   Werte, danach „Verbunden“ mit fortlaufendem Timer und frischen Werten.
4. Am Ende aus dem Log übernehmen: Sitzungsdauer, Zahl der Heartbeats und Keep-alive-Antworten,
   Unterbrechungen, Ursache des Endes. Ohne Cookies, Kontonummern oder Beträge hier eintragen.

| Datum | Dauer | davon inaktiv | Unterbrechungen | Ende / Ursache |
| --- | --- | --- | --- | --- |
| – | – | – | – | – |
