# P4 · Strategien, Handelspläne und Positionsüberwachung

Stand: 2026-12-30. Vertragsversion 1.0.0, Regelversion aller Strategien 1. Was das Fenster daraus macht, steht in
[strategien-und-handelsplan.md](../strategien-und-handelsplan.md).

## Was es gibt

| Baustein | Ort | Aufgabe |
|---|---|---|
| `StrategyEngine` | analysis `analysis/strategy` | Katalog, Prüfung einer Konfiguration, Auswertung, Muster, Abdeckungsmatrix (`StrategyAnalysis`) |
| `EntryRules`, `ExitRules`, `CompositeRules` | analysis `analysis/strategy` | S1 bis S4, E1 bis E5, S5 und E6 |
| `CatalogStrategies`, `CatalogRules`, `PatternSignals` | analysis `analysis/strategy` | die Chartstrategien des Katalogs, darunter die beiden auf Muster |
| `SwingPoints`, `DoubleTops` | analysis `analysis/pattern` | bestätigte Hoch- und Tiefpunkte, Doppeltop mit Nackenlinie |
| `StrategyScan` | analysis `analysis/strategy` | alle Signale einer Strategie über eine ganze Historie, für Replay und Backtest |
| `ObservationResets` | analysis `analysis/strategy` | ausdrückliches Zurücksetzen einer Beobachtung |
| `DefaultTradePlans` | core `application/trading/plan` | versionierte Handelspläne (`TradePlans`) |
| `DefaultPositionMonitor`, `ExitArbiter` | core `application/trading/plan` | Positionsüberwachung und Rangfolge der Ausstiege (`PositionMonitor`) |
| `JsonTradePlanStore` | adapter-local `adapter/local/plan` | Pläne in `~/.ai-trader/trading/plans.json` |
| `StrategyFixtures` | adapter-demo `adapter/demo/trading/strategy` | synthetische Kursverläufe je Regel |

Einhängepunkte: `StrategyModule.create`, `PlanModule.plans`, `PlanModule.monitor`, `PlanStorage.plans`.
Die eingefrorenen Verträge wurden nicht geändert.

## Wie eine Auswertung arbeitet

`evaluate(spec, context)` rechnet die Regel jedes Mal über alle abgeschlossenen Kerzen, die zu
`context.asOf()` bekannt waren (`BarSeries.until`). Jede Regel entscheidet an Kerze *i* nur aus
den Kerzen bis *i*. Daraus folgt:

- Dieselbe Historie ergibt dieselben Beobachtungen mit denselben IDs, egal was später angehängt
  oder nachgeliefert wird. Eine später widerlegte These ändert eine frühere Entscheidung nicht,
  weil der Plan über `versionAt(Schlusszeit)` gelesen wird.
- Ein Signal wird einmal ausgegeben. Beobachtungen, die der Aufrufer in `context.known` als
  bestätigt mitgibt, liefern keines mehr. Tick, Reconnect und Neustart erzeugen so keinen
  zweiten Entwurf.
- Eine laufende Kerze bestätigt nichts; sie wird als `BAR_NOT_CLOSED` gemeldet.
- Ein Einstiegssignal verfällt, sobald weitere Kerzen geschlossen haben (`validBars`, Standard
  eine Kerze). Es bleibt als bestätigte Beobachtung sichtbar, wird aber nicht mehr ausgegeben
  (`STRATEGY_SIGNAL_EXPIRED`). Ausstiegssignale verfallen nie.
- „Unvollständig“ ist nicht „kein Signal“: zu wenig Historie, fehlende Tageskerzen, fehlende
  Position oder veraltete Kurse ergeben einen blockierenden Befund, `complete()` ist dann falsch.
- Mit Plan gibt es je Strategie eine bestätigte Beobachtung. Eine neue beginnt erst nach
  `ObservationResets.reset(...)` (neue Generation in der ID) oder mit einem neuen Plan. Ohne Plan,
  also im Replay, ist jedes neue Setup ein eigenes Ereignis.
- Geänderte Parameter ergeben eine andere `parameterVersion()` und damit andere
  Beobachtungs-IDs.

`StrategyScan.all(...)` liefert in einem Durchgang, was ein Durchlauf Kerze für Kerze ergeben
hätte. Ein Test belegt die Gleichheit.

## Regeln

