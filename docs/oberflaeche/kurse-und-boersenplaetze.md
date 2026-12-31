# Kurse und Börsenplätze

Was die Fenster rund um den Kurs zeigen, wie sie rechnen und wo sie im Code stehen.

## Kurse: Was kostet es gerade?

Ein Wert auf einer Karte, von oben nach unten so wichtig, wie es für die nächste Entscheidung ist:

> **2,17 €** ▼ 0,91 % −0,02 €
> Geld **2,17** · Spanne **2 Cent** (0,92 %) · Brief **2,19**
> Der Emittent stellt gerade Kurse.
> Demo Industrie 101,95 € ▼ 0,28 %
> Die Aktie darf bis 19. Juni noch 3,7 % fallen, ohne dass du Verlust machst.
> Heute 2,17 ▬|▬▬▬▬▬ 2,20 · 52 Wochen 1,47 ▬▬▬▬▬|▬ 2,21
> Echtzeit · Kurs von 12:34:00

- **Der große Kurs** ist der letzte, zu dem gehandelt wurde. Bei einem Schein ist es der Geldkurs, denn sein letzter Umsatz
  kann Tage alt sein, und wert ist er, was der Verkauf bringt.
- **Ein Klick auf Geld oder Brief** bereitet die Order vor, die sofort ausgeführt würde: Geld einen Verkauf, Brief einen
  Kauf, mit diesem Kurs als Limit. Gesendet wird nichts. Der Rechtsklick bietet Kauf, Verkauf und das übliche Menü.
