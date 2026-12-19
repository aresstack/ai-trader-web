# Eigene Orders und Ausführungen (Ticket #12)

Stand: 2026-12-19. Lesende Ansicht, keine Orderänderung. Nur mit synthetischen Daten geprüft;
es wurde keine Order ausgelöst, um das Antwortformat zu erheben.

## Datenvertrag (vorläufig)

Die Struktur einer nichtleeren `orders`-Antwort ist weiterhin **nicht** mit einer echten Order
bestätigt (Blocker 3 in `2026-12-17-implementation-status.md`). `TbmxAccountDataPort.decodeOrders`
liest deshalb nur die Felder, die die statische Analyse des Web-OrdersWidgets nennt
(`web-account-order-notice-inventory.md`, `2026-12-15-order-states.md`) und die
`AccountSchemaProbe` bereits anonymisiert erfasst:

| Feld | Verwendung | Fehlt oder anderer Typ |
| --- | --- | --- |
| `id` (sonst `orderId`), Text oder Zahl | Order-ID | Antwort wird abgelehnt (Order nicht anzeigbar) |
| `instrumentId`, `exchangeId` | Instrument, Handelsplatz | leer |
| `side` (`buy`/`sell`) | Seite | leer |
| `type` | Ordertyp, unverändert angezeigt | leer |
| `size` (sonst `quantity`), `limit`, `stop` | Menge, Limit, Stop | leer |
| `expiry` (Text oder `{type, date/time}`) | Gültigkeit, unverändert angezeigt | leer |
| `status` (z. B. `active`, `expiredImmediate`, `cancelled`) | `OrderLifecycleStatus` | `UNKNOWN` |
| `requestPending` (boolean) | `OrderActionState.REQUEST_PENDING` | `NONE` bzw. `UNKNOWN` bei anderem Typ |
| `totalExecutedSize` | ausgeführte Menge | Summe der Ausführungen, sonst leer |
| `executions[]` mit `size`, `price`, `time`, `booked` | Ausführungen mit Buchungsstand | Ausführung ohne Menge oder Preis wird ausgelassen |
| `createdTime`, `modifiedTime` (Epoch-ms oder ISO-8601) | Zeitpunkte | leer |

Die Antwort darf ein Objekt mit `orders` oder direkt ein Array sein. Jeder Wert des Live-Abos ist
nach Anwendung der Text-Deltas (`TbmxLiveSubscription`) ein vollständiger Stand und ersetzt die
Liste.

Abgleich mit dem alten Java-Protrader (`Miguel0888/AiTrader`, `core/orders`): `OrderStatus`
trennt dort ebenfalls aktive, nicht ausgelöste, angenommene Zustände von den Endzuständen
ausgeführt, storniert, abgelaufen und abgelehnt; Ausführungen (`OrderExec`) hängen als Liste an
der Order. Das Fachmodell folgt dieser Trennung. Der Legacy-Zustand `TERMINATED_UNMET_RESTRICTION`
hat im Web-Filter keine Entsprechung und wird bis zur Bestätigung als `UNKNOWN` geführt.

## Umsetzung

- Core: `BrokerOrder` mit optionalen Feldern, abgeleiteter ausgeführter Menge,
  mengengewichtetem Ausführungspreis und Ausführungsstand (keine/teilweise/voll/unbekannt);
  `OrderFilter` (Alle, Offen, Ausgeführt, Storniert, Abgelehnt, Abgelaufen; nicht
  gegenseitig ausschließend, abgelehnt ≠ storniert); `OwnOrderBook` ersetzt je Stand die ganze
  Liste und meldet neue Orders, Zustandswechsel und weitere Ausführungen.
- Port: `AccountDataPort.orders` und `subscribeOrders` (Standard: nicht unterstützt).
- Desktop: `OwnOrdersController` lädt die Orders des im Depot gewählten Kontos, folgt dem
  Live-Abo und beginnt nach Wiederverbindung oder Kontowechsel mit leerer Liste. Panel
  „Orders“ (`OwnOrdersView`): Zustandsfilter, Filter auf das ausgewählte Instrument,
  Detailbereich mit den einzelnen Ausführungen, Markierung der zuletzt geänderten Zeilen,
  Doppelklick/Enter/Kontextmenü wählt das Instrument der Order in der Gruppe aus.

## Nachweise

`BrokerOrderTest`, `OwnOrderBookTest` (leer, nichtleer, Teilausführung, Zustandswechsel,
Wiederverbindung, Filter), `TbmxOrdersDecodeTest` mit `fixtures/orders-synthetic.json`
(fehlende Felder bleiben leer), `OwnOrdersViewTest` (JavaFX: Filter, Details, Live-Wechsel
teil- → vollausgeführt, Wiederverbindung ohne veraltete Orders, leere Liste; Screenshot
`build/ui-preview/orders-metal.png`).

## Offen für den Live-Test

1. Mit offener oder ausgeführter Order `--inspect-account-schema` ausführen und die Feldformen
   mit der Tabelle oben vergleichen (keine Werte dokumentieren).
2. Instrumentnamen statt `instrumentId` anzeigen, sobald die Zuordnung bestätigt ist.
3. Bedeutung von `type` und `expiry` je Handelsplatz klären (Ticket #15).
