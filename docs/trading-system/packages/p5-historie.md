# P5 Historie: Import, FIFO, Positionsgruppen, Replay, Vergleichsdepot, Kennzahlen

Stand: 2026-12-22. Zu sehen ist das unter „Buchungen und genaue Rücktests“ im Menü der [Auswertung](../auswertung.md).

## Was es gibt

`EvaluationModule.history(...)` liefert `TradeHistory`, `EvaluationModule.evaluation(...)` liefert
`Evaluation`. Beides läuft ohne JavaFX und ohne Brokerzugriff; eine Ausführung existiert nur als
`VirtualFill`.

| Modul | Klasse | Aufgabe |
|---|---|---|
| adapter-comdirect, `adapter.comdirect.history` | `TurnoverOverviewReader`, `TaxDetailReader` | je ein Leser für Umsatzübersicht und steuerliche Detailansicht |
| | `ComdirectExportReader` | Kopfzeile hinter beliebig langem Vorspann finden, Spalten über ihre Titel zuordnen, Zeilen lesen |
| | `ExportText` | Zeichensatz erkennen, Semikolon-Zeilen mit Anführungszeichen, deutsche Zahlen und Daten, Prüfsumme |
| analysis, `analysis.evaluation` | `ImportedHistory` | Vorschau, idempotenter Import, Gruppen, Kennzahlen der echten Historie |
| | `PositionGrouping` | Positionsgruppen vom ersten Stück bis Bestand null über `FifoLots` |
| | `PerformanceMetrics` | dieselben Kennzahlen für echte Historie und jeden Lauf |
| | `ReplayEvaluation` | Läufe starten, fortsetzen, abbrechen, vergleichen, exportieren; Vergleichsdepot |
| | `SignalReplay` | Einstiegs- und Ausstiegsstrategien Kerze für Kerze nachspielen |
| | `HistoryVariants` | echte Positionen unter anderer Größenregel oder anderem Ausstieg |
| | `ReplayMarket`, `TradeDraft` | Regeln für virtuelle Ausführungen, Gebühren, Bewegungen nach dem Einstieg |
| core, `application.trading.history` | `RunProgress`, `RunStore` (erweitert) | Stand eines Laufs, damit er nichts zweimal entscheidet |
| adapter-local, `adapter.local.history` | `JsonTradeHistoryStore`, `JsonRunStore` | `history.json` und `runs.json` im Datenverzeichnis |
| adapter-demo, `adapter.demo.trading.history` | `HistoryFixtures` | synthetische Exportdateien und Zeilen |

## Import

- **Erkennung.** Zeichensatz: Byte-Order-Mark, sonst strenges UTF-8, sonst Windows-1252. Die
  Kopfzeile wird in den ersten 60 Zeilen gesucht. Spalten werden über bekannte Schreibweisen
  ihrer Titel gefunden („Stück / Nom.“, „Geschäftstag“, „Ausführungskurs“, „Umsatz in EUR“,
  „Gewinn/Verlust“ und weitere, siehe `ComdirectExportReader.Column`). Nicht ausgewertete Spalten
  werden genannt. Fehlt Stückzahl, WKN/ISIN oder jedes Datum, blockiert ein Befund den Import.
- **Kauf oder Verkauf.** Umsatzübersicht: Zugang positiv, Abgang negativ. Steuerliche
  Detailansicht: eine Zeile mit steuerlichem Ergebnis ist eine Veräußerung, sonst Abgang negativ.
  Nennt die Datei eine Geschäftsart, die dem Vorzeichen widerspricht, gilt die Geschäftsart und
  die Zeile wird gemeldet.
- **Getrennte Angaben.** Geschäfts-, Buchungs- und Steuerdatum, Kurs, Umsatz, Kosten, Steuern und
  ausgewiesene steuerliche GuV bleiben eigene Felder. Eine Ausführungszeit gibt es nur, wenn die
  Datei eine nennt.
- **Herkunft.** Jede Zeile trägt Exporttyp, Dateiname, SHA-256 des Dateiinhalts, Quellzeile,
  Leser-Version und erkannten Zeichensatz. Die Zeilen-ID ist die Prüfsumme aus Datei, Zeilennummer
  und Zeileninhalt.