- **Optionsscheine:** Darunter steht, ob der Emittent Kurse stellt, und die Aktie oder der Index dahinter mit eigenem Kurs.
  Ein Klick öffnet deren Chart. Hat die Heimatbörse geschlossen, steht dabei, dass die Spanne dann größer ist, mit der sonst
  üblichen, sobald sie bekannt ist. Darunter in höchstens drei Zeilen, wie viel Zeit und Bewegung der Schein noch braucht
  (`ProductView`, siehe [Schein und Basiswert](../architecture/schein-und-basiswert.md#die-kleine-ansicht)).
- **Tag und Jahr** als Leiste: Wo zwischen dem tiefsten und dem höchsten Kurs steht er jetzt? Wann das war, sagt der Tooltip.
  Ein Wert, den es noch kein Jahr gibt, zeigt „Seit 03.11.25“.
- **Volumen gegen üblich:** Verglichen wird mit den letzten 20 Handelstagen bis zur selben Uhrzeit. Um zehn Uhr ist die Hälfte
  eines üblichen Tages viel, am Abend wenig.
- **Fremde Währung:** Eine Zeile nennt den Kurs in Euro.
- **Die letzte Zeile** sagt, wie alt der Kurs ist, und führt zu den Kursquellen.
- **Wird das Fenster niedrig,** gehen ganze Zeilen, die unwichtigste zuerst: Vortag, Euro, Jahr, Lage des Scheins, Volumen, Tag.
  Kurs, Geld und Brief bleiben immer.

Bricht die Verbindung ab, bleibt der letzte Kurs grau stehen.

### Farben und Aufleuchten

Unter „Einstellungen > Darstellung“ und im Menü „⋯“ des Fensters: Rot und Grün oder Rot und Blau, und ob ein Kurs kurz
aufleuchtet: bei jedem Kurs, nur bei Änderung oder nie. Beides gilt für alle Fenster, siehe `bausteine.md`.

| Baustein | Aufgabe |
|---|---|
| `application/exchanges/QuoteFacts` | was auf der Karte steht: Kurs, Veränderung, Tag, Jahr, Volumen, Alter; auch für die Berater |
| `application/exchanges/VenueHistories`, `UsualVolume` | tiefster und höchster Kurs des Jahres und das übliche Volumen je Uhrzeit, einmal am Tag gelesen |
| `panel/QuotePanel`, `QuoteCard`, `UnderlyingRow` | das Fenster, die Karte und die Zeile zur Aktie dahinter |
| `theme/PriceMovement`, `ui/PriceGlow` | Farben und Aufleuchten für das ganze Programm |

## Den Handelsplatz wählen

Kurse, Markttiefe, Time & Sales und der Aktienüberblick haben oben dieselbe Auswahl (`panel/VenueChoice`). In der offenen Liste
steht neben jedem Platz, was bei der Wahl hilft:

- **Aktien:** wie viele Stück dort heute gehandelt wurden („49.567 Stück“). Wo niemand zählt, wie im Direkthandel, die Spanne.
- **Optionsscheine und Zertifikate:** die Spanne („Spanne 2 Cent“), denn ihr Preis kommt vom Emittenten, nicht vom Handel.
- **Kein guter Kurs:** „geschlossen“, „lange kein Handel“, „stellt keine Kurse“, „kommt verzögert“, „kein Kurs“, „nicht
  erreichbar“. Diese Plätze stehen blasser da, wählen kann man sie trotzdem.

Gefragt werden die Plätze nur, solange die Liste offen ist. Was sie zuletzt gesagt haben, steht beim nächsten Öffnen sofort da.
Hat die Auswahl in einem schmalen Fenster keinen Platz, steht dasselbe im Menü „⋯“.

Welcher Platz sich von selbst öffnet: [Handelsplatz eines Treffers](../domain/instrumentensuche.md#handelsplatz-eines-treffers).

| Baustein | Aufgabe |
|---|---|
| `application/exchanges/VenueMark` | was neben einem Platz steht |
| `ui/NotedComboBox` | eine Auswahl, deren offene Liste neben jedem Eintrag etwas sagt, siehe `bausteine.md` |

## Kursquellen: Stimmt der Kurs?

Die zweite Ebene hinter dem Fenster „Kurse“, für die Frage, ob man dem Kurs trauen kann. Sie steht nicht im Menü, hinein führt
die letzte Zeile der Karte. Oben fünf Antworten, darunter, was alle anderen sagen:

> **2,17 €** Demo Emittent · direkt
> Woher? Vom Emittenten, geliefert von comdirect. So viel zahlt er dir für ein Stück.
> Wie alt? Gerade eben, in Echtzeit.
> Warum hier? Bei Optionsscheinen nimmt das Programm Demo Emittent, solange du nichts anderes wählst. *Ändern*
> Stimmt er? Ja, Demo Stuttgart liegt 0,46 % daneben.
> Basiswert *Demo Industrie* 101,95 € bei Xetra, gerade eben. Der Emittent rechnet mit 102,04 €.

- **Woher?** nennt den, der den Kurs macht, und was der Kurs bedeutet: zuletzt gehandelt, oder nur geboten.
- **Wie alt?** sagt auch, warum nichts Neues kommt: Der Platz liefert verzögert, er hat geschlossen, oder es handelt gerade
  niemand.
- **Warum hier?** nennt den Grund, aus dem das Programm diesen Handelsplatz zeigt: von Hand gewählt, in den Einstellungen
  bevorzugt, nach einer Regel des Programms genommen, oder es gibt keinen anderen. „Ändern“ öffnet die Einstellungen an der
  Stelle.
- **Stimmt er?** vergleicht mit allen, die gerade einen Kurs haben. Als gleich gilt, was innerhalb der Spanne liegt oder höchstens
  ein halbes Prozent abweicht, bei umgerechneten Kursen ein ganzes, bei Scheinen mindestens ein Cent.
- **Basiswert** steht bei Optionsscheinen und Zertifikaten: Was ist die Aktie dahinter gerade wert, und was sagt der Emittent dazu?
  Der Tooltip nennt, wer was wann gesagt hat.
- **Die Tabelle** beginnt mit dem, worauf man sich am ehesten verlassen kann: aktuelle Plätze, dann verzögerte, dann Kurse aus anderen
  Quellen, zu denen niemand handeln kann, dann alte. Ein Klick auf einen Platz übernimmt ihn in Chart und Order.

Bricht die Verbindung ab, bleiben die letzten Antworten grau stehen.

| Baustein | Aufgabe |
|---|---|
| `application/exchanges/PriceOrigin`, `KnownPrice` | die Antworten in Worten und was jede Quelle sagt, dieselben für Fenster und Berater |
| `application/exchanges/VenueReason` | warum das Programm diesen Handelsplatz zeigt |
| `application/trading/marketdata/**` | Kurse aus anderen Quellen, siehe [P8 Kursquellen](../trading-system/packages/p8-kursquellen.md) |
| `panel/QuoteSourcesPanel`, `OriginCard`, `SourceTable` | das Fenster, die Antworten und die Tabelle |
| `panel/SteadyRows`, `VenueHandOver`, `ShareBehind` | auch für Börsenplätze und Kurse: Zeilen, die unter dem Mauszeiger stehen bleiben, Wechsel des Handelsplatzes, Kurs der Aktie hinter einem Schein |

## Börsenplätze: Wo kostet der Kauf am wenigsten?

Oben steht die Antwort, darunter die Rangliste:

> Kaufen 2.000 € · Am günstigsten bei **Musterbank** (direkt) · **1.999,16 €**
> 943 Stück zu 2,12 €, gebührenfrei · 3,90 € günstiger als bei Demo Stuttgart · Spanne 5 Cent (2,39 %)
> Xetra hat geschlossen. Solange ist die Spanne größer: 5 Cent statt sonst 2 Cent.

- **Die Frage:** Kaufen oder Verkaufen, ein Betrag in Euro oder eine Stückzahl. Sie gilt in jedem Fenster dieser Art und
  bleibt gespeichert. Am Anfang steht der übliche Einsatz aus „Mein Handel“, beim Verkaufen der Bestand im gewählten Depot.
- **Ein Klick auf einen Platz** stellt Chart und Order um. Der Knopf „Order“ füllt die Ordermaske aus: Platz, Stückzahl und
  der Kurs als Limit. Gesendet wird nichts.
- **Doppelklick** öffnet einen eigenen Chart mit diesem Platz, der Rechtsklick bietet beides und das übliche Menü.
- **Spalten** lassen sich im Menü der Kopfzeile ein- und ausschalten. Gebühr, letzter Kurs, Stückzahlen und Währung sind am
  Anfang ausgeblendet. „Volumen“ sind die heute dort gehandelten Stücke; im Direkthandel zählt sie niemand, dort steht „–“.

### Regeln

- Verglichen wird, was die Order insgesamt kostet oder bringt: Kurs mal Stück plus oder minus Gebühr, alles in Euro. Der
  Wechselkurs steht unten im Fenster (`CurrencyRates`).
- Ein Kauf rechnet mit dem Briefkurs, ein Verkauf mit dem Geldkurs. Nie mit dem letzten Kurs.
- Zuerst kommt, was man jetzt haben kann. Danach Plätze, deren Kurs nur für einen Teil der Stücke gilt, dann verzögerte
  Kurse, dann geschlossene Plätze und alte Kurse. Ein alter Kurs steht deshalb nie oben, auch wenn er besser aussieht.
- Ein Kurs von 0 ist keiner. So kommt es nach Handelsschluss, wenn auf einer Seite nur noch eine Order ohne Limit liegt.
- Die Gebühr kommt aus der [Preisliste der Bank](../domain/gebuehren.md). Nennt sie für einen Platz keine, vergleicht das
  Fenster die Kurse, sagt „Gebühr noch offen“ und führt mit einem Klick zu den Einstellungen, Seite „Gebühren“.
- Bei Optionsscheinen und Zertifikaten zählt der Emittent als eigener Platz („direkt“). Stellt er gerade keine Kurse oder
  kauft er nur zurück, steht das da.
- **Heimatbörse:** Hat die Börse geschlossen, an der die Aktie zu Hause ist (bei einem Schein die der Aktie dahinter, über
  `ProductLinks`), sagt das Fenster es und nennt den Unterschied der Spanne. Den kennt es erst, wenn es die Spanne auch bei
  geöffneter Heimatbörse gesehen hat; es merkt sie sich je Handelsplatz.
- Solange der Mauszeiger über der Tabelle ist, bleiben die Zeilen an ihrem Platz. Sonst klickt man auf den Platz, der gerade
  dorthin gerutscht ist.

### Wo es steht

| Baustein | Aufgabe |
|---|---|
| `application/exchanges/VenueOffers` | Rangliste für eine Order: Kurs, Wert, Gebühr, was gerade gilt |
| `application/exchanges/VenueAnswer` | die Antwort in Worten, dieselbe für Fenster und Berater |
| `application/exchanges/HomeExchange`, `SpreadMemory` | Heimatbörse und die sonst übliche Spanne |
| `application/exchanges/QuoteChoices` | was der Nutzer gewählt hat; ändert es ein Fenster, folgen die anderen |
| `application/trading/cost/VenueComparison` | Wert einer Order mit Gebühr, für Kauf und Verkauf |
| `panel/ExchangesPanel`, `VenueAnswerCard`, `VenueTable` | das Fenster |
| `panel/OrderHandOver` | füllt die Ordermaske aus, ohne zu senden |

Gespeichert wird in `quotes/choices.json` und `quotes/spreads.json` im Datenverzeichnis.

## Markttiefe: Wer wartet zu welchem Preis?

Ein Bild statt zweier Tabellen: links die Käufer, rechts die Verkäufer, in der Mitte die besten Preise. Der Balken hinter
einer Stückzahl zeigt, wie viel dort liegt. Darüber stehen Geld, Spanne und Brief groß, darunter die eigene Order:

> Kaufen 1.000 Stück · 1.000 Stück im Schnitt zu 25,17 €, 2,2 Cent über dem besten Preis.

- **Ein Klick auf einen Preis** trägt ihn als Limit in die Order ein, mit der Stückzahl aus der Zeile darunter. Gesendet
  wird nichts. Der Rechtsklick bietet Kauf und Verkauf und das übliche Menü.
- **Große Orders** fallen auf: ab dem Dreifachen dessen, was sonst in diesem Orderbuch liegt.
- **Eigenes** steht am Preis: offene Orders, Stopps, Ziele und Alarme bekommen einen Punkt, sein Text sagt, was es ist.
- **Mehr Spalten** (Summe bis zum Preis, Zahl der Orders, Uhrzeit) stehen im Menü der Titelzeile. Wird es eng, gehen sie
  zuerst, der Preis und die Stückzahl nie.
- **Käufer gegen Verkäufer** als Leiste unter den Preisen: wessen Stücke in diesem Orderbuch überwiegen.

### Optionsscheine und Plätze ohne Orderbuch

Für einen Schein gibt es kein Orderbuch, nur den Kurs des Emittenten. Dann steht an derselben Stelle, ob er gerade Kurse
stellt und was die Spanne kostet („Wer 520 Stück kauft und sofort wieder verkauft, verliert 15,60 € durch die Spanne.“).
Hat die Heimatbörse der Aktie dahinter geschlossen, steht das auch da, mit der sonst üblichen Spanne, sobald sie bekannt
ist. Dasselbe gilt für jeden Platz, der kein Orderbuch liefert.

Gehandelt wird die Aktie dahinter. Ein Link öffnet ihr Orderbuch in einem eigenen Fenster („Orderbuch von Demo Industrie
zeigen“), der Schein bleibt stehen.

### Wenn die Verbindung abbricht

Das letzte Orderbuch bleibt stehen, grau und mit der Uhrzeit. Ein anderer Handelsplatz räumt es weg, denn seine Preise
sind andere. Nach einem Fehler fragt das Fenster nach 15 Sekunden von selbst wieder.

| Baustein | Aufgabe |
|---|---|
| `application/depth/DepthPicture` | das Orderbuch als Bild: ein Preis je Zeile, Anteil des Balkens, was auffällig groß ist |
| `application/depth/DepthFill`, `DepthText` | was eine Order dort bekommt, und die Sätze dazu, dieselben für Fenster und Berater |
| `application/exchanges/VenueNow` | ob ein Platz oder der Emittent gerade handelt |
| `panel/MarketDepthPanel`, `DepthLadder` | das Fenster und das Bild |
| `panel/QuoteBand`, `BalanceBar`, `OrderQuestion`, `QuestionLine` | Geld, Spanne und Brief, die Leiste, die Order und ihre Zeile; auch für die anderen Fenster |

## Time & Sales: Wer kauft und verkauft gerade?

Oben die Summe, darunter jeder einzelne Umsatz, der neueste zuerst:

> Letzte 15 Minuten · **1.222 Stück** · 124.574 € · doppelt so viel wie sonst heute
> Käufer 15 % ▬▬▬▬▬▬▬▬ Verkäufer 85 %

- **Die Summe** gilt für den kürzesten Zeitraum, in dem genug passiert ist: 5 Minuten, 15 Minuten, eine Stunde oder der Tag.
  Ist die Börse zu, gilt sie für den letzten Handelstag.
- **Käufer oder Verkäufer:** Der Balken hinter der Stückzahl ist blau, wenn ein Käufer es eilig hatte, und grau bei einem
  Verkäufer. In Worten steht es in der Spalte „Art“. Rot und Grün bleiben dem Kurs: ▲ höher als beim Umsatz davor, ▼ tiefer.
- **Große Umsätze** stehen fett da: ab dem Fünffachen des Üblichen, wenn sie zu den drei Prozent der größten gehören und
  mindestens 1.000 wert sind. „Nur große“ lässt nur sie stehen, darunter gibt es feste Mindestgrößen.
- **Ein Klick auf einen Umsatz** zeigt seinen Kurs als Linie in den Charts dieses Wertes, ein zweiter Klick nimmt sie wieder
  weg. Der Rechtsklick bereitet eine Order mit diesem Kurs als Limit vor und bietet das übliche Menü.
- **Zeitraum:** 10 Minuten, 1 Stunde, heute oder seit gestern. Vor Handelsbeginn und an freien Tagen heißt „Heute“ wie der
  letzte Handelstag, zum Beispiel „Freitag“. Hat noch niemand gehandelt, zeigt die Liste die letzten Umsätze davor, bis zu
  einer Woche zurück.
- **Viel gehandelte Aktien:** Der Broker liefert höchstens 2.000 Umsätze auf einmal, manchmal ist das nur ein Teil des Tages. Dann
  zeigt die Liste die neuesten, und die Summe und die Zeile daneben sagen, seit wann: „Seit 14:50: 1.497 Umsätze, 14.970 Stück“.
- **Mehr Spalten:** Der Durchschnittskurs (VWAP) ist am Anfang ausgeblendet. Wird es eng, gehen Änderung, Wert und Art zuerst.

### Wie „Kauf“ und „Verkauf“ zustande kommen

Die Börse sagt nicht, wer es eilig hatte. Das Programm schließt es aus dem Kurs: Hat es Geld und Brief kurz vor dem Umsatz
gesehen, zählt der nähere von beiden, Brief heißt Kauf und Geld heißt Verkauf. Sonst entscheidet der Umsatz davor: höher heißt
Kauf, tiefer heißt Verkauf, gleich heißt wie zuvor. Das ist eine Schätzung, und die Erklärungen im Fenster sagen das auch.

### Optionsscheine

Was der Emittent verkauft, veröffentlicht niemand, und an der Börse wird ein Schein nur ab und zu gehandelt. Deshalb stehen
oben Geld, Spanne und Brief, ob gerade jemand Kurse stellt, und ein Link zu den Umsätzen der Aktie dahinter. Gibt es gar
keine Umsätze, sagt das Fenster in einem Satz warum, statt eine leere Tabelle zu zeigen. Dabei unterscheidet es, ob niemand
gehandelt hat oder ob der Broker die Umsätze dieses Platzes nicht liefert: Das ist so, wenn der Kurs von einem Umsatz weiß, der
in der Liste fehlt.

| Baustein | Aufgabe |
|---|---|
| `application/timesales/TimeAndSales`, `TradeFeed` | fragt die Umsätze ab, bei leerer Antwort weiter zurück, bei abgeschnittener noch einmal nach den neuesten, so weit zurück, wie eine Antwort reicht |
| `application/timesales/TimeAndSalesProjection`, `QuoteTrail` | die Zeilen: Änderung, Kauf oder Verkauf, was groß ist |
| `application/timesales/TradeFlow`, `TradeText` | die Summe der letzten Minuten und alle Sätze, dieselben für Fenster und Berater |
| `panel/TimeAndSalesPanel`, `FlowBand`, `TradeTable` | das Fenster, die Summe und die Liste |
| `panel/LiveFeeds`, `CalmPicture`, `VenueWords`, `PriceMenu`, `UnderlyingLink` | für alle Fenster über einen Handelsplatz: Abos, ruhiges Bild, Sätze zum Platz, Rechtsklick auf einen Kurs, Weg zur Aktie |

## Ein Index: Den handelt niemand

Börsenplätze, Markttiefe und Time & Sales sagen das in einem Satz, und ein Klick öffnet die Suche nach Produkten auf diesen Index
(`panel/IndexProducts`): „Optionsscheine“, oder „Zertifikate“, wenn in „Mein Handel“ Knock-outs oder Zertifikate bevorzugt sind.
Betrag und Kaufen oder Verkaufen sind solange grau.

## Was die Berater davon wissen

Ein Berater beantwortet dieselben Fragen im Gespräch, ohne ein Fenster zu öffnen: wo der Kauf am wenigsten kostet
(`venue_compare`), wie das Orderbuch aussieht (`venue_book`) und welche Umsätze auffallen (`venue_trades`), siehe
[Berater lesen Daten ohne Fenster](../architecture/berater-daten.md). Betrag, Rangliste und Sätze sind die der Fenster. In den
Fenstern selbst stehen die passenden Fragen als Vorschlag bereit („Wo am günstigsten?“, „Limit oder sofort?“, „Was fällt auf?“).

## Nur mit echtem Zugang zu prüfen

- Ob comdirect bei mehr als 2.000 Umsätzen die ältesten oder die neuesten liefert. Das Programm kommt mit beidem zurecht.
- Ob comdirect für jeden Handelsplatz einzelne Umsätze liefert, auch für Quotrix und gettex.
- Ob einzelne Umsätze ohne Stückzahl kommen und ob sie Handel oder nur Kurse sind. Heute zählen sie nicht als Umsatz, sobald
  andere eine Stückzahl haben.
- Ob jeder Handelsplatz Kerzen über ein Jahr und Stundenkerzen mit Volumen liefert. Fehlen sie, fehlt die Zeile „52 Wochen“ oder
  der Vergleich mit dem üblichen Volumen, sonst nichts.
- Wie viele Preise ein Handelsplatz im Orderbuch liefert, ob Zahl der Orders und Uhrzeit dabei sind und was der Emittent
  dort sendet (kein Orderbuch, ein leeres oder eines mit einer Zeile; alle drei Fälle sind vorgesehen).
- Welche Plätze eines Optionsscheins comdirect liefert und wie der Emittent dort heißt. Beides steht nach dem Öffnen im Protokoll
  („Handelsplatz für …“).
- Ob comdirect zum Kurs des Emittenten auch Kerzen für den Chart liefert.
- Ob der Emittent abends und vor 8 Uhr Kurse stellt und mit welcher Stückzahl.
- Ob comdirect vor einer Order dieselbe Gebühr nennt wie die mitgelieferte [Preisliste](../domain/gebuehren.md).
- Welche Plätze comdirect verzögert liefert und ob „Kursquellen“ das bei ihnen sagt.
- Welchen Kurs und welche Uhrzeit die Produktseite des Emittenten für den Basiswert nennt. Bis dahin zählt er nur zum Vergleich.
