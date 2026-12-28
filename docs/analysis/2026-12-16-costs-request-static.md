# Kostenvorschau: statischer Request-Befund

Die statische Prüfung von `main.a9270e1dcffe11ae.js` zeigt den
separaten lesenden Subscription-Typ `costs`. Der Client übergibt
`token`, `parameters` und optional `orderId`. Die Formularprojektion
enthält `requestType`, `type`, `exchangeId`, `instrumentId`,
`size`, `expiry`, `mode`, `limit`, `stop` und `stopOffset`.
Für eine neue Order wird als Anfragetyp `simpleCreateOrder` verwendet.

Das ist eine statische Beobachtung; sie bestätigt weder alle erlaubten
Werte noch Pflichtfelder und Antwortstruktur. Eine Anfrage wurde in diesem
Schritt nicht ausgeführt. Eine Kostenvorschau darf daraus nicht durch
erfundene Kostenwerte ersetzt werden. Die verbindliche Orderaufgabe wurde
nicht untersucht oder ausgelöst.

## Umsetzung im AiTrader (Ticket #14, 2026-12-19)

- Kern: `CostEstimate` (Kurswert, Handels-/Abrechnungswährung, Preisgrundlage,
  Kostenpositionen je Phase Transaktion/Halten/Verkauf – die Gliederung entspricht
  dem Kostenmodell des alten Java-ProTraders), Port `OrderCostPort` (nur
  `incompatibility` und `estimate`, keine Orderaufgabe) und Use Case
  `EstimateOrderCosts`. Jede Anfrage erhält eine Generation; verspätete Antworten,
  Fehler und Zeitüberschreitungen älterer Anfragen werden verworfen. Jede Änderung
  an Menge, Instrument, Handelsplatz, Ordertyp, Limit, Stop, Richtung oder Gültigkeit
  markiert eine angezeigte Vorschau als verworfen; neu berechnet wird nur über „Kosten“.
- Gesamtbetrag = Kurswert ± Transaktionskosten nur bei einheitlicher Währung;
  keine lokale Gebührenformel, keine Währungsumrechnung, fehlende Angaben erscheinen
  nie als 0.
- Ordermaske: Schaltfläche „Kosten“, Bereich `#order-costs`. Solange kein Adapter mit
  bestätigtem Datenvertrag existiert, liefert die Anwendung
  `OrderCostPort.unavailable(...)`: Es wird nichts gesendet, die Maske zeigt
  „Keine Kostenauskunft“.

### Freischaltung des TBMX-Adapters (erledigt am 2026-12-28, siehe 2026-12-28-order-services-static.md)

Voraussetzung ist ein dokumentierter `costs`-Request und eine Antwort aus einer
angemeldeten Websitzung (Browser-Entwicklertools, Network/WS), anonymisiert ohne Konto-
und Betragsdaten:

1. Werte von `type`, `mode` und `expiry` je unterstütztem Ordertyp (Market, Limit,
   Stop, Stop-Limit) und Format von `size`, `limit`, `stop`.
2. Antwortstruktur der Liste `costs` inklusive Handelswert, Währungen, Preisgrundlage
   und Kennzeichnung von pending/calculationFailed.

Danach `TbmxOrderCostPort` implementieren: `incompatibility` meldet jeden Ordertyp ohne
bestätigte Kodierung, `estimate` abonniert `{"type":"costs","token":"-","parameters":{...}}`.
`TbmxReadOnlyGuard` lässt `costs` zu und sperrt weiterhin `simpleCreateOrder` als Topic.
