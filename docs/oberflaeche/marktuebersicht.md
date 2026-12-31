# Marktübersicht

Das Fenster `INDICES` zeigt, wie die Börsen der Welt stehen und welche Aktien einen Index heute ziehen oder bremsen. Öffnen
genügt: Die Listen kommen mit dem Programm und erneuern sich selbst, die gespeicherten Tage geben jeder Zeile sofort einen
Kurs, der laufende folgt. Screener, Branchen, Marktkarte und Ereigniskalender sind weitere Reiter desselben Fensters und
haben eigene Seiten.

![Marktübersicht](../screenshots/marktuebersicht-metal.png)

Das Bild stammt aus dem Demo-Modus mit erfundenen Indizes, Unternehmen und Kursen.

## Was man sieht

- **Indizes** unter Überschriften: „Nach Region“ nach Ländern, „Nach Branche“ nach Branchen. Je Überschrift stehen die
  bekanntesten sofort da, die übrigen hinter „9 weitere“. Ein Klick auf einen Spaltentitel macht daraus eine einzige Liste
  in dieser Reihenfolge, der dritte bringt die Überschriften zurück.
- **Der gewählte Index:** wie viele seiner Aktien steigen und fallen, sein Chart und die Aktien selbst, die größten Gewinner
  des Tages oben. Ein Klick auf „Heute“ stellt die Verlierer nach oben, noch einer wieder die Gewinner.
- **Unternehmen:** alle Aktien aller Indizes, die bekanntesten oben.
- **Suche** nach Index, Land, Branche oder Unternehmen. Findet sie keinen Index, aber Unternehmen, führt „Zeigen“ dorthin.
- **Filter** nach Region, Land und Branche: ab 760 Punkten Breite in der Zeile, sonst hinter dem Trichter. Wer ihn
  ausschaltet, schaltet auch die Auswahl aus. Was man nicht sieht, blendet nichts aus.
- **Der Stern** macht aus den Aktien des Index eine Watchlist, die sich später abgleichen lässt.

In einem schmalen Fenster stehen die Aktien unter den Indizes statt daneben, und die unwichtigen Spalten verschwinden zuerst.
Name und Veränderung bleiben immer. Bevor ein Name abgeschnitten würde, macht auch der Kurs Platz und steht dann im Tooltip
der Veränderung. Weitere Spalten holt ein Rechtsklick auf die Spaltentitel.

„Heute“ meint den letzten Handelstag ([Börsentage](../domain/boersentage.md)). Steht rechts neben einer Überschrift
„gestern“, gibt es dort heute noch keine Kurse.

## Verknüpfung

Ein Klick markiert nur. Ein Doppelklick oder Enter gibt den Index oder die Aktie an die verknüpften Fenster weiter. Ein Index
ist dabei zweierlei: ein Wertpapier für Charts und eine Gruppe von Aktien für Listen. Region, Land und Branche gelten in
beide Richtungen ([Zweite Stufe: Ort und Branche](../architecture/workspace-and-commands.md#verknüpfung-der-fenster)), die Suche
gehört dem Fenster allein. Es merkt sich Ansicht, Auswahl, Zeitraum, Spalten und Breiten.

## Namen und Erklärungen

comdirect nennt die Indizes „S&P 500 INDEX,RTH“ oder „DAXsubsector Real Estate Performa..“. Wie sie wirklich heißen, wo sie
stehen und was sie sind, sagt `index-guide.tsv` im Kern, eine Zeile je Index: ISIN, Überschrift, ob er sofort zu sehen ist,
Branche, Name, Erklärung in ein oder zwei Sätzen. Die Reihenfolge der Zeilen ist die im Fenster.

- Der Name gilt im ganzen Programm (`RankedInstrumentSearch.commonName`): in der Suche, im Chart, in der Watchlist.
- Die Überschrift sagt auch, wo ein Index zu Hause ist. comdirect ordnet die Indizes einzelner Branchen keinem Land zu.
- Ein Index ohne Zeile verschwindet nicht. Er steht unter seiner Region und heißt, wie comdirect ihn nennt, ohne die
  Zusätze. `MarketMapRealDataTest` meldet, wenn einem der mitgelieferten die Zeile fehlt.
- Namen von Aktien in Großbuchstaben der Börse („MUSTER PHARMA. DL-,001“) schreibt `PlainName` lesbar um.

## Aufbau im Code

| Baustein | Aufgabe |
|---|---|
| `MarketMap` (core) | Indizes, Unternehmen, Länder und Branchen aus den gesammelten Listen, mit einem gemeinsamen Filter. |
| `IndexGuide`, `IndexBoard` (core) | Namen und Erklärungen, Überschriften und Reihenfolge. |
| `DayPrice` (analysis) | Ein Kurs mit seinem Handelstag, aus dem laufenden Kurs oder aus den gespeicherten Tagen. |
| `IndexDesk` | Was Fenster und Berater über Indizes wissen: Listen, Namen, Tageskurse. Alle Indizes sind eine Gruppe in `StockMarkets`, die Aktien jedes Index eine weitere. |
| `LivePrices` | Laufende Kurse über `TodayQuotes`, nur für Zeilen, die zu sehen sind. |
| `IndexesView`, `IndexTable`, `ShareTable`, `IndexDetail`, `Breadth` | Das Fenster. |
| `IndexesPanel` | Titel, Menü, was die Berater lesen und zeigen. |

Woher die Listen kommen und wann sie sich erneuern, steht unter
[Comdirect Informer](../architecture/workspace-and-commands.md); Tageskurse sammelt allein der
[`HistoryKeeper`](../architecture/tageskurse.md).

## Noch nicht mit einer echten Anmeldung geprüft

- ob für jeden der 128 Indizes ein laufender Kurs kommt; die übrigen zeigen einen Strich und sagen im Tooltip, warum
- wie lange der erste Durchgang für die Tageskurse aller Indizes dauert
- ob jede Aktie an ihrem Heimatmarkt gefunden wird
- ob sich das offene Fenster nach der Anmeldung von selbst füllt
- ob der Stern die Watchlist eines großen Index vollständig anlegt
