# Auswertung

Das Fenster blickt zurück und rechnet in Euro: Was hätte eine Strategie an diesem Wert gebracht, und was hätte ein anderer
Stopp, ein anderes Ziel oder eine andere Haltedauer daran geändert? Beim Öffnen steht das Ergebnis sofort da. Kette, Kürzel
und Suche im Titel sind dieselben wie bei jedem Fenster eines Wertpapiers.

„Strategien“ beantwortet die Frage davor: welche der vielen Regeln an diesem Wert überhaupt etwas taugt. Dort führt „Stopp
und Ziel ausprobieren“ her, mit derselben Strategie und demselben Zeitraum
([strategien-und-handelsplan.md](strategien-und-handelsplan.md)).

## Was man sieht

| Teil | Inhalt |
|---|---|
| Zeile oben | Strategie, wie weit zurück (1, 3, 5, 10 Jahre), Aktie oder „Typischer Optionsschein“, rechts „Handelsplan“ |
| drei Zahlen | Ergebnis, „Einfach halten“ und die Käufe mit Gewinn |
| Urteil | ein Satz wie in „Strategien“, daneben, was ein Gewinn im Schnitt brachte und ein Verlust kostete |
| Verlauf des Geldes | die Strategie und das Halten als zwei Linien; die Maus zeigt beide Beträge an jedem Tag |
| Anders verkaufen | je eine Zeile für Stopp, Ziel, Haltedauer und das eigene Verkaufssignal. Unter jedem Wert steht, was dann herausgekommen wäre, daneben ein Feld für einen eigenen. Ein Klick rechnet alles damit neu, „Zurücksetzen“ führt zurück zur Strategie, wie sie ist. |
| zum Aufklappen | jeder Kauf mit Grund und Betrag; Ergebnis je Kalenderjahr, längste Serie von Verlusten, größter Rückschlag, Gebühren |

Alles wird gespeichert und gilt beim nächsten Wert weiter (`WindowMemory`, Schlüssel `evaluation.*`). Ohne eigene Wahl beginnt
das Fenster mit der Strategie, die in „Strategien“ gewählt ist, sonst mit der besten, die sich an diesem Wert bewährt hat.

„Handelsplan“ übernimmt Strategie, Stopp, Ziel und Haltedauer. Ist ein Schein gewählt, wird die Aktie dahinter ausgewertet, und
der Plan kauft den gewählten Schein.

## Wie gerechnet wird

- Ein Signal zum Tagesschluss kauft zur Eröffnung des nächsten Tages. Stopp und Ziel warten an der Börse und beenden den Kauf
  im Lauf eines Tages. Erreicht ein Tag beide, zählt der Stopp, denn niemand weiß, was zuerst kam. Öffnet der Kurs unter dem
  Stopp, gilt die Eröffnung. Alles andere wird am Tagesschluss entschieden und zur nächsten Eröffnung verkauft.
- Was zuerst kommt, verkauft. „Eigenes Signal“ aus heißt: Die Strategie kauft nur noch, verkauft wird nach den Zahlen darunter.
- **Aktie:** Das ganze Geld geht in den nächsten Kauf. Gebühr und Spanne sind die üblichen des Handelsplatzes bei dem Einsatz
  aus „Mein Handel“ (`TypicalCosts`).
- **Typischer Optionsschein:** `TypicalWarrant`, Basispreis am Kurs, Laufzeit passend zur Haltedauer, 1,5 % Spanne, dazu die
  Gebühr eines Emittenten ohne Vereinbarung. Jeder Kauf bekommt denselben Einsatz, sonst wäre nach einem wertlosen Schein alles
  vorbei. Spätestens einen Monat vor dem Ende der Laufzeit wird verkauft. Stopp und Ziel bleiben Kurse der Aktie.
- „Einfach halten“ ist immer die Aktie, gekauft am ersten Tag, mit denselben Kosten.

**Ob eine Strategie etwas taugt, entscheidet die Aktie**, auch wenn mit Scheinen gerechnet wird (`TryOut.share`). Mit Hebel sieht in
guten Jahren jede Regel gut aus.

### Vorsicht vor dem schönsten Wert

Wer sechs Stopps vergleicht, findet immer einen besten, und sei es durch Zufall. Deshalb stehen alle Werte nebeneinander: Nur wenn
auch die Nachbarn gut sind, ist ein Wert mehr als Glück. Das steht hinter dem Zeichen neben „Anders verkaufen“, und das Urteil
verlangt wie in „Strategien“ zwei gute Hälften und mindestens zehn abgeschlossene Käufe.

## Was die Zahlen nicht wissen

- Die Kurse der Scheine sind Modellpreise. Echte Emittenten weiten ihre Spanne in hektischen Stunden.
- Dividenden fehlen auf beiden Seiten.
- Jeder Kauf wird zum Eröffnungskurs ausgeführt, ohne Aufschlag bei dünnem Handel.

## Wer was rechnet

| Klasse | Aufgabe |
|---|---|
| `SellRules` (core, `domain.trading.strategy`) | Stopp, Ziel, Haltedauer, eigenes Signal, und was zum Ausprobieren angeboten wird |
| `StrategyReviewer`, `PastMarket`, `PastPurchases` (analysis) | rechnen die Käufe eines Zeitraums, mit der Aktie oder mit Scheinen; auch „Strategien“ rechnet damit |
| `TryOut` | das Ergebnis: Käufe, Verlauf des Geldes, alle Varianten |
| `TryOutFigures` | dasselbe in Euro; die Beträge der einzelnen Käufe ergeben zusammen das Ergebnis |
| `PastOfSecurity.tryOut` | der Weg dorthin, auch ohne Fenster und ohne Verbindung |
| `TryOutPage`, `MoneyChart`, `SellRuleGrid`, `TryOutPurchases`, `TryOutDetails` (desktop, `trading`) | die Teile des Fensters |

Aus anderen Fenstern: `TradingActions.tryOut(context, workspace, instrument, listing, new TryOutRequest(strategy, rules, warrant, years))`.
Was darin `null` ist, bleibt, wie es zuletzt war.

## Buchungen und genaue Rücktests

Der Eintrag im Menü des Fensters öffnet, was hier früher als Erstes stand (`RecordsView`): alle Buchungen aus der Umsatzdatei
von comdirect mit Geschäftstag, Buchungstag und Steuer, den Rücktest mit jeder Einstellung, getrenntem Zeitraum zum Prüfen und
eigener Stückzahlregel, und das Vergleichsdepot. Der Rechenkern steht in [p5-historie.md](packages/p5-historie.md). Eingelesen
wird die Datei im [Handelstagebuch](../domain/handelstagebuch.md) oder dort, für alle Fenster zugleich.

## Tests

`TryOutTest` und `StrategyReviewerTest` (analysis), `TryOutFiguresTest` (core), `EvaluationInProgramTest` (Bedienung im ganzen
Programm mit Demo-Daten), `StrategyWordsTest` (Sätze).