Alle Zahlen sind veränderbare Testparameter, keine Handelsregeln und keine Renditeaussage.

| ID | Regel | Standardwerte |
|---|---|---|
| `s1-event-rebound` | Referenzhoch aus den Kerzen vor der These. Schluss mindestens um den Rückgang darunter startet die Beobachtung, das Tief wird fortgeschrieben. Eine spätere Kerze über dem Hoch der Vorperiode und über ihrer Eröffnung bestätigt. Widerlegte These oder abgelaufene Frist: kein Einstieg. Braucht einen Plan mit Long-These. | 20 Kerzen, 2 % |
| `s2-trend-pullback` | Intraday: letzter abgeschlossener Tagesschluss über EMA und EMA höher als einige Handelstage zuvor; Schluss mindestens ein ATR-Vielfaches unter dem bisherigen Sitzungshoch; Bestätigung wie S1; zum Sitzungsende verworfen; je Sitzung eine Beobachtung. Im Tagesintervall die mehrtägige Variante: Abstand zum Hoch der letzten Tage, Verfall nach einigen Tageskerzen. | EMA 50, 5 Tage, ATR 14, 1 ATR; mehrtägig 10 Tage, 5 Kerzen |
| `s3-band-reversion` | Schluss unter dem unteren Bollinger-Band, danach erster Schluss zurück im Band. Ziel ist das Mittelband zum Signalzeitpunkt. RSI als zuschaltbarer Filter; sein Wert steht in jeder Beobachtung. | 20, 2 Abweichungen, RSI 14 unter 30 |
| `s4-breakout-retest` | Widerstand ist das höchste bestätigte Swing-Hoch im Rückblick. Schluss über Widerstand plus ATR-Anteil, dann innerhalb weniger Kerzen Tief am Niveau und Schluss darüber. Ohne Rücktest verfällt die Beobachtung. | 0,25 ATR, 5 Kerzen, ±0,25 ATR, Rückblick 60 |
| `s5-entry-comparison` | Drei Läufe für dieselbe These: sofort (Zeitpunkt der These, letzter bekannter Schluss als Bezug), nach Chartbestätigung (Einstiegsstrategie des Plans, sonst S1 oder S2), nach Rücktest (S4). Ein ausgebliebener Einstieg bleibt als Beobachtung mit `missedMovePercent` stehen. | Bestätigung S1 |
| `e1-partial-profit` | Schluss erreicht Einstieg plus Zielabstand: Teilverkauf des Anteils vorschlagen. Menge, Volumen und Gebühren prüft die Kostenplanung. | 5 %, 50 % der Stücke |
| `e2-failed-breakout` | Zwei bestätigte Hochs innerhalb der Toleranz, dazwischen ein Tief unter dem niedrigeren Hoch, zweites Hoch schließt unter dem ersten oder die Bestätigungskerze liegt darunter. Warnung frühestens mit der zweiten rechten Kerze. Schluss über der Toleranz verwirft. | 0,5 ATR, 1 ATR, Rückblick 60 |
| `e3-neckline-break` | Dieselbe Formation; Ausstieg erst mit dem ersten Schluss unter dem tiefsten Tief zwischen den Hochs, nie rückdatiert. | wie E2, 40 Kerzen Nachlauf |
| `e4-money-stop` | Einsatz minus Verkaufswert zum Schluss plus Verkaufskosten erreicht den Höchstverlust. | 100 €, Kosten 0 € |
| `e4-percent-stop` | Schluss um den Prozentsatz unter dem Einstieg. | 25 % |
| `e4-swing-low` | Schluss unter dem zuletzt bestätigten Swing-Tief. | 2 Kerzen je Seite |
| `e4-atr-trail` | Höchster Schluss seit Einstieg minus ATR-Vielfaches; das Niveau steigt nur. | ATR 14, 3 ATR |
| `e4-time-review` | Nach einigen Handelstagen ohne Mindestbewegung: Hinweis, kein Verkauf. | 2 Tage, 1 % |
| `e4-time-exit` | Dasselbe als zwingender Ausstieg, eigene Variante. | 3 Tage, 1 % |
| `e5-thesis-deadline` | Je Ereignis eine eigene Beobachtung: Widerlegung, Frist, geplante Haltedauer in Handelstagen, geplanter Intraday-Schluss, Nähe des Bewertungstags. | Hinweis 5 Tage vorher |
| `e6-priority` | Wertet alle Ausstiege des Plans aus und ordnet sie nach `OrderIntent.priority()`. Risiko- und Gewinnsignal in derselben Kerze werden mit beiden Ausgängen gekennzeichnet. | – |