- **Kein Verdoppeln.** Derselbe Dateiinhalt fügt nichts hinzu. Eine Zeile, die eine andere Datei
  desselben Exporttyps schon geliefert hat (überlappende Zeiträume), wird nicht noch einmal
  gespeichert. Innerhalb einer Datei bleiben zwei gleiche Zeilen zwei Ausführungen.
- Die Datei wird nur gelesen. Es gibt keinen Upload.

## Positionsgruppen

Je Konto und Instrument laufen alle Käufe und Verkäufe vom ersten Stück bis Bestand null in eine
Gruppe; der nächste Kauf danach eröffnet eine neue (Wiedereinstieg). Grundlage ist die
Umsatzübersicht. Zeilen der steuerlichen Detailansicht beschreiben dieselben Verkäufe noch einmal
und liefern nur ihr steuerliches Ergebnis, wenn Instrument, Stückzahl und ein Datum eindeutig
passen. Gibt es zu einem Instrument nur Steuerzeilen, wird aus diesen gerechnet.

- **Rollen:** Eröffnung, Teilausführung derselben Order (gleiche Ordernummer), Nachkauf unter
  bzw. Aufstockung über dem durchschnittlichen Einstand, Wiedereinstieg, Teilverkauf, Schließung.
  Ohne Uhrzeit und Ordernummer bei gleichem Tag und Kurs bleibt die Absicht `UNKNOWN`.
- **Ergebnis:** Verkaufsumsätze minus ausgewiesene Verkaufskosten minus FIFO-Kosten der
  verkauften Stücke; ausgewiesene Kaufkosten gehen einmal in die Kostenbasis. Die steuerliche GuV
  steht daneben. Weichen beide ab, sagt ein Befund, dass die Differenz allein keine Gebühr belegt.
- **Reihenfolge am selben Tag:** Ohne Uhrzeiten werden Käufe vor Verkäufen angenommen. Wäre auch
  die umgekehrte Reihenfolge möglich, ist die Gruppe gekennzeichnet und trägt beide Varianten.
- **Unvollständige Historie:** Ein Verkauf ohne importierten Kauf wird keinem Los zugeordnet und
  gemeldet; die Gruppe zählt in keiner Kennzahl.

## Läufe

Die Lauf-ID folgt allein aus der `RunSpec`. Dieselbe Spezifikation findet den gespeicherten Lauf
mit seinen eingefrorenen Entscheidungen, jede geänderte Angabe ergibt einen neuen Lauf.

**Mit Einstiegsstrategie (`entry` gesetzt).** `SignalReplay` geht die Kerzen der Notierung durch.
Am Schluss jeder Kerze sehen die Regeln die Reihe bis zu diesem Moment (`BarSeries.until`) und den
Plan, wie er damals galt; spätere Kerzen und später erfasste Planversionen existieren nicht.

- Ein Kauf füllt frühestens zur Eröffnung der Kerze nach der Bestätigung, ein Verkauf zur
  Eröffnung der Kerze nach seinem Signal, jeweils um die Slippage verschlechtert.
- Ein ruhendes Verkaufslimit (Ziel des Einstiegssignals) füllt nur sicher, wenn die Reihe eine
  Geldkursreihe ist und die Kerze Volumen am Limit hatte. Liegt nur das Hoch einer anderen
  Kursreihe über dem Limit, ist die Ausführung `INDETERMINATE`; weitergerechnet wird ohne sie, die
  Position trägt das vorsichtige und das günstige Ergebnis und zählt in keiner Kennzahl.
- Hat die Reihe bekannte Lücken, ist ein Einstieg nicht belegt.
- Nur Long, eine Position zur Zeit. Ein Signal bei gebundenem Kapital, bei widerlegter These oder
  nach der Frist eröffnet nichts und wird als ausgelassenes Signal mit der entgangenen Bewegung
  gezählt. Dasselbe gilt für verworfene und abgelaufene Beobachtungen.
- Bei mehreren Ausstiegssignalen gewinnt die Rangfolge aus `OrderIntent.priority()`; das andere
  Signal steht als Befund an der Position.
