# Stimmt das? Der Prüflauf für die Rechenwege

Ein Test im Build stellt dem Programm 78 Fragen, deren Antwort schon bekannt ist: 13 zu Kosten, 29 zu Optionsscheinen und
Zertifikaten, 12 zum Depot und 24 zu Indikatoren. Jede Antwort muss bis zur letzten angegebenen Stelle stimmen.

| Datei | Inhalt |
|---|---|
| `tools/known-results/recalculate.py` | rechnet die Antworten aus, ohne das Programm zu kennen |
| `ai-trader-analysis/src/test/resources/known-results/cases.csv` | Frage, Angaben und Antwort, eine Zeile je Fall |
| `ai-trader-analysis/src/test/resources/known-results/prices.csv` | 520 erfundene Handelstage einer Aktie und eines Index |
| `KnownResultsTest` mit `CostAnswers`, `ProductAnswers`, `DepotAnswers`, `IndicatorAnswers` | fragt das Programm und vergleicht |

```
bash gradlew :ai-trader-analysis:test --tests '*KnownResultsTest'
```

## Woher die Antworten kommen

Das Skript übernimmt nichts aus dem Programm. Es braucht nur Python ohne Zusatzpakete und geht, wo es zwei Wege gibt, den
anderen:

- **Kosten:** Stückzahl und Gewinnschwelle werden der Reihe nach durchprobiert, gerechnet wird mit Brüchen statt mit
  gerundeten Zahlen.
- **Derivate:** Statt der fertigen Formel wird über alle Kurse aufsummiert, die der Basiswert am letzten Tag haben kann. Bei
  Barrieren zählen die Wege nicht mit, die sie berührt haben.
- **Depot:** Jedes Stück wird einzeln gekauft und verkauft, mit seinen eigenen Kosten und seinem eigenen Wechselkurs.
- **Indikatoren:** nach der Beschreibung ihrer Erfinder, direkt aus den Kerzen.

Zusätzlich prüft sich das Skript an gedruckten Ergebnissen: Optionen bei Hull, Barriereoptionen bei Haug, der
Relative-Stärke-Index bei StockCharts. Verfehlt es eines davon, bricht es ab und schreibt nichts.

Alle Wertpapiere, Kurse und Beträge sind erfunden, abgesehen von den Beispielen der Lehrbücher.

## Einen Fall ergänzen

1. Im Skript eine Zeile mit `case(…)` ergänzen, oder mit einer der kurzen Hilfen (`fee`, `size`, `product`, `indicator`). Die
   Zahl hinter jedem Ergebnis sagt, auf wie viele Stellen es ankommt.
2. `python3 tools/known-results/recalculate.py` ausführen. Es schreibt beide Dateien neu, das dauert zwei Sekunden.
3. Für eine neue Art von Rechnung in der passenden `…Answers`-Klasse eintragen, wie das Programm danach gefragt wird.

**Wenn ein Fall nicht stimmt**, entscheidet die Definition, nie die Antwort des Programms. Eine Zahl in `cases.csv` wird nicht
von Hand geändert. Entweder ist das Programm falsch, oder das Skript rechnet etwas anderes als gemeint, und dann wird es dort
berichtigt.

## Was dabei schon gefunden wurde

- **RSI, ATR, ADX und Supertrend** begannen mit der ersten Kerze allein statt mit dem Durchschnitt der ersten Kerzen, wie
  Wilder es beschreibt und TradingView und StockCharts es zeigen. Nach etwa 100 Kerzen ist das vergessen, bei jungen Aktien und
  auf Monatskerzen nicht: Das Lehrbuchbeispiel hat 70,53, das Programm zeigte 71,86, und ein ADX von 64 stand als 55 da. Jetzt
  rechnet `IndicatorMath` diese Mittelwerte selbst. Eine Aktie ohne jede Bewegung hat einen RSI von 50, vorher 0.
- **Express-Zertifikate** wurden zu niedrig bewertet, weil zwischen 60 Kursen gerade Linien gezogen wurden: meist um 0,05 %
  bei jährlicher und 0,4 % bei monatlicher Beobachtung, bei langer Laufzeit und stark gefallenem Basiswert um bis zu 7 %.
  `ExpressPricing` hält die Werte jetzt auf einem Raster, das an der Rückzahlungsschwelle endet, und berücksichtigt die Krümmung
  dazwischen. Der Fehler liegt unter zwei Cent auf 1.000 Euro, und es geht viermal so schnell.

## Was der Prüflauf nicht sagt

Er prüft das Rechnen, nicht die Angaben. Ob ein Tarif, ein Basispreis oder ein Wechselkurs stimmt, den die Bank oder ein
Anbieter liefert, sieht man nur mit echter Verbindung.
