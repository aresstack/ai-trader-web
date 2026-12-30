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
