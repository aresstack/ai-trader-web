# Time & Sales – tatsächlicher Web-Client-Abgleich

Stand: 2026-12-15. Ergänzung zu [Time & Sales (Legacy)](time-and-sales.md). Quellen und Bundle-Versionen siehe [Folgeanalyse](../analysis/2026-12-15-web-history-followup.md).

## Codebefunde

TimeAndSalesWidgetModule (5051.34d3a9dcf99d05b1.js) enthält app-time-and-sales-table. InstrumentId und ExchangeId werden zu einer Listing-Referenz kombiniert. Die UI kombiniert diese Auswahl mit dem Zeitrahmen, wechselt bei Änderung reaktiv die tickHistory-Subscription und verarbeitet lastValue.ticks. Ohne Listing bzw. bei fehlender Tickliste entsteht ein leeres Array. Der Client übergibt ein Limit von 2000; das ist eine beobachtete Abfragevorgabe des Widgets, kein nachgewiesenes allgemeines Serverlimit.

Die angezeigten Felder sind time, price, size. Das Widget ergänzt priceChange aus der Preisdifferenz zum unmittelbar vorherigen Element der empfangenen Liste; erstes Element erhält 0. Die Anzeige verwendet einen Tick-Indikator für diese Differenz, Preisformatierung berücksichtigt priceFactor. Die Standard-Zeitsortierung ist absteigend; dafür kehrt die UI eine Kopie der Liste um. Die Reihenfolge vor dieser Umkehrung stammt aus der empfangenen Liste. Die Tabelle verwendet time als Track-by-Eigenschaft; daraus folgt keine garantierte Eindeutigkeit oder Auflösung des Serverzeitstempels.

Keine Auswertung von bid, ask, flags, aggressor oder VWAP innerhalb dieses Widgets gefunden. Dies schließt solche Felder in Serverantworten oder anderen Komponenten nicht aus. Insbesondere beweist die Tick-Richtung keine Aggressorseite.

## Zeiträume

Die Widget-Konfiguration im Hauptbundle bietet 10 Minuten, 60 Minuten, seit heute und seit gestern. Der gemeinsame Zeitrahmen-Helfer (Modul 40299) benutzt die lokale Browserzeit, rundet Minutenbereiche auf den Minutenbeginn und Tagesbereiche auf lokale Mitternacht ab; der resultierende Startzeitpunkt wird als UTC-ISO-String mit offenem Ende beschrieben. Serverzeit, Zeitzone des Handelsplatzes und Bedeutung des offenen Endes sind nicht durch diese UI-Funktion bewiesen. Diese Auswahl ist keine vollständige Liste aller vom Backend unterstützten Zeiträume.

## Vergleich

| Konzept | Legacy-Code | Web-Widget |
|---|---|---|
| Ereigniszeit | TickDate, time und uniquifier | time; genaue Auflösung offen |
| Preis/Menge | HistTick.val, size | price, size |
| Ticktypen | LAST, BID, ASK, IND usw. | Widget wertet keinen Typ aus |
| Quote-Kontext | fortgeschriebene Bid/Ask-Werte in TimeSalesModel | nicht im Widget ausgewertet |
| Änderungsanzeige | Vergleich mit Vorgänger, Uptick/Downtick | priceChange |
| VWAP | kumulierter Handelsumsatz / Menge | keine VWAP-Auswertung im Time-&-Sales-Widget |
| Historie | HistoryManager/TickHistory | laufende tickHistory-Subscription, Liste ticks |

Die Unterschiede betreffen nachgewiesene Client-Verarbeitung, nicht die Vollständigkeit des serverseitigen Domänenmodells.

## Konsequenzen für AiTrader

Zeit, Preis, Menge und Listing sind gemeinsame Modellkandidaten. Providerseitige Identität, Ticktyp, Flags, Handels- und Empfangszeit, Korrekturen und Aggressorseite als gesonderte Eigenschaften/Capabilities behandeln. Datenaufbereitung und Darstellung voneinander trennen. Keine Mehrfachausführungen mit gleicher Millisekunde allein anhand des Zeitwerts deduplizieren. 2000er Fenster kann für sitzungsweite Volumenindikatoren unvollständig sein; keine unbemerkte Gleichsetzung von Anzeigehistorie mit vollständiger Handelshistorie.

Tests (synthetisch): 0/1/2000 Ticks, Zeitgleichheit verschiedener Ereignisse, unbekannte Ticktypen, absteigende Darstellung ohne Einfluss auf Differenzberechnung, Wechsel von Listing und Zeitrahmen, Browser- und Börsenzeitzone. Exakte Typen, Server-Reihenfolge und Update-/Korrektureigenschaften über unterstützte Schnittstellen verifizieren.

## Umsetzung im AiTrader (Ticket #6)

Stand: 2026-12-19.

- Port `TickHistoryPort` (Core) liefert je Abonnement die vollständige aktuelle Umsatzliste als `TickHistorySnapshot`; `TradeTick` enthält nur Zeit, Preis und optionale Menge. Es gibt bewusst keine Aggressorseite und keine Trade-ID.
- Adapter `TbmxTickHistoryPort` abonniert `{"type":"tickHistory","id":<Listing>,"range":"<Start>/now","limit":2000}` über die geteilten TBMX-Abonnements. Gelesen werden `ticks[].time` (Epoch-Millisekunden oder ISO-Text), `price` und `size`. Einträge ohne verwertbare Zeit oder Preis werden gezählt und angezeigt, nicht erraten. Eine fehlende Tickliste gilt wie im Web-Widget als leer.
- `TimeAndSalesProjection` ordnet die Umsätze nach der Zeit (gleiche Zeit: Lieferreihenfolge), berechnet Kursänderung und laufenden VWAP über alle und zeigt die neuesten oben. Keine Deduplizierung. Der Filter (`TradeFilter`) ändert nur, was zu sehen ist. Wie „Kauf“ und „Verkauf“ geschätzt werden, steht in [Kurse und Börsenplätze](../oberflaeche/kurse-und-boersenplaetze.md).
- Zeitfenster wie im Web-Widget: 10 Minuten, 60 Minuten, seit heute, seit gestern. Tage zählen auf dem Kalender des Handelsplatzes; vor der Eröffnung ist „heute“ der letzte Handelstag.
- Desktop: `PanelKind.TIME_AND_SALES` (mehrfach, verknüpfbar), Einstellungen `TimeAndSalesSettings(window, filter)` über `ConfigureTimeAndSales` und persistiert. Handelsplatzwahl im Panelkopf; im verknüpften Panel wechselt sie den Handelsplatz der Gruppe wie im Chart.
- Grenzen: Erreicht eine Antwort das Limit von 2000 Einträgen, sagt die Zeile unten, ab wann die Liste beginnt. Nennt der Kurs einen jüngeren Handel als die Liste, fragt `TradeFeed` nur den jüngeren Teil noch einmal ab. Antworten eines vorherigen Listings oder Zeitfensters werden verworfen; bei einem Abbruch bleibt die letzte Liste grau stehen.
- Noch live zu verifizieren: Feldnamen und Zeitformat der realen `tickHistory`-Antwort, Reihenfolge der gelieferten Liste (angenommen: aufsteigend wie im Web-Widget), Wirkung des Limits (älteste oder jüngste Einträge) und `priceFactor`-Skalierung.
