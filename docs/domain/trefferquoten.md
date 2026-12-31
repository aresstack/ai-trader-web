# Trefferquoten: wie oft Muster und Signale recht hatten

Stand: 2026-12-31. Kern: `application.evidence`, `domain.evidence`. Messwerk: `ai-trader-analysis`, Paket
`analysis.evidence`. Speicher: `H2EvidenceStore` in `ai-trader-adapter-warehouse`. Oberfläche:
`demo.ui.fx.research.evidence`.

Der Dienst `Evidence` beantwortet die Frage „Lohnt sich ein Kauf nach diesem Muster?“ mit Zahlen aus der Vergangenheit
statt mit der Lesart aus dem Lehrbuch:

> In 214 Fällen nach zehn Handelstagen im Mittel +1,1 % (sonst +0,6 %), in 54 % höher (sonst 52 %). Kein messbarer Vorteil.

Der Vergleich „sonst“ und die Zahl der Fälle stehen immer dabei. Ohne sie wäre jede Quote wertlos: In einem steigenden
Markt steigt nach fast jedem Signal die Mehrheit der Aktien.

## Was gemessen wird

195 Signale auf Tageskerzen. Jedes hat eine feste Kennung, einen Namen, eine Regel in einem Satz und eine übliche Lesart
(höher, tiefer, offen).

| Gruppe | Zahl | Beispiele | Quelle |
|---|---|---|---|
| Rücksetzer | 15 | Tagesverlust ab 3, 5 und 8 %, 10 bis 30 % unter dem Jahreshoch, Ausverkauf mit hohem Umsatz, erste Erholung | `PriceSubjects` |
| Chartmuster | 52 | jede Formation erkannt, bestätigt und gescheitert; bei offener Richtung Ausbruch nach oben und unten | `PatternSubjects` |
| Kerzenmuster | 44 | der ganze Katalog | `PatternSubjects` |
| Indikatorsignale | 41 | RSI unter 30, MACD über seiner Signallinie, Kurs über dem 200-Tage-Durchschnitt, Beginn eines [Trends](trend-in-worten.md) | `IndicatorSubjects`, `PriceSubjects`, `TrendSubjects` |
| Strategien | 43 | Kauf- und Verkaufssignale der eingebauten Strategien, auch der beiden auf Muster | `StrategySubjects` |

Muster werden mit denselben Toleranzen gesucht wie im Chart (`PatternRules`, siehe
[Mustererkennung](mustererkennung.md)). Ändert der Nutzer die Strenge, wird im Hintergrund neu gemessen.

## Wie gemessen wird

- **Kauf erst danach.** Ein Signal ist mit dem Tagesschluss bekannt, gekauft wird zur Eröffnung am nächsten Tag,
  verkauft zum Schluss nach 1, 5, 10, 20 und 60 Handelstagen. Die Vorgabe für einen Satz sind zehn Tage.
- **Keine Zukunftsdaten.** Kein Signal eines Tages ändert sich durch spätere Kerzen
  (`SignalCatalogTest.noSignalLooksIntoTheFuture`). Der laufende Tag zählt nie.
- **Vergleich mit Gleichartigen.** Jeder Fall wird mit den Aktien verglichen, die am selben Tag kein Signal gaben, im selben
  Markt, in gleicher Trendlage und ähnlich unruhig sind. Steigt der ganze Markt, wird das nicht dem Signal zugeschrieben.
  Findet sich auch in den benachbarten Gruppen niemand, zählt der Fall nicht.
- **Lage.** Jede Aussage gibt es für alle Fälle und getrennt nach Markt (USA, Deutschland, Euroraum), Trend der Aktie und
  Phase des Marktes, auch zusammen. `closest(…)` nimmt die engste Lage, die genug Fälle hat.
