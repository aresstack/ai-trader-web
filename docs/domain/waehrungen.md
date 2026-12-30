# Wechselkurse

Alle Umrechnungen laufen über einen Dienst: `CurrencyRates` (`ai-trader-core`, Paket `application/currency`). Wer einen Betrag umrechnen will, holt ihn sich mit `context.research().find(CurrencyRates.class)`.

## Woher ein Kurs kommt

1. **Laufender Kurs der Verbindung.** Der Dienst fragt von sich aus nur Euro gegen Dollar, weil die Brokersuche dieses Paar über seine Wertpapierkennnummer findet. Die Antwort gilt eine Minute.
2. **Referenzkurs der Europäischen Zentralbank.** 29 laufende Währungen, jeder Bankarbeitstag seit dem 4. Januar 1999. Er gilt, wenn die Verbindung kein Paar liefert, und für jeden Tag in der Vergangenheit.

Es gilt immer der neuere von beiden. Andere Währungspaare werden über den Euro gerechnet, mit den Kursen ein und desselben Tages.

Andere Paare (zum Beispiel Euro gegen Pfund) sucht das Programm nur dann beim Broker, wenn eine Berechnung ausdrücklich den laufenden Kurs braucht (`TradingData.fxRate`). Eine Suche nach „EUR/GBP“ bringt sonst rund hundert Zertifikate mit. Ohne Treffer gilt auch dort der Referenzkurs.

## Regeln

- Der Dienst wartet nie. Was fehlt, wird im Hintergrund geholt, `onChange` meldet es.
- Ein Kurs wird nie geraten. Ohne Kurs nennt `missing(…)` den Grund als Satz.
- Wochenenden und Feiertage nehmen den Kurs vom Bankarbeitstag davor. Vor 1999, für unbekannte Währungen und für Währungen, die es nicht mehr gibt, gibt es keinen Kurs.
- Ein laufender Kurs, der mehr als 10 % neben dem Referenzkurs liegt, gehört zu etwas anderem (zum Beispiel einem Zertifikat auf das Paar). Er wird nicht verwendet und steht einmal im Protokoll.
- Preise in Pence („GBX“, „GBp“), südafrikanischen Cent und israelischen Agorot werden als Hundertstel gelesen.
- `convertOn` rechnet mit dem Kurs des Tages, `convert` mit dem heutigen.

## Kursgewinn und Währungsbewegung

`CurrencyEffect` teilt ein Ergebnis in zwei Teile, die zusammen genau das ganze Ergebnis ergeben:

- **Währung:** eingesetzter Betrag mal Änderung des Wechselkurses seit dem Kauf.
- **Kurs:** der Rest.

Beispiel mit erfundenen Zahlen: 900 € kaufen eine Aktie für 1.000 $ (1 $ = 0,90 €). Sie steigt auf 1.100 $, der Dollar fällt auf 0,81 €. Aus 900 € werden 891 €. Der Kurs brachte 81 €, der Dollar kostete 90 €.

Das gilt auch für eine US-Aktie, die in Euro an einer deutschen Börse gekauft wurde: Ihr Eurokurs trägt den Dollar mit. Welche Währung mitspielt, sagt `HomeCurrency` aus dem Land der ISIN. Länder, die nur als Sitz dienen (Irland, Luxemburg, Kaimaninseln), bleiben unbeantwortet. Bei Derivaten zählt die Währung des Basiswerts, bei währungsgesicherten gar keine.

Mehrere Käufe und Verkäufe rechnet `CurrencySplit`: `held` für das, was noch im Depot liegt (durchschnittlicher Wechselkurs der Käufe), `sold` für das Verkaufte (zuerst gekauft, zuerst verkauft). Rücktest, Handelshistorie und Depot benutzen dieselbe Rechnung. `DepotCurrency` macht daraus die Anzeige je Position, siehe [Depot](portfolio.md).

## Wo umgerechnet wird