- Gebühren kommen aus `CostPlanning.fee`. Ist eine unbekannt, gibt es kein Nettoergebnis.
- `LIVE_SHADOW` wächst: ein erneuter Start verarbeitet nur die seither geschlossenen Kerzen.
  `RunProgress` hält Stand, freie Mittel, Beobachtungen und wartende Orders.

**Signal im Basiswert, Ausführung im Produkt.** Nennt der Lauf ein Produkt, kommen die
Einstiegssignale weiter aus der Notierung in `listingId`, gehandelt wird aber das Produkt. Das
Produkt steht im Feld `variant` als `product=<Listing-ID>`; fehlt die Angabe, gilt das Produkt
des Handelsplans. Nennen die Fassungen eines Plans verschiedene Produkte, scheitert der Lauf mit
`PRODUCT_UNCLEAR`, bis die Variante eines nennt.

- Kauf und Verkauf füllen zur Eröffnung der ersten Produktkerze, die nach dem Signal begonnen hat
  und in die laufende Signalkerze fällt. Ohne Produktkurs wartet die Order; bis zum Ende des Laufs
  unausgeführt bleibt sie als ausgelassenes Signal bzw. offene Position mit `NO_FOLLOWING_PRICE`.
- Stückzahl, Gebühren, Währung und die Bewegungen nach dem Einstieg sind die des Produkts.
- Das Ziel eines Einstiegssignals ist ein Kursniveau des Basiswerts und wird nie zum Limit im
  Produkt. Erreicht eine Kerze des Basiswerts das Niveau, wird das Produkt zum nächsten Kurs
  verkauft (`TARGET_IN_UNDERLYING`).
- Ausstiegsregeln lesen die Kerzen des Produkts und dessen Einstiegskurs, wie es das
  Strategiepaket festlegt.
- Kommt das Produkt aus dem Plan, gibt es keinen Einstieg, bevor der Plan es genannt hat
  (`PRODUCT_NOT_CHOSEN`).
- Das Vergleichsdepot bewertet einen solchen Lauf am Geldkurs des Produkts.

**Ende des Produkts im Lauf (`ProductLife`).** Bedingungen kommen aus der Planfassung, in der das
Produkt gewählt wurde, sonst von der Stammdatenseite (`TradingData.productSheet`, gedeutet von
`DerivativeAnalysis.terms`).

- Eine Position, die den Bewertungstag überdauert, wird laut Bedingungen ausgezahlt:
  `DerivativeAnalysis.payoutAtMaturity` zum Tagesschluss des Basiswerts am Bewertungstag, ohne
  Verkaufsgebühr, als Ausführung mit der Absicht `PRODUCT_TERMINATION` und dem Befund
  `PAYOUT_BY_TERMS`. Entschieden wird das mit der ersten Signalkerze nach dem Bewertungstag oder
  am Ende des Laufs. Wartende Verkaufsorders verfallen, das Kapital wird wieder frei.
- Hängt das Produkt an einer fremden Währung, gilt der Wechselkurs des Bewertungstags
  (`CurrencyRates.rateOn`, Referenzkurs der EZB), nie der heutige. Er steht als Befund an der
  Position. Auch der Blick auf die Tage danach nimmt den Kurs des jeweiligen Tages.
- Fehlt der Schlusskurs, die Zuordnung des Basiswerts, der Wechselkurs des Bewertungstags oder
  ein geprüftes Auszahlungsmodell, endet die Position ohne Ergebnis (`PRODUCT_ENDED_UNVALUED`,
  Ausgang unbestimmt). Ihr Kapital bleibt im Lauf gebunden. Ein Modellwert oder innerer Wert wird
  nicht eingesetzt.
- Ordnet die Datenversorgung keinen eindeutigen Basiswert zu, wird die Signalnotierung genommen
  und das gesagt (`UNDERLYING_ASSUMED`).
- Ein Signal am oder nach dem Bewertungstag kauft nichts (`PRODUCT_EXPIRED`); ebenso eine
  Kauforder, für die es bis dahin keinen Produktkurs mehr gab.
- Knock-out-Produkte enden in der Kerze des Basiswerts, die die Barriere berührt (`KNOCKED_OUT`),
  zum vertraglichen Mindestbetrag, sonst zu null. Geprüft wird nur, wenn die Datenversorgung die
  Signalnotierung als Basiswert bestätigt, und nur an den Kerzen des Signalintervalls.
  Die Barriere gilt auch ohne offene Position: danach kauft der Lauf das Produkt nicht mehr, und
  ein fortgesetzter Lauf merkt sich das mit seinem Stand.
