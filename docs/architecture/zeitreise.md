# Zeitreise: üben an alten Kursen

Stand: 2026-12-30. Der Nutzer spielt in wenigen Minuten einen Kursverlauf aus der Vergangenheit nach, ohne zu wissen,
welche Aktie es war und wie es ausging. Er entscheidet, lässt die Tage laufen und sieht am Ende Name, Datum und Ergebnis.
Zu finden im Fenster **Trading-Schule** unter *Lernen › Zeitreise*; Lektionen und Berater öffnen dieselben Übungen.

## Die Übungen

| Kennung | Titel | Was der Nutzer tut | Tage |
|---|---|---|---|
| `fallendes-messer` | Fallendes Messer oder Erholung? | kaufen, warten oder überspringen | 40 |
| `stopp-setzen` | Wo gehört der Stopp hin? | den Stopp ziehen, dann läuft es von allein | 40 |
| `trend-oder-seitwaerts` | Trend oder Seitwärts? | benennen, danach sehen, wie es weiterging | 25 |
| `muster-erkennen` | Muster erkennen | die Formation benennen | 25 |
| `ausbruch` | Ausbruch echt oder falsch? | kaufen, warten oder überspringen | 40 |
| `verkaufen-lernen` | Gewinne laufen lassen | eine Aktie im Gewinn halten oder verkaufen | 40 |
| `schein-waehlen` | Welcher Optionsschein passt? | einen von drei Scheinen nehmen | 10, 20 oder 40 |

Zehn Fälle sind eine Runde. Eine Lektion ruft weniger auf: Schritt `{"replay": "stopp-setzen", "cases": 3}`.

Tasten: K kaufen, V verkaufen, Ü überspringen, Leertaste ein Tag, L laufen lassen, E bis etwas passiert, 1 bis 9 eine
Antwort, A bis C einen Schein, Eingabetaste weiter. „Weiter“ geht auch, während das Bild noch läuft: Der erste Druck zeigt
das Ende, der zweite den nächsten Fall.

## Aufbau

| Teil | Ort | Aufgabe |
|---|---|---|
| Fall | `domain.replay` | Verlauf, Kennzahlen, Ablauf eines Falls (`ReplaySession`), Ergebnis, Sätze des Beraters, Bilanz |
| Übungstisch | `application.replay` | Fälle finden (`CaseFinder`) und mischen (`RoundMaker`), Runden und Ergebnisse (`ReplayDesk`), Werkzeuge der Berater |
| Muster | `analysis.replay` | Fälle aus der Mustererkennung (`PatternCases`) |
| Fenster | `demo.ui.fx.research.school.replay` | `ReplayView` mit Bild, Spalte, Start- und Auswertungsseite; Anschluss in `ReplayFeature` |
| Firmen | `resources/school/replay/verlaeufe.json` | 48 erfundene Firmen mit ihren Meldungen |

`Playback` ist der Taktgeber (ein Schritt, laufen, bis zum nächsten Ereignis) und kennt weder Tage noch Aktien. Wer
anderes Vergangenes abspielt, zum Beispiel einen Handelstag, kann ihn verwenden.

## Wenig Platz

Neben dem Bild steht die Spalte mit Frage, Beträgen und Knöpfen; in schmalen Fenstern rückt sie darunter (`ReplaySide.setFlat`).
`ReplayViewTest` spielt die Übungen in fünf Größen durch, hinunter bis zu 415 × 365 Pixeln: So viel bleibt auf einem Bildschirm
mit 1366 × 768, wenn die Schule neben anderen Fenstern steht. Er wird rot, sobald ein Text abgeschnitten ist oder über seinen
Platz hinausragt, und rechnet dafür mit 40.000 € je Fall, damit auch fünfstellige Beträge passen.

- In der Auflösung kommt zuerst, warum es so ausging, dann die Zahlen zum Vergleich. Für das Wichtigste soll niemand scrollen.
- Nach zehn Fällen steht „Weiter“ oben neben dem Ergebnis, nicht unter der Liste.

## Kein Blick in die Zukunft

- Fenster und Berater bekommen nur `ReplaySnapshot`. Darin stehen, solange der Fall läuft, weder Name noch Datum noch ein
  späterer Kurs. `ReplayCase`, der alles weiß, verlässt `ReplaySession` nicht.
- Jede Kennzahl in `CourseFigures` liest nur ihren Tag und die davor; `CourseFiguresTest` prüft das für jede einzeln. Ob ein
  Tag für eine Übung taugt, entscheidet sich ebenfalls nur daran, was man an ihm sehen konnte.
