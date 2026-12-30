# Strategien und Handelsplan in Klartext

Was die Fenster zeigen, woher die Zahlen kommen und wo man weiterbaut. Die Regeln selbst stehen in
[p4-strategien.md](packages/p4-strategien.md), der Rechenkern der Auswertung in
[p5-historie.md](packages/p5-historie.md).

## Fenster „Strategien“

Öffnen heißt prüfen: Alle Strategien laufen auf einmal über die Tageskurse des Werts im Fokus und stehen
nach ihrem Ergebnis geordnet in einer Liste, mitten darin „Einfach halten“. Was über dieser Zeile steht,
war hier besser als halten. Aus jedem anderen Fenster führt der Rechtsklick „Strategien prüfen“ her.

| Teil | Inhalt |
|---|---|
| Kopf | Kaufen oder Verkaufen, wie weit zurück (1, 3, 5, 10 Jahre), dazu die Antwort in einem Satz. Ein Klick darauf zeigt die Strategie mit dem Signal. |
| Liste | Name und Satz; „Jetzt“ (Kaufsignal, hält, wartet); Ergebnis nach Kosten; Trefferquote bei allen Aktien; Käufe mit Gewinn; Abstand zum Halten |
| Bild | Kurs mit jedem Kauf als Linie bis zum Verkauf, grün oder rot, dazu das laufende Signal als Raute |
| Reiter | jeder einzelne Kauf mit Grund, die Regel mit ihren Zahlen und Auswahlfeldern, die Prüfung mit kürzeren Kerzen |

Das technische Kürzel steht nur im Tooltip. Seite, Zeitraum, gewählte Strategie und geänderte Zahlen
bleiben gespeichert (`WindowMemory`, Datei `trading/desktop/windows.json`).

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

### Etwas an den Handelsplan übergeben

`TradingActions.plan(context, workspace, PlanRequest)` öffnet das Fenster für einen Wert und bringt eine Idee, ein
Produkt oder eine Strategie mit. `TradingActions.planFor(...)` ist der kurze Weg mit einer Meldung,
`takeProduct(...)` der mit einem Papier. Geht es um denselben Wert, kommt das Neue zu dem hinzu, was schon
eingetragen ist.
