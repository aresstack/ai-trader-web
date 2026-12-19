# Eigene Orders, Positionen und Ausführungen im Chart

Stand: 2026-12-19. Ticket #18. Lesende Darstellung; keine Order wird über den Chart angelegt, geändert oder gestrichen.

## Vorbild im alten Pro-Trader

Der Java-Client (Repository AiTrader, Paket `de.xtpro.xtpclient.application.core.chart`) kannte drei Chart-Indikatoren:

| Legacy | Quelle | Verhalten |
|---|---|---|
| Open Orders (`OpenOrdersIndicator`, `OpenOrdersDataset`) | aktive Orders des Instruments | Limit-Orders und Stop-Market-Orders als horizontale Linien, je Seite und Preis zusammengefasst mit offener Gesamtmenge, Text „Limit Buy 12,34; 100 Stk./Nom.“ |
| Open Position (`OpenPositionIndicator`, `OpenPositionDataset`) | Depotpositionen | eine Linie beim mengengewichteten Durchschnitts-Einstand aller Positionen des Instruments, umgerechnet in die Währung des Handelsplatzes und durch den Preisfaktor geteilt |
| Trade Circles (`TradeCirclesIndicator`, `TradeCirclesDataset`) | Ausführungen | Kreise am Ausführungspreis, je Periode (Kerze) und Preis zusammengefasst, grün für Kauf, rot für Verkauf, mit Menge |

Abweichungen in AiTrader: Die Legacy-Linien trugen den vollständigen Text im Chart. Hier steht nur ein kurzes Kennzeichen am rechten Rand (z. B. `LK 20` = Limit Kauf, 20 Stück; `SV` = Stop Verkauf; `Ø` = Einstand), der Preis auf der Preisachse und die Details erscheinen beim Überfahren. Stop-Limit-Orders zeigen Stop- und Limitlinie.

## Fachlogik (UI-unabhängig)

`ChartTradeMarkers` im Paket `com.aresstack.aitrader.application.chart` baut aus `TradeActivity` (Orders, Ausführungen, Positionen) für ein Listing und die geladenen Kerzen die `TradeMarker`. Gezeichnet wird nur, was eindeutig zuzuordnen ist:

- gleiches Instrument; Orders und Ausführungen zusätzlich derselbe Handelsplatz (`exchangeId`); eine angegebene Währung muss zur Listing-Währung passen;
- Einstand nur, wenn Position und Listing dieselbe, bekannte Währung haben (der Depot-Einstand kommt derzeit in der Depotwährung);
- offene Orders nur in den Zuständen aktiv, angenommen, nicht ausgelöst; Marktorders haben keine Linie;
- positive Preise und Mengen; eine fehlende offene Menge bleibt unbekannt statt erfunden;
- Ausführungen brauchen einen Zeitpunkt innerhalb der geladenen Kerzen (Kerzenzeit = Intervallbeginn; Lücken gehören zur Kerze davor);
- Preise außerhalb des Fünffachen der geladenen Kursspanne gelten als unplausibel (z. B. fehlender Preisfaktor).

Die Marker hängen an Preis und Kerzenindex. Zoom, Verschieben und Preisachse ändern ihre Lage daher nicht; ein neues Intervall oder neue Kerzen bauen sie neu auf. Linien außerhalb der sichtbaren Preisspanne verändern die automatische Skalierung nicht, sondern hinterlassen einen kleinen Hinweis (▲/▼) am Rand.

## Datenquellen

- Positionen: `AccountOverviewController` (dasselbe Konto wie Depotfenster und Statusleiste), Updates über den Depot-Stream.
- Orders und Ausführungen: Port `TradeActivityPort` (lesend, optional mit Subscription). Der Port wird aus den eigenen Orders des Orders-Panels (#12, `OwnOrdersController.tradeActivity()`) gespeist; `BrokerOrderActivity` übersetzt sie. Chart und Orders-Panel lesen damit denselben Broker-Stream. Der Ordertyp wird nur aus vorhandenen Limit-/Stop-Preisen abgeleitet, Währungen fehlen in den Orderdaten. Für comdirect ist der Datenvertrag nichtleerer Orderantworten noch nicht live bestätigt (siehe Implementierungsstand).

## Bedienung

Chart-Optionsmenü und Zahnrad-Menü: „Eigene Orders anzeigen“, „Einstandskurs anzeigen“, „Ausführungen anzeigen“. Die Schalter wirken einzeln und werden wie die Volumen-Einstellung gespeichert.

## Tests

`ChartTradeMarkersTest` (Zuordnung, Zusammenfassung, Plausibilität, Zustandswechsel, Kerzenzuordnung), `TradeMarkerTextTest`, `TradeActivityControllerTest`, `TradeMarkerChartTest` (helles und dunkles Theme, mehrere Ausführungen, offene Orders, Zoom/Pan, Details; PNGs unter `ai-trader-desktop/build/chart-preview/trades-*.png`) und `HistoricalChartTradeTest` (Schalter, Zustandswechsel, Handelsplatzwechsel, leeres Depot). Alle Daten synthetisch.
