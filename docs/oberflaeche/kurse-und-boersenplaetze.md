# Kurse und Börsenplätze

Was die Fenster rund um den Kurs zeigen, wie sie rechnen und wo sie im Code stehen.

## Kurse: Was kostet es gerade?

Ein Wert auf einer Karte, von oben nach unten so wichtig, wie es für die nächste Entscheidung ist:

> **2,17 €** ▼ 0,91 % −0,02 €
> Geld **2,17** · Spanne **2 Cent** (0,92 %) · Brief **2,19**
> Der Emittent stellt gerade Kurse.
> Demo Industrie 101,95 € ▼ 0,28 %
> Heute 2,17 ▬|▬▬▬▬▬ 2,20 · 52 Wochen 1,47 ▬▬▬▬▬|▬ 2,21
> Echtzeit · Kurs von 12:34:00

- **Der große Kurs** ist der letzte, zu dem gehandelt wurde. Bei einem Schein ist es der Geldkurs, denn sein letzter Umsatz
  kann Tage alt sein, und wert ist er, was der Verkauf bringt.
- **Ein Klick auf Geld oder Brief** bereitet die Order vor, die sofort ausgeführt würde: Geld einen Verkauf, Brief einen
  Kauf, mit diesem Kurs als Limit. Gesendet wird nichts. Der Rechtsklick bietet Kauf, Verkauf und das übliche Menü.
- **Optionsscheine:** Darunter steht, ob der Emittent Kurse stellt, und die Aktie oder der Index dahinter mit eigenem Kurs.
  Ein Klick öffnet deren Chart. Hat die Heimatbörse geschlossen, steht dabei, dass die Spanne dann größer ist, mit der sonst
  üblichen, sobald sie bekannt ist.
- **Tag und Jahr** als Leiste: Wo zwischen dem tiefsten und dem höchsten Kurs steht er jetzt? Wann das war, sagt der Tooltip.
  Ein Wert, den es noch kein Jahr gibt, zeigt „Seit 03.11.25“.
- **Volumen gegen üblich:** Verglichen wird mit den letzten 20 Handelstagen bis zur selben Uhrzeit. Um zehn Uhr ist die Hälfte
  eines üblichen Tages viel, am Abend wenig.
- **Fremde Währung:** Eine Zeile nennt den Kurs in Euro.
- **Die letzte Zeile** sagt, wie alt der Kurs ist, und führt zu den Kursquellen.
- **Wird das Fenster niedrig,** gehen ganze Zeilen, die unwichtigste zuerst: Vortag, Euro, Jahr, Volumen, Tag. Kurs, Geld und
  Brief bleiben immer.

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
  Anfang ausgeblendet.

### Regeln

- Verglichen wird, was die Order insgesamt kostet oder bringt: Kurs mal Stück plus oder minus Gebühr, alles in Euro. Der
  Wechselkurs steht unten im Fenster (`CurrencyRates`).
- Ein Kauf rechnet mit dem Briefkurs, ein Verkauf mit dem Geldkurs. Nie mit dem letzten Kurs.
- Zuerst kommt, was man jetzt haben kann. Danach Plätze, deren Kurs nur für einen Teil der Stücke gilt, dann verzögerte
  Kurse, dann geschlossene Plätze und alte Kurse. Ein alter Kurs steht deshalb nie oben, auch wenn er besser aussieht.
- Ein Kurs von 0 ist keiner. So kommt es nach Handelsschluss, wenn auf einer Seite nur noch eine Order ohne Limit liegt.
- Fehlt der bestätigte Gebührentarif, vergleicht das Fenster die Kurse, sagt „Gebühr noch offen“ und führt mit einem Klick
  zu den Gebühren.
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
- **Große Aufträge** fallen auf: ab dem Dreifachen dessen, was sonst in diesem Orderbuch liegt.
- **Eigenes** steht am Preis: offene Orders, Stopps, Ziele und Alarme bekommen einen Punkt, sein Text sagt, was es ist.
- **Mehr Spalten** (Summe bis zum Preis, Zahl der Aufträge, Uhrzeit) stehen im Menü der Titelzeile. Wird es eng, gehen sie
  zuerst, der Preis und die Stückzahl nie.