- **Zufall.** Aktien bewegen sich gemeinsam, und Haltezeiten überlappen sich. Beides geht in den Fehlerbereich ein, sonst
  sähen 1.000 Fälle aus einer einzigen Woche wie 1.000 unabhängige Beobachtungen aus.
- **Zweimal geprüft.** Die älteren zwei Drittel der Kurse dienen zum Finden, das jüngste Drittel zum Prüfen. „Messbar“ heißt
  ein Unterschied nur, wenn er in beiden auftritt. Weil viele Signale und Lagen versucht werden, liegt die Hürde so hoch, dass
  in der ganzen Tabelle etwa ein Fehlalarm zu erwarten ist. Gezählt werden Kurse und nicht Jahre, für jeden Markt für sich:
  Solange erst wenige Aktien ihre zehn Jahre haben, lägen vor einer Grenze im Kalender kaum Fälle, und jede Aussage
  verschwände, bis die übrigen nachgekommen sind.
- **Zu wenige Fälle** gibt es unter 30 oder wenn sie aus zu wenigen getrennten Zeiträumen stammen. Dann steht das da, und
  keine Quote.
- **Kosten**: 0,7 % für Kauf und Verkauf zusammen, zwei Orders zu je etwa 5.000 € bei comdirect. Ein messbarer Vorteil
  darunter wird als „kleiner als die Kosten“ bezeichnet.

Geeicht ist das Messwerk an erfundenen Märkten ohne jede Gesetzmäßigkeit: 8 Fehlalarme in 258.000 Aussagen. Ein
eingebauter Vorteil von 0,2 % je Tag wird in seiner Größe wiedergefunden (`MeasurementTest`).

## Was ein Optionsschein daraus gemacht hätte

> Mit einem Optionsschein im Mittel +3 % (sonst +1 %), in 44 % mit Gewinn (sonst 41 %).

Jeder Kauf, nach einem Signal wie ohne, wird auch mit einem Schein auf steigende Kurse gerechnet (`TypicalWarrant`): Call,
Basispreis in Höhe des Kurses, Restlaufzeit dreimal so lang wie die Haltedauer und mindestens 90 Tage länger
(`ProductRules`). Alte Kurse von Scheinen gibt es nicht, der Preis kommt aus dem Modell von Black und Scholes.

- **Schwankung.** Der Emittent verlangt 15 % mehr, als nach den Kursen bis dahin zu erwarten war (`ExpectedFluctuation`, ein
  übliches GARCH-Modell). Nach einem Kurssturz ist ein Schein darum teuer, und während sich die Aktie beruhigt, verliert er an
  Wert, auch wenn der Kurs sich erholt. Ein einzelner extremer Tag zählt nur bis zum Dreifachen des Erwarteten.
- **Abgezogen** ist die Spanne von 1,5 %. Gebühren und Wechselkurs sind es nicht, Zinsen und Dividenden heben sich im Modell auf.
  Bei Kursen ohne jede Richtung kostet ein Schein so in zehn Handelstagen rund 3 %.
- **Kein eigenes Urteil.** Ob ein Signal etwas taugt, entscheidet allein die Aktie. Ist ein messbarer Vorteil so klein, dass der
  Schein trotzdem im Mittel verliert, sagt die Karte „für einen Optionsschein zu wenig“.
- Vor dem Signal müssen 60 Tage Kurse liegen, und auch hier gilt: unter 30 Fällen keine Aussage.

Zeile, Tabelle und Tooltips erscheinen nur, wenn unter „Mein Handel“ Optionsscheine angekreuzt sind; am Anfang sind sie es.
Berater bekommen die Zahlen immer, mit einem Satz dazu, wie sie gerechnet sind (`EvidenceText.WARRANT`).

## Grenzen

- Gemessen wird an den **heutigen** Mitgliedern der Indizes. Wer abgestürzt und ausgeschieden ist, fehlt; Käufe nach großen
  Verlusten sehen darum eher zu gut aus. Ab jetzt behält eine Aktie ihren Platz, auch wenn sie den Index verlässt.
