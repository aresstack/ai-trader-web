# Positionsüberwachung

Das Fenster zeigt alles, was der Nutzer hält, im Depot der Bank und in seinen Übungskonten, auch ohne Handelsplan. Je
Position steht da, was los ist, und daneben der eine Knopf, der hilft. Gesendet wird aus diesem Fenster nichts.

## Was man sieht

| Teil | Inhalt |
|---|---|
| Kopf | „2 dringend, 4 zum Ansehen“ oder „Alles ruhig“. Ein Klick führt zur dringendsten Position. „Alle, Depot, Übungskonto“ gibt es nur, wenn beides da ist. |
| Liste | Eine Karte je Position: Name, Papier und Stückzahl, Ergebnis, der wichtigste Satz und der Knopf dazu. Sind Stopp und Ziel bekannt, zeigt ein Balken, wo der Kurs dazwischen steht. |
| Position | Ergebnis, Ergebnis am Stopp und am Ziel, alle Hinweise, Knöpfe, Kursverlauf mit den Marken, bei einem Schein seine Lage, dazu was dafür und was dagegen spricht. |

Ist das Fenster breit, stehen Liste und Position nebeneinander. In der Seitenspalte steht die Position an der Stelle der
Liste, ein Pfeil führt zurück. Ein Klick auf eine Karte zeigt nur die Position. Ein Doppelklick gibt ihren Wert an alle
verknüpften Fenster weiter, und ein gepunkteter Rahmen zeigt, welche Position das ist
([`ListPick`](../oberflaeche/bausteine.md#listen-die-andere-fenster-steuern-listpick)). Mit den Pfeiltasten geht es von Karte
zu Karte. Die Leertaste wirkt wie ein Klick, die Eingabetaste wie ein Doppelklick.

Dringendes steht oben. Die Reihenfolge ändert sich nur, solange die Maus nicht über der Liste ist, damit niemand
danebenklickt.

## Was gesagt wird

`PositionRules` macht aus allem, was über eine Position bekannt ist, kurze Hinweise (`PositionNote`). Es gibt vier Stufen:

| Stufe | Bedeutung | Beispiele |
|---|---|---|
| `ACT` | jetzt entscheiden | Stopp unterschritten, Ziel erreicht, geplante Zeit ist um, Grund für den Kauf widerlegt, Barriere ganz nah, letzte drei Tage eines Scheins |
| `LOOK` | heute ansehen | Rat zum Aussteigen, Verfall in zehn Tagen, Quartalszahlen in den nächsten Tagen, kurz vor dem Stopp |
| `CALM` | nichts zu tun | „Läuft nach Plan“, „Läuft“ |
| `HINT` | ginge besser | kein Stopp gesetzt, Stopp nachziehen |

Was der Nutzer selbst festgelegt hat, wiegt am schwersten. Ein Rat aus den Handelsideen ist nie dringend, und ein fehlender
Stopp ist nur ein Hinweis. Wer seinen Stopp eben erst gesetzt hat, bekommt weder „kurz vor dem Stopp“ noch „Stopp
nachziehen“ zu lesen, bevor sich der Kurs bewegt hat.

Von wann an ein Verfall, ein Termin oder eine Barriere erwähnt wird, steht in den Einstellungen für Scheine
(`ProductReminders`). Bei Quartalszahlen steht dabei, wie weit die Aktie danach steigen muss, damit der Schein nicht verliert
([`ReportOutcome`](../architecture/schein-und-basiswert.md#was-die-quartalszahlen-aus-einem-schein-machen)).

## Stopp und Ziel

`PositionMarks` ist die eine Stelle, die sagt, wo eine Position endet: im Handelsplan, in einer wartenden Verkaufsorder oder
in einem Alarm. Von mehreren Stopps zählt der, den der Kurs zuerst erreicht. Handelsideen und Watchlist fragen dieselbe
Stelle, deshalb rät niemand mehr zu einem Stopp, den es schon gibt.

Bei einem Schein sind Stopp, Ziel und Kurs Kurse der Aktie dahinter, denn sie entscheidet. Marken am Schein selbst werden auf
die Aktie umgerechnet. Solange niemand weiß, welche Aktie dahinter steht, gelten die Kurse eines Plans nicht für den Schein.

„Stopp setzen“ und „Ziel setzen“ legen Alarme an (`PositionAlarms`, Schlüssel `position:<Ort>:<Wert>:stop` und `:target`).
Vorgeschlagen wird der Kurs aus dem Rat der Handelsideen, sonst das letzte Tief oder Hoch. Im Kursverlauf lassen sie sich
verschieben.

„Ergebnis am Stopp“ rechnet `WatchedPosition.resultAt`: was unterm Strich bleibt, wenn der Kurs dort steht und dann verkauft
wird, vor der Gebühr. Bei Scheinen gilt die Bewertung von heute.

## Meldungen

Bei Positionen mit einem Handelsplan meldet sich das Programm auch, wenn das Fenster zu ist (`PositionNotices`, einmal in der
Minute). Es meldet nur, was sonst niemand sagt:

| Was | Wann nicht |
|---|---|
| Stopp unterschritten, Ziel erreicht | der Plan hat dort einen Alarm, dann meldet sich dieser |
| der Plan sagt „verkaufen“ | |
| die geplante Zeit ist um | am letzten Tag selbst nur als stille Karte |

Alarme an der Position, Verfall, Termine, Zeitwert und Barriere melden die Kursalarme und die Scheine (`ProductNotices`)
selbst, Räte zum Aussteigen bleiben in den Fenstern.

Jedes gibt es einmal, auch über einen Neustart hinweg (`ToldPositions`), und erst dann noch einmal, wenn es mehr als vier Tage
vorbei war. Vor 7:30 Uhr bleibt es still. Bei mehreren Dingen an einer Position zählt nur das dringendste, und mehr als zwei
Positionen teilen sich eine Karte. Ein Klick auf die Karte öffnet das Fenster bei der Position, der Knopf darauf ist derselbe
wie dort. Ist die Sache erledigt, verschwindet die Karte.

## Wer was rechnet

| Klasse (Paket `application.trading.position`) | Aufgabe |
|---|---|
| `PositionSource`, `BankPositions`, `PracticePositions` | was gehalten wird, mit Kauf, Wert und wartenden Orders |
| `PositionWatch` | sammelt alles und erzählt es als `Board` weiter, sobald sich Kurse, Alarme, Pläne oder Konten ändern. Er ruht, solange niemand zuhört. |
| `PositionMarks`, `PositionRange` | Stopp, Ziel, Kauf und Kurs in einer Währung |
| `RelatedPositions` | was sich mit einem Wertpapier bewegt, für Seiten über dieses Wertpapier |
| `PositionRules` | die Sätze und was hilft |
| `PositionNotices` | was davon gemeldet wird, und dass es nur einmal geschieht |
| `PlanExits` (Paket `…trading.plan`) | was die Verkaufsregeln eines Handelsplans sagen |

Aus anderen Fenstern: `context.research().find(PositionWatch.class)`, dann `now()` für den letzten Stand oder `follow(...)`,
um mitzulesen. `follow` ruft auf einem Hintergrundfaden an.

Wer nur ein Wertpapier zeigt, nimmt `follow(security, listener)`. Er bekommt `RelatedPositions`: die Stücke selbst, die
Aktie hinter einem Schein und andere Scheine auf dieselbe Aktie, aus dem Depot und den Übungskonten. `sentence(chosen)` ist
die Antwort in einem Satz („Du hast im Übungskonto einen Schein darauf“), `lines(chosen)` sind die übrigen Positionen. Geld
und Spielgeld werden nie zusammengezählt. Gefolgt wird nur den Kursen dieser Positionen, deshalb darf eine Seite damit
den ganzen Tag offen bleiben.

In der Oberfläche (`demo.ui.fx.trading`): `PositionsView` (Liste und Aufteilung), `PositionCard`, `PositionDetail`,
`PositionChart`, `PositionNoteRow`, `PositionBar`, die Worte in `PositionWords`, die Karten der Meldungen in
`PositionVoice` und alles, was ein Knopf tut, in `PositionDeeds`. `TradingActions.position(context, key)` öffnet das Fenster
bei einer Position.

## Verkaufen

„Verkaufen“ füllt nur das Orderfenster aus, und zwar in dem Konto, in dem die Position liegt. Stecken alle Stücke schon in
einer wartenden Verkaufsorder, heißt der Knopf „Order ansehen“ und öffnet die Orderliste. Echte Orders bleiben gesperrt wie
überall (`TradingGate`).

## Tests

`PositionRulesTest`, `PositionMarksTest`, `PositionWatchTest`, `RelatedPositionsTest`, `WatchedPositionTest`, `PositionNoticesTest` (Kern),
`PositionAlarmsTest` (Vorschläge für Stopp und Ziel), `PositionsViewTest` und `PositionNoticesInProgramTest` (Bedienung im
ganzen Programm mit Demo-Daten).
