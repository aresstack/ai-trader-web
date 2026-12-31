# Marktübersicht

Das Fenster `INDICES` zeigt, wie die Börsen der Welt stehen und welche Aktien einen Index heute ziehen oder bremsen. Öffnen
genügt: Die Listen kommen mit dem Programm und erneuern sich selbst, die gespeicherten Tage geben jeder Zeile sofort einen
Kurs, der laufende folgt. Screener, Branchen, Marktkarte und Ereigniskalender sind weitere Reiter desselben Fensters und
haben eigene Seiten.

![Marktübersicht](../screenshots/marktuebersicht-metal.png)

Das Bild stammt aus dem Demo-Modus mit erfundenen Indizes, Unternehmen und Kursen.

## Was man sieht

- **Nach Region:** die Indizes unter den Namen ihrer Länder. Je Überschrift stehen die bekanntesten sofort da, die übrigen
  hinter „9 weitere“. Ein Klick auf einen Spaltentitel macht daraus eine einzige Liste in dieser Reihenfolge, der dritte
  bringt die Überschriften zurück.
- **Nach Branche:** die 30 Branchen eines Landes oder einer Region, jede mit Verlaufslinie und Veränderung
  ([mehr dazu](#nach-branche)).
- **Die gewählte Zeile:** wie viele ihrer Aktien steigen und fallen, ihr Chart und die Aktien selbst, die größten Gewinner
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

## Nach Branche

![Branchen in der Marktübersicht](../screenshots/marktuebersicht-branchen-metal.png)

Linie, Prozentwerte und Farben sind dieselben Bausteine wie in der Watchlist und in „Nach Region“ (`QuoteColumns`,
`Sparkline`). Die Linie zeigt drei Monate oder wie in der Watchlist die letzten vier Wochen; das steht im Menü der Ansicht zur
Wahl und gilt für alle Listen des Fensters. Eine Linie des laufenden Tages gibt es hier nicht: Gespeichert werden von allen
Indizes und Aktien nur Tageskurse. Alles rechnet sich von selbst neu, sobald neue Kurse da sind.

### Woher die Zahlen einer Branche kommen

Unter jedem Namen steht es in wenigen Worten, der Tooltip sagt es ganz:

1. **„Index Auto USA“:** comdirect hat an diesem Ort einen Index für die Branche. Seine Zahlen sind die der Branche. Bei
   mehreren zählt der mit den meisten Unternehmen. Der Pfeil vor dem Namen zeigt alle, auch die aus anderen Ländern.
2. **„berechnet aus 19 Aktien“:** Es gibt keinen Index, also rechnet das Programm. Über den Aktien steht dann „berechnet, kein
   offizieller Index“, und der Chart ist eine Fläche statt Kerzen. Eine berechnete Linie ist kein Wertpapier: Der Doppelklick
   gibt die Branche weiter, aber nichts an den Chart.
3. **„zu wenige Unternehmen“** oder **„hier kein Unternehmen“:** Es gibt keine Zahl, und das Programm erfindet keine. Diese
   Branchen stehen hinter „4 weitere“.

### Ein Ort, eine Messung

Die Liste gilt immer für einen Ort, er steht als Überschrift darüber. Ohne Auswahl sind es die USA, dort sind die meisten
Unternehmen. Autobauer in Detroit und in Stuttgart bewegen sich an anderen Tagen und in anderem Geld, darum mischt die
Liste nie Indizes oder Aktien verschiedener Orte zu einer Zahl. Ein einzelnes Land in Europa hat außer Deutschland keine
Branchenindizes, dort misst die Liste ganz Europa und nennt es auch so.

| Ort | Aktien, deren Tageskurse dafür zählen | mit Index | berechnet | ohne Zahl |
|---|---|---|---|---|
| USA | S&P 500 (503) | 13 | 17 | 0 |
| Deutschland | DAX, MDAX, SDAX, TecDAX (160) | 15 | 9 | 4 |
| Europa | Euro Stoxx, Euro Stoxx 50, Stoxx Europe 50 (284) | 6 | 22 | 2 |
| Japan | Nikkei 225 (225) | 0 | 28 | 1 |

Stand der mitgelieferten Listen, Dezember 2026. Die Kurse der USA, Deutschlands und des Euro Stoxx 50 sammelt das Programm
ohnehin, alle anderen erst, wenn jemand den Ort anschaut.

### So rechnet eine berechnete Linie

`BranchCourse` im Modul `ai-trader-analysis`, die Zahlen dazu in `BranchCourseTest`:

- Der erste Tag steht bei 100. Jeden Tag kommt hinzu, was die Aktien der Branche seit dem Handelstag davor im Durchschnitt
  gewonnen oder verloren haben.
- **Gewicht:** Große Unternehmen zählen mehr, nach ihrem Börsenwert vom Handelstag davor (heutige Zahl der Aktien mal Kurs).
  Ist der Börsenwert von weniger als 80 % der Aktien bekannt, zählt jede gleich viel; sonst bleibt nur draußen, wessen Wert
  fehlt. Der Tooltip sagt, was gilt.
- **Mindestens drei Aktien** und mindestens die Hälfte derer, die für den Ort zählen. Sonst gibt es keine Linie.
- **Fehlt ein Kurs,** bleibt die Aktie an diesem Tag draußen und holt ihre Bewegung mit dem nächsten Kurs nach. Fehlt
  mehr als die Hälfte, zählt der ganze Tag nicht, und es geht nichts verloren. Eine Aktie ohne ältere Kurse zählt ab ihrem
  zweiten Tag.
- Die Linie endet mit dem letzten Handelstag des Marktes. Höchst- und Tiefstkurse oder Umsätze hat sie nicht.

### Welche Branchen es gibt und wer dazugehört

`branch-guide.tsv` im Kern beschreibt die 30 Branchen, eine Zeile je Branche: Name, Teilbranchen aus dem Verzeichnis der
Unternehmen, wie comdirect sie nennt und wonach Leute suchen. Sie heißen wie in der Weltlage. Aus „Essen & Trinken“ bei
comdirect wurde „Lebensmittel und Getränke“, die Suche findet beides.

- **Ein Index** gehört zu der Branche, die in `index-guide.tsv` steht. comdirect sortiert einige falsch ein: Bau Europa und
  Bau USA stehen dort unter Kommunikation, Handel Deutschland unter Internet, drei Internet-Indizes der USA unter gar nichts.
- **Ein Unternehmen** gehört zu der Branche, in der es arbeitet, und zusätzlich zur breiten, etwa Siemens zu Elektrotechnik
  und Industrie. Früher zählte, in welchem Index es zufällig stand. 2.240 der 5.683 Unternehmen haben eine Branche, darunter
  alle aus S&P 500, Nasdaq 100, der DAX-Familie, Euro Stoxx, Cboe UK 100 und Nikkei 225. Die übrigen, vor allem in Kanada,
  Hongkong und Australien, bekommen keine geratene. Fehlen an einem Ort mehr als 5 %, sagt es der Tooltip mit der Zahl.

**23 Unternehmen und kein Index (#636).** So stand es bei „Essen und Trinken“ in den USA. comdirect hat dafür einen Index, den
„Dow Jones U.S. Food“, sagt aber zu keinem Branchenindex, wo er zu Hause ist. Das Programm leitete das Land aus den
Unternehmen ab und verlangte, dass vier von fünf dort ihren Sitz haben. Hier waren es 23 von 30, die übrigen sitzen in
Kanada, der Schweiz und anderswo. Also fehlte der Index, und die 23 blieben übrig. Automobile und Energie ging es in den USA
genauso. Heute sagt `index-guide.tsv`, wo jeder Index zu Hause ist, und `MarketMapRealDataTest` prüft diesen Fall und alle 40
Branchenindizes.

**Was comdirect nicht hat:** eigene Branchenindizes für Japan, Kanada, die Schweiz und alle anderen Länder außer Deutschland
und den USA. Für 17 der 30 Branchen in den USA gibt es ebenfalls keinen. Dort steht darum „berechnet“.

## Verknüpfung

Ein Klick markiert nur. Ein Doppelklick oder Enter gibt den Index oder die Aktie an die verknüpften Fenster weiter. Ein Index
ist dabei zweierlei: ein Wertpapier für Charts und eine Gruppe von Aktien für Listen. Eine Branche geht an die Listen und ihr
Index an den Chart. In „Nach Branche“ bleibt die Liste dabei vollständig, die gewählte Branche ist nur markiert.

Region, Land und Branche gelten in beide Richtungen
([Zweite Stufe: Ort und Branche](../architecture/workspace-and-commands.md#verknüpfung-der-fenster)), die Suche gehört dem
Fenster allein. Es merkt sich Ansicht, Auswahl, Zeitraum, Spalten und Breiten.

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
| `BranchGuide`, `BranchBoard` (core) | Die 30 Branchen, und welche Indizes und Unternehmen an einem Ort für jede stehen. |
| `BranchMeasure`, `BranchCourse` (analysis) | Woran eine Branche gemessen wird, und die berechnete Linie. Ohne Oberfläche, mit festen Testreihen. |
| `DayPrice` (analysis) | Ein Kurs mit seinem Handelstag, aus dem laufenden Kurs oder aus den gespeicherten Tagen. |
| `IndexDesk` | Was Fenster und Berater über Indizes wissen: Listen, Namen, Tageskurse. Alle Indizes sind eine Gruppe in `StockMarkets`, die Aktien jedes Index, jedes Ortes und jeder Branche eine weitere. Rechnet die Branchen im Hintergrund. |
| `LivePrices` | Laufende Kurse über `TodayQuotes`, nur für Zeilen, die zu sehen sind. |
| `LineTable`, `IndexTable`, `BranchTable` | Die beiden Listen, die etwas unter Überschriften zeigen, und was sie gemeinsam haben. |
| `IndexesView`, `ShareTable`, `IndexDetail`, `Breadth` | Das Fenster, die Aktien, die gewählte Zeile. |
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
- ob comdirect für jeden der 40 Branchenindizes Tageskurse liefert; fehlen sie, springt die berechnete Linie ein
- wie lange es dauert, bis „Europa“ oder „Japan“ zum ersten Mal alle Linien hat
