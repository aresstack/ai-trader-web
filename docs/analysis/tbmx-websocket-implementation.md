# TBMX WebSocket – technische Implementierungsreferenz

Stand: 15.12.2026. Ziel (aktualisiert am 16.12.2026): Java-21-Client, ohne Angular, Shared Worker oder laufenden Browser für die Marktdatenkommunikation. Dies ist eine interne Schnittstelle des ProTrader, keine bestätigte öffentliche API. Anbieterfreigabe und Datenrechte sind vor Produktivbetrieb zu klären.

## 1. Tatsächlich getesteter Ablauf

Der ausführbare historische Testclient verbleibt im nicht öffentlichen Forschungsrepository.

1. Separaten Edge-Browserkontext mittels Playwright öffnen; regulärer Einstieg `https://kunde.comdirect.de/itx/protrader/starten`.
2. Der Nutzer meldet sich einschließlich erforderlicher Freigaben selbst an.
3. Sobald ein Tab die Origin `https://protrader.comdirect.de` und den Pfad `/ptr/` erreicht, kann der native Verbindungsversuch erfolgen. Nicht auf Angular-Widgets warten. Das Erreichen der Origin allein ist noch kein Authentifizierungsnachweis.
4. Der getestete lokale Prozess erhält die für den HTTPS-Endpunkt gültigen Sitzungscookies aus seinem eigenen Browserkontext und übergibt sie ausschließlich im Arbeitsspeicher an den nativen WebSocket-Transport. Keine Sessiondaten persistieren, protokollieren oder an MCP/Chat weitergeben.
5. Native TLS/WebSocket-Verbindung zum unten angegebenen Endpunkt öffnen; der Server entscheidet über die Berechtigung. Ohne authentifizierten Kontext antwortete er im curl- und .NET-Test mit HTTP 401.
6. TBMX-Protokoll initialisieren, erstes Kursabonnement ausführen und beenden.
7. Ausschließlich den für den Test gestarteten Browserkontext schließen. Zweites Kursabonnement über **dieselbe** native Verbindung ausführen. Beide Abonnements lieferten 27,20 EUR, Qualität realtime.
8. Native Verbindung ordentlich schließen. Keine explizite Abmeldung über HTTP im Test auslösen; regulären serverseitigen Sitzungsablauf respektieren.

## 2. Transport und Nachrichtenrahmen

| Parameter | Beobachteter Wert |
|---|---|
| WebSocket-URL | `wss://protrader.comdirect.de/ptwss/api/websockets` |
| HTTPS-Entsprechung für Session-Scope | `https://protrader.comdirect.de/ptwss/api/websockets` |
| Origin | `https://protrader.comdirect.de` |
| HTTP-Upgrade | 101 bei angemeldetem Kontext; 401 beim Test ohne Anmeldung |
| Protokollversion | 79 |
| WebSocket-Nutzdaten | Text oder UTF-8-kodierte Binärnachrichten |
| Trennung | ASCII-Leerzeichen; JSON-Nutzlast als unveränderten Rest behandeln |

Minimaler fachlicher Nachrichtenaustausch, aus den erfolgreichen Laufzeittests und dem Connector-Quellcode:

```text
C -> S  connect 79
S -> C  connected
C -> S  sub 1 {"type":"ticker","token":"-","id":"DE0005557508.FRA","includeDayStats":true}
S -> C  1 A <JSON-Datenobjekt>
C -> S  unsub 1
```

Der Anwendungswert `token:"-"` ist ein konstanter Platzhalter der untersuchten comdirect-Variante, nicht die Bankauthentifizierung. Der native Verbindungsversuch verwendete keine optionalen connectExtra-Parameter. Der Server akzeptierte ihn. Der eigentliche Sitzungsnachweis erfolgt schon vor dem TBMX-Connect.

Abonnements sind über eine numerische ID korreliert. ID pro aktivem Abonnement eindeutig vergeben. Kein Split über das ganze JSON; nur die ersten beiden Trennzeichen auswerten. Subscription-Parameter wie oneShot/shareable/valueType sind clientseitige Metadaten und nicht zusätzliche Wire-Felder.

## 3. Empfang und Verarbeitung

| Frame | Verhalten |
|---|---|
| connected | Transport bereit, Subscriptions freigeben |
| failed ... | Protokollverhandlung fehlgeschlagen; nicht blind erneut versuchen |
| echo ... | Antwort auf Latenzprobe |
| ID A PAYLOAD | Vollständigen Rohstring speichern, danach deserialisieren |
| ID D PAYLOAD | Delta auf bisherigen Rohstring anwenden, Ergebnis speichern und deserialisieren |
| ID C | Subscription abschließen und entfernen |
| ID E JSON | Fehler auswerten und Subscription entfernen |

Bei E kann JSON die Felder source, errorId und errorText enthalten. Fehler ohne gültiges JSON als Protokollfehler behandeln. Datenwerte können JSON, numerische Werte oder Rohstrings sein. Im Hersteller-Connector akzeptiert der JSON-Decoder nur Zahlen und Objekte (inklusive Arrays/null).

Delta-Verarbeitung (statische Analyse, noch kein nativer Laufzeittest): Operationen sind durch Tabulator getrennt. '+' fügt einen kodierten Text ein, '-' überspringt Zeichen des bisherigen Strings, '=' übernimmt Zeichen des bisherigen Strings. Der Offset muss zum Schluss genau der Länge des ursprünglichen Strings entsprechen. Die spezifische Kodierung der Operanden muss vor Implementierung anhand der Hilfsfunktionen im Worker gesondert abgeglichen werden. Deltas nicht auf bereits deserialisierte JSON-Objekte anwenden.

