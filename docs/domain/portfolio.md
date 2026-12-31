# Depot, Konten und Bewertung – Legacy/Web-Abgleich

Stand: 2026-12-15. Statische Quellcodeanalyse; keine persönlichen Depotwerte gelesen, keine Ordermaske geöffnet.

## Quellen

- Legacy dev: app/src/main/java/de/xtpro/xtpclient/application/domain/Portfolio.java, Blob b69b148a860627beb847a355343ae0bff94704b2.
- Legacy dev: app/src/main/java/de/xtpro/xtpclient/application/domain/Account.java, Blob 6ec9077c55cc210a5d2b5748ecb7b86d10dfee48.
- AiTrader: app/src/main/java/comdirect/application/xtpro/DepotHeaderQuery.java, Blob bccc40c1ca297fa3299ac2cdc8973aec69135835.
- Web: main.db9aada47c70ba74.js (portfolioWithCash, cashWithConversions); 9554.473c7c04fb5f3e56.js (PortfolioWidget).
- Ergänzt die [erste Web-Inventur](../analysis/web-account-order-notice-inventory.md).

## Legacy-Codebefunde

Portfolio hält Liste, cutoffPoint, Fehlerstatus und schwache Änderungslistener. Beim ersten Hinzufügen eines Listeners wird die Portfolioabfrage ausgelöst. set ersetzt die Liste, setzt den Stichtagswert und entfernt den Fehler; reportError setzt eine leere Liste und cutoffPoint=0 sowie Fehlertext. Leere Liste und Fehler sind daher nur zusammen mit Status unterscheidbar. Die vorliegende Klasse ist keine vollständige Bewertungsimplementierung.

Portfolio.PortfolioEntry enthält account, instrumentID, openSize (BigDecimal), fifoUnrealisedCost, unrealisedCost, buyTotalSize und sellTotalSize (BigDecimal), buyTotalCost, sellTotalCost, priceFactor, symbols, name, moreProperties und fallbackPrice (Preis/Währung). Wenn beide Kauf-/Verkaufsmengen null sind, leitet der Konstruktor bei nichtnuller offener Position die entsprechenden Mengen und Kosten ab. Abweichung von buyTotalSize minus sellTotalSize gleich openSize erzeugt eine Warnung. Keine Garantie, dass alle gelieferten Einträge die Gleichung erfüllen. FallbackPrice weist negative Preise ab; dies ist eine Legacy-Regel, keine universelle Instrumentregel.

Account besitzt ID, Beschreibung, FX-Gruppe und übergeordnete Account-ID; Registry und Sortierung sind technische Implementierungsdetails. Account und Position sind eigenständige fachliche Identitäten. DepotHeaderQuery ist bereits ein eigenes AiTrader-Interface zum Laden eines Depot-Headers mit Timeout; kein Nachweis eines umfassenden Portfolio-Ports.

## Web-Codebefunde

PortfolioWidget verbindet Instrumentfilter mit positionsbezogenen Handelsplatzauswahlen. Die Auswahl des Anzeige-/Bewertungsplatzes nutzt eine Einstellung nach Positions-ID und fällt sonst auf referencePrice.exchangeId zurück. Positionen und Instrumentstammdaten bzw. Live-Ticker werden separat verarbeitet. Sichtbare Modellfelder: id, instrumentId, netSize, netValue, unrealisedAverageCost, referencePrice. Die Anzeige des unrealisierten Einstandskostenbetrags berechnet unrealisedAverageCost * netSize * priceFactor, sofern Durchschnittskosten und Preisfaktor definiert sind. Preisfaktor und Währung dürfen nicht verloren gehen. Weitere Spalten und Summen: unrealisedProfit, unrealisedProfitPercent, unrealisedCost (siehe Inventur); nicht alle Spalten sind nachgewiesene direkte Serverfelder.

