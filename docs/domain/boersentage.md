# Zeiträume nach Börsentagen

Ein Zeitraum richtet sich nach den Handelstagen des Papiers, nicht nach der Uhr. Die Regel gilt überall, wo ein Verlauf
gezeigt oder gelesen wird: Chart, verglichene Werte, Multi-Timeframe, Aktienüberblick, Linien der Watchlist und der
Startseite, Labor, Berater.

| Zeitraum | was zu sehen ist |
| --- | --- |
| 1T | der letzte Handelstag ganz, bis der neue seinen ersten Kurs hat; ab dann nur noch der neue, von seinem Anfang an |
| 3T, 5T, 7T … | so viele Handelstage zurück, der letzte mitgezählt: am Sonntag sind 5T Montag bis Freitag |
| 1M bis 10J | vom letzten Handelstag so lange zurück, am 1. Januar also nie leer |
| seit Jahresanfang | das alte Jahr, bis das neue seinen ersten Handelstag hat |

Entscheidend sind die Kurse, nicht die Uhr und keine Öffnungszeiten: Der Kalender sagt nur, wie weit zurück gefragt wird.
Ein Feiertag, den niemand kennt, oder ein Papier ohne Handel führt deshalb von selbst zum letzten Tag mit Kursen.

## Wann ein Tag beginnt

Es zählt der Platz, an dem das Papier selbst gehandelt wird, nicht sein Basiswert. Ein Schein auf Gold oder den Dollar hat
den Handelstag seiner Börse.

- Börsen: Mitternacht am Ort der Börse. Ein Abend in New York endet hier nach Mitternacht und bleibt ein Tag.
- Währungspaare und außerbörsliche Rohstoffe: 17 Uhr New Yorker Zeit, bei uns meist 23 Uhr. An New York gebunden, weil die
  Zeitumstellung dort an anderen Tagen liegt.
- Kryptowährungen: 0 Uhr UTC, bei uns 1 Uhr, im Sommer 2 Uhr. Sie kennen kein Wochenende.

Damit ein älterer Tag nicht für heute gehalten wird, trägt die Zeitachse an jedem Tagesanfang das Datum („Di 29.12.“). Die
Veränderung neben dem Kurs gehört zum gezeigten Tag: Nennt der Kursstrom nach Handelsschluss schon den neuen Vortagesschluss,
kommt der richtige aus den Tageskerzen (`DayReference`).

## Im Code

- `application.chart.VenueHours` kennt die Handelstage eines Platzes (`dateOf`, `startOf`, `endOf`, `over`, `before`).
- `application.chart.ChartSpan` macht aus einem Zeitraum die Anfrage (`of`, `request`), fragt bei zu wenigen Tagen weiter
  zurück (`widened`) und wählt aus der Antwort, was gezeigt wird (`shown`, für Linien `curve`).
- Wer Kurse nur einmal braucht, nimmt `ChartSpan.load(range, period, hours, now, request -> overview.history(listing, request))`
  außerhalb des JavaFX-Threads, für kleine Kurven `loadCurve`.
- `application.chart.HistoryReach` nennt, wie weit der Broker Kerzen einer Länge liefert: 1 Minute für einen Tag, 5 Minuten
  bis 3, 15 und 30 Minuten bis 7, 1 Stunde bis 14 Tage. Längere Fragen beantwortet er ohne Hinweis mit gröberen Kerzen; die
  Statuszeile des Charts sagt es dann.

Ein Zeitraum aus Tagen umfasst über ein Wochenende mehr Kalendertage als vorher. 1T in Minuten am Sonntag, 3T in 5 Minuten am
Montag und 7T in 15 Minuten liegen damit jenseits dessen, was der Broker sicher fein liefert.
