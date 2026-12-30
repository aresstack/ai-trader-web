# Trend in Worten

Neben der Legende des Charts steht, wohin das Papier läuft: „Kurzfristig aufwärts“, „Mittelfristig ohne klaren Trend“,
„Langfristig abwärts“. In der Multi-Timeframe-Ansicht steht dasselbe an derselben Stelle.

## Die Rechenregel

Für alle drei Zeiten gilt dieselbe Regel auf Tagesschlüssen; der laufende Kurs zählt als Schluss von heute.

| | Durchschnitt | steigt, wenn er höher liegt als vor | Trefferquote nach |
| --- | --- | --- | --- |
| Kurzfristig | 20 Handelstage | 5 Handelstagen | 10 Handelstagen |
| Mittelfristig | 50 Handelstage | 10 Handelstagen | 20 Handelstagen |
| Langfristig | 200 Handelstage | 20 Handelstagen | 60 Handelstagen |

- **aufwärts**: Der Kurs liegt über dem Durchschnitt, und der steigt.
- **abwärts**: Der Kurs liegt darunter, und der Durchschnitt fällt.
- **ohne klaren Trend**: alles andere.
- **unbekannt**: Es gibt noch nicht genug Handelstage.

Die langfristige Regel ist dieselbe, nach der die [Trefferquoten](trefferquoten.md) eine Aktie „im Aufwärtstrend“ nennen.
Beide rechnen mit derselben Klasse (`TrendHorizon`).

Der Tooltip nennt die Regel mit ihren Zahlen, seit wann der Trend besteht und was aus solchen Trends wurde:

> Kurzfristig aufwärts seit 12 Handelstagen
> Der Kurs liegt 3,1 % über dem Schnitt der letzten 20 Handelstage (142,10 $), und der steigt.
> Begann so ein Trend, stand der Kurs nach zehn Handelstagen in 54 % der Fälle höher (sonst 52 %). Kein messbarer Vorteil.

Ein Klick auf den Trend öffnet die Karte mit allen Trefferquoten. Unter 30 Fällen steht dort keine Quote.

## Bedienung

- Reicht der Platz nicht, stehen dort nur „kurz, mittel, lang“ mit ihrem Zeichen, in noch schmaleren Fenstern nichts. Die
  Sätze stehen immer auch in den Einstellungen des Charts unter „Trend in Worten“.
- Dort, und mit einem Rechtsklick auf die Zeile, lässt sie sich für alle Charts ausblenden.
- Zeigt der Chart zu einem Optionsschein den Basiswert, gilt der Trend dem Basiswert. Der Preis des Scheins selbst bekommt
  keinen: Er verliert mit jedem Tag an Zeitwert, seine Durchschnitte sagen nichts.
- Berater lesen die Sätze mit `view_read`, zeigen mit `view_point` auf `trend:short`, `trend:medium` oder `trend:long` und
  blenden die Zeile mit `view_set` („Trend in Worten“) ein oder aus.

## Im Code

- `analysis.reference`: `TrendHorizon` (die Regel), `TrendCourse` (Trend an jedem Tag, seit wann, mit laufendem Kurs),
  `TrendReading` (ein Ergebnis), `TrendWords` (die Sätze). Aktiensplits werden vorher herausgerechnet (`SplitRepair`).
- `analysis.evidence.TrendSubjects`: der Beginn eines Trends als gemessenes Signal, je Zeit auf- und abwärts. Ein Trend, der
  kurz unterbrochen war, zählt nicht noch einmal; erst nach einem Schluss auf der anderen Seite des Durchschnitts beginnt ein
  neuer.
- `demo.ui.fx.chart.TrendControl` ist der Anschluss für eine Ansicht: `line()` in die Kopfzeile, `selected(…)`,
  `security(…)` und `price(…)` aus den Kursen, `menu(…)` in die Einstellungen, `choices(…)`, `named()` und `spot(…)` für Berater.
- `TrendCourses` liest die Tagesschlüsse von acht Jahren einmal je Handelsplatz und Handelstag für alle Charts, neben den
  Kerzen und nach ihnen.
- Tests: `TrendCourseTest`, `TrendSubjectsTest`, `ChartTrendTest`.