- Kurse sind umgerechnet: Der Schluss am Stichtag ist 100, Umsatz steht in Prozent des Üblichen. Die Achse zählt Tage.
- Indikatoren rechnet das Bild aus den gezeigten Kerzen.

## Ausgewogen

Eine Runde wird aus allen gefundenen Fällen gezogen, und zwar so, dass gute und schlechte Ausgänge so häufig vorkommen wie
in diesem Vorrat. Wie häufig das ist, sagt die Auswertung („Von 1.408 ähnlichen Fällen stand der Kurs 40 Tage später bei
58 % höher“). Die zehn Fälle stammen von zehn verschiedenen Firmen; was man in letzter Zeit gesehen hat, kommt nicht wieder.

## Was richtig ist

- Kaufen: Nach Gebühren blieb etwas übrig. Überspringen: Kaufen und Halten hätte nichts gebracht.
- Stopp: Er griff, und am Ende stand der Kurs nicht höher. Oder er griff nicht und lag nicht weiter als drei übliche
  Tagesschwankungen entfernt oder der Kauf brachte Gewinn.
- Verkaufen: Danach stand der Kurs am Ende nicht höher.
- Schein: Er hält die Faustregeln ein (siehe unten). Wie der Kurs danach lief, ändert daran nichts; hat ein anderer mehr
  gebracht, sagt die Auflösung das offen („Glück gehabt, B passte besser“).
- Zufall: das mittlere Ergebnis von jemandem, der eine Münze wirft und am ausgelosten Tag verkauft, am selben Fall gerechnet.

Gebühren: 4,90 € plus 0,25 %, mindestens 9,90 €, höchstens 59,90 € je Order (Annahme in `ReplayCosts`). Einsatz je Fall ist
der aus „Mein Handel“.

## Der übliche Schein neben der Aktie

`ReplayWarrant` rechnet denselben Handel mit gleichem Einsatz in einem üblichen Schein: Basispreis auf dem nächsten runden
Kurs unter dem Einstieg, dreimal so viel Restlaufzeit wie die Übung Tage hat, 2 % Spanne. Gerechnet nach Black und Scholes
mit der Schwankung der letzten 60 Tage plus ein Zehntel. Das ist ein Rechenwert, keinen dieser Scheine gab es.

- **Beim Entscheiden** steht er als Spalte „Schein“ neben Ziel, Stopp und üblichem Tag (`ReplayStakes`) und rechnet mit,
  während eine Linie gezogen wird. Ziel und Stopp gelten für den Fall, dass die Aktie in zehn Handelstagen dort steht
  (`Stake.warrantAt`); der Zeitwert bis dahin ist abgezogen.
- **Beim Halten** steht sein Stand neben dem der Aktie, **in der Auflösung** sein Ergebnis in Prozent und Euro.
- Wer laut „Mein Handel“ keine Hebelprodukte kauft, sieht nichts davon (`TraderProfile.derivatives()`).

## Den passenden Schein wählen

Die siebte Reihe zeigt einen steigenden Kurs, der nachgegeben und wieder gedreht hat, einen Plan („etwa vier Wochen“) und drei
Scheine wie in der Liste eines Herausgebers. Genau einer hält alle Faustregeln aus `domain.finder.ProductRules` ein, jeder
andere bricht vor allem eine, und zwar deutlich (`WarrantChoices`):

| Fehler | So gebaut |
|---|---|
| Restlaufzeit | reicht nur knapp über die geplante Zeit, höchstens anderthalbmal so lang |
| Basispreis | so weit weg, dass das Delta zwischen 0,13 und 0,25 liegt |
| Spanne | 6 bis 11 %, sonst derselbe Schein |
| Schwankung | 1,4 bis 1,7 mal so teuer gerechnet, sonst derselbe Schein; die Hälfte davon verliert sich bis zum Ende |

Kauf und Verkauf laufen über die Spanne und auf ganze Cent, dazu die Gebühren von oben. Über 1.323 Fälle aus den erfundenen
Verläufen schlägt der passende Schein den Schnitt der beiden anderen in drei von vier Fällen, in 58 % ist er der beste. Mehr
als die Hälfte des Einsatzes verliert er in 25 % der Fälle, der zu weit entfernte in 44 %, der zu kurze in 45 %. Deshalb
vergleicht die Bilanz beides: das mittlere Ergebnis und wie oft mehr als die Hälfte weg war.

Nach der Wahl laufen die drei Scheine Tag für Tag um die Wette (`ReplayRace`). Der Maßstab kennt nur die gezeigten Tage und
verrät deshalb nichts. Danach sind in der Tabelle (`ReplayOffers`) die Werte umrandet, an denen es lag.

## Die Bilanz

