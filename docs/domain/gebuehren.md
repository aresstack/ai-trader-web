# Gebühren: was eine Order kostet

Stand: 2026-12-30. Kern: `application.trading.cost` und `domain.trading.cost`. Preisliste und eigene Angaben:
`JsonFeeTariffSource` in `ai-trader-adapter-local`. Oberfläche: `demo.ui.fx.settings.FeesPage`.

Das Programm bringt die Preisliste von comdirect mit und rechnet überall damit: in der Order, im Handelsplan, beim
Vergleich der Handelsplätze, im Übungskonto, bei Handelsideen, beim Wechsel in einen anderen Schein, in Rücktests, im
Forschungslabor und in den Antworten der Berater. Eintragen muss man nichts. Was eine Order kostet, zeigt die Seite
**Einstellungen → Gebühren** für jeden Betrag, zum Beispiel für 2.000 €:

> | | Eine Order | Kauf und Verkauf | Kurs muss steigen |
> |---|---|---|---|
> | Optionsschein oder Zertifikat von BNP Paribas, Morgan Stanley oder Société Générale | 0,00 € | 0,00 € | 0,0 % |
> | Optionsschein oder Zertifikat von einer anderen Bank | 9,90 € | 19,80 € | 1,0 % |
> | Turbo, Knock-out oder Mini-Future | 9,90 € | 19,80 € | 1,0 % |
> | Aktie oder ETF, direkt gehandelt | 9,90 € | 19,80 € | 1,0 % |
> | Aktie oder ETF bei Xetra, Tradegate oder gettex | 12,40 € | 24,80 € | 1,2 % |
> | Aktie in New York | ab 12,90 € | ab 25,80 € | ab 1,3 % |

Dazu kommt immer die Spanne. Jede Gebühr ist **geschätzt**. Verbindlich ist nur, was die Bank vor der Order anzeigt.

## Die Preisliste

Gültig ab 15. Juli 2026, verglichen am 30. Dezember 2026. Eine Order kostet die Ordergebühr der Bank und das, was die Börse
nimmt.

| Wo gehandelt wird | Ordergebühr | Börse |
|---|---|---|
| direkt mit einer Bank (LiveTrading) | 4,90 € + 0,25 %, mindestens 9,90 €, höchstens 59,90 € | nichts |
| Xetra, Tradegate, gettex, Quotrix, LS Exchange, Stuttgart; Frankfurt bei Scheinen und Zertifikaten | dasselbe | 2,50 € |
| Berlin, Düsseldorf, Hamburg, Hannover, München; Frankfurt bei allem anderen | dasselbe | 5,00 € |
| im Ausland | 7,90 € + 0,25 %, mindestens 12,90 €, höchstens 62,90 € | nennt die Liste nicht, darum steht „ab“ davor |

**Ab 1.000 € je Order frei** sind Optionsscheine und Zertifikate von BNP Paribas, Morgan Stanley und Société Générale, ohne
Enddatum. Das gilt direkt mit der Bank. An der Börse gilt es bei BNP Paribas und Morgan Stanley nur in Stuttgart, bei
Société Générale nur in Frankfurt. Es zählt der Betrag der einzelnen Order: Ist ein Schein so weit gefallen, dass der Verkauf
weniger als 1.000 € bringt, kostet der Verkauf wieder Gebühren.

**Turbos, Knock-outs und Mini-Futures** kosten immer den vollen Preis. Seit dem 16. Juni 2026 verbietet die BaFin den Banken
jeden Vorteil, der zum Handel mit ihnen verlockt, also auch erlassene Gebühren und Rabatte.

Quellen:

- [Preis- und Leistungsverzeichnis der comdirect](https://dl.avl-investmentfonds.de/pdf/comdirect_preisleistung.pdf), gültig ab
  15.07.2026
- [Angebot für Derivate](https://www.comdirect.de/wertpapierhandel/tradingspecials.html) und
  [die Meldung dazu](https://www.comdirect.de/cms/ueberuns/de/presse/dauerhaft-guenstiger-derivatehandel.html)
- [Allgemeinverfügung der BaFin zu Turbo-Zertifikaten](https://www.bafin.de/ref/19933514) und
  [was sie verbietet](https://legal.pwc.de/de/news/fachbeitraege/aktuelle-informationen-zur-allgemeinverfuegung-der-bafin-betreffend-turbo-zertifikate)

## Beispiele

Von Hand nach der Liste gerechnet. `JsonFeeTariffSourceTest.theListAnswersTheUsualOrders` prüft jedes davon.

| Was | Wo | Betrag | Gebühr | Rechnung |
|---|---|---|---|---|
| Optionsschein von BNP Paribas | direkt | 1.000,00 € | 0,00 € | ab 1.000 € frei |
| derselbe | direkt | 999,99 € | 9,90 € | 4,90 € + 2,50 € liegt unter dem Mindestbetrag |
| Zertifikat von Société Générale | direkt | 5.000 € | 0,00 € | frei |
| Optionsschein von „SOCIETE GENERALE EFFEKTEN GMBH“ | direkt | 5.000 € | 0,00 € | dieselbe Bank, anders geschrieben |
| Optionsschein von Morgan Stanley | Stuttgart | 1.000 € | 0,00 € | frei |
| Optionsschein von Société Générale | Frankfurt | 1.000 € | 0,00 € | frei |
| derselbe | Stuttgart | 1.000 € | 12,40 € | dort nicht frei: 9,90 € + 2,50 € |
| Optionsschein von BNP Paribas | Frankfurt | 1.000 € | 12,40 € | dort nicht frei: 9,90 € + 2,50 € |
| Optionsschein von UBS | direkt | 1.000 € | 9,90 € | Mindestbetrag |
| Turbo von BNP Paribas | direkt | 5.000 € | 17,40 € | 4,90 € + 12,50 €, bei Turbos nie frei |
| Aktie | direkt | 2.000 € | 9,90 € | 4,90 € + 5,00 € |
| Aktie | Xetra | 2.000 € | 12,40 € | 9,90 € + 2,50 € |
| Aktie | Xetra | 10.000 € | 32,40 € | 4,90 € + 25,00 € + 2,50 € |
| ETF | Tradegate | 100.000 € | 62,40 € | Höchstbetrag 59,90 € + 2,50 € |
| Aktie | Frankfurt | 1.000 € | 14,90 € | 9,90 € + 5,00 € |
| Aktie | Düsseldorf | 1.000 € | 14,90 € | 9,90 € + 5,00 € |

## Wenn du etwas anderes zahlst

Beides steht auf derselben Seite, und die Tabelle darüber rechnet sofort damit (`OwnConditions`):

- **Rabatt in Prozent.** comdirect gibt 15 % auf die Ordergebühr, wenn man im halben Jahr davor mindestens 125-mal gehandelt
  hat. Das Programm zieht ihn auch vom Mindestbetrag ab; die Liste sagt dazu nichts Ausdrückliches.
- **Fester Preis je Order**, etwa für neue Kunden, mit einem letzten Tag. Er gilt nur in Deutschland. Danach zählt wieder die
  Preisliste.

Was die Börse nimmt, bleibt dabei gleich, ebenso der Preis für Turbos und Knock-outs. Freie Orders bleiben frei.

Reicht das nicht, etwa bei einem anderen Depotmodell, ändert man unter **Einzelne Regeln ändern …** die Liste selbst
(`TariffView`). Dann gelten nur noch die eigenen Regeln, Rabatt und fester Preis zählen nicht mehr, und ein Knopf führt zur
Preisliste zurück.

## Wie das Programm die Gebühr findet

- Es gewinnt die Regel, die am genauesten passt. Unter gleich genauen zählt die mit der höheren Grenze („ab 1.000 €“).
  Einzelheiten stehen im [Kostenpaket](../trading-system/packages/p1-kosten.md#regeln-die-der-code-festlegt).
- **Unbekannt ist nie kostenlos.** Fehlt eine Angabe, an der der Preis hängt, steht „unbekannt“ da. Beispiel: ein Optionsschein
  für 2.000 €, dessen Bank nicht bekannt ist. Er könnte frei sein oder 9,90 € kosten.
- Vorausschauen und Rückblicke brauchen trotzdem eine Zahl, etwa die Stückzahl im Handelsplan. Sie nehmen dann 10 € und
  sagen „angenommen“ (`TypicalCosts`). Order, „Verkauf in Teilen“ und Börsenplätze tun das nicht. Das Übungskonto nimmt die Gebühr, die
  man dort eingestellt hat, und sagt es ebenso.
- **Direkt oder Börse?** comdirect führt eine Bank, mit der man direkt handelt, als Handelsplatz mit ihrem Namen.
  `DirectTrading` erkennt sie daran: „BNP Paribas“ ist Direkthandel, „LS Exchange“ eine Börse. `DirectTrading.names(…)` nennt
  einen Handelsplatz so, wie die Liste ihn kennt. Wer eine Gebühr erfragt, nimmt diese Methode.
- Eine Vorausschau, für die noch kein Handelsplatz gewählt ist, rechnet mit dem Direkthandel.
- **Produktgruppen:** `WARRANT`, `KNOCK_OUT`, `CERTIFICATE`, `SHARE`, `ETF`. Bei Derivaten nennt sie `ProductType.tariffGroup()`.
- **Alte Tage in Rücktests:** Die Liste beginnt am 15. Juli 2026. Für Tage davor zählt, was der Handel heute kosten würde.
- **Mehrere Ausführungen** einer Order am selben Tag kosten einmal.
- **Knapp unter der Grenze** sagt die Ordermaske „Mit 1.220 Stück ohne Gebühr“ und trägt sie auf einen Klick ein (`CheaperOrder`).
  Das gilt bis zu einem Zehntel mehr Stück, und nur, wenn Geld oder Bestand dafür reichen. Gerechnet wird mit einem Kurs, der noch
  einen Cent oder 1 % tiefer liegt, damit die Order auch dann frei bleibt.
- **Ein Kauf mit einem Limit über dem Kurs** wird zum Kurs ausgeführt. Er ist dann weniger wert und kostet vielleicht doch eine
  Gebühr. Die Ordermaske nennt diese (`CheaperOrder.charged`).
- Kurse in anderer Währung: siehe [Wechselkurse](waehrungen.md).

Nicht gerechnet werden: Aufschlag für Orders am Telefon (14,90 €), Ausüben eines Optionsscheins (14,90 €; die Einlösung am
letzten Tag ist kostenlos), Maklercourtage an Börsen mit Parkett (etwa 0,08 %) und der Aufschlag auf den Wechselkurs.

## Was die Berater wissen

`trader_fees` nennt ohne Angabe die üblichen Orders nebeneinander und mit Produkt, Bank und Handelsplatz die Gebühr genau
dieser Order. Vorgabe für den Betrag ist der Einsatz aus „Mein Handel“. Die Schule beantwortet dazu „Was kostet mich eine
Order?“ und „Bei welchen Scheinen zahle ich keine Ordergebühr?“.

## Wenn comdirect die Preise ändert

1. In `ai-trader-adapter-local/src/main/resources/fees/comdirect-tariff.json` bekommt jede betroffene Regel `validTo` (der letzte
   Tag), und eine neue mit `validFrom` kommt dazu. So bleiben ältere Rechnungen richtig. `version`, `source` und `checkedAt`
   anpassen.
2. Hat sich nichts geändert, genügt ein neues `checkedAt`. Ist der letzte Vergleich älter als ein Jahr, sagt es die Seite.
3. Beispiele hier und in `JsonFeeTariffSourceTest` nachrechnen.

Im Demo-Modus rechnen die Fenster mit einer erfundenen Liste (`fees/demo-tariff.json`). Die Seite „Gebühren“ zeigt auch dann, was
comdirect wirklich nimmt.

## Wo was liegt

| Baustein | Aufgabe |
|---|---|
| `fees/comdirect-tariff.json` | die Preisliste, 18 Regeln |
| `~/.ai-trader/trading/fees/conditions.json` | Rabatt und fester Preis |
| `~/.ai-trader/trading/fees/tariff.json` | eigene Regeln, sobald man welche speichert; nur bestätigte zählen |
| `JsonFeeTariffSource` | liest alle drei, `published()` ist die Liste ohne eigene Angaben |
| `CostPlanning.fee(FeeRequest)` | die Gebühr einer Order; `CostModule` baut den Dienst |
| `UsualOrder` | die sechs üblichen Orders der Seite und des Beraters |
| `TypicalCosts` | Gebühr mit Annahme, für Vorausschauen und Rückblicke |
| `CheaperOrder` | wie viele Stück mehr die Gebühr sparen |
| `OrderOutlook` | was nach beiden Gebühren herauskommt: am Ziel, am Stopp, beim Verkauf, und ab welchem Kurs ein Kauf im Plus ist |
| `VenueComparison` | was eine Order an jedem Handelsplatz kostet, siehe [Kurse und Börsenplätze](../oberflaeche/kurse-und-boersenplaetze.md) |
| `FeeSettings.open(…)` | öffnet die Seite aus einem anderen Fenster |
| `FeeTools` | `trader_fees` |

Tests: `JsonFeeTariffSourceTest`, `FeeToolsTest` (`ai-trader-adapter-local`), `OwnConditionsTest`, `TariffCostPlanningTest`,
`TypicalCostsTest`, `CheaperOrderTest`, `OrderOutlookTest` (`ai-trader-core`), `ReplayMarketGroupTest` (`ai-trader-analysis`),
`FeesPageTest`, `TariffViewTest`, `CheaperOrderInTicketTest`, `OrderOutlookInTicketTest` (Fenster).