Preisregeln der Ausstiege lesen die Kerzen des Instruments, auf das sich der Einstiegskurs
bezieht. Für einen Schein sind das die Kerzen des Scheins.

## Handelspläne

- `open` schreibt Version 1 mit der These; der Basiswert wird über `TradingData.underlying`
  aufgelöst und bleibt leer, wenn er nicht eindeutig ist.
- `revise` hängt eine Version an und überschreibt nichts. Geänderte These, geänderter Zustand
  und ein Produktwechsel brauchen eine Begründung. Die erste Produktwahl braucht keine.
- Eine abgelaufene Frist wird als eigene Version „Frist abgelaufen“ vermerkt. Eine neue These
  mit neuer Frist macht den Plan wieder aktiv; das ist die begründete Verlängerung.
- Speicherung in `plans.json` über `VersionedJsonFile` (Schema 1, Sicherung, atomares
  Schreiben). Dezimalzahlen stehen als Text in der Datei, damit 2,50 nicht als 2,5 zurückkommt.
  Ein Eintrag, den diese Programmversion nicht lesen kann, bleibt unverändert in der Datei.

## Positionsüberwachung

Was das Fenster zeigt und wer die Sätze schreibt, steht in [positionsueberwachung.md](../positionsueberwachung.md). Hier geht es
um den Rechenkern für Positionen mit Handelsplan.

Für jeden Plan mit Produkt, der nicht abgeschlossen ist: Bestand über `CostPlanning.holdings`,
Geldkurs, Ausstiegsregeln des Plans (E5 läuft immer mit) auf den Kerzen des Produkts, daraus
höchstens ein Verkaufsentwurf.

- Ohne abgeglichenen Bestand gibt es keinen Entwurf und keine freien Stücke.
- Der Entwurf umfasst nur freie Stücke. Sind alle Stücke durch offene Verkaufsorders
  reserviert, entsteht kein zweiter Entwurf.
- Risikomindernde Verkäufe sind Market-Entwürfe und warten weder auf einen Kurs noch auf eine
  Kostenauskunft. Gewinnverkäufe sind Limit-Entwürfe am frischen Geldkurs.
- Ein bestehender Entwurf gleichen oder höheren Rangs behält die Stücke; ein höherer Rang
  ersetzt ihn. Hinweise (Zeitprüfung, E2-Warnung, Hinweis vor dem Bewertungstag) erzeugen
  keinen Entwurf.
- Für einen Teilgewinn fragt die Überwachung `CostPlanning.planExit` und gibt dessen Befunde
  weiter.
- Der Restbestand wird erst geplant, wenn eine Verkaufsorder tatsächlich teilweise ausgeführt
  ist.
- Entwürfe sind `PlannedOrder`. Die Klassen dieses Pakets kennen keine verbindliche
  Brokerfunktion.

## Abdeckung des Katalogs aus #37

`StrategyAnalysis.coverage()` liefert 24 Zeilen. 21 sind umgesetzt: Bollinger Bands (als S3),
Channel Breakout (als S4), der Ereignis-Rebound (S1) und die Chartstrategien bis K23 des nächsten
Abschnitts. K24 und K25 stehen nicht in #37. Greedy, Rob Booker – ADX Breakout und Technical Ratings bleiben „nicht eindeutig
definierbar“, mit Folgeaufgabe in der Zeile.

## Chartstrategien des Katalogs (K-Strategien)

Jede der 20 Strategien gibt es zweimal im Katalog: als Einstieg unter ihrer Kennung
(`CatalogStrategyIds`) und als Ausstieg unter `e-<Kennung>`, der eine Long-Position mit dem
Gegensignal derselben Regel schließt. Beide lesen dieselben Parameter. Einstieg und Ausstieg sind
frei kombinierbar, auch mit S1 bis S4 und E1 bis E6; ein Lauf im Backtest nennt eine
Einstiegsstrategie und beliebig viele Ausstiege.