`ReplayBalance` zählt über alle Fälle: wie oft richtig, wie viel im Schnitt, daneben Zufall und „immer kaufen“.
`ReplayHabits` sucht in den letzten 100 Fällen nach dem, was auffällt, und nennt davon eine Stärke und eine Schwäche, jede in
einem Satz mit den Zahlen, auf denen sie steht. Ältere Fälle zählen dafür nicht mehr, sonst bekäme jemand, der dazugelernt
hat, monatelang seine alten Fehler zu hören.

| Es geht um | Gemessen wird | Dazu passt |
|---|---|---|
| Verkaufen | was der Kurs **nach** dem Verkauf tat, Tage bei Gewinnern und Verlierern, was vom Höchststand übrig blieb | `verkaufen-lernen` |
| Kaufen und Liegenlassen | Käufe im Minus, ausgelassene Aktien, die stiegen, gleich gekauft oder erst zugesehen | die Reihe mit den meisten dieser Fälle |
| Stopps | zu eng, zu weit, nach unten geschoben, danach weiter gefallen | `stopp-setzen` |
| Trends | gesehen, wo keiner war; übersehen; falsche Richtung | `trend-oder-seitwaerts` |
| Muster | gesehen, wo keines war; übersehen; welche sitzen und welche nicht | `muster-erkennen` |
| Scheine | welche Faustregel am häufigsten verletzt war | `schein-waehlen` |

- Nahe am Hoch verkauft zu haben ist nur dann ein Lob, wenn es danach nicht weiter nach oben ging. Wer beim ersten kleinen
  Gewinn verkauft, ist immer nahe am bisherigen Hoch.
- Stärke und Schwäche widersprechen sich nicht: Liegt die Schwäche beim Verkaufen oder bei den Stopps, wird dort nichts gelobt.
- Was eine Reihe trainiert, führt weiter: Unter der Schwäche stehen auf der Start- und der Auswertungsseite „Üben“ und
  „Lektion“. Welche Lektion zu welcher Übung gehört, steht in `ReplayExercise.lesson()`; `ReplayFilesTest` prüft, dass es sie
  gibt. Die Lektion zur laufenden Übung steht auch im Menü „…“. Berater bekommen beides mit `replay_state` gesagt.

Die Antworten bei Trends und Mustern und die Kennzahlen der Scheine erklären sich im Tooltip mit den Worten des Lexikons
(`Terms`).

## Woher die Kurse kommen

Aus dem Bestand der Tageskurse ([Tageskurse ganzer Märkte](tageskurse.md)). Wer die Übungen zum ersten Mal öffnet, dem
holt der Hintergrundabruf für S&P 500 und DAX die ganze verfügbare Geschichte. Reichen die Kurse noch nicht für eine
Runde, und immer im Demo-Modus, kommen erfundene Verläufe dazu. Sie stehen nicht als Zahlen im Programm, sondern werden aus
einer festen Zufallszahl erzeugt (`InventedCourses`) und sind deshalb auf jedem Rechner dieselben. Die Auflösung nennt eine
erfundene Firma auch so.

Meldungen von damals kommen bei echten Aktien aus dem Terminkalender, der etwa ein Jahr zurückreicht.

## Gespeichert

`~/.ai-trader/replay/results.json` (Ergebnisse, höchstens 3.000; bei einem Schein mit der Faustregel, die er brach, unter
`broken`, bei Trends und Mustern mit der gegebenen und der richtigen Antwort unter `given` und `answer`) und `view.json`
(Indikatoren). Ein Fall, der offen liegt, bleibt bis zum Ende des Programms liegen.

## Berater

`replay_start` öffnet eine Übung, `replay_state` liest den Fall, wie ihn der Nutzer sieht, und danach die Auflösung.
Entscheiden kann ein Berater nicht. Zeigen kann er Stichtag, Stopp, Ziel, Kauf, Verkauf, Basispreise und den gefragten
Abschnitt. Welcher Schein passt, steht erst in der Auflösung.

## Im Chart

Gezogene Linien melden ihren Kurs nicht erst beim Loslassen: `CandleChart.setOnPriceLineMoving`. So rechnen Spalte und
eingefärbte Flächen mit.

## Erweitern

Eine neue Reihe: Eintrag in `ReplayExercise`, ein `CaseFinder`, Skizze in `ReplayStart`. Danach zeigt
`RoundMakerTest`, ob sich zehn Fälle von zehn Firmen finden und jeder zu Ende gespielt werden kann.

    bash gradlew :ai-trader-core:test --tests 'com.aresstack.aitrader.*.replay.*'
    AITRADER_FX_TEST=1 bash gradlew :ai-trader-desktop:test --tests demo.ui.fx.research.school.replay.ReplayViewTest
