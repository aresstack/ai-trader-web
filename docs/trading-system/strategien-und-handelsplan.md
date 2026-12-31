# Strategien und Handelsplan in Klartext

Was die Fenster zeigen, woher die Zahlen kommen und wo man weiterbaut. Die Regeln selbst stehen in
[p4-strategien.md](packages/p4-strategien.md).

Was eine Strategie in Euro gebracht hätte, und was ein anderer Stopp geändert hätte, zeigt die [Auswertung](auswertung.md).

Was aus einem Kauf wird, zeigt die [Positionsüberwachung](positionsueberwachung.md).

Beide Fenster stehen zusammen in der Perspektive „Handel planen“, mit Watchlist, Screener und Chart auf derselben Kette
([fensterplaetze.md](../oberflaeche/fensterplaetze.md)).

## Fenster „Strategien“

Öffnen heißt prüfen: Alle Strategien laufen auf einmal über die Tageskurse des Werts im Fokus und stehen
nach ihrem Ergebnis geordnet in einer Liste, mitten darin „Einfach halten“. Was über dieser Zeile steht,
war hier besser als halten. Aus jedem anderen Fenster führt der Rechtsklick „Strategien prüfen“ her. Im Titel stehen
Kette, Kürzel und Suche wie bei jedem Fenster eines Wertpapiers ([Verknüpfung der Fenster](../architecture/workspace-and-commands.md#verknüpfung-der-fenster)).

Ist ein Schein gewählt, wird die Aktie dahinter geprüft, denn die Vergangenheit eines Scheins sagt nichts über eine Regel.
Der Knopf „Handelsplan“ plant dann mit Stopp und Ziel der Aktie und kauft den gewählten Schein.

| Teil | Inhalt |
|---|---|
| Kopf | Kaufen oder Verkaufen, wie weit zurück (1, 3, 5, 10 Jahre), dazu die Antwort in einem Satz. Ein Klick darauf zeigt die Strategie, um die es geht. |
| Liste | Name und Satz; „Jetzt“ (Kaufsignal, hält, wartet); Ergebnis nach Kosten; Trefferquote bei allen Aktien; Käufe mit Gewinn; Abstand zum Halten |
| Urteil | ein Satz („Hat sich hier bewährt“, „Halten brachte hier mehr“ …), darunter, worauf er beruht: Zahl der Käufe, Zeitraum, Rückschläge und was ein guter Kauf üblicherweise brachte |
| Bild | Kurs mit jedem Kauf als Linie bis zum Verkauf, grün oder rot, dazu das laufende Signal als Raute |
| Reiter | jeder einzelne Kauf mit Grund, die Regel mit ihren Zahlen und Auswahlfeldern, die Prüfung mit kürzeren Kerzen |

Das technische Kürzel steht nur im Tooltip. Seite, Zeitraum, gewählte Strategie und geänderte Zahlen
bleiben gespeichert (`WindowMemory`, Datei `trading/desktop/windows.json`). Geänderte Zahlen gelten in jedem Fenster
(`StrategySettings`).

### Wann eine Strategie sich bewährt hat

Unter dreißig Strategien sieht immer eine gut aus, und sei es durch Zufall. Deshalb zählt ein gutes Ergebnis nur,
wenn alles drei stimmt (`StrategyReview.proven`):

1. nach Kosten besser als einfach halten,
2. und zwar in beiden Hälften der geprüften Zeit (`StrategyTrial.Halves`),
3. mit mindestens zehn abgeschlossenen Käufen (`StrategyTrial.FEW`).

Nur Kaufsignale solcher Strategien (`StrategyReview.convincing`) stehen im Kopf, sind in der Liste fett und werden
im Handelsplan als Idee angeboten. War keine Strategie besser als Halten, sagt der Kopf genau das. Zahlen aus weniger
als zehn Käufen stehen blass da, und der Tooltip der Zeile nennt den Grund, warum sie sich nicht bewährt hat.

Neben dem Urteil führt „Stopp und Ziel ausprobieren“ in die [Auswertung](auswertung.md), mit derselben Strategie und demselben
Zeitraum.

### Von der Strategie zum Plan

Der Knopf „Handelsplan“ öffnet das Planfenster mit der Strategie als Idee, ihrem Signal als Einstieg und ihrem
Gegensignal als Ausstieg. Hatte sie hier mindestens fünf Käufe mit Gewinn, kommen auch Stopp, Ziel und Haltedauer von
ihr (`TypicalTrade`):

- **Stopp:** so weit unter dem Einstieg, wie vier von fünf guten Käufen unterwegs nie zurücklagen, und nie enger als
  die gewöhnliche Schwankung,
- **Ziel:** was jeder zweite gute Kauf mindestens brachte,
- **Haltedauer:** wie lange die Käufe meistens liefen.

Es bleiben Vorschläge: eigene Preise und eine gewählte Haltedauer behalten ihren Wert, und gespeichert wird erst im
Planfenster.

### Woher die Zahlen kommen

- `StrategyAnalysis.review(ReviewRequest)` prüft alle Strategien in einem Durchgang
  (`StrategyReviewer`): gekauft wird zur Eröffnung nach dem Signal, verkauft nach dem Gegensignal derselben
  Strategie; hat sie keines, nach der Regel, die im Reiter „Regel“ steht. Immer nur ein Kauf zugleich,
  immer nur auf steigende Kurse.
- Die Kosten sind die typischen Gebühren des Handelsplatzes bei dem Einsatz aus „Mein Handel“
  (`TypicalCosts`). Halten zahlt dieselben Kosten einmal. Dividenden fehlen auf beiden Seiten.
- Die Kurse kommen über `PastOfSecurity.read`: ein halbes Jahr Vorlauf, damit die Indikatoren eingeschwungen
  sind; ohne Verbindung die gespeicherten Tageskurse (`DailyHistory`).
- „Trefferquote“ ist das Messwerk (`Evidence`) über alle Aktien, nicht nur über diese. Ein Klick auf den Satz
  im Detail öffnet dessen Karte. Gemessen sind die Strategien mit ihren üblichen Einstellungen. Hat der Nutzer
  andere, steht die Quote blasser da, und Satz und Tooltip sagen es (`HitRate`, `StrategyRecord.asSet()`).

### Kaufen nach einem Muster

„Kaufmuster in den Kerzen“ und „Kaufmuster im Kursverlauf“ kaufen, was der Chart als Muster markiert. Im Reiter
„Regel“ stehen drei Auswahlfelder: „Kaufen bei“ und „Verkaufen bei“ (jedes Muster oder ein bestimmtes) und „Strenge“
(wie im Chart oder eine eigene). Ändert der Nutzer im Chart oder in den Einstellungen die Strenge, rechnet das
Fenster von selbst neu.

In der Liste der Käufe nennen „Warum gekauft“ und „Warum verkauft“ das Muster. Gibt es gerade ein Kaufsignal, steht es
auch im Satz über dem Bild. Mit einem bestimmten Muster unter „Kaufen bei“ ist die Trefferquote die dieses Musters,
dieselbe wie im Chart.

Ein Parameter mit wenigen festen Werten bekommt mit `StrategyParameter.choice(...)` Namen statt Zahlen und wird
überall ein Auswahlfeld. Gespeichert wird die Zahl, sie behält für immer ihre Bedeutung.

### Verkaufssignale

Ein Verkaufssignal steigt nur aus; auf fallende Kurse wird nichts gerechnet. Der frühere Parameter für die
Richtung ist weg. `StrategyReview.sells()` nennt je Ausstiegsstrategie die Tage, an denen sie verkauft hätte.
Stopps und Teilverkäufe rechnen mit dem eigenen Kaufkurs und haben deshalb keine Vergangenheit; bei ihnen steht
„nach dem Kauf“.

### Neue Strategie, neuer Name

Name, Satz und Kürzel stehen in `StrategyNames` (analysis). `StrategyNamesTest` verlangt für jede Strategie
einen Eintrag und lässt Kürzel und englische Fachwörter im Namen nicht zu. Die Kennungen (`s2-trend-pullback`)
sind in Plänen und Läufen gespeichert und ändern sich nie.

## Fenster „Handelsplan“

Vier Schritte auf einer Seite, von oben nach unten: Idee, Kurse, Stückzahl, Produkt. Beim Öffnen ist alles
schon sinnvoll eingetragen; fertig ist der Plan, sobald in Schritt 1 ein Satz steht. Was dabei herauskommt,
steht immer daneben (schmale Fenster: darunter): Risiko, Chance, Gewinnschwelle, Gebühren und höchstens drei
Warnhinweise. Aus jedem Fenster führt der Rechtsklick „Handelsplan“ her.

Zu welchem Wert der Plan gehört, steht wie überall im Titel, mit Kette, Kürzel und Suche
([Verknüpfung der Fenster](../architecture/workspace-and-commands.md#verknüpfung-der-fenster)):

- Ein anderer Wert im Titel bringt den Plan, den es zu ihm schon gibt, sonst einen neuen. Was noch nicht gespeichert war, steht
  beim Zurückkommen wieder da.
- Steht dort ein Schein, geht es um seine Aktie, und der Plan kauft diesen Schein.
- Ein Plan aus der Auswahl oben links nimmt den Titel und die verknüpften Fenster mit, ebenso einer, den ein anderes Fenster öffnet.
- In der Liste der Produkte legt ein Klick fest, was der Plan kauft. Erst ein Doppelklick zeigt das Papier auch in den anderen Fenstern.

| Schritt | Inhalt |
|---|---|
| Idee | ein Satz und die Haltedauer. Ein Klick in das leere Feld bietet an, was bekannt ist: Handelsideen, Rücksetzer, Kaufsignale, Kursverlauf, Nachrichten |
| Kurse | Einstieg, Stopp und Ziel, im Chart ziehbar, als Zahl oder in Prozent; der Pfeil daneben zeigt Marken aus dem Kursverlauf mit Begründung |
| Stückzahl | höchster Verlust in Euro oder Prozent des Depots, daraus die Stückzahl; eine eigene Zahl geht auch |
| Produkt | Schein oder Aktie. Die Suche ist mit Basiswert, Ziel und Haltedauer vorbelegt und nennt je Papier Risiko und Chance, darunter zum Vergleich die Aktie |

Die Wörter unter den Schritten öffnen die zweite Ebene: Begründung (widerlegt wenn, was dagegen spricht,
Kauf- und Verkaufssignal), Beobachtungen, Verkauf in Teilen, Fester Betrag, Verlauf. „Verkauf in Teilen“ und
„Fester Betrag“ sind aus dem Plan und dem Depot vorbelegt.

### Wer was rechnet

| Klasse (core, `application.trading.plan`) | Aufgabe |
|---|---|
| `PlanBasis` | Kurs, Tageskurse und Handelskalender des Werts, einmal gelesen |
| `PlanMarks` | Vorschläge für Einstieg, Stopp und Ziel aus dem Kursverlauf, passend zur Haltedauer |
| `PlanProducts` | passende Scheine (`FittingProducts`), die Aktie zum Vergleich, sonst ein gerechnetes Beispiel |
| `PlanOutlook` | Stückzahl, Risiko, Chance, Gewinnschwelle, Ergebnis bei Stillstand, alles nach Gebühren. **Die einzige Stelle, die das rechnet**, auch für die Werkzeuge der Berater (`PlanSizing`) |
| `PlanEditor` | was der Nutzer entschieden hat und was noch Vorschlag ist; speichert die nächste Version mit einem Grund, der sagt, was anders ist |
| `PlanHints` | die Warnhinweise in Klartext, das Schlimmste zuerst |
| `PlanIdeas` | die Vorschläge für den Satz |

Regeln, auf die sich andere verlassen:

- Einstieg, Stopp und Ziel sind immer Kurse der **Aktie** (oder des Index), auch wenn ein Schein gekauft wird. Den
  Kurs des Scheins an diesen Stellen nennt `PlanOutlook`.
- Der Stopp liegt mindestens so weit weg, wie sich der Wert in der Haltedauer gewöhnlich bewegt. Ein engerer
  ist erlaubt, wird aber mit einem Hinweis versehen.
- `PlanLevels.maxLoss` ist der erlaubte Verlust am Stopp. `quantity` steht nur dort, wenn ein Papier gewählt ist, das
  es wirklich gibt.
- Vorschläge stehen blasser da als eigene Werte und gehen mit dem Kurs mit; eigene Werte bleiben stehen.
- Ungespeicherte Eingaben überleben das Schließen (`trading/desktop/plan-drafts.json`). Über das Menü oben links
  werden sie verworfen.
- Ein Plan, den ein Berater mit `plan_write` anlegt, erscheint im offenen Fenster, solange der Nutzer dort noch
  nichts eingetragen hat.

### Vom Plan zur Tat

Drei Knöpfe unter der Zusammenfassung. Geht etwas nicht, ist der Knopf grau und sein Tooltip nennt den Grund.

| Knopf | Was er tut |
|---|---|
| Alarme | setzt Kursalarme an Einstieg, Stopp und Ziel und speichert den Plan dafür. Steht der Kurs schon am Einstieg, bleibt dieser weg. Ein zweiter Klick nimmt alle weg. |
| Üben | füllt den Kauf in der Order des Übungskontos aus, mit Stopp und Ziel. Reicht das Übungsgeld nicht, mit weniger Stück. |
| Order | füllt ihn in der Order für das Depot aus. Gesendet wird nichts, das Senden bleibt gesperrt. |

Steht der Kurs am Einstieg, wird sofort gekauft, mit dem Einstieg als Limit. Liegt der Einstieg tiefer, wartet das Limit
dort. Liegt er höher, wartet ein Stop-Kauf darauf, dass der Kurs so weit steigt. Ein wartender Kauf gilt eine Woche.
Für einen Schein stehen überall dessen Kurse, nicht die der Aktie (`PlanOrder`).

**Im Chart** stehen Einstieg, Stopp und Ziel als Linien (`PlanPriceLines`), im Chart der Aktie zum Ziehen. Eine gezogene
Linie ist eine neue Version des Plans; die Stückzahl wird dabei wieder auf den erlaubten Verlust gerechnet und der Alarm
geht mit. Ein Stopp über dem Einstieg wird abgelehnt, der Grund steht in der Statuszeile. Im Chart des Scheins stehen die
Kurse, die er an diesen drei Stellen ungefähr hat, und in einem Chart in anderer Währung die umgerechneten; beide lassen
sich nicht ziehen. Gezeigt wird je Wert ein Plan: der im Fenster offene, sonst der zuletzt geänderte, dazu jeder mit
Alarmen.

| Klasse | Aufgabe |
|---|---|
| `PlanAlarms` | Alarme eines Plans, Schlüssel `plan:<Plan>:entry`, `stop` und `target`. Sie folgen jeder neuen Version und enden mit dem Plan. |
| `PlanMoves` | verschiebt einen der drei Preise und speichert die nächste Version |
| `PlanSizes` | Stückzahl und Kurse des Papiers für einen gespeicherten Plan, ohne offenes Fenster |
| `PlanOrder` | was gekauft wird: Papier, Stück, Limit oder Stop, gültig bis; `gap` sagt, was noch fehlt |
| `PlanDeeds` (desktop) | die drei Knöpfe |

`TradingFeature` stellt `PlanAlarms` bereit und meldet die Linien bei den Charts an. Solange die Linie des Plans zu sehen
ist, zeichnet der Alarm keine zweite. Die Gebühr eines Scheins ist die des Handelsplatzes, an dem der Nutzer ihn kauft
(`ListingPreference`), im Plan, in der Liste der Scheine und beim Ziehen im Chart dieselbe.

### Etwas an den Handelsplan übergeben

`TradingActions.plan(context, workspace, PlanRequest)` öffnet das Fenster für einen Wert und bringt eine Idee, ein
Produkt oder eine Strategie mit. `TradingActions.planFor(...)` ist der kurze Weg mit einer Meldung,
`takeProduct(...)` der mit einem Papier. Geht es um denselben Wert, kommt das Neue zu dem hinzu, was schon
eingetragen ist.

Eine Idee (`PlanIdea`) darf Preise mitbringen. Sie gelten in der Währung des Plans: Handelsideen in Dollar rechnet
`PlanIdeas` mit dem Kurs aus `CurrencyRates` um; ohne Kurs kommt die Idee ohne Preise. Eine Idee mit Strategie bringt
statt fester Preise das übliche Verhalten der Strategie mit (`usual`).

Aus dem Chart kommt „Chance und Risiko“ (`TradeCard`, siehe `docs/architecture/chart-drawings.md`): eine Idee der Art
`COURSE` mit allen drei Kursen und der Haltedauer (`PlanIdea.days`). Weil der Nutzer diese Kurse selbst gezeichnet hat,
gelten sie auch in einem Plan, in dem schon andere stehen (`PlanEditor.prices`, alle drei oder keiner). Rechnet der Plan
in einer anderen Währung als der Chart, behält er seine Kurse und sagt das.
