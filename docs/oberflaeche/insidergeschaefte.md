# Insidergeschäfte: was die Leute aus der Firma mit ihren Aktien machen

Das Fenster „Insidergeschäfte“ (`PanelKind.INSIDER_TRADES`) sagt oben in einem Satz, wer in einem Zeitraum gekauft und
verkauft hat. Darunter steht eine Zeile je Geschäft. Ein Klick darauf erklärt es in einfachen Worten: was es bedeutet, zu
welchem Preis, wann gemeldet, wie viele Aktien die Person danach noch hat, was sie sonst gehandelt hat und wo die Meldung im
Original steht. Woher die Meldungen kommen, steht in
[Nachrichten und Insidergeschäfte](../research/nachrichten-insider.md).

## Aus Meldezeilen wird ein Geschäft

Die US-Börsenaufsicht liefert Zeilen und keine Geschäfte. `application.insider` macht daraus, was ein Mensch meint:

| Regel | Wo |
| --- | --- |
| Die Teile eines Auftrags (gleiche Meldung, gleicher Tag, gleiche Art) sind ein Geschäft mit Durchschnittskurs. Fehlt bei einem Teil der Preis, gibt es keine Summe. | `InsiderDeal` |
| Optionen, die gegen Aktien getauscht werden, stehen in der Meldung zweimal und hier einmal. | `InsiderDeal` |
| Eine Ankündigung (Form 144) zählt nur, solange von derselben Person kein Verkauf bekannt ist, höchstens 90 Tage. Sie hat keinen Kurs, denn den kennt noch niemand. | `InsiderDeals` |
| Der Satz zählt Menschen und keine Zeilen. | `InsiderTally` |
| „Seitdem“ misst ab dem Schlusskurs des Tages und nicht ab dem gemeldeten Preis: Dazwischen kann ein Aktiensplit liegen. | `InsiderRow` |
| Kürzel und englische Funktionen werden deutsch („Steuern bezahlt“, „Finanzvorstand“). Was niemand kennt, bleibt, wie es geliefert wurde. | `InsiderWords` |

Der Satz gilt überall gleich: für dieses Fenster, für die Karte im „Aktienüberblick“ und für die Berater. Nirgends steht, ob
eine Aktie kaufenswert ist.

## Bedienung

- Vorgabe sind 90 Tage, Käufe und Verkäufe, die neuesten zuerst. Zeitraum, Auswahl und Reihenfolge bleiben gespeichert und
  gelten für alle Aktien.
- Was die Auswahl weglässt, nennt eine Zeile unter der Liste, etwa „3 weitere Meldungen: Aktien erhalten, Steuern bezahlt“.
  Ist in einem Zeitraum nichts passiert, führt ein Klick zum nächsten, in dem etwas steht.
- Plus und Minus statt Grün und Rot: Die beiden Farben gehören dem Kurs. Ein offener Kreis ist ein angekündigter Verkauf.
- Sortieren und Aufklappen gehen wie bei den Analysten im Fenster [Unternehmen](unternehmen.md). Unter 600 Pixeln Breite steht
  jedes Geschäft in zwei Zeilen; am Ende der zweiten steht der Wert, nach dem sortiert ist.
- Ältere Meldungen lädt das Fenster von selbst, bis der Zeitraum gefüllt ist (`InsiderTrades.loadBackTo`). Die Quelle gibt
  höchstens 40 auf einmal und nur die des letzten Jahres heraus.
- Ein Rechtsklick bietet dasselbe wie überall, dazu „Alarm bei Insiderkauf“.
- Gibt es nichts zu zeigen, steht der Grund da und was hilft: das US-Kürzel eintragen, bei deutschen Firmen die Liste der BaFin
  öffnen, die Quelle noch einmal fragen.

## Code

`InsiderWindow` in `demo.ui.fx.research.company` hält das Fenster, `InsiderWork` rechnet im Hintergrund und liest die
gespeicherten Meldungen nur neu, wenn sich etwas geändert haben kann. `InsiderLine` ist eine Zeile, `InsiderDetails` das
Aufgeklappte, `InsiderSettings` merkt sich die Ansicht (`~/.aitrader/research/briefing/insiders.json`). Wer Insidergeschäfte
woanders zeigt, nimmt `InsiderDeals.of(…)` und `InsiderWords`, damit überall dasselbe steht.