| Kennung | Kaufsignal (Verkaufssignal spiegelbildlich) | Standardwerte |
|---|---|---|
| `k01-bar-up-down` | Kerze schließt über ihrer Eröffnung und eröffnet über dem Vorschluss | keine |
| `k03-bollinger-directed` | Schluss unter dem unteren Band, danach wieder darüber | 20 Kerzen, 2 Abweichungen |
| `k05-consecutive-up-down` | n steigende Schlusskurse in Folge | je 3 |
| `k07-inside-bar` | Kerze innerhalb der Vorkerze, Schluss über Eröffnung | keine |
| `k08-keltner-channels` | Schluss kreuzt EMA plus ATR-Vielfaches nach oben | EMA 20, ATR 10, 2 ATR |
| `k09-macd` | MACD kreuzt die Signallinie nach oben | 12, 26, 9 |
| `k10-momentum` | Momentum über null und steigend, gemeldet beim Beginn | 12 |
| `k11-ma-crossover` | Schluss wechselt über den Durchschnitt und bleibt dort | 9 Kerzen, 1 Bestätigungskerze |
| `k12-outside-bar` | Kerze umschließt die Vorkerze, Schluss über Eröffnung | keine |
| `k13-parabolic-sar` | SAR wechselt unter den Schluss | 0,02 und 0,2 |
| `k14-pivot-extension` | Tiefpunkt durch höhere Tiefs bestätigt | 4 links, 2 rechts |
| `k15-pivot-reversal` | erster Schluss über dem letzten bestätigten Hochpunkt | 4 links, 2 rechts |
| `k16-price-channel` | Schluss über dem Hoch der vorangegangenen Kerzen | 20 |
| `k18-rsi` | RSI kreuzt die untere Schwelle nach oben | 14, 30 und 70 |
| `k19-stochastic-slow` | %K kreuzt %D nach oben unter der unteren Schwelle | 14, 3, 3, 20 und 80 |
| `k20-supertrend` | Wechsel in den Aufwärtstrend | ATR 10, Faktor 3 |
| `k22-two-ma-crossover` | schneller kreuzt langsamen Durchschnitt nach oben | 9 und 21 |
| `k23-volatility-expansion` | Schluss mehr als ein ATR-Vielfaches über dem Vorschluss | ATR 5, 0,75 ATR |
| `k24-candle-patterns` | Kaufmuster aus einer bis fünf Kerzen ist vollständig | jedes Muster, Strenge wie im Chart |
| `k25-chart-patterns` | Schluss über der oberen Linie einer Formation (Doppelboden, Dreieck, Flagge …) | jede Formation, Strenge wie im Chart |

Gemeinsame Regeln:

- Entschieden wird am Schluss einer Kerze. Wo die bekannte Beschreibung einer Strategie mit einer
  Stopp-Order innerhalb der nächsten Kerze einsteigt (Pivot Reversal, Volatility Expansion, Price
  Channel, Keltner), wartet die Regel hier auf den Schluss jenseits des Niveaus.
- Gekauft wird nur auf steigende Kurse. Das Gegensignal derselben Regel ist ein Ausstieg, nie ein
  Einstieg auf fallende Kurse. Den früheren Parameter `direction` gibt es nicht mehr; steht er noch in
  einem gespeicherten Plan, wird er überlesen.
- Die Standardwerte sind die üblichen veröffentlichten Einstellungen und Testparameter, keine
  Empfehlung. Persönliche Vorlieben gehören in die gespeicherte Konfiguration (`StrategySpec`)
  eines Plans oder Laufs, nicht in die Regel.
- Signale in der Einschwingzeit eines Indikators gibt es nicht; zu wenig Historie wird als
  `HISTORY_TOO_SHORT` gemeldet.
- Für Einstiege gelten die Zusagen von oben unverändert: kausal, jedes Signal einmal, Verfall nach
  `validBars`, veraltete Daten sperren. Der Ausstieg verfällt nicht und feuert je Position einmal
  mit der Absicht „Chartsignal“.

### Muster als Kauf- und Verkaufssignal (K24, K25)

`PatternSignals` sucht mit demselben Erkenner und denselben Toleranzen wie der Chart
([Mustererkennung](../../domain/mustererkennung.md)). Gekauft wird erst, wenn ein Muster bestätigt ist
(`PatternMatch.resolvedIndex`), also bei einer Formation mit dem Schluss außerhalb ihrer Linie.

