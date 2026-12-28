# LiveTrading: außerbörsliche Quote-Anfrage

Stand: 2026-12-19. Ticket #17.

## Fachlicher Ablauf

LiveTrading ist der außerbörsliche Handel direkt mit einem Handelspartner (Market Maker oder Emittent). Der Ablauf trennt strikt zwei Schritte:

1. **Unverbindliche Preisanfrage.** Aus dem Orderentwurf (Handelsplatz, Richtung, Menge) und einem Handelspartner entsteht eine `QuoteRequest`. Der Broker antwortet mit einer Quote (Preis, Währung, Menge, bestätigte Gültigkeit) oder lehnt ab. Bleibt die Antwort aus, gilt die Anfrage nach der Wartezeit (Standard 20 s) als zeitüberschritten. Eine Preisanfrage allein kauft oder verkauft niemals etwas.
2. **Verbindliche Annahme.** Nur für eine handelbare Quote: Vorschau (`LiveTrading.preview`) → ausdrückliche Bestätigung genau dieser Vorschau (`AcceptancePreview.confirm`) → Freigabeanforderung bei der Bank (`requestApproval`) → Annahme mit Bankfreigabe (`accept`). Jeder Schritt prüft erneut, ob die Quote noch gültig ist.

## Zustände

| Status | Handelbar | Bedeutung |
|---|---|---|
| PENDING | nein | Anfrage läuft |
| OFFERED | solange gültig | Quote liegt vor, Gültigkeit bestätigt, Menge/Partner/Währung passen |
| EXPIRED | nein | Gültigkeit abgelaufen (auch bei Ankunft bereits abgelaufen oder während der Freigabe) |
| REJECTED | nein | Abgelehnt, ohne bestätigte Gültigkeit oder abweichende Menge/Währung/Partner |
| PRICE_CHANGED | nein | Partner hat den Preis bei der Annahme geändert; neuer Preis wird nur angezeigt |
| TIMED_OUT | nein | Keine oder verspätete Antwort |
| FAILED | nein | Technischer Fehler, Annahmestatus unbekannt |
| ACCEPTED | – | Angenommen; keine erneute Anfrage aus diesem Zustand |

Aus jedem beendeten Zustand außer ACCEPTED ist eine neue Preisanfrage mit denselben Daten möglich (`requestAgain`).

## Architektur

- Domäne: `com.aresstack.aitrader.domain.livetrading` (UI- und brokerunabhängig).
- Use Case: `application.livetrading.LiveTrading`.
- Ports: `QuoteRequestPort` (Fähigkeiten, unverbindliche Anfrage) und getrennt davon `QuoteAcceptancePort` (verbindliche Annahme). Der Anfrage-Port hat bewusst keine Annahmemethode.
- Adapter: `DemoLiveTrading` liefert synthetische Quotes (Mengen über 1.000 werden abgelehnt). Für comdirect gibt es seit 2026-12-28 `TbmxLiveTradingPort` (Preisanfrage und Annahme, siehe `docs/analysis/2026-12-28-order-services-static.md`). Er ist gesperrt: schon die Preisanfrage legt beim Broker eine Anfrage im Namen des Kunden an, deshalb weist die Verbindung beide Dienste ab und die Anwendung zeigt dort weiter „kein LiveTrading verfügbar“.
- Oberfläche: Abschnitt „LiveTrading (Preisanfrage)“ im Orderticket mit Partnerauswahl, Countdown der Gültigkeit und „Neue Preisanfrage“. Die Annahme ist gesperrt, solange `QuoteAcceptancePort.disabled()` verdrahtet ist – das gilt derzeit für alle Konfigurationen.
- Synthetische Quotes in der Anwendung: Start mit `-Daitrader.livetrading=demo` oder mit `--demo`.

## Herkunft aus dem alten Pro-Trader

Im Legacy-Client (Miguel0888/AiTrader) war die Preisanfrage eine Option der Ordermaske („LT Preisanfrage“: Limitorder oder Preisanfrage). Die Antwort trug Geld-/Briefpreis, Größen, eine Gültigkeit als Timeout in Sekunden und den Market Maker. Bei nicht erfolgter Ausführung bot der Client „Neue Preisanfrage“ oder „Orderdaten ändern“ an; lange laufende Anfragen wurden als manuelle Preisermittlung gekennzeichnet. Dieses Modell wurde fachlich übernommen, nicht der Code.

## Offen

- Schnittstelle der Web-Plattform ist aus dem Programmcode abgelesen und umgesetzt, aber ohne Laufzeitnachweis und gesperrt. Der Web-Client nennt keinen Handelspartner (der Handelsplatz ist der Partner) und verlangt keine zusätzliche Freigabe.
- Teilausführung bei der Annahme (im Legacy-Client vorhanden) ist noch nicht modelliert.
- Anbindung der Bankfreigabe an das allgemeine verbindliche Ordermanagement (#16), sobald dieses existiert.
- Keine echten Quotes annehmen oder Transaktionen in automatisierten Tests auslösen.