- Splits werden erkannt und herausgerechnet. Dividenden nur, soweit sie bekannt sind; sonst sieht der Tag des
  Dividendenabschlags wie ein kleiner Verlust aus.
- Die Zahlen gelten für Tageskerzen der Aktie, in anderen Intervallen sagen sie nichts. Was ein Optionsschein gebracht hätte,
  ist gerechnet und nicht gemessen; ein echter hat einen anderen Basispreis, eine andere Laufzeit und seinen eigenen Emittenten.
- Sie beschreiben die Vergangenheit und versprechen nichts. Dieser Satz (`EvidenceText.LIMITS`) gehört unter jede längere
  Antwort.

## Ablauf

Die Tageskurse sammelt der gemeinsame Bestand ([Tageskurse ganzer Märkte](../architecture/tageskurse.md)). `EvidenceFeature`
sagt ihm nur, dass die volle Tiefe gebraucht wird, und liest mit. `EvidenceLab` arbeitet im Hintergrund mit niedrigster
Priorität auf höchstens der Hälfte der Kerne:

1. Signale jeder Aktie suchen, deren Kurse sich geändert haben. 720 Aktien mit zehn Jahren brauchen beim ersten Mal rund
   40 Sekunden, danach nur noch die neuen.
2. Alle Ergebnisse zusammenrechnen, sobald eine Weile keine neuen Kurse gekommen sind (wenige Sekunden).

Alles liegt in `research/evidence` in einer H2-Datei und ist nach einem Neustart sofort da. Ergebnisse aus der Zeit vor den
Optionsscheinen (Aufbau 1 der Datei) bleiben lesbar und werden beim nächsten Start ergänzt, ohne dass die Aktien noch einmal
durchsucht werden.

Die Signale tragen einen Fingerabdruck der Regeln: Ändert sich ein Muster, ein Indikator, eine Strategie oder eine Toleranz,
wird alles neu gemessen, ohne dass jemand daran denken muss. Bis dahin bleiben die alten Antworten stehen; `current()` ist so
lange falsch, und `status().message()` sagt es dem Leser.

Solange gerechnet wird, steht der Stand unten rechts in der Karte „Trefferquote“, daneben ein Knopf zum Anhalten und
Fortsetzen (`Evidence.pause()`, `Evidence.resume()`). Angehalten bleibt die Messung bis zum nächsten Start; dann geht sie
dort weiter, wo sie war. Was gemessen ist, bleibt lesbar.

## Das Fenster „Trefferquoten“

![Trefferquoten](../screenshots/trefferquoten-dark.png)

Das Bild stammt aus dem Demo-Modus mit erfundenen Unternehmen und Kursen.

`PanelKind.HIT_RATES`, `HitRateView`. Drei Fragen, ein Fenster: Welche Signale taugen etwas, welche Aktien zeigen sie gerade,
und wie ging es früher weiter?

- **Liste.** Alle Signale untereinander (`EvidenceRanking`): zuerst die mit messbarem Vorteil, dann die mit messbarem Nachteil,
  danach die vielen ohne Unterschied. Oben steht nicht der höchste Mittelwert, sondern der Unterschied, der am sichersten ist;
  sonst stünden dort seltene Signale mit ein paar Glückstreffern. Unter jeder Quote steht die übliche, unter jedem Urteil, was
  daraus folgt („auch nach Kosten“, „für einen Schein zu wenig“). „Gerade bei“ zählt die Aktien, die das Signal in den letzten
  Handelstagen gaben; wie viele das sind, steht im Menü des Fensters.
- **Leiste.** Markt, Trend der Aktie, Marktphase, Haltedauer, Art der Signale und eine Suche. Unter „Markt“ steht auch die Aktie im
  Fokus: Dann bleiben nur die Signale, die sie gerade zeigt, gemessen in ihrer Lage. Bei einem Optionsschein zählt die Aktie
  dahinter.