## 4. Fachlicher Ticker

Die tatsächliche Antwort enthielt die Felder qualityId, pre, last, bid, ask, open, high, low, dayTotalSize. Die Kursobjekte enthalten u.a. price, time (Unix-Epoch in Millisekunden) und size, sofern geliefert. Beispielwerte aus dem Test: last.price = 27.20; bid.price = 27.11; ask.price = 27.23; qualityId = realtime. Diese Werte sind historische Testbefunde, keine aktuellen Kurse.

Die ID kombiniert Instrument und Handelsplatz. Für den geprüften Fall DE0005557508.FRA ist die Zusammensetzung bestätigt. Weitere Handelsplatz-IDs aus den Instrument-/Listing-Daten beziehen statt raten.

## 5. Weitere fachliche Topics

Aus dem Hauptbundle statisch ermittelte Felder (nicht alle direkt auf dem Wire getestet):

| type | Fachliche Parameter zusätzlich zum Anwendungs-Token |
|---|---|
| simpleSearch | text, instrumentTypeIds |
| searchInstrument | filter, provider, pageSize, pageNum |
| instrument | id |
| instrumentExchange | id |
| ticker | id, optional marketDepth, includeDayStats |
| tickHistory | id, range, limit |
| aggregateHistory | id, range, period |

Historie, Nachrichten und Instrumente wurden bereits über die Herstellerdienste in der laufenden Webanwendung praktisch geprüft; siehe die jeweiligen Proof-of-Concept-Dokumente. Nicht mit einem unabhängigen Wire-Test gleichsetzen. Einheiten, range-Schema und zulässige Intervalle sind aus den vorhandenen Domain-Dokumenten abzuleiten und separat zu testen.

## 6. Sitzungslebenszyklus und Wiederverbindung

Herstellerkonfiguration: HTTP GET auf `/cp/clickalive` alle 120 Sekunden im angemeldeten Zustand; `/cp/logout` für Abmeldung; `/ptrstart/up` für regulären Neustart. Zusätzlich lokale Inaktivitätslogik und eine Recovery-Frist von zehn Sekunden für bestimmte Verbindungsabbrüche. Das ist eine statische Beobachtung, keine bestätigte Zusage über Server-Sessiondauer. Nicht zur Umgehung von Ablauf- oder Zugriffsbeschränkungen nutzen.

Der TBMX-Connector sendet laut Worker-Code alle zehn Sekunden eine echo-Latenzprobe mit monotonem Zeitwert; bei über 15 Sekunden gemeldeter Latenz trennt er die Verbindung. Bei Verbindungsverlust wird die Delta-Basis gelöscht. Dauerabonnements werden nach erfolgreichem Connect wieder angemeldet. Bereits gesendete One-shot-Anfragen werden nicht automatisch wiederholt.

Der native Test hat **nur** einen unmittelbar nach Browserende erfolgten zweiten Abruf auf derselben Verbindung bewiesen. Noch offen: Dauerbetrieb, frische WebSocket-Verbindung nach Browserende, Ablauf und reguläre Neuanmeldung, Delta-Updates und Anbieterfreigabe.

## 7. Java-21-Implementierungsplan

| Baustein | Verantwortung |
|---|---|
| SessionProvider | Reguläre Anmeldung, autorisierter Sitzungskontext, Ablaufzustand |
| WebSocketTransport | TLS, Upgrade, Text/Binär-Empfang, Close; keine Fachlogik |
| TbmxProtocolCodec | Frame-Encoding/Decoding, Protokollzustände und Nachrichtenarten |
| SubscriptionRegistry | ID-Zuordnung, Rohstring-Cache, Delta-Basis, Lifecycle |
| MarketDataGateway | Fachliche DTOs und Kursabonnements |
| HistoryGateway / NewsGateway | Separate fachliche Ports auf demselben Transport |

Java 21 stellt java.net.http.WebSocket bereit. Standardtransport bevorzugt evaluieren; externe Bibliothek nur bei konkretem Bedarf auswählen. Transport und Codec zunächst an lokalem Mock-Server testen. SessionProvider hinter Interface isolieren; keine Browserabhängigkeit im fachlichen Core.

Abnahmetests: Upgrade ohne Session liefert 401; synthetisches connect/connected; parallele Subscriptions mit getrennten IDs; JSON mit Leerzeichen; UTF-8-Binärframes; A/D/C/E; Delta ohne Basis; Disconnect mit geleertem Cache; keine automatische Wiederholung von One-shot; erneuter Kursabruf nach Browserende; Ablauf erzwingt reguläre Neuanmeldung. Keine Orders zur Erprobung erforderlich.

## Quellen

- main.db9aada47c70ba74.js: Produktionskonfiguration Modul 6924; Token-Service Modul 73610; Login-/Session-Service; Topic-Methoden.
- 5189.5d5ac72a08e88650.js: LoginPageModule.
- tbmx-shared-worker.js.7992650f35cbbb6f.js: formatierter Export, Zeilen 4829–5210 (Transport und Codec), 9110–9638 (Worker-Koordination).
- Laufzeittests: [Raw WebSocket](2026-12-15-raw-websocket-proof-of-concept.md), [native Verbindung](2026-12-15-native-websocket-proof-of-concept.md), [Authentifizierung](2026-12-15-websocket-session-authentication.md).