- Fällt der Kauf in die Kerze des Basiswerts, die die Barriere berührt (Produktkerzen beginnen innerhalb der Basiswertkerze), ist die Reihenfolge von Kauf und Berührung nicht belegt: die Position endet als unbestimmt (`ENTRY_IN_KNOCK_OUT_BAR`), ohne Ergebnis, das Kapital bleibt gebunden.
- Eine Position behält die Bedingungen, die bei ihrem Einstieg bekannt waren. Eine spätere
  Planfassung mit geänderten Bedingungen wirkt erst ab ihrem Zeitpunkt.
- An jeder Position steht die Restlaufzeit beim Einstieg (`TERM_AT_ENTRY`).
- **Ist die Zeit ausgegangen?** Neben jeder Auszahlung steht, was der Basiswert in den 90 Tagen
  nach dem Bewertungstag tat: `TIME_RAN_OUT`, wenn er an einem Tag so schloss, dass dieselben
  Bedingungen mehr gezahlt hätten (mit Tag, Schlusskurs und dieser Auszahlung), sonst
  `NO_BETTER_AFTER_MATURITY`. Das ist ein Blick auf spätere Kurse und ändert kein Ergebnis. Der
  Bericht fasst es in einer Zeile zusammen (`MATURITY_SUMMARY`).

Dasselbe gilt für die echten Positionsgruppen: `maturity` trägt Restlaufzeit und den Blick nach
dem Bewertungstag, ein mit `sell+Nd` hinter den Bewertungstag verlegter Verkauf wird zur
Auszahlung statt zu einem unbestimmten Kurs, und eine Ausstiegsregel ohne Signal bis zum
Bewertungstag endet mit der Auszahlung.

**Teilgewinn (E1) gegen vollständigen Verkauf.** Ein Teilgewinnsignal verkauft den Anteil der
Regel (`fractionPercent`, sonst die Hälfte), nachdem `CostPlanning.planExit` die Staffelung
geprüft hat: geplanter Verkauf zum letzten bekannten Kurs, Rest zum tiefsten Kurs seit dem
Einstieg als Stresskurs. Verfehlt der Anteil das Volumen des Tarifs, wird die kleinste Stückzahl
verkauft, die es erreicht (`SPLIT_ADJUSTED`). Gibt es keine zulässige Staffelung, wird auf dieses
Signal nichts verkauft; die Position trägt `SPLIT_IMPOSSIBLE` mit dem Konflikt in Euro. Die
Variante `partial=full` verkauft auf dasselbe Signal die ganze Position
(`FULL_INSTEAD_OF_PARTIAL`); beide Läufe nebeneinander sind der Vergleich. Ohne Tarifschwelle
oder ohne Kostenplanung bleibt es beim Anteil der Regel.

Mehrere Angaben in `variant` trennt ein Semikolon, z. B. `plan=P1;product=DEMO-DC1.DEMO-STU;partial=full`.

**Ohne Einstiegsstrategie.** `HistoryVariants` rechnet die echten Positionsgruppen neu.
Größenregeln: wie gehandelt, nur Erstorder, nur erster Handelstag, kein Nachkauf im Minus, festes
Budget, konstantes Stressrisiko (Stresskurs ist der tiefste Kurs der Haltezeit). Varianten im
Feld `variant`: `original`, `full-sale`, `sell+Nd` (N Handelstage später zum Eröffnungskurs des
Produkts), `maturity` (bis zum Bewertungstag, Auszahlung laut `DerivativeAnalysis`), oder
Ausstiegsstrategien in `exits`. `plan=<Plan-ID>` im selben Feld wählt den Plan.

- Bei weniger Stücken als gekauft stehen beide Annahmen an der Position: Verkauf der Reihe nach
  und anteilig über alle Verkäufe.
- Fehlt ein handelbarer Kurs, bleibt der Verkauf unbestimmt. Ein innerer Wert wird nie eingesetzt.

