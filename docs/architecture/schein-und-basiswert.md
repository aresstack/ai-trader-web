# Schein und Basiswert

Ein Optionsschein, ein Knock-out oder ein Zertifikat bewegt sich nicht von selbst: Dahinter steht eine Aktie, ein Index
oder ein Rohstoff. Wer im Programm ein Wertpapier zeigt, fragt an genau einer Stelle, was dahinter steht:
`ProductLinks` (`application/product`).

```java
ProductLinks links = context.research().findOr(ProductLinks.class, ProductLinks.none());

Instrument subject = links.subject(instrument);   // der Basiswert, sonst das Wertpapier selbst
ProductLink link = links.find(instrument);        // auch mit InstrumentRef oder Listing
Subscription following = links.onChange(link -> Platform.runLater(this::refresh));
```

## Was `find` beantwortet

`find` wartet nie. Es sagt, was gerade bekannt ist, und lässt den Rest im Hintergrund nachschlagen; danach meldet sich
`onChange`, auf irgendeinem Thread. Eine Tabelle darf also für jede Zeile fragen, die sie zeichnet.

| `state()` | Bedeutung | Was das Fenster zeigt |
|---|---|---|
| `ITSELF` | Aktie, Index, Fonds | das Wertpapier selbst |
| `SEARCHING` | wird noch nachgeschlagen, ohne Verbindung wartet die Frage | das Wertpapier; `product()` sagt schon, ob es ein Schein ist |
| `KNOWN` | Basiswert bekannt | `underlying()`, `listing()`, `terms()`; siehe [Welche Fenster die Aktie zeigen](#welche-fenster-die-aktie-hinter-dem-schein-zeigen) |
| `AMBIGUOUS` | mehrere passen, z. B. Stamm- und Vorzugsaktie | `candidates()` zur Auswahl; die Antwort geht an `choose` |
| `UNKNOWN` | niemand weiß es, später wird noch einmal gefragt | das Wertpapier selbst |

- `listing()` ist der Handelsplatz für den Kurs des Basiswerts, wenn möglich in der Währung von Basispreis und
  Barriere. Nur so lassen sich Kurs und Barriere vergleichen.
- `terms()` sind Art, Basispreis, Barriere, Bezugsverhältnis und Daten (`DerivativeTerms`), `type()` die Art allein.
- `lastDay()` ist der letzte Tag, der zählt: der letzte Handelstag, sonst der Bewertungstag, sonst die Fälligkeit.
  `daysLeft(heute)` zählt die Kalendertage bis dahin, `endless()` heißt: läuft ohne Ende.

## Die übrigen Fragen

- `focus(instrument)`: wie `find`, aber vor allen anderen Fragen. Für das, was gerade angesehen wird.
- `await(instrument, geduld)`: wartet auf die Antwort. Für Werkzeuge der Berater, nie auf dem JavaFX-Thread.
- `on(basiswert)`: alle Produkte auf diesen Basiswert, nach denen je gefragt wurde.
- `learn(schein, basiswert, terms)`: jemand weiß es sicher, etwa die Suche, die den Schein zum Basiswert gefunden hat.
- `choose(schein, basiswert)`: der Nutzer hat entschieden. Das überstimmt danach nichts mehr.

## Woher die Antworten kommen

1. Die Kategorie des Brokers sagt, ob das Wertpapier für sich steht (`ProductKinds`, die einzige Stelle dafür). Eine Firma,
   die das Programm selbst kennt (`CompanyDirectory`), ist eine Aktie, auch wenn der Broker sie nicht führt.
2. Die Produktseite nennt Basispreis, Barriere, Daten und den Basiswert, bei comdirect mit der ISIN im Link.
3. Steht dort nur ein Name, sucht der Broker danach. Passen mehrere, entscheidet der Nutzer.
4. ISIN und WKN der Aktie kommen aus den gemeinsamen Stammdaten (`InstrumentMasterData`), denn Analysten, Unternehmensdaten und
   Nachrichten finden sie nur damit. Fehlt die ISIN noch, wird am nächsten Tag wieder gefragt.

Es läuft immer nur ein Nachschlagen, denn eine Produktseite wird mit einem unsichtbaren Browser gelesen. Der Basiswert
wird für immer gemerkt (`research/product/links.json`), die Bedingungen werden aufgefrischt: täglich bei Produkten ohne
Ende, weil der Emittent Basispreis und Barriere jeden Tag anpasst, sonst wöchentlich, nach dem Verfall gar nicht mehr.

## Was im Protokoll steht

In der Demo ist alles sofort da. Ob es mit den echten Scheinen genauso geht, zeigt nach dem Login das Protokoll
(`~/.ai-trader/logs/aitrader-0.log`). Diese Zeilen schreibt `ProductLog`; was der Nutzer besitzt und was es wert ist, steht nie
darin.

| Zeile | Was sie sagt |
|---|---|
| `Demo Call (DEMOW1): Basiswert Demo Corp (DEMOA1), Call, Basispreis 110 USD, bis 19.06.2026, Kurs von Nasdaq (nach 3,4 s)` | Nachgeschlagen und vollständig: einmal je Schein, danach nur beim Auffrischen |
| `…, es fehlt: Börsenplatz, ISIN (nach 3,4 s)` | Ohne ISIN bleiben Analysten und Unternehmen leer, ohne Börsenplatz fehlt der Kurs der Aktie |
| `…: Basiswert nicht gefunden (nach 8,1 s), nächster Versuch in 2 min` | Weder der Broker noch die Produktseite nennt ihn |
| `…: Lage berechnet (nach 1,2 s)` | So lange dauerte es vom Klick bis zum Satz und zu den Zahlen, beim ersten Mal |
| `…: Für das Papier gibt es gerade keinen Kurs.` | Was der Rechnung fehlt, jeder Grund einmal |
| `Demo Corp (DEMOA1): Kurs von Tradegate, am eigenen Börsenplatz gibt es keinen aktuellen (nach 0,9 s)` | Ein anderer Handelsplatz springt ein, solange die Heimatbörse geschlossen ist |
| `…: 3 Nachfolger (nach 2,0 s)` | So lange suchte das Programm nach einem Ersatz |

## Wie es um einen Schein steht

`ProductSituations` (`application/product`) rechnet aus dem Kurs des Scheins, dem Kurs des Basiswerts und dem
Wechselkurs aus, wie es um ihn steht. Es ist die einzige Rechnung dafür; Fenster, Hinweise, Alarme und Berater nehmen sie.

```java
ProductSituations situations = context.research().find(ProductSituations.class).orElseThrow();

Subscription following = situations.follow(schein, situation -> …);   // mit den ersten Kursen, dann höchstens einmal je Sekunde
ProductSituation now = situations.now(schein);                        // einmal, wartet; nie auf dem JavaFX-Thread
ProductSituation bought = situations.now(schein, new Holding(stück, Optional.of(kaufkurs)));
```

Hält der Nutzer den Schein, steht alles in der Größe seiner Position, sonst für ein Stück, das man jetzt kauft
(`holding()` ist dann leer).

Mit langsamen Kursen wartet niemand vor einem leeren Fenster: Fehlt nach einer knappen halben Sekunde noch einer, meldet
`follow` schon einmal, was ohne Kurse feststeht, also Bedingungen, Restzeit und Bestand (`isLoading()`). Die volle Antwort
folgt, sobald beide Kurse da sind, spätestens nach fünf Sekunden mit dem, was dann bekannt ist. Findet sich kein
Handelsplatz für den Schein, etwa ohne Verbindung, wird alle zehn Sekunden wieder gesucht.

| Frage | Antwort in `ProductSituation` |
|---|---|
| Was ist er wert, was habe ich gewonnen? | `value()`, `profit()`, `profitShare()` |
| Was kostet jeder Tag, an dem nichts passiert? | `lossPerDay()`, `lossPerDayShare()`; negativ, wenn die Zeit für den Nutzer läuft |
| Wie lange noch? | `lastDay()`, `daysLeft()` |
| Wo muss die Aktie stehen? | `breakEven()`, `strike()`, `barrier()`, `cap()`, je mit Kurs und Abstand vom jetzigen Kurs |
| Was wird daraus bei −10, −5, +5, +10 %? | `outlook()` an den Tagen `outlookDays()`: heute, in zwei Wochen, am letzten Tag |
| Aktie bei 150 $, wo steht der Schein? Und umgekehrt? | `priceAt(aktie, tag)`, `valueAt(aktie, tag)`, `underlyingAt(schein, tag)` |
| Dasselbe für einen Kauf | `costAt(aktie, tag)`, `underlyingForCost(schein, tag)` |

- Jeder Betrag ist das, was ein Verkauf bringt, also zum Geldkurs. Nur `costAt` und `underlyingForCost` rechnen mit dem
  Briefkurs. Gebühren sind nicht abgezogen. Kauft gerade niemand, gibt es keinen Wert und keinen Gewinn, auch wenn ein
  Briefkurs da ist.
- Was nicht bekannt ist, ist leer, und `gap()` sagt in einem Satz, warum.
- Schläft die Heimatbörse der Aktie oder liefert sie verzögert, zählt der frischeste Kurs eines anderen Handelsplatzes,
  umgerechnet in die Währung des Basispreises (`MarketDataAggregation`). Sonst passten morgens der Kurs des Emittenten
  und der Schlusskurs aus New York nicht zusammen. Alle Plätze werden gleichzeitig gefragt, höchstens einmal in der Minute,
  und einer, der nicht antwortet, hält die anderen nicht auf. Die Seite des Scheins wird nur gelesen, wenn kein Platz einen
  Kurs kennt.

`ProductText` macht daraus Worte, überall dieselben:

- `title(link)`: „Discount-Call auf Demo Industrie AG“
- `describe(link)`: dasselbe mit Basispreis, Knock-out und letztem Tag, für Tooltips
- `sentence(situation)`: „Die Aktie muss bis 18. September noch 4,6 % steigen, damit du im Plus bist. Jeder Tag ohne
  Bewegung kostet dich etwa 0,96 €.“
- `sentences(situation)`: dieselben Sätze einzeln, der wichtigste zuerst, für Stellen, an denen nicht alle Platz haben
- `whatIf(situation, aktie, tag)`: „Aktie bei 110,00 € am 16. März: Der Schein ist dann etwa 1,37 € wert.“
- `order(situation, kauf, preis, bis)`: „Der Schein kostet etwa 1,20 €, wenn die Aktie heute bei 97,60 € steht. Am 20. März
  müsste sie dafür bei 99,10 € stehen.“
- `brief(link)`: „Discount-Call 78,00 €, bis 19.06.2026 (DEMO01)“, für Menüs und Listen mit mehreren Scheinen
- `kind(link)`: nur „Discount-Call 78,00 €“, wenn Tag und WKN schon daneben stehen

`ProductFigures.of(situation)` liefert dazu die benannten Zahlen („Zeitwert je Tag“, „Gewinnschwelle“, „Knock-out“, „Hebel“ …), je
mit Text, Erklärung für den Tooltip und Vorzeichen für die Farbe. Was sich nicht berechnen lässt, steht als „–“ da und sagt im
Tooltip, warum. Eine Tabelle oder ein Werkzeug nimmt diese Texte und schreibt keine eigenen.

### Was die Quartalszahlen aus einem Schein machen

Vor den Zahlen rechnen alle mit einem Sprung, und das macht einen Optionsschein teurer. Am nächsten Morgen ist dieser Aufschlag
weg, egal was die Firma gemeldet hat. Deshalb kann ein Call fallen, obwohl die Aktie gestiegen ist. `ReportOutcome` rechnet das aus:

```java
Optional<ReportOutcome> outcome = upcomingEvent.outcome(situation);          // ein Termin aus UpcomingEvents
ReportOutcome.of(situation, ersterTagMitReaktion, ueblicherSprungInProzent); // dasselbe ohne Termin
```

| Text | Beispiel |
|---|---|
| `sentence()` | „Erst wenn die Aktie danach um etwa 1 % steigt, ist der Schein mehr wert als jetzt.“ Vor einem Kauf: „Kaufst du vorher, muss die Aktie danach um etwa 1,5 % steigen, damit du im Plus bist.“ |
| `amounts()` | „jetzt 996 €, danach bei +6,9 % etwa 1.248 €, ohne Bewegung etwa 951 €, bei −6,9 % etwa 693 €“ |
| `rows()` | dieselben drei Fälle als Tabelle, mit dem Unterschied zu jetzt |
| `reason()` | warum er auch ohne Bewegung verliert; leer bei einem Schein, der das nicht tut |

- Der übliche Sprung ist der mittlere der letzten acht Berichte, also ist jeder zweite größer.
- Wie viel von der erwarteten Schwankung wegfällt, hängt vom Sprung und von der Restlaufzeit ab: Bis zum letzten Tag zählen die
  Quadrate aller Schwankungen zusammen, die des Berichtstags ist eine davon. Je kürzer der Schein läuft, desto mehr fällt weg, höchstens
  die Hälfte. Das ist eine Schätzung, und alle Sätze sagen „etwa“.
- Liegt der Knock-out in Reichweite, steht das zuerst da.
- Es gibt keine Antwort, wenn niemand den üblichen Sprung kennt, ein Kurs fehlt oder der Schein vorher ausläuft.

Die Rechnung steht im Ereigniskalender („Was das für dich heißt“), im Orderfenster, in der Meldung „Quartalszahlen in 3 Tagen“, in der
Positionsüberwachung und bei `product_read`.

## Die kleine Ansicht

`ProductView` (`demo.ui.fx.research.product`) zeigt das alles in jedem Fenster:

```java
ProductView product = ProductView.of(context.research(), ProductView.Size.SMALL);
column.getChildren().add(product);
product.show(instrument);      // bei jedem Wechsel; bei einer Aktie nimmt sie keinen Platz weg
product.close();               // mit dem Fenster
```

| Größe | Was zu sehen ist | Wo |
|---|---|---|
| `LINE` | nur, wie viel Zeit und Bewegung der Schein noch braucht, in höchstens drei Zeilen | Kurse, Vorschau der Watchlist: Fenster, die den Schein schon nennen |
| `SMALL` | der Satz mit den Kennzahlen | Depot, Handelsplan, Handelsideen, Ereigniskalender |
| `FULL` | dazu die Tabelle „was wäre, wenn“ und die Umrechnung zwischen Aktie und Schein in beide Richtungen | Karte „Lage des Scheins“, Aktienüberblick |

Es stehen immer nur ganze Sätze da. Reicht der Platz nicht für alle, stehen die übrigen im Tooltip (`ProductSentences`). Was ein
Schein einmal an Höhe gebraucht hat, behält er, damit darunter nichts springt, wenn ein Kurs eine Stelle mehr hat. Ist nichts
bekannt, nimmt `LINE` keinen Platz weg.

Passen mehrere Basiswerte, wählt der Nutzer den richtigen in `SMALL` und `FULL` gleich dort aus, einmal und für das ganze
Programm.

Als Karte neben dem Mauszeiger öffnet sie sich in jedem Rechtsklick-Menü mit „Lage des Scheins …“. Kennt niemand den
Basiswert, sucht der Nutzer ihn dort mit dem gewohnten Suchfeld; die Lupe neben dem Titel ändert ihn später.

## In Kursen der Aktie denken

Wer einen Schein handelt, denkt meist an einen Kurs der Aktie. Steht irgendwo ein Preis für den Schein, gehört der Kurs der Aktie
daneben und umgekehrt. Alles rechnet mit `ProductSituation`:

- **Order:** Neben Limit und Stop steht „Aktie 67,61“, unter Ziel und Stopp eine Zeile „Aktie bei“. Tippt der Nutzer den Kurs der
  Aktie, folgt der Preis des Scheins; tippt er den Preis, folgt der Kurs. Ein Kauf rechnet mit dem Briefkurs, ein Verkauf mit dem
  Geldkurs. Ein eingetippter Preis ändert sich nie von selbst, auch wenn die Kurse laufen. Lässt sich nichts rechnen, ist das Feld
  grau und der Tooltip sagt, warum. Bei einer Aktie ist davon nichts zu sehen.
- **Alarm:** Im Hinweis unter der Eingabe steht bei einem Schein „Noch 20 %, Aktie dann bei etwa 96,23 €“ und bei einer Aktie, auf
  die der Nutzer Scheine hält, „Noch 3,2 %, Discount-Call dann etwa 1,93 €“.
- **Handelsplan:** `PlanSizing` und `PlanOutlook` übersetzen Einstieg, Stopp und Ziel der Aktie in Preise des Papiers, samt Stückzahl,
  Verlust und Gewinn.
- **Karte „Lage des Scheins“:** „was wäre, wenn“ für einen Tag nach Wahl.

Zwei Bausteine nehmen einem Fenster das ab:

```java
// Felder neben den Preisen einer Order (demo.ui.fx.research.product)
UnderlyingPrices.of(context.research()).ifPresent(prices -> {
    row.getChildren().add(prices.beside(limit, () -> kauf));   // für jedes Feld mit einem Preis
    prices.show(instrument);                                   // bei jedem Wechsel
});

// ein Halbsatz hinter einem Preis (application/product)
OtherSide other = OtherSide.of(services, () -> Platform.runLater(this::refresh));
other.show(instrument);
other.words(preis, währung);   // „Aktie dann bei etwa 97,60 €“ oder „Discount-Call dann etwa 2,10 €“, sonst leer
```

## Marken im Chart der Aktie

`ProductLines` (`application/product`) meldet sich bei `PriceLines` als Quelle an. Wessen Marken zu sehen sind, hängt davon
ab, wem das Fenster gehört:

| Fenster | Marken von selbst |
|---|---|
| eines Scheins, das den Chart der Aktie zeigt | nur die dieses Scheins |
| der Aktie | die aller Scheine, die der Nutzer hält, und die des Scheins, von dem er zuletzt kam: im Rechtsklick-Menü „Zur Aktie …“ oder die Karte „Lage des Scheins“ |

Einen Schein nur in einem Fenster anzusehen hinterlässt im Chart der Aktie nichts. Die übrigen Scheine der Watchlists lassen
sich dazunehmen (siehe unten). Nach dem letzten Tag verschwinden die Marken von selbst.

- Basispreis, Höchstbetrag, Barriere oder Knock-out aus den Bedingungen, sofort
- die Gewinnschwelle am letzten Tag, nachgerechnet im Hintergrund, höchstens einmal je Minute; fehlen die Kurse für eine
  Weile, bleibt sie, wo sie war
- alles, was am Schein selbst als Linie gemeldet ist: Alarm, Order, Einstand, Stopp und Ziel stehen dort, wo die Aktie den
  Schein heute auf diesen Kurs bringt, etwa „Schein: Stopp 1,50 €“. Wer eine Linie meldet, muss dafür nichts tun. Zieht der
  Nutzer sie in der Aktie, bekommt ihre Quelle den Kurs des Scheins zurück; Orders lassen sich dort nicht ziehen.

Eigene Käufe und Verkäufe eines Scheins stehen im Chart der Aktie an der Zeitachse, bei der Kerze von damals (`TradeEvents`).

Sind es mehrere Scheine, steht die WKN davor. Zeigt der Chart eine andere Währung als der Basispreis, wird umgerechnet, und
die Linie nennt den ursprünglichen Kurs. „bei Kauf jetzt“ steht hinter der Gewinnschwelle, wenn der Nutzer den Schein hat, sein
Kaufkurs aber unbekannt ist.

Einzelne Scheine schaltet der Nutzer mit der rechten Maustaste unter „Marken im Chart“ dazu oder weg. Für einen Schein in
seinem eigenen Fenster gilt das nur dort, sonst in allen übrigen Charts der Aktie. Gespeichert wird nur, was vom Üblichen
abweicht (`research/product/settings.json`, `ProductMemory`): Ein verkaufter Schein nimmt seine Marken also mit.

Wer selbst einen Chart zu einem Schein zeichnet, nennt `PriceLines.lines(aktie, handelsplatz, schein)` als Drittes, wem das
Fenster gehört, und bekommt dieselben Marken.

Wie viele Linien ein Chart auch bekommt, die Kurse bleiben zu sehen (`PriceLineLayer`): Schilder auf einer Höhe stehen
nebeneinander, aber höchstens bis zur Mitte des Bildes, die übrigen erscheinen unter der Maus. Hat ein Kurs an der Preisachse
keinen Platz, weil dort schon einer steht, nennt ihn das Schild. Die Symbole der Muster liegen hinter den Schildern.

## Welche Fenster die Aktie hinter dem Schein zeigen

Wählt der Nutzer einen Schein, zeigen Nachrichten, Unternehmen (mit Analysten und Kennzahlen), Insidergeschäfte und
Strategien die Aktie dahinter. Kurse, Orderbuch, Börsenplätze und Order bleiben beim Schein. Der Chart beginnt mit dem Schein,
denn er wurde gewählt, und wechselt auf Knopfdruck zur Aktie. Welche Art wie
arbeitet, steht nur in `PanelKind`:

| Methode | Fenster |
|---|---|
| `aboutUnderlying()` | erzählt über das Unternehmen oder prüft Regeln an der Vergangenheit: immer die Aktie |
| `choosesUnderlying()` | beides ergibt Sinn, der Nutzer wechselt im Titel: der Chart |

Ein neues Fenster über das Unternehmen trägt sich in `aboutUnderlying()` ein und ist fertig. Den Rest erledigt der
gemeinsame Rahmen (`InstrumentPanelFrame` mit `ShownInstrument`): Er gibt dem Fenster in `selectionChanged` schon die
Aktie, bei zwei Scheinen auf dieselbe nur einmal, damit es nicht neu lädt. Einen Handelsplatz nennt er nur dem Fenster
„Unternehmen“; der Chart sucht sich den besten selbst (`HistoricalChartView.venueProperty`).

- **Das Instrument des Fensters bleibt der Schein.** Kürzel, Stern, Verknüpfung und Rechtsklick gehören ihm. Nur was das
  Fenster erzählt, ist die Aktie. Darum steht im Titel beides: „DEMO06 – Nachrichten: Demo Chemie AG“, im Tooltip „Demo
  Chemie AG, Basiswert von Call 70,00 €, bis 20.03.2026 (DEMO06)“ (`WindowTitle.Lead`). Auch `view_list` und `view_read` sagen
  es den Beratern.
- **Im Chart** steht hinter dem Kürzel der Knopf „⇄“ (`ProductSwap`). Er wechselt zur Aktie, nennt dann ihr Kürzel („⇄ DMC“)
  und führt zurück. Über der Liste der Handelsplätze steht so lange „Börsen von Demo Chemie AG“, damit niemand sie für Plätze
  des Scheins hält (`HistoricalChartView.setVenueOwner`). Die Wahl wird mit dem Fenster gemerkt (`ChartSettings.productPrices`, `ConfigureChart.productPrices`). Wählt der
  Nutzer im Chart der Aktie einen anderen Handelsplatz, bleibt der Platz des Scheins, wie er ist.
- **Noch unbekannt:** Das Fenster wartet mit „Der Basiswert wird nachgeschlagen.“ Weiß es niemand oder passen mehrere, fragt
  es „Worauf bezieht sich der Schein?“ (`UnderlyingQuestion`). Eine Antwort in einem Fenster gilt überall und für immer.
  Ein Chart, der auf die Aktie umgestellt ist, zeigt so lange den Kurs des Scheins.
- **Vor dem Login** zählt die Antwort vom letzten Mal, und der Chart zeigt die zuletzt gesehenen Kerzen der Aktie
  (`ChartMemory.lastVenue`).

Der Aktienüberblick zeigt Schein und Aktie selbst zusammen. Die Finder bekommen den Schein und fragen `ProductLinks`.

## Vom Schein zur Aktie und zurück

`ProductActions` steht im Rechtsklick-Menü jedes Wertpapiers (`InstrumentActions`, Platz 50): bei einem Schein „Zur Aktie …“
und „Lage des Scheins …“, bei einer Aktie „Deine Scheine“ und im Chart „Marken im Chart“. Aus einer Liste heraus wechselt die
Auswahl für alle Fenster, die ihr folgen, im Fenster eines Wertpapiers nur dieses. Der Chart eines Scheins wechselt dabei
nur, wessen Kurs er zeigt.

## Was der Nutzer hält

`Holdings` (`application/product`) sagt, was in welcher Menge und zu welchem Kaufkurs da ist. Alle Rechnungen hier fragen nur
diese eine Stelle: `context.research().find(Holdings.class)`. Es ist immer das Konto, das der Nutzer in den Fenstern gewählt
hat, also das Depot der Bank oder das [Übungskonto](uebungskonto.md). Beide werden nie zusammengezählt. Wechselt er das
Konto, rechnet `follow` von selbst neu.
`account()` sagt, welches Konto das ist, und ist leer, solange es noch nicht gelesen wurde. Der Kaufkurs ist der Einstand
je Stück, im Übungskonto also mit der Gebühr des Kaufs, so wie ihn auch das Depotfenster zeigt.

## Nachfolger

Läuft einem Schein die Zeit davon oder kommt der Knock-out nahe, schlägt `ProductSuccessors` (`application/product`) vor, was
an seine Stelle treten kann, und rechnet aus, was der Wechsel kostet und wann er sich lohnt.

```java
ProductSuccessors successors = context.research().find(ProductSuccessors.class).orElseThrow();

Subscription search = successors.find(situation, answer -> …);          // sofort zurück, meldet sich bei jedem neuen Fund
Answer answer = successors.await(situation, Duration.ofSeconds(30));    // wartet; für Berater, nie auf dem JavaFX-Thread
```

- Gesucht wird mit der einen Suche aller Produkte (`FittingProducts`): dieselbe Art auf denselben Basiswert, der letzte Tag
  mindestens 30 Tage später, eine Knock-out-Schwelle mindestens so weit weg wie jetzt und nie näher als 7,5 %.
- Vorgeschlagen werden höchstens drei, die sich in Basispreis oder Laufzeit merklich unterscheiden, der beste zuerst.
- `due(situation)` sagt, ob es Zeit ist: letzter Tag in höchstens 30 Tagen, 1,5 % Verlust am Tag oder 5 % bis zum Knock-out.
- Ein `Successor` trägt seine eigene `ProductSituation` in der Stückzahl, die der Erlös aus dem Verkauf nach beiden Gebühren
  bezahlt. Hält der Nutzer nichts, gibt es nur die Vorschläge für ein Stück; lässt sich nichts vergleichen, sagt `gap()` warum.

`ProductSwitch` (`domain/product`) vergleicht beide Wege am letzten Tag des alten Scheins, bei Papieren ohne Ende in zwei
Wochen: `cost()` sind beide Gebühren und die Spanne des neuen Papiers, `kept(aktie)` und `changed(aktie)` das Geld danach,
`keepingBetter()` die Kurse der Aktie, bei denen Halten mehr bringt. Die Gebühr eines späteren Verkaufs ist nicht enthalten.
Kennt die [Preisliste](../domain/gebuehren.md) keine Gebühr, zählt die übliche Annahme und heißt „geschätzt“. `SwitchText` macht daraus zwei Sätze:

> Der Wechsel kostet etwa 16,34 €: 10,00 € Gebühren und 6,34 € Spanne. Halten bringt nur mehr, wenn die Aktie am 22. März
> über 106,51 € (+6,5 %) steht.

In der Karte „Lage des Scheins“ steht das unter „Nachfolger“ (`ProductSuccession`). Ist es Zeit, klappt der Abschnitt von
selbst auf und sucht, sonst mit einem Klick. Die Tabelle „was wäre, wenn“ bekommt dann die Spalte „mit Wechsel“; fett ist, was
mehr bringt. „Verkaufen“ und „Kaufen“ füllen nur die Order aus, im Konto, das gerade gewählt ist (`ProductOrders`). Ist der
alte Schein verkauft, bietet eine Meldung den Kauf des Nachfolgers an.
„Mehr …“ öffnet das Fenster der [Suche](../oberflaeche/derivate-finden.md) mit denselben Grenzen (`ProductSuccessors.request`).

## Was die Berater dazu können

`ProductTools` (`application/product`) sind drei Werkzeuge des Themas `product`. Sie lesen dieselben Dienste wie die Fenster, ein
Modell rechnet also nie selbst. Ein Papier nennen sie mit Name, WKN oder ISIN; nennt das Modell die Aktie, sind die Scheine des
Nutzers darauf gemeint, ohne Angabe alle, auch die im Übungskonto.

| Werkzeug | Antwortet auf |
|---|---|
| `product_read` | Wie steht mein Schein da? Bedingungen, Bestand, der Satz zur Lage, nächste Quartalszahlen und was sie aus dem Schein machen, Kennzahlen, „was wäre, wenn“ |
| `product_what_if` | Was wird daraus, wenn die Aktie 5 % fällt (`change_percent`) oder bei 95 € steht (`price`)? Und wo muss sie stehen, damit der Schein 2 € bringt (`product_price`)? |
| `product_switch` | Halten, verkaufen oder wechseln? Die drei Wege nebeneinander, mit bis zu drei Nachfolgern und den Kosten |

Mit `show` legt der Berater dem Nutzer die Karte „Lage des Scheins“ auf den Bildschirm. Keines der Werkzeuge füllt eine Order aus.

Im leeren Eingabefeld des Beraterfensters stehen Fragen zu dem Schein, den der Nutzer gerade ansieht, in der Watchlist oder im
Depot doppelt angeklickt oder mit „Berater fragen“ angehängt hat: „Aktie fällt?“ und „Halten oder wechseln?“, bei einem Schein, den er
nicht hat, „Gibt es Besseres?“. Die Worte richten sich nach dem Papier: Bei einem Put heißt es „Aktie steigt?“, bei einem Turbo auf
einen Index „Index fällt?“ (`ProductQuestions`). Der Berater bekommt mit der Frage die Bedingungen und die WKN.

## Hinweise zu eigenen Scheinen

`ProductWatch` (`application/product`) sieht einmal in der Minute nach, was nur bei Scheinen vorkommt, und meldet sich über
`Notifications` ([Meldungen](kursalarme.md#meldungen)). Es zählt immer beides, das Depot der Bank und die eigenen
Übungskonten, egal welches gerade gewählt ist; hinter einem Schein aus einem Übungskonto steht „(Übung)“.

| Anlass | Karte | Einstellung, Vorgabe |
|---|---|---|
| Der letzte Tag rückt näher | „Noch 10 Tage: Call auf Demo Chemie AG“ mit dem Satz zur Lage | 30, 10 und 3 Tage vorher |
| Der Zeitwert schmilzt schnell | „Zeitwert schmilzt: …“ mit dem Verlust je Tag in Euro und Prozent | ab 1,5 % am Tag |
| Quartalszahlen vor dem letzten Tag | Termin, üblicher Kurssprung und [was der Schein danach bringt](#was-die-quartalszahlen-aus-einem-schein-machen): nach oben, nach unten und ohne Bewegung | 3 Tage vorher |
| Niemand stellt einen Geldkurs | „Kein Geldkurs: …“; bleibt stehen, bis es wieder einen gibt | an, nach 5 Minuten in der Handelszeit |
| Der Knock-out ist nah | ein gewöhnlicher [Kursalarm](kursalarme.md) der Art `knock_out`, mit Linie im Chart der Aktie | ab 5 % Abstand |

- Jeder Anlass kommt genau einmal, auch nach einem Neustart. Wer 30 Tage vorher nicht am Rechner war, hört es beim nächsten
  Start. Betrifft ein Anlass mehr als zwei Scheine zugleich, steht alles auf einer Karte.
- Ein Klick öffnet die Karte „Lage des Scheins“, bei mehreren Scheinen das Depot. Läuft die Zeit davon, führt der Knopf
  „Wechseln“ in der Meldung gleich zu den [Nachfolgern](#nachfolger).
- Alle Einstellungen stehen im Einstellungsfenster unter „Meldungen“, Karte „Deine Scheine“. Sie gelten ab dem nächsten Blick.
- `KnockOutAlarms` setzt den Alarm einmal je Schein, ohne eigene Karte (`AlertDesk.addUnasked`); er steht in der Liste mit „Depot“
  unter „Von“. Löscht ihn der Nutzer, bleibt er weg; ändert er ihn, gehört er ihm. Wird der Schein verkauft, verschwindet der
  Alarm. Hat er ausgelöst und der Kurs sich wieder entfernt, wacht er erneut.
- Was schon gesagt wurde, steht in `ProductMemory` (`research/product/settings.json`).

In der Demo liegt dafür immer ein Call im Depot, der in knapp drei Wochen ausläuft (`DemoDerivatives.LAST_WEEKS`).