- **Daneben** die Karte des gewählten Signals und die Aktien, die es zeigen, mit dem Kurs seitdem. Zeigt es gerade keine, stehen
  dort die der letzten 60 Handelstage. Ein Klick markiert die Aktie, ein Doppelklick gibt sie an die verknüpften Fenster, wie in
  [jeder Liste](../oberflaeche/bausteine.md#listen-die-andere-fenster-steuern-listpick).
- **Frühere Fälle.** Die Überschrift dieser Liste ist eine Auswahl (`SignalFinds`): „Gerade bei 12 Aktien“, „Frühere Fälle“ oder
  „Frühere Fälle bei …“ mit der Aktie im Blick. Jede Zeile (`SignalCases`) ist ein Fall: Aktie, Tag des Signals, der kleine
  Kursverlauf davor und danach, was ein Kauf bis zum Ende der Haltedauer gebracht hätte, und dasselbe mit einem
  Optionsschein. Von allen Aktien zusammen sind es die neuesten 300 der Lage, deren Zahlen die Karte zeigt, und nur solche,
  deren Haltedauer vorbei ist. Wie viele es insgesamt sind, steht nur in der Karte: Sie lässt die weg, für die es am selben Tag
  zu wenige vergleichbare Aktien gab. Von einer einzelnen Aktie ist es jeder Fall, auch der noch läuft („bisher +2,1 %“). Weil es bei
  ihr wenige sind, wird gezählt statt eine Quote genannt: „Nach 10 Tagen stand der Kurs in 9 von 14 Fällen höher, üblich
  wären 7.“ Die erste Frage nach allen Aktien dauert bei 700 Aktien und zehn Jahren etwa drei Sekunden, jede weitere
  höchstens zwei Zehntel; bis dahin steht dort „Die Fälle werden gesucht“.
- **Wege dorthin.** Das Menü, die Suche in der Titelleiste und in jeder Karte „Trefferquote“ unter ⋯ „Alle Signale im Vergleich“.
- **„Was ist das?“** im Rechtsklick und in jeder Karte schlägt das Signal in der Trading-Schule nach. `SignalTerms` nennt das
  Wort dazu; `SignalTermsTest` wird rot, wenn das Lexikon ein Signal nicht erklärt.

Die Worte sind in allen Fenstern dieselben: „messbar besser als sonst“, „messbar schlechter als sonst“, „kein messbarer Vorteil“,
„zu wenige Fälle“ (unter 30). „Bewährt“ gehört dem Fenster „Strategien“: Dort geht es um eine einzelne Aktie und ihre eigenen
Käufe, hier um alle Aktien zusammen.

## In einem Fenster verwenden

Alle Antworten außer `past(…)` kommen aus dem Speicher und dürfen im UI-Thread gefragt werden. Fehlt der Dienst oder eine
Messung, ist die Antwort leer.

```java
Evidence evidence = context.research().findOr(Evidence.class, Evidence.none());

// "Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle", in der Lage dieser Aktie
evidence.closest(PatternSubjects.of(match), evidence.situation(isin)).map(EvidenceText::brief);

// "Mit einem Optionsschein im Mittel +3 % (sonst +1 %), …"; leer, wo nichts gesagt werden kann. Die Zahlen: outcome.warrantIfEnough()
evidence.closest(subjectId, evidence.situation(isin)).map(report -> EvidenceText.warrant(report, report.headline()));

// Dasselbe für eine Strategie, wie der Nutzer sie eingestellt hat; asSet() sagt, ob sie genau so gemessen wurde
StrategyRecord.of(strategy, spec).flatMap(signal -> evidence.closest(signal.id(), evidence.situation(isin)));

// Welche Signale gaben Aktien eines Marktes in den letzten drei Tagen?
List<SignalDay> found = evidence.signals(Situation.Market.US, 3);

// Welche Aktien zeigen gerade welches Signal? Jede einmal, nach der Kennung des Signals
Map<String, List<SignalDay>> showing = evidence.showing(Situation.ANY, 3);

// Die Fälle selbst: wann kam das Signal, was wurde danach? Ohne ISIN die neuesten aller Aktien. Liest nach, also nicht im UI-Thread
PastCases cases = evidence.past(subjectId, Situation.ANY, isin, 10);
EvidenceText.counted(cases, subject.expectation());

// Alle Signale nach dem, was sie taugen; hier nur die Kerzenmuster, nach zehn Handelstagen
EvidenceRanking.of(evidence, Situation.ANY, 10, Set.of(EvidenceFamily.CANDLE_PATTERN)).rows(Verdict.BETTER);

// Das Fenster „Trefferquoten“ mit diesem Signal öffnen
context.research().find(HitRateDesk.class).ifPresent(desk -> desk.show(workspace, new HitRateDesk.Wish(subjectId, Situation.ANY, 10)));

// Die Karte „Trefferquote“ mit Grafik als Eintrag im Rechtsklick-Menü oder unter einem Bedienelement
menu.getItems().add(EvidenceCard.menuItem(context.research(), owner, subjectId, isin));
EvidenceCard.open(context.research(), button, subjectId, isin);

// Neben einer Liste von Signalen statt unter der Maus; ein Klick in die Liste lässt die Karte offen
EvidenceCard.openBeside(context.research(), list, subjectId, isin);

// Dasselbe für die Muster eines Charts: Zeile am Symbol, Rechtsklick und die Zahlen in der Musterliste, samt Grund, wo es
// nichts zu sagen gibt
view.setPatternRecords(new PatternRecords(context.research(), view, () -> instrument));

// Eine beliebige Aktie lesen, auch eine, die nicht gemessen wird; nicht im UI-Thread
context.research().find(ShareReading.Reader.class).orElseThrow().read("SAP", 20);
```

Kennungen baut `EvidenceIds`: `pattern("hammer")`, `breakout("triangle", true)`, `indicator("rsi", false)`,
`strategyBuy("k09-macd")`, `pullback("day-loss-5")`.

Die Karte zeigt einen Satz zur Aktie und einen zum Optionsschein, je Haltedauer ein Balkenpaar (mit und ohne Signal) und die
Zahlen darunter. Ein Klick auf eine
Spalte setzt ihre Haltedauer in den Satz, die Auswahl darüber wechselt die Lage. Was die Zahlen bedeuten, steht hinter dem i.

## Werkzeuge der Berater

`evidence_ask` (ein Signal, auf Wunsch in der Lage einer Aktie), `evidence_share` (was eine Aktie gerade für Signale gibt und
was daraus wurde), `evidence_ranking` (welche Signale etwas taugen), `evidence_found` (welche Aktien ein Signal zuletzt gaben),
`evidence_cases` (die einzelnen Fälle eines Signals, von einer Aktie oder die neuesten von allen), `evidence_status`,
`evidence_pause` (hält die Messung an oder setzt sie fort), `evidence_show` (zeigt dem Nutzer die Karte).
Jede längere Antwort nennt auch, was ein Optionsschein gebracht hätte, und endet mit den Grenzen.

## Ein Signal ergänzen

Eine Zeile in der passenden Quelle (`PriceSubjects`, `IndicatorSubjects`): Kennung, Name, Regel, Lesart, und im `find` der
Tag, dessen Schluss es ergibt. Neue Muster und Strategien aus ihren Katalogen kommen von selbst dazu. Der Fingerabdruck ändert
sich mit, die nächste Messung enthält das Signal. Steht es unter einem Wort, das das Lexikon noch nicht kennt, sagt
`SignalTermsTest` es: dann den Begriff ergänzen oder in `SignalTerms` auf einen vorhandenen zeigen.