- **Käufer gegen Verkäufer** als Leiste unter den Preisen: wessen Stücke in diesem Orderbuch überwiegen.

### Optionsscheine und Plätze ohne Orderbuch

Für einen Schein gibt es kein Orderbuch, nur den Kurs des Emittenten. Dann steht an derselben Stelle, ob er gerade Kurse
stellt und was die Spanne kostet („Wer 520 Stück kauft und sofort wieder verkauft, verliert 15,60 € durch die Spanne.“).
Hat die Heimatbörse der Aktie dahinter geschlossen, steht das auch da, mit der sonst üblichen Spanne, sobald sie bekannt
ist. Dasselbe gilt für jeden Platz, der kein Orderbuch liefert.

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
- **Mehr Spalten:** Der Durchschnittskurs (VWAP) ist am Anfang ausgeblendet. Wird es eng, gehen Änderung, Wert und Art zuerst.

### Wie „Kauf“ und „Verkauf“ zustande kommen

Die Börse sagt nicht, wer es eilig hatte. Das Programm schließt es aus dem Kurs: Hat es Geld und Brief kurz vor dem Umsatz
gesehen, zählt der nähere von beiden, Brief heißt Kauf und Geld heißt Verkauf. Sonst entscheidet der Umsatz davor: höher heißt
Kauf, tiefer heißt Verkauf, gleich heißt wie zuvor. Das ist eine Schätzung, und die Erklärungen im Fenster sagen das auch.

### Optionsscheine

Was der Emittent verkauft, veröffentlicht niemand, und an der Börse wird ein Schein nur ab und zu gehandelt. Deshalb stehen
oben Geld, Spanne und Brief, ob gerade jemand Kurse stellt, und ein Link zu den Umsätzen der Aktie dahinter. Gibt es gar
keine Umsätze, sagt das Fenster in einem Satz warum, statt eine leere Tabelle zu zeigen.

| Baustein | Aufgabe |
|---|---|
| `application/timesales/TimeAndSales`, `TradeFeed` | fragt die Umsätze ab, bei leerer Antwort weiter zurück, bei abgeschnittener noch einmal nach den neuesten |
| `application/timesales/TimeAndSalesProjection`, `QuoteTrail` | die Zeilen: Änderung, Kauf oder Verkauf, was groß ist |
| `application/timesales/TradeFlow`, `TradeText` | die Summe der letzten Minuten und alle Sätze, dieselben für Fenster und Berater |
| `panel/TimeAndSalesPanel`, `FlowBand`, `TradeTable` | das Fenster, die Summe und die Liste |
| `panel/LiveFeeds`, `CalmPicture`, `VenueWords`, `PriceMenu`, `UnderlyingLink` | für alle Fenster über einen Handelsplatz: Abos, ruhiges Bild, Sätze zum Platz, Rechtsklick auf einen Kurs, Weg zur Aktie |

## Nur mit echtem Zugang zu prüfen

- Ob comdirect bei mehr als 2.000 Umsätzen die ältesten oder die neuesten liefert. Das Programm kommt mit beidem zurecht.
- Ob einzelne Umsätze ohne Stückzahl kommen und ob sie Handel oder nur Kurse sind. Heute zählen sie nicht als Umsatz, sobald
  andere eine Stückzahl haben.

- Ob jeder Handelsplatz Kerzen über ein Jahr und Stundenkerzen mit Volumen liefert. Fehlen sie, fehlt die Zeile „52 Wochen“ oder
  der Vergleich mit dem üblichen Volumen, sonst nichts.
- Wie viele Preise ein Handelsplatz im Orderbuch liefert, ob Zahl der Aufträge und Uhrzeit dabei sind und was der Emittent
  dort sendet (kein Orderbuch, ein leeres oder eines mit einer Zeile; alle drei Fälle sind vorgesehen).
- Welche Plätze eines Optionsscheins comdirect liefert und wie der Emittent dort heißt.
- Ob der Emittent abends und vor 8 Uhr Kurse stellt und mit welcher Stückzahl.
- Die Gebühren: Der mitgelieferte Tarif ist eine Vorlage, bis er bestätigt ist.
