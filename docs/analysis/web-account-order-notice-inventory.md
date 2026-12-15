# Erste Web-Inventur: Depot, Orders und Benachrichtigungen

Stand: 2026-12-15. Nur statische UI-/Servicecodebefunde, keine persönlichen Daten und keine eigenen API-/Handelsoperationen. Noch kein vollständiger Vergleich mit Legacy.

## Depot

9554.473c7c04fb5f3e56.js (PortfolioWidget): Spaltendefinitionen instrumentId, wkn, instrumentName, instrumentSymbol, instrumentType, netSize, netValue, unrealisedAverageCost, unrealisedCost, unrealisedProfit, unrealisedProfitPercent, exchangeSymbol, exchangeName, currency, lastPrice, lastSize, lastTime, bidSize, bidPrice, askPrice, askSize, change, changePercent und changeValue. UI verwendet positionIdToExchangeId und separat abonnierte Instrument-/Tickerinformationen. Folgerung: Position, Instrumentstammdaten, Kursversorgung und Bewertungsprojektion müssen getrennt betrachtet werden. Spalten sind nicht automatisch Felder einer serverseitigen Portfolioantwort. Definitionen von Kosten, Einstandskurs, Währungsumrechnung und Bewertung noch prüfen.

## Eigene Orders und Ausführungen

4940.6b103c71ca4c59f6.js (OrdersWidget): lesende Orderliste reagiert auf Instrument-, Status- und Typfilter sowie Sortierung. Statusdarstellung berücksichtigt status, executions, totalExecutedSize, requestPending und ob Ausführungen gebucht sind. Existenz mehrerer Ausführungen je Order und getrennte Buchungs-/Anfragestatus sind damit auf UI-Ebene sichtbar. Kein vollständiger Zustandsautomat, keine Semantik der Ordertypen, keine Rekonstruktion von Handelsoperationen. Marktorderbuch und eigene Orders bleiben getrennte Fachmodelle.

## Benachrichtigungen

1304.02397902bbd362c9.js: für Ausführungsbenachrichtigungen existieren separate Monitor-IDs, Notice-IDs und Notice-Counts; Lesestatus (read/unread) sowie eine begrenzte Liste jüngster Einträge werden behandelt. Das Widget kann ungelesene Einträge beim Öffnen als gelesen markieren; die Analyse hat die Funktion nicht ausgelöst. Fachlich Monitoring-Regel, Ereignis/Benachrichtigung, Lesestatus und UI-Darstellung voneinander unterscheiden.

## Weiterarbeit

Legacy-Quellen zu Portfolio, Account, Order, OrderExec, OrderState und Alerts identifizieren und anhand tatsächlicher Klassen vergleichen. Feldtypen, Statusübergänge und Berechtigungen prüfen; ausschließlich statische Analyse und später synthetische Fixtures bzw. offiziell unterstützte Testumgebung. Keine Live-Orders, keine personenbezogenen Daten aus der geöffneten Depotansicht extrahieren.
