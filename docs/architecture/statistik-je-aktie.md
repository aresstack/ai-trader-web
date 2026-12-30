# Schwankung, Beta und Branchenverlauf je Aktie

Diese drei Zahlen brauchen mehrere Fenster, und sie sollen überall gleich sein. Deshalb rechnet sie ein Dienst:

```java
SecurityStatistics statistics = context.research().findOr(SecurityStatistics.class, SecurityStatistics.none());
statistics.volatility(isin)                    // Schwankung: zuletzt und in den letzten zwölf Monaten
statistics.volatility(isin).flatMap(v -> v.compare(0.42, 90))   // Schein mit 42 % und 90 Tagen Laufzeit: günstig, üblich, teuer
statistics.volatilityCourse(isin, markt)       // die Schwankung über 20 Tage für jeden Tag der letzten zwölf Monate
statistics.beta(isin)                          // wie stark die Aktie dem Hauptindex ihres Marktes folgt
statistics.industry(isin)                      // die anderen Unternehmen der Branche neben der Aktie, ein Jahr
```

Der Dienst liest nur Tageskurse, die schon gespeichert sind ([Tageskurse ganzer Märkte](tageskurse.md)), und fragt für
Aktien nie beim Broker nach. Eine Liste darf also alle Zeilen fragen. Wer eine einzelne Aktie ansieht, die in keinem Index
und keiner Watchlist steht, liest vorher ihre Tage: `DailyHistory.series(isin, name, markt, HistoryKeeper.FIRST_SESSIONS)`.
Die Aufrufe lesen von der Platte und gehören in einen Hintergrund-Thread. Eine leere Antwort heißt: zu wenige Tage.

## Wie gerechnet wird

Grundlage sind abgeschlossene Handelstage. Aktiensplits, bekannte Dividenden und einzelne Fehlkurse sind herausgerechnet
(`PriceHistory`).

**Schwankung** ist die Standardabweichung der täglichen Kursänderungen (logarithmisch), auf ein Jahr mit 252 Handelstagen
hochgerechnet. Sie wird über 20, 60, 120 und 250 Handelstage gemessen, und zwar für jeden Tag der letzten zwölf Monate. Daraus
folgt, was üblich war (die Mitte) und wo das ruhigste und das unruhigste Zehntel beginnt.

**Teuer oder günstig:** Die Schwankung, mit der ein Schein bezahlt wird, wird mit Zeiträumen verglichen, die etwa so lang sind
wie seine Restlaufzeit.

| Urteil | Bedingung |
|---|---|
| günstig | mehr als 5 % unter der üblichen Schwankung |
| teuer | mehr als ein Viertel über der üblichen und zugleich über dem unruhigsten Zehntel |
| üblich | alles dazwischen |

Ein kleiner Aufschlag gegenüber der üblichen Schwankung ist normal, weil der Verkäufer das Risiko trägt. Unter 120 bekannten
Zeiträumen gibt es kein Urteil.

**Beta** misst die letzten 250 gemeinsamen Handelstage mit dem Hauptindex: S&P 500, DAX oder EURO STOXX 50. Ein einzelner Tag der
Aktie zählt mit höchstens 10 %. Das Ergebnis wird um ein Drittel zur 1 gezogen und liegt zwischen 0 und 3. Mit weniger als 60
gemeinsamen Tagen gibt es kein Beta. Das sind die Regeln des Rücksetzer-Radars, `SameBetaTest` hält beide gleich.

**Branche** ist das Mittel der anderen Unternehmen derselben Branche am selben Markt, jedes zählt gleich, ein Tagessprung mit
höchstens 20 %. Sind es weniger als drei, wird der ganze Sektor genommen. Der Verlauf endet an dem Tag, den mindestens die Hälfte
der Unternehmen schon hat, denn die Tageskurse eines Marktes kommen nacheinander.

Die drei Indizes liest der Dienst selbst, höchstens alle 15 Minuten und nur, wenn ihre Tage fehlen. Sie liegen im selben Ordner
wie die der Weltkugel (`Subject.INDEXES`).

## Für die Berater

`statistics_security` nennt alles in Worten und beurteilt auf Wunsch die erwartete Schwankung eines Scheins.

## Noch nicht mit einer echten Anmeldung geprüft

- ob comdirect für die drei Indizes genug Tageskurse liefert