portfolioWithCash kombiniert Portfolio und Cash-Projektion. Die Gesamtbewertung addiert den netValue des Portfolios und den in Systemwährung umgerechneten Cash-Betrag; wenn einer der Teilwerte als unvollständig gilt, wird die Gesamtsumme ebenfalls als partial markiert. cashWithConversions verarbeitet Cash-Beträge je Währung, holt die jeweils benötigten Wechselkursinformationen und berechnet bei vorhandenem Kurs amount / Kurs. Ist der Kurs nicht verfügbar, bleibt der ursprüngliche Eintrag erhalten, fehlt jedoch in der umgerechneten Summe; partial=true. Bei einer gültigen leeren Cash-Liste ist die Gesamtsumme vollständig und null (numerisch 0). Exakte Wechselkursquotierung und Behandlung ungültiger Kurse noch verifizieren. Es wird keine Vollständigkeit des serverseitigen Portfolio-Modells behauptet.

## Zuordnung und offene Semantik

| Legacy | Web | AiTrader-Entwurf |
|---|---|---|
| Account | Account-Kontext, Cash je Währung | AccountId, CashBalance |
| PortfolioEntry.openSize | netSize | PositionQuantity |
| PortfolioEntry.instrumentID | instrumentId | InstrumentId |
| PortfolioEntry.priceFactor | Instrument.priceFactor | PriceFactor |
| PortfolioEntry.unrealisedCost / fifoUnrealisedCost | unrealisedAverageCost, angezeigte unrealisedCost | CostBasis mit Berechnungsmethode |
| FallbackPrice | referencePrice | ValuationPrice (Quelle, Währung, Zeit, Qualität) |
| Portfolio.cutoffPoint | Empfangszeit der kombinierten Projektion | ValuationAsOf / SnapshotMetadata (nicht identische Semantik) |

FIFO-Kosten und durchschnittliche Kosten dürfen nicht ohne Prüfung gleichgesetzt werden. Nettowert, Einstandskosten, realisierte und unrealisierte Gewinne sind unterschiedliche Konzepte. Der Web-Befund beweist nicht die Kostenbasisberechnung des Servers.

## AiTrader-Entwurf

PortfolioProvider und CashBalanceProvider als lesende Ports; ValuationPriceProvider sowie CurrencyConversionProvider getrennt. PortfolioValuation als fachliche Projektion mit Positionswerten, Cash, Gesamtbetrag, Bewertungszeit und expliziter Vollständigkeit. Fehlende Kurse dürfen nicht als vollständiger Nullwert erscheinen. Beträge und Mengen präzise modellieren, Währung und Preisfaktor explizit berücksichtigen. Keine Depotwerte oder Kontenkennungen in UI-/KI-Kontext ohne konkrete Nutzerfreigabe. Account-spezifische Daten und Einstellungen strikt trennen.

Synthetische Tests: leeres Depot, fehlender Bewertungskurs, mehrere Währungen, fehlender FX-Kurs, Preisfaktor ungleich eins, fractional quantity, mehrere Positionen desselben Instruments, abweichende Kostenbasis, veraltete Bewertung, Konto-/Filterwechsel. Weitere Legacy-Bewertungsklassen und exakte Web-Antwortschemata noch untersuchen. Keine Laufzeittests, keine produktiven Handelsaktionen.

## Umsetzung Depotbewertung (Ticket #11)

Stand: 2026-12-19. Fachlogik in `ValueAccountPositions` (Core, UI-unabhängig), Darstellung in `PortfolioView` mit `PositionValuationModel`.

Regeln, abgeleitet aus dem Legacy-`PositionsModel`/`PriceStats` (Spalten „Wert EUR“, „Wert Differenz in EUR“, „Diff. %“) und dem Web-PortfolioWidget:

- Einstandswert = `unrealisedAverageCost` × Menge × Preisfaktor (Preisfaktor der Notierung vor dem des Instruments; unbekannt bleibt leer).
- Positionswert ist der `netValue` des Brokers. Nur wenn der Broker keinen liefert, wird Menge × letzter Kurs × Preisfaktor berechnet. Notiert der Kurs in einer anderen Währung, wird er mit dem aktuellen Wechselkurs umgerechnet ([Wechselkurse](waehrungen.md)); ohne Wechselkurs bleibt der Wert leer. Berechnete Werte sind mit „≈“ und in der Datenqualität als „nicht vom Broker“ gekennzeichnet.
- Unrealisierte G/V = Positionswert − Einstandswert; Prozent bezogen auf den Einstandswert (wie Legacy `getUnrealisedProfit() / unrealisedCostWithPF`).
- Die Spalte „Kurs“ steht in der Währung der Notierung. Ein Kurs älter als 30 Minuten oder ohne Kurszeit gilt als veraltet; fehlende Kurse werden gezählt.
- Summen (Einstand, G/V) erscheinen nur, wenn alle offenen Positionen beitragen; sonst „unvollständig“ mit Anzahl. Guthaben bleibt getrennt je Währung, realisierte Gewinne werden nicht vermischt.
- Instrumentdetails (Name, WKN, ISIN, Preisfaktor) über `InstrumentSearchPort.resolve`, Kurs über die bevorzugte Notierung (`ListingPreference`) und `MarketDataPort`.
- Kontextaktionen: Chart, Nachrichten, Order vorbereiten, Verkauf der Positionsmenge vorbereiten, dazu die gemeinsamen
  Einträge jedes Wertpapiers (üben, Alarm, Handelsplan, Watchlist, Berater fragen, siehe
  [neue Fenster](../architecture/neue-fenster.md)). Es wird nichts übertragen.
- Kontenauswahl ist dieselbe wie in der Statusleiste (`AccountOverviewController`).

Offen: Währung von `unrealisedAverageCost` und `netValue` ist nicht durch einen Live-Befund bestätigt; angenommen wird die Depotwährung wie im Legacy-Client. Die Positionsfelder sind weiterhin nur mit synthetischen Daten getestet.

## Bewertungskurs des Brokerwerts (2026-12-29)

Der Broker liefert `netValue` als Binärbruch (z. B. 599.9999999999999 für 600,00). Beträge werden deshalb nie wie empfangen gezeigt, sondern über `AmountText` kaufmännisch auf zwei Nachkommastellen gerundet (Statusleiste, Depotfenster).

Der Broker nennt nur den Wert, nicht den Kurs dahinter. `ValueAccountPositions.basis` liest ihn aus den Zahlen: Brokerwert ÷ (Menge × Preisfaktor) ergibt den Kurs je Stück; jeder Kurs der gezeigten Notierung (Geld, Mitte, Brief, Letzter; in die Depotwährung umgerechnet), der den Brokerwert auf den Cent ergibt, wird genannt. Passt keiner, bleibt die Menge leer und es wird nichts geraten (anderer Handelsplatz, älterer Kurs). Anzeige: Spalte „Bewertet zu“ im Depotfenster und Tooltip des Positionswerts in der Statusleiste (`ValuationNote`), dort auch die Summen zum Geldkurs, zur Mitte und zum Briefkurs. So lässt sich ein abweichender Betrag in einer anderen App nachvollziehen.

Die Statusleiste zeigt weiter den Brokerwert und rechnet nicht selbst um.

## Was der Wechselkurs ausmacht (2026-12-30)

Die Spalte „davon Währung“ nennt den Teil von Gewinn oder Verlust, den der Wechselkurs gemacht hat. Sie erscheint nur, solange ein Wert im Depot von einer anderen Währung abhängt: eine US-Aktie, auch wenn sie in Euro gehandelt wird, oder ein Schein auf eine US-Aktie, der nicht gegen die Währung gesichert ist. Der Tooltip der Zeile nennt beide Teile und die Bewegung der Währung seit dem Kauf, der Tooltip von „G/V“ und „Offen“ die Summe.

Gerechnet wird in `DepotCurrency` (Core, `application/currency`):