| Stelle | Was |
| --- | --- |
| ETF-Vergleich | Gebühren, Spanne, Mindestsummen von Aktionen und Fondsvolumen zum aktuellen Kurs |
| Rücktest und Schattenlauf | jeder Kauf und Verkauf zum Kurs seines Tages, Ergebnis nach Kurs und Währung geteilt |
| Verfallende Derivate | Auszahlung zum Kurs des Bewertungstags |
| Handelshistorie | Umsätze in fremder Währung zum Kurs des Handelstags |
| Gebühren und Ausstiegsvorschau | Beträge der [Preisliste](gebuehren.md) zum Kurs des Ordertags, Ziel in Euro gegen Ergebnis in Dollar |
| Größte Stückzahl | Budget in Euro gegen einen Briefkurs in anderer Währung |
| Grenze je Basiswert | Entwurf und Bestand in der Währung der Grenze, zum aktuellen Kurs |
| Ordervorbereitung | Kurswert auch in Euro, Vergleich mit dem Guthaben auf dem Konto, Summe der Kosten, die der Broker in mehreren Währungen nennt. Die Gebühr laut Preisliste steht in der Währung, in der die Bank sie abbucht |
| Depot | Positionswert aus einem Kurs in fremder Währung, wenn die Bank keinen Wert nennt; Spalte „davon Währung“ für den Anteil des Wechselkurses am Gewinn |
| Gewichte im Indexbeitrag unter dem Chart | Marktkapitalisierungen und Kurse der Mitglieder in der Währung, in der die meisten vorliegen (`OneCurrency`) |
| Startseite, Karte „Mein Depot“ | „heute“: Kurs zum Wechselkurs seines Tages, der Schlusskurs davor zum Wechselkurs des Handelstags davor. So zählt mit, was der Dollar gemacht hat |
| Einstandslinie im Chart | Einstand aus Depot oder Übungskonto in der Währung des Charts, zum aktuellen Kurs |
| Kursalarm „Abstand zum Einstand“ und Vorschlag „Einstand“ | Einstand in der Währung des Kurses, zum aktuellen Kurs; im Gedächtnis bleibt der gezahlte Betrag |
| Hinweis „im Depot“ in der Watchlist | Kurs in der Währung des Depots, verglichen mit dem gezahlten Preis |
| Aktienüberblick: Spanne, Kursziele, ähnliche Werte | in der Währung des Kurses, den der Nutzer sieht (`PageCurrency`) |
| Aktienüberblick und Handelsideen: KGV, KUV, Dividendenrendite, Abstand zum Kursziel | Kurs in der Währung, in der die Firma berichtet (`SharePrices`): heute zum aktuellen Kurs, frühere Jahre zum Kurs am Ende des Geschäftsjahrs |
| Screener: KGV, KUV, KBV und Dividendenrendite aus Unternehmensseiten | Gewinn, Umsatz, Dividende und Eigenkapital in der Währung, in der die Seite den Börsenwert nennt, zum aktuellen Kurs; ohne Wechselkurs bleibt die Zahl unbekannt |
| Durchschnitt und Spanne der Kursziele (Aktienüberblick, Berater) | in der Währung, in der die meisten Ziele lauten; eines ohne Wechselkurs zählt nicht mit, statt den Durchschnitt zu verfälschen |
| Unternehmen, Reiter „Analysten“: Abstand zum Kursziel | Ziel in der Währung des Hauses, der Abstand zum Kurs mit dem aktuellen Wechselkurs; ohne Wechselkurs steht dort „–“ |
| Abendbericht: hat die Marke gehalten? | Kurs des Basiswerts in der Währung der Barriere, wie der Schein ihn kennt |
| Rücksetzer: Dividendenabschlag | Dividende in einer anderen Währung als der Kurs, zum Kurs des Ex-Tags |
| Handelstagebuch | Kauf und Verkauf je zum Kurs ihres Tages; ohne Kurs bleibt das Ergebnis unbekannt |
| Dividenden von Basiswerten | Ausschüttung in einer anderen Währung als der Kurs, zum Kurs des Bewertungstags; ohne Kurs zählt die Dividendenrendite |

Die Sätze dazu kommen aus `CurrencyNotes`, damit überall dasselbe steht.

Eine Ausnahme gibt es bei Zahlen je Aktie: Berichtet eine Firma mit amerikanischer ISIN nicht in Dollar, ist das Papier ein Hinterlegungsschein. Er kann für mehrere Aktien oder für einen Teil einer Aktie stehen (bei TSMC einer für fünf). Gewinn und Dividende je Aktie werden dann nicht gegen seinen Kurs gerechnet, es bleibt die Zahl des Anbieters. Der Screener vergleicht nur die Zahlen der ganzen Firma mit ihrem Börsenwert. Die Regel steht in `DepositaryReceipt`.

## Ablage und Quelle

- Datei `exchange-rates.json` im Ordner `trading` der Programmdaten, etwa 2,5 MB. Beim ersten Start wird die ganze Reihe geladen (1,5 MB, rund fünf Sekunden im Hintergrund), danach nur noch die letzten Tage, und nur wenn ein neuer Bankarbeitstag veröffentlicht ist (gegen 16 Uhr).
- Adresse: `https://data-api.ecb.europa.eu/service/data/EXR/D..EUR.SP00.A`. Die EZB erlaubt die freie Nutzung ihrer Statistiken mit Quellenangabe; jeder Kurs trägt den Namen „Referenzkurs der EZB“ und seinen Tag.
- Ob der letzte Abruf gelang, steht im Fenster [„Datenquellen“](../architecture/datenquellen.md) und im Protokoll bei der EZB; „Erneut prüfen“ holt einen gescheiterten gleich nach.
- Die Demo rechnet mit einem erfundenen Verlauf und fragt niemanden.

## Geprüft

- Gegen den echten Dienst der EZB am 30.12.2026: 44 Währungen (davon 15 inzwischen eingestellt), 7.229 Tage. Stichproben stimmen mit der veröffentlichten Datei überein.
- Euro gegen Dollar aus einer echten comdirect-Sitzung am 29.12.2026 (Titelleiste). Andere Paare hat noch niemand in einer echten Sitzung gesehen.