**Kennzahlen.** Nettogewinn, Durchschnitt, Trefferquote mit Nenner und Neutralfällen,
durchschnittlicher Gewinn und Verlust, Profitfaktor, maximaler Drawdown, Kapitalbindung,
Kostenanteil, unabhängige Positionen, ausgelassene Signale, Ergebnis ohne den größten Einflussfall,
Benchmark `buy-and-hold`. Unter 20 Positionen steht „zu wenige“, ab 20 „Zwischenbericht, kein
Bestehen“. Offene und unbestimmte Positionen stehen als Anzahl im Befund und in keiner Zahl. Ein
Bericht ist entweder `REAL` oder `SIMULATED`.

**Export.** `Evaluation.export` liefert je Ausführung eine Zeile mit Regel-, Parameter-, Modell-
und Vertragsversion, Gebührenprofil und Datenstand.

### Strategien des Katalogs im Replay

Die 20 Chartstrategien des Katalogs (`CatalogStrategyIds`) laufen im Replay wie S1 bis S5: Einstieg auf dem Signal, Ausführung zur Eröffnung der Folgekerze, eine Position je Lauf. `CatalogStrategiesReplayTest` lässt jede von ihnen auf derselben Kursreihe mit demselben Kapital laufen, jeweils mit ihrem eigenen Gegensignal als Ausstieg, mit einem fremden Ausstieg (E4 Zeitausstieg) und mit Signal im Basiswert und Ausführung im Produkt zum Demo-Tarif. Short-Signale einer Strategie führen im Replay zu keinem Einstieg.

Ein Lauf auf Muster hält fest, wie streng sie erkannt wurden: `ReplayEvaluation.start` rechnet mit `StrategyAnalysis.fixed(...)`. Ändert der Nutzer später die Strenge des Charts, ist derselbe Auftrag ein neuer Lauf, der alte bleibt, wie er war.

## Zusammenspiel mit Kosten und Derivaten

Geprüft in `HistoryWithCostsAndTermsTest` mit `CostModule` und `DerivativeModule` selbst statt
mit Platzhaltern.

- **Gebühr.** Jede virtuelle Ausführung fragt `CostPlanning.fee`. Emittent und Produktgruppe
  kommen aus den Bedingungen des Produkts (`TradingData.productSheet`, gedeutet von
  `DerivativeAnalysis.terms`), mit denselben Gruppennamen wie die Derivateszenarien (`WARRANT`,
  `CERTIFICATE`, `SHARE`). Ohne lesbare Bedingungen gelten die Stammdaten des Instruments. Fehlt
  eine Angabe, an der eine Tarifregel hängt, bleibt die Gebühr unbekannt und der Trade ohne
  Ergebnis; es wird nichts geraten.
- **Fälligkeit.** Die Variante `maturity` zahlt nach `DerivativeAnalysis.payoutAtMaturity` zum
  Schlusskurs des Basiswerts am Bewertungstag, ohne Verkaufsgebühr. Fehlt dieser Schlusskurs, die
  eindeutige Zuordnung des Basiswerts oder ein Wechselkurs des Bewertungstags, bleibt der Ausgang
  unbestimmt.

## Währungen

- Ein Lauf rechnet in der Währung seines Anfangskapitals. Kurse, Limits und Ausstiegsregeln bleiben
  in der Währung der Notierung; jeder Kauf und jeder Verkauf wird mit dem Wechselkurs seines Tages
  auf den Cent gebucht, Gebühren ebenso. Der Lauf sagt das mit dem Befund `CURRENCY_CONVERTED`.
- Der Vergleich mit Kaufen und Halten rechnet den Basiswert genauso um.
- Jede abgeschlossene Position in einer fremden Aktie oder in einem Produkt auf sie nennt ihr
  Ergebnis geteilt nach Kurs und Währung (`CURRENCY_EFFECT`), der Bericht nennt die Summe. Das gilt
  auch, wenn in Euro gehandelt wurde. Währungsgesicherte Produkte (Quanto) haben keinen
  Währungsanteil.
- Fehlen die Wechselkurse, zählt der Lauf in der Währung der Notierung und sagt es (`FX_MISSING`).
  Wird er später wieder gestartet, rechnet er neu. Ein laufender Schattenlauf wartet auf den Kurs
  eines neuen Tages, statt einen alten zu nehmen.
