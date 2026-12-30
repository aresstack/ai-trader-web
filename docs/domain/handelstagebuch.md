# Handelstagebuch

Das Fenster „Handelstagebuch“ beantwortet: Was habe ich verdient, welche Gewohnheit kostet am meisten, und warum habe ich das damals gekauft?

## Woher die Einträge kommen

Niemand muss etwas eintragen. Ein Eintrag ist ein Geschäft vom ersten Kauf bis zum letzten Stück; Nachkäufe und Teilverkäufe gehören dazu.

| Quelle | Klasse |
| --- | --- |
| Übungskonten, auch neu begonnene | `JournalSources.practice` |
| Orderbuch des echten Depots, solange verbunden | `JournalSources.bank` |
| Umsatzdateien von comdirect (Plus oben rechts im Fenster) | `JournalSources.imported` |

- Eine Umsatzdatei wird einmal eingelesen, hier oder unter „Buchungen und genaue Rücktests“ im Menü der [Auswertung](../trading-system/auswertung.md). Beide lesen `TradeHistory`; offene Fenster und die Spalte „davon Währung“ im Depot erfahren es sofort (`onChange`).
- Was die Bank einmal gemeldet hat, bleibt im Tagebuch, auch wenn ihr Orderbuch es vergisst.
- Steht derselbe Kauf in der Datei und im Orderbuch, zählt er einmal (`RealBooks`).
- Übung und echtes Geld haben getrennte Seiten und werden nie zusammengezählt.
- Ein Verkauf ohne bekannten Kauf wird nicht gezählt, das Fenster sagt es.
- Beträge in anderer Währung zählen zum Kurs ihres Tages; ohne Kurs bleibt das Ergebnis unbekannt.

## Was der Nutzer dazu schreibt

„Warum hast du gekauft?“ und „Was hast du daraus gelernt?“, getippt oder über das Mikrofon der Berater. Beides ist freiwillig und wird von selbst behalten. Aus dem ersten Satz liest `JournalReason` den Grund, er lässt sich ändern. Der Stopp kommt aus der Order; der zuerst geplante gilt, auch wenn er später verschoben wurde.

## Wie gerechnet wird

- Ergebnis immer nach Gebühren (`JournalTrade`). Der Verkauf nimmt die ältesten Stücke zuerst.
- Je Euro Risiko: Ergebnis geteilt durch den Verlust, den der Stopp gekostet hätte. Nur Geschäfte mit Stopp zählen.
- Verglichen wird nach Grund, Papierart, Haltedauer, Wertpapier oder Tageszeit (`JournalReview.Aspect`). Die Haltedauer zählt
  Kalendertage: am selben Tag, bis eine Woche, bis einen Monat, länger. Sie zeigt, welcher [Handelsstil](handelsstile.md) einem liegt.
- Unter 20 abgeschlossenen Geschäften steht dabei, dass es Zufall sein kann. Gruppen mit weniger als fünf Fällen sind blass.
- Bis zu drei Beobachtungen kommen aus festen Regeln (`JournalHabits`), die teuerste zuerst, jede mit einer Lektion der Trading-Schule. Kein Modell ist beteiligt. Dieselben Geschäfte können in mehreren Beobachtungen vorkommen, ihre Beträge darf man nicht addieren.

## Für andere Fenster

- `JournalDesk` (Dienst): `latest(instrument)` nennt den letzten Eintrag eines Werts, `show(id)` öffnet ihn.
- Die Meldung nach einem Kauf oder Verkauf im Übungskonto bietet „Warum?“ und „Was gelernt?“ an.
- Rechtsklick auf einen Wert: „Im Handelstagebuch zeigen“.
- Berater: `journal_read` liest, `journal_note` schreibt einen Satz, nur wenn der Nutzer das möchte.

## Ablage

`research/journal/journal.json` in den Programmdaten, nur auf diesem Rechner. Der Inhalt erscheint nie im Protokoll. Wer einen Berater nach dem Tagebuch fragt, gibt ihm die Einträge zu lesen.

In der Demo stehen erfundene Geschäfte (`DemoJournal`).

## Noch nicht mit einem echten Zugang geprüft

Wie lange das Orderbuch der Bank ausgeführte Orders zeigt, und die Gebühren je Ausführung.
