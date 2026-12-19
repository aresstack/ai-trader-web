# Ordermanagement: Aufgeben, Ändern, Stornieren, Wiederholen

Stand: 2026-12-19. Ticket #16. Fachlogik im Core, kein realer Broker angebunden.

## Ablauf

Jede verbindliche Operation hat zwei Schritte, wie die Stufen Formular, Review und Information im WebTrader und die standardmäßig aktive Bestätigung für Aufgabe, Änderung und Stornierung im Legacy-Client (`CDOrderConfirmationSettings`: Bestätigung an, Ein-Klick-Handel aus).

1. `ManageOrders.previewPlace`, `previewChange`, `previewCancel` oder `previewRepeat` erzeugen eine `OrderPreview`. Dabei wird nichts gesendet. Die Vorschau enthält die lokale Prüfung (`ReviewOrderDraft`), bei Änderung und Storno den aktuellen Orderzustand, die ausgeführte Menge und Hinweise (Teilausführung, mögliche Doppeleingabe). Sie ist 60 Sekunden gültig.
2. `ManageOrders.confirm(preview)` sendet genau diese Vorschau, nur nach ausdrücklicher Bestätigung durch den Nutzer.

Die Anfrage-ID der Vorschau dient als Idempotenzschlüssel (entspricht `changeRID` im Legacy-Client) und wird über `OrderTradingPort` an den Broker weitergereicht.

## Schutzregeln

- **Read-only als Standard:** `TradingGate` ist anfangs gesperrt, wird nur durch einen expliziten Aufruf mit Freigebendem geöffnet und nicht gespeichert. Ein Versuch im gesperrten Zustand verbraucht die Vorschau nicht. Der `TbmxReadOnlyGuard` im TBMX-Adapter bleibt unverändert aktiv.
- **Doppelversand:** Eine Vorschau wird höchstens einmal gesendet; gleichzeitige oder wiederholte Bestätigungen liefern das erste Ergebnis. Eine identische Order innerhalb von 30 Sekunden nach dem Senden wird in der Vorschau als mögliche Doppeleingabe markiert.
- **Zustand und Konkurrenz:** Vor Änderung oder Storno wird die Order neu gelesen. Abweichender Status, neue Ausführungen, eine laufende Anfrage (`OrderActionState` ungleich `NONE`) oder eine eigene offene Anfrage auf dieselbe Order führen zur Ablehnung.
- **Teilausführung:** Änderungen müssen über der ausgeführten Menge liegen; Storno betrifft nur den offenen Rest, die Ausführungen bleiben erhalten.
- **Timeout:** Kein erneutes Senden. Es folgt eine lesende Suche über die Anfrage-ID; nur sie belegt, dass eine Anfrage wirksam wurde (bei Storno zusätzlich ein Endzustand der Order). Eine weiterhin offene Order oder ein fehlgeschlagener Abgleich gilt nicht als Beleg. Bleibt der Ausgang offen (`UNKNOWN`), sind Wiederholung und identische Order gesperrt, bis `reconcile` das Ergebnis findet oder der Nutzer mit `acknowledgeNotExecuted` bestätigt, dass die Order beim Broker nicht existiert.
- **Bankfreigabe:** `BankApprovalRequiredException` ergibt `APPROVAL_REQUIRED`; die Freigabe erfolgt ausschließlich außerhalb der Anwendung.
- **Angefordert ist nicht bestätigt:** `REQUEST_PENDING` ergibt `PENDING`, nicht `ACCEPTED`.
- **Keine Automatik:** Kein Scheduler, kein automatischer Retry; KI oder Hintergrundprozesse dürfen `confirm` nicht aufrufen.

## Anzeige

`ManageOrders.submissions()` und `onSubmission(...)` liefern jedes Ergebnis mit dem gemeldeten `BrokerOrder` (Status, Ausführungen) für die Orderliste aus #12.

## Offen

- Zulässige Schnittstelle und Anbieterbedingungen für verbindliche Orders sind nicht geklärt. Deshalb gibt es keinen realen Adapter, und die Desktop-Ordermaske sendet weiterhin nichts.
- Server-seitiger Zustandsautomat des WebTraders für create/confirm/change/cancel ist nicht verifiziert (siehe [Orderzustände](../analysis/2026-12-15-order-states.md)).
- Tests laufen nur gegen `SimulatedOrderBroker` aus `ai-trader-adapter-demo`.