- Ein Index hat keine Währung: Ein Punkt zählt wie ein Euro (`POINTS_AS_MONEY`).
- Der CSV-Export nennt die Währung der Gebühr und die des Ergebnisses in zwei eigenen Spalten.

## Abnahme

| Fall | Test |
|---|---|
| B09 | `ImportedHistoryTest.b09…` (FIFO-Kosten 260, Ergebnis 220, Rest 30 zu 3, erneuter Import unverändert), `ComdirectExportReaderTest` (dieselben Zeilen aus der Datei), `HistoryStorageTest` (nach Neustart) |
| B10 | `ReplayEvaluationTest.b10…` (Hoch über Limit ohne belegtes Geldvolumen, Geldkursreihe mit Volumen, kein Folgekurs) |
| B11 | `ReplayEvaluationTest.b11…` (spätere Kerzen und spätere Planversion, neue Lauf-ID bei geänderten Parametern, fortgesetzter Shadow-Lauf nach Neustart) |

## Befehle und Ergebnis

```
./gradlew :ai-trader-analysis:test :ai-trader-adapter-comdirect:test :ai-trader-adapter-local:test
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" ./gradlew build
```

Neue Tests: 96 (analysis 67, adapter-comdirect 25, adapter-local 4), alle grün.

## Datenpfade

| Pfad | Stand |
|---|---|
| Spaltenlayout der Umsatzübersicht | unverifiziert (kein echter Download lag vor; Titel werden über Schreibweisen gefunden) |
| Spaltenlayout und Vorzeichen der steuerlichen Detailansicht | unverifiziert |
| FIFO, Gruppen, Kennzahlen | nur Fixture |
| Replay auf Kerzen von `TradingData` | nur Fixture |
| Gebühren im Replay | nur Fixture (hängt am geprüften Tarif aus P1) |
| Auszahlung bei Fälligkeit | nur Fixture; Wechselkurs des Bewertungstags aus der EZB-Reihe |
| Geld- und Briefkurse mit Volumen für Limit-Füllungen | fehlt (Kerzen liefern einen Kurs, kein Orderbuch) |

## Einschränkungen

- Die Leser sind gegen keinen echten Export geprüft. Beim ersten echten Import zeigt die Vorschau
  die erkannten und die nicht ausgewerteten Spalten; fehlt eine Schreibweise, kommt sie in
  `ComdirectExportReader.Column` dazu.
- Marktausführungen nehmen den Eröffnungskurs der Folgekerze statt Brief bzw. Geld; der Spread
  ist nur über die Slippage abgebildet. Jede solche Ausführung trägt den Befund `PRICE_FROM_BAR`.
- Der Restwert eines Knock-outs oberhalb des Mindestbetrags ist nicht belegt und wird nicht
  geschätzt. Eine Barriere zwischen zwei Kerzen (Kurslücke, Handel außerhalb der Signalnotierung)
  sieht der Lauf nicht.
- Welche Kursart die Kerzen des Produkts zeigen, ist nicht belegt; jede Ausführung dort trägt
  `PRICE_FROM_BAR`.
- Bewegungen nach dem Einstieg beziehen sich auf die Kerzen des gehandelten Instruments, nicht
  auf einen Liquidationswert nach Kosten.
- E1 für die echten Positionsgruppen (ohne Einstiegsstrategie) gibt es nicht als eigene Variante;
  dort stehen `original` und `full-sale` nebeneinander.
- Trainings- und Prüfzeitraum stehen im Lauf; eine Parameteroptimierung über den Trainingszeitraum
  gibt es nicht.
- Positionen in Fremdwährung zählen in den Kennzahlen der echten Historie nur dann nicht, wenn es
  für ihre Handelstage keinen Wechselkurs gibt.
- Ob eine echte Position an einer fremden Währung hängt, liest die Historie aus dem Land der ISIN.
  Nennt die Datei nur eine WKN, bleibt der Währungsanteil offen und wird nicht behauptet.
- Die Gruppen-ID hängt an der ersten Zeile der Gruppe. Wird später ältere Historie importiert,
  ändert sie sich und eine Planzuordnung muss neu gesetzt werden.