- **Kauftage.** Im Übungskonto kommen sie aus den Buchungen, dort steht auch der Wechselkurs des Kaufs. Beim Depot der Bank kommen sie aus den eingelesenen Umsätzen (Fenster „Handelstagebuch“). Sie zählen nur, wenn deren offene Stückzahl genau der im Depot entspricht. Nennen die Dateien das Depot beim Namen, gelten nur dessen Umsätze und die aus Dateien ohne Depotangabe. Nennen sie es nicht und passen zwei Depots gleich gut, bleibt der Anteil offen, statt die Käufe des falschen Depots zu nehmen.
- **Mehrere Käufe.** Es gilt der durchschnittliche Wechselkurs, gewichtet mit dem Betrag in fremder Währung. Dafür müssen alle Beträge in der Währung des Depots vorliegen; Umsätze in fremder Währung rechnet die Handelshistorie vorher zum Kurs ihres Tages um.
- **Lücken.** Ist der Kauftag, der Basiswert oder der Wechselkurs nicht bekannt, steht in der Spalte „–“ und im Tooltip der Zeile der Grund. Die Summe sagt, wie viele Werte fehlen.

## Das Depotfenster (2026-12-30)

Das Fenster soll auf einer Seite sagen, was man verdient hat, wie viel Risiko man trägt und was einzelne Positionen gerade tun. Was teuer ist, kostet es nur, solange es auf dem Bildschirm steht: `DepotWatch` liest alle drei Sekunden neben dem Fensterthread und lässt danach alle Kurse los.

**Kopf.** Gesamtwert (nur wenn Papiere und Guthaben in einer Währung stehen), Tagesgewinn, offener Gewinn, Positionswert, Guthaben. Ein Guthaben im Minus ist rot und sagt, dass es auszugleichen ist. Einen eingeräumten Kredit nennt die Schnittstelle nicht (`cash` liefert nur Währung und Betrag), deshalb steht er nicht da. Der Tooltip von „Offen“ schätzt den Gewinn nach Steuern mit 26,375 %.

**Verlauf.** Die Bank nennt keinen Depotwert vergangener Tage. `DepotCourse` hält deshalb je Tag Wert und Tagesgewinn fest (`research/depot/verlauf.json`, nur auf dem Rechner des Nutzers) und verkettet die Tage so, dass Ein- und Auszahlungen und Käufe nicht als Gewinn zählen. Das Übungskonto hat seinen Verlauf schon. Daneben liegt ein Index in Prozent; ein Rechtsklick auf die Kurve wählt ihn.

**Risiko in Worten.** `DepotRisk` macht aus den Positionen höchstens ein paar Sätze, die Rechnung steht im Tooltip, ein Klick führt zur Lektion. Aktien zählen mit ihrem Beta, Produkte werden mit ihrem Modell neu bewertet statt mit einem festen Hebel. Ein Satz erscheint nur, wenn es etwas zu sagen gibt.

**Aufteilung.** `DepotSplit` fasst nach Basiswert, Art, Branche und Währung zusammen. Mehrere Scheine auf dieselbe Aktie stehen so in einer Zeile.

**Spalten.** Tagesveränderung und Tagesverlauf kommen aus `DepotDays`, derselben Rechnung wie auf der Startseite. Spalten für Scheine (Basiswert, Gewinnschwelle, Restlaufzeit, Zeitwert je Tag) zeigen sich nur, wenn ein Schein im Depot liegt, „Abstand“ nur, wenn es einen Stopp, ein Ziel oder eine Knock-out-Schwelle gibt. „Gehalten“ kommt aus dem Übungskonto oder dem [Handelstagebuch](handelstagebuch.md).

Übungskonto und echtes Depot werden nie zusammengerechnet. Berater lesen dasselbe über `depot_read`, ohne Kontonummer.

## Das Orderfenster (2026-12-30)

Der Zustand steht in Worten: „wartet, noch 1,4 % bis zum Limit“ (`OrderWaiting`). Mehrere markierte oder alle offenen Orders lassen sich mit einer Rückfrage streichen, aber nur im Übungskonto. `OrderFlow.cancelAll` lehnt jedes andere Depot ab, bevor etwas vorbereitet wird; bei der Bank bleibt es bei einer Order je Rückfrage, und dort ist das Senden weiterhin gesperrt.