| Parameter | Werte |
|---|---|
| `buyPattern`, `sellPattern` | 0 jedes Muster der Richtung; sonst der Platz eines Musters in `PatternSignals.NUMBERED`, ab 1 |
| `strictness` | 0 wie im Chart, 1 locker, 2 normal, 3 streng |

- Die Liste `NUMBERED` wird nur hinten ergänzt. Ihre Nummern stehen in gespeicherten Plänen und Läufen.
- „Jedes Muster“ lässt lange Schatten, Dragonfly Doji und Gravestone Doji weg, die alle paar Tage vorkommen
  (`PatternKind.frequent()`); einzeln gewählt zählen sie. Muster ohne Richtung (Doji, Spinning Top), Elliott-Welle und
  Trendkanal stehen nicht zur Wahl.
- Zeigt dieselbe Kerze Kauf- und Verkaufsmuster, gilt keines von beiden.
- `StrategyAnalysis.fixed(spec)` schreibt die Strenge des Charts in die Konfiguration. Wer ein Ergebnis speichert,
  ruft es vorher auf (`ReplayEvaluation`). Hat der Nutzer eigene Toleranzen, steht ihr Fingerabdruck in `tolerances`.
- Eine Auswertung über zehn Jahre Tageskerzen dauert rund 5 Millisekunden für Kerzen und eine für Formationen, deshalb
  gibt es keinen Zwischenspeicher.

Nachweis: `CatalogRulesTest` prüft je Strategie das Signal an der erwarteten Kerze, kein Signal
eine Minute vor deren Schluss, keinen Verfall der Entscheidung durch spätere Kerzen, die
Verkaufsseite auf dem gespiegelten Verlauf, den Ausstieg und die Meldung bei zu wenig Historie.

## Tests

| Ort | Inhalt | Anzahl |
|---|---|---|
| analysis `EntryRulesTest` | S1 bis S5 je positiv, negativ, unvollständig; B01, B02, B03; Wiederholung, Verfall, Zurücksetzen | 22 |
| analysis `ExitRulesTest` | E1 bis E6 je positiv, negativ, unvollständig; B04 | 13 |
| analysis `StrategyEngineTest` | Katalog, Prüfung, Abdeckung, B11 (Replay, Parameterversion), Scan, Muster | 7 |
| analysis `CatalogRulesTest`, `CatalogStrategiesReplayTest` | jede Chartstrategie als Regel und im Backtest, dort auch die Strenge eines gespeicherten Laufs | je Strategie |
| analysis `PatternSignalsTest` | Signal bei jedem Muster des Charts und nur dort, Auswahl, Strenge, feste Nummern | 7 |
| analysis `PositionMonitorTest` | Überwachung mit echten Regeln: ein Entwurf, reservierte Stücke, veralteter Bestand, Rangfolge | 6 |
| core `TradePlansTest`, `ExitArbiterTest` | Versionen, Begründungspflicht, Fristablauf; Rangfolge, Intrabar-Kennzeichnung | 11 |
| adapter-local `JsonTradePlanStoreTest` | Neustart, Ersetzen, unlesbarer Eintrag | 4 |

Befehle:

```
./gradlew :ai-trader-core:test :ai-trader-analysis:test :ai-trader-adapter-local:test :ai-trader-adapter-demo:test
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" ./gradlew build
```

## Datenpfade

| Pfad | Stand |
|---|---|
| Regeln auf synthetischen Kerzen | nur Fixture |
| Regeln auf Kerzen des Web-ProTraders | unverifiziert (hängt an `TradingData.bars` aus P2) |
| Handelskalender mit Feiertagen | unverifiziert (hängt an `TradingData.calendar`) |
| Bestand und offene Orders für die Überwachung | unverifiziert (hängt an `TradingData.account` und `CostPlanning.holdings`) |
| Pläne in `plans.json` | nur Fixture (Datei-Round-Trip getestet) |
| Realisiertes Ergebnis je Position | fehlt hier; kommt aus der Handelshistorie (P5) |

## Einschränkungen

- Einstiegsregeln sind nur für Long-Thesen definiert; eine Short-These wird als nicht
  unterstützt gemeldet.
- Die Überwachung leitet die Einstiegszeit aus der Produktwahl im Plan ab und den Einstiegskurs
  aus dem Durchschnittskurs des Depots. Die tatsächliche Ausführungszeit steht erst in der
  Handelshistorie.
