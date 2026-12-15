# Ordervorschau – WebTrader

Stand: 2026-12-15. Ergänzung zu [Ordermaske und Kosten](2026-12-15-order-form-costs.md).

## Laufzeitbeobachtung

Nutzer hat die Ordervorschau regulär geöffnet und ausdrücklich darauf hingewiesen, dass Kaufen die verbindliche Orderaufgabe auslöst. Argos t1 erreichbar, PT - Mein Depot. Im sichtbaren Order-Modal wurden Vorschau-/Prüfhinweise, Kaufen und Abbrechen/Zürück als vorhanden erkannt. Der konkrete Review-Komponenten-Host war bei der DOM-Abfrage nicht direkt auffindbar; deshalb keine Behauptung über dessen konkrete Laufzeitinstanz. Keine Formularwerte verändert, kein Button betätigt.

## Statische Befunde

Quelle main.db9aada47c70ba74.js, app-order-entry-stage-review, Order-Entry-Stufenauswahl und Standardkonfiguration.

- Formular (orderForm), Prüfung (review) und Information (information) sind getrennte Stufen. Die Standardkonfiguration aktiviert Review und Information für create, change und cancel; die Stufenauswahl berücksichtigt Aktion und Konfiguration.
- Die Review-Komponente zeigt Orderparameter, Instrument, Handelsplatz, Währung, Abrechnungswährung, ggf. Ausführungen und Ordervolumen sowie rechtliche Hinweise und aktionsbezogene Meldungen.
- Die Aktionsschaltfläche wird bei pending, failed oder eingeblendeter Overlay-Interaktion deaktiviert. Der UI-Handler fordert den nächsten Schritt an. Die konkrete serverseitige Orderannahme wurde nicht getestet.
- Review-Einstellungen und Orderstatus sind unterschiedliche Konzepte. Eine Vorschau ist nicht bereits eine bestätigte Order.

## AiTrader-Entwurf

OrderDraft, OrderReview und OrderSubmissionResult trennen. Kostenberechnung und Vorschau dürfen keine verbindliche Orderaufgabe auslösen. Verbindliche Operationen separat und ausdrücklich autorisieren. Pending, Fehler und serverseitig bestätigte Annahme unterscheiden. Keine unkontrollierten Wiederholungen einer Orderaufgabe bei Timeout. Der genaue Zustandsautomat, serverseitige Bestätigung und Stornierung bleiben offen; statische Analyse oder geeignete Testumgebung verwenden.

Ein geschlossener Handelsplatz garantiert nicht, dass eine Order nicht angenommen oder später ausgeführt wird. Keine echte Order zum Zweck dieser Analyse aufgegeben oder storniert; keine unabhängigen API-Aufrufe und keine persönlichen Orderdaten gespeichert.
