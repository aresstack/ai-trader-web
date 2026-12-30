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

Zehn Fälle sind eine Runde. Eine Lektion ruft weniger auf: Schritt `{"replay": "stopp-setzen", "cases": 3}`.

Tasten: K kaufen, V verkaufen, Ü überspringen, Leertaste ein Tag, L laufen lassen, E bis etwas passiert, 1 bis 9 eine
Antwort, Eingabetaste weiter.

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
- Zufall: das mittlere Ergebnis von jemandem, der eine Münze wirft und am ausgelosten Tag verkauft, am selben Fall gerechnet.

Gebühren: 4,90 € plus 0,25 %, mindestens 9,90 €, höchstens 59,90 € je Order (Annahme in `ReplayCosts`). Einsatz je Fall ist
der aus „Mein Handel“.

**Mit Optionsschein** (`ReplayWarrant`): derselbe Handel mit gleichem Einsatz in einem üblichen Schein, Basispreis auf dem
nächsten runden Kurs unter dem Einstieg, dreimal so viel Restlaufzeit wie die Übung Tage hat, 2 % Spanne. Gerechnet nach
Black und Scholes mit der Schwankung der letzten 60 Tage, einmal am Kauftag, einmal am Verkaufstag. Das ist ein Rechenwert,
keinen dieser Scheine gab es.

## Woher die Kurse kommen

Aus dem Bestand der Tageskurse ([Tageskurse ganzer Märkte](tageskurse.md)). Wer die Übungen zum ersten Mal öffnet, dem
holt der Hintergrundabruf für S&P 500 und DAX die ganze verfügbare Geschichte. Reichen die Kurse noch nicht für eine
Runde, und immer im Demo-Modus, kommen erfundene Verläufe dazu. Sie stehen nicht als Zahlen im Programm, sondern werden aus
einer festen Zufallszahl erzeugt (`InventedCourses`) und sind deshalb auf jedem Rechner dieselben. Die Auflösung nennt eine
erfundene Firma auch so.

Meldungen von damals kommen bei echten Aktien aus dem Terminkalender, der etwa ein Jahr zurückreicht.

## Gespeichert

`~/.ai-trader/replay/results.json` (Ergebnisse, höchstens 3.000) und `view.json` (Indikatoren). Ein Fall, der offen liegt,
bleibt bis zum Ende des Programms liegen.

## Berater

`replay_start` öffnet eine Übung, `replay_state` liest den Fall, wie ihn der Nutzer sieht, und danach die Auflösung.
Entscheiden kann ein Berater nicht. Zeigen kann er Stichtag, Stopp, Ziel, Kauf, Verkauf und den gefragten Abschnitt.

## Erweitern

Eine neue Reihe: Eintrag in `ReplayExercise`, ein `CaseFinder`, Skizze in `ReplayStart`. Danach zeigt
`RoundMakerTest`, ob sich zehn Fälle von zehn Firmen finden und jeder zu Ende gespielt werden kann.

    bash gradlew :ai-trader-core:test --tests 'com.aresstack.aitrader.*.replay.*'
    AITRADER_FX_TEST=1 bash gradlew :ai-trader-desktop:test --tests demo.ui.fx.research.school.replay.ReplayViewTest