- Die Gegenüberstellung von Break-even und Auszahlung kurz vor Fälligkeit rechnet die
  Derivatebewertung; E5 liefert den Zeitpunkt und die Restzeit.
- Der Ereigniskalender ist verdrahtet: `ResearchAssembly` ruft beim Zusammenbau
  `PlanModule.watchEvents(monitor, eventWatch)` auf (siehe „Ereigniskalender“). Fehlt der Dienst
  `EventWatch`, arbeitet die Überwachung ohne Terminhinweise.
- Ohne ISIN des Basiswerts kann kein Termin zugeordnet werden; die Position zeigt das als Hinweis.
- Die K-Strategien entscheiden am Kerzenschluss; Stopp-Orders innerhalb einer Kerze bilden sie
  nicht nach.
- Greedy, Rob Booker – ADX Breakout und Technical Ratings sind nicht umgesetzt.
- S2 mehrtägig, die Gültigkeit eines Signals in Kerzen und die Regel „eine Beobachtung je
  Sitzung“ sind eigene Festlegungen, wo die Vorgabe keine Zahl nennt.

## Ereigniskalender

`PlanHolding` übersetzt einen Plan in die Begriffe des Ereigniskalenders: Einstieg bis zum
früheren von Frist und Ende der geplanten Haltedauer in Handelstagen. `PlanModule.watchEvents`
verbindet die Positionsüberwachung mit `EventWatch`. Danach trägt jede Position:

| Code | Bedeutung | Schwere |
|---|---|---|
| `PLAN_REPORT_IN_HOLDING` | Ein Berichtstermin liegt (oder liegt möglicherweise) im Haltezeitraum, mit Tag und Quelle | Warnung |
| `PLAN_REPORT_UNKNOWN` | Kein eindeutiger Berichtstermin bekannt oder keine ISIN: Risiko unbekannt, nicht ausgeschlossen | Hinweis |
| `PLAN_EVENT_CHANGED` | Ein Termin wurde verschoben, genauer bekannt oder neu bekannt; genau ein Eintrag je Änderung | Warnung |

Die Hinweise stehen nur in `PositionStatus.findings`. Die Verkaufsentscheidung (`ExitArbiter`)
liest sie nicht, und keiner ist sperrend: ein Termin hält nie einen Verkauf auf. Wiederholte
Meldungen derselben Änderung ergeben keinen zweiten Hinweis; das sichert `EventWatch` über die
Revision des Ereignisses. Ändert sich Frist oder Haltedauer des Plans, wird der neue Zeitraum
beobachtet, frühere Hinweise bleiben stehen. Ist die Position geschlossen, endet die Beobachtung.

Nachweis: `PositionMonitorTest.aReportInsideTheHoldingTime…` und `withoutAKnownReport…`,
`TradePlansTest.holdingTimeForTheEventCalendar…`.

## Stressverlust je Plan

`PlanStress.of(plan, derivatives, candidate, inputs, stückzahl)` rechnet alle Standardszenarien
des Bewertungsprofils für die geplante Stückzahl (Kauf zum Brief, Verkauf zum modellierten Geld,
Gebühren aus der Kostenplanung) und nimmt den größten Verlust: den größeren aus größtem
Zwischenverlust und Verlust ohne Erholung. Verglichen wird in dieser Reihenfolge mit der
Verlustgrenze des Plans (`RiskLimits.maxStressLossPerPlan`), der Verlustgrenze des Profils, sonst
mit dem Risikobudget.

| Code | Bedeutung | Schwere |
|---|---|---|
| `PLAN_STRESS_LOSS_EXCEEDED` | Stressverlust über der Grenze; betrifft den Kauf in dieser Größe | sperrend |
| `PLAN_STRESS_LOSS_UNKNOWN` | kein Profil, kein Kurs, keine Stückzahl oder nicht rechenbare Szenarien: unbekannt, nicht null | Warnung |
| `PLAN_STRESS_NO_LIMIT` | der Plan nennt keine Grenze | Warnung |

`withinLimit()` ist nur wahr, wenn Verlust und Grenze bekannt sind. Ein Verkauf wird davon nie
berührt. Die Oberfläche ruft die Prüfung beim Dimensionieren des Einstiegs auf; die
Positionsüberwachung rechnet sie nicht laufend nach. Nachweis: `PlanStressTest`.
