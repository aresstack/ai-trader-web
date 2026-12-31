# Optionsscheine und Zertifikate finden

Die Fenster „Optionsscheine“ und „Zertifikate“ haben zwei Ansichten. Umgeschaltet wird rechts neben den Reitern
(`ViewBox`), das Fenster merkt sich die Wahl:

- **Ganze Liste** (damit beginnt es): alle Papiere zur Aktie, gefiltert nur nach dem, was der Nutzer selbst einstellt.
- **Vorschläge**: Wer nur einen Satz im Kopf hat („Die Aktie steigt in drei Monaten um zehn Prozent“), findet das passende
  Papier und sieht, was es im schlechten Fall kostet.

Die Vorschläge sind mit Absicht eine Auswahl: Laufzeit und Basispreis passen zur Erwartung, gelesen wird je Frage eine Seite der
Bank, und was keinen Kurs hat, lässt sich nicht bewerten. Ob es ein bestimmtes Papier gibt, beantwortet nur die ganze Liste.
Zeigt jemand die Suche vor, etwa eine Lektion (`FinderDesk.rehearse`), stehen die Vorschläge vorn.

## Vorschläge

| Teil | Inhalt |
| --- | --- |
| Reiter | je Reiter eine Suche; davor die Kette, dahinter das Plus für die nächste |
| Leiste | der Satz: steigt, fällt oder bleibt gleich, auf welchen Kurs, bis wann, mit welchem Stopp; dazu Einsatz und Risiko aus „Mein Handel“, Produktart, Emittent |
| Liste | je Zeile ein Papier: was herauskommt, wenn das Ziel erreicht wird, im schlechten Fall und wenn nichts passiert, und ab welchem Kurs man im Plus ist |
| Chart | die Aktie bis heute, der übliche Schwankungsraum, Ziel und Stopp zum Ziehen, die Marken des gewählten Papiers |
| Unten | das gewählte Papier in Worten, was dagegen spricht, und wohin es weitergeht: Üben, Kaufen, Alarm, Watchlist, Chart, Seite der Bank |
| Auszahlungsbild | Gewinn oder Verlust über dem Kurs der Aktie, für das gewählte Papier, die festgehaltenen und die Aktie selbst |
| Kennzahlen | Basispreis, Restlaufzeit, Innerer Wert, Omega, Barriere, Kupon … unter den Namen des Lexikons, nur was für diese Art etwas bedeutet |

- **Sofort gefüllt.** Die Vorgaben kommen aus „Mein Handel“ und aus der Schwankung der Aktie: übliche Haltedauer, ein Ziel,
  das der Kurs in dieser Zeit oft erreicht, ein Stopp, eine Stückzahl, bei der der schlechte Fall höchstens das erlaubte
  Risiko kostet. Der Emittent ist der zuletzt gewählte.
- **Zahl, Einheit, Rechenwert** (`LevelField`). Bei Kursziel und Stopp steht im Feld nur die Zahl des Nutzers, daneben die Wahl, was
  sie bedeutet (Kurs, Prozent, automatisch, beim Stopp auch „ohne“), und dahinter unveränderlich, was daraus folgt: „510 $ = +8,2 %“
  oder „+12,5 % = 530,12 $“. Wer die Einheit wechselt, behält den Wert. Prozent bleiben Prozent, auch wenn der Kurs weiterläuft;
  im Chart gezogen ist es ein Kurs.
- **Automatisch ist sichtbar.** Ein geleertes Feld bleibt leer, daneben steht „automatisch“ und der Wert, mit dem gerechnet wird. Hat
  der Kurs ein eigenes Ziel schon erreicht, steht das ebenfalls da.
- **Berater und Lektionen** lesen Feld, Einheit und Rechenwert in einem, z. B. „510 $ (+8,2 %)“ (`AdvisorMay.means`), und dürfen
  „+10 %“, „212“ oder „ohne“ eintragen.
- **Beide Fenster, ein Satz.** Was zu einer Aktie gesagt wurde, gilt für Optionsscheine und Zertifikate und bleibt für diese
  Aktie, bis das Programm endet. Zwei Fenster derselben Art nebeneinander sind dagegen zwei Suchen, siehe
  [Reiter](#reiter-mehrere-suchen-in-einem-fenster).
- **Haken und Ausrufezeichen.** Der Haken heißt: Alle Faustregeln (`domain.finder.ProductRules`) sind eingehalten. Beim
  Ausrufezeichen steht unten, welche nicht.
- **Eine Art, viele Arten.** Bei einer Art ist es eine einfache Liste. Bei mehreren steht von jeder das Beste, darunter die
  nächsten; „27 weitere“ öffnet alle.
- **Scheine und Zertifikate als Auswahl.** Steht im Fenster ein Schein, sucht es Papiere zu dessen Aktie (`ProductLinks`).
- **Index.** Kurse stehen in Punkten, Beträge in Euro. Die Aktie zum Vergleich entfällt.
- **Schmal und niedrig.** Der Chart steht ab 760 Pixel Breite neben der Liste, sonst ab 520 Pixel Höhe darüber, sonst öffnet
  ihn der Knopf neben dem Kursziel. Auszahlungsbild und Kennzahlen stehen im Fenster, wo Platz ist, sonst auf einer Karte
  daneben, die beim Blättern in der Liste offen bleibt. In einem niedrigen Fenster bleibt unten eine Zeile.

## Reiter: mehrere Suchen in einem Fenster

Die Kette vor dem Namen sagt, ob der Reiter mitgeht (`WindowTabs`, Regeln in
[Arbeitsflächen und Befehle](../architecture/workspace-and-commands.md)):

- **Verknüpft** (Vorgabe): Der Reiter zeigt die Aktie des Fensters, das vorn ist, oder die in der Watchlist gewählte.
- **Durchgestrichen** (ein Klick auf die Kette): Der Reiter bleibt bei seiner Aktie. Von selbst geht kein neuer auf; das Plus öffnet
  den nächsten, wieder verknüpft. Die Kette im Titel des Fensters ist die des vorderen Reiters.
- **Jeder Reiter ist eine eigene Suche.** Er behält Aktie, Satz, Produktart, gewähltes Papier, Ansicht und alle Kriterien der Bank.
  Zurückschalten zeigt alles sofort wieder, ohne neue Frage. Ein neuer Reiter beginnt mit dem, was im vorderen steht.
- **Zwei Suchen nebeneinander:** Man zieht einen Reiter heraus. Er nimmt seine Suche mit und kommt genauso zurück, siehe
  [Reiter herausnehmen](reiter.md). Sobald in einem der beiden Fenster etwas gesagt oder gewählt wird, bleibt das andere bei
  seinem Satz und seinen Produktarten. Fenster für die andere Art und der Produktvergleich richten sich nach dem, in dem
  zuletzt gearbeitet wurde.
- **Was ein anderes Fenster sucht**, bekommt einen eigenen Reiter im offenen Fenster, damit die Suche des Nutzers stehen bleibt; sind
  mehrere offen, in dem, das am weitesten vorn liegt. Dieselbe Frage noch einmal bringt denselben Reiter nach vorn.
- **Nach einem Neustart** sind die Reiter mit ihren Aktien wieder da; der Satz beginnt mit den Vorgaben.

## Was wäre, wenn

Das Auszahlungsbild beginnt mit der Erwartung: Kurs und Tag aus der Leiste, Schwankung wie heute. Ein Klick ins Bild fragt
nach einem anderen Kurs, die Linien darunter nach einem anderen Tag oder einer anderen Schwankung. Darüber steht für jedes
Papier, was es dann bringt. Der Knopf rechts oben führt zurück zur Erwartung. Liste und Bild rechnen mit demselben Kern
(`DerivativeAnalysis.purchase`), darum stehen am Ziel in beiden dieselben Beträge.

- **Bis zu fünf Papiere.** Der Ring am Ende der Zeile (oder „Im Auszahlungsbild behalten“ im Menü der Zeile) hält ein Papier
  im Bild fest. Es behält seine Farbe, bis es wieder herausgenommen wird, und steht im Fenster für Optionsscheine, in dem für
  Zertifikate und im Produktvergleich. Das gewählte Papier ist immer dabei, die Aktie selbst immer grau.
- **Rechenweg.** `ProductPurchase.sell(kurs, tag, schwankung)` sagt, was der Kauf dann wert ist, nach Spanne und Gebühren.
  Eine Barriere zählt für jeden Kurs, der auf dem Weg dorthin berührt würde. `Payoff.frame(...)` legt den Ausschnitt fest,
  `Payoff.line(...)` eine Linie.

## Produktvergleich: bis zu fünf Papiere nebeneinander

Das Fenster „Produktvergleich“ stellt Papiere Spalte neben Spalte, darunter oder daneben ihr Auszahlungsbild, und sagt in einem
Satz, welches wofür am besten ist („Kommt es wie erwartet, bringt … am meisten. Kommt es anders, verlierst du mit … am
wenigsten.“). Erwartung, Einsatz und Farben sind dieselben wie in den beiden Suchfenstern.

- **Sofort gefüllt.** Zuerst steht da, was der Nutzer gewählt hat: das Papier, mit dem das Fenster geöffnet wurde, die mit dem
  Ring festgehaltenen, das zuletzt angesehene. Bis drei füllen Vorschläge auf, jeder von einer anderen Art
  (`application.finder.VariedChoice`); unter ihrem Namen steht „Vorschlag“.
- **Ab der ersten Änderung gehört die Auswahl dem Nutzer.** Nimmt er eins mit dem Kreuz heraus oder holt er mit dem Plus eins dazu,
  kommt nichts mehr von selbst. Andere Aktie, andere Erwartung: Die Zahlen ändern sich, die Auswahl bleibt bei ihrer Aktie.
- **Die Zeilen** (`Question`) sind die Spalten der Liste, dazu die Kennzahlen des Lexikons. Der beste Wert einer Zeile ist fett. Was auf
  ein Papier nicht zutrifft, bleibt leer.
- **Auswählen.** Ein Klick in eine Spalte oder die Pfeiltasten wählen ein Papier: Im Bild tritt seine Linie hervor, unten steht es in
  Worten mit „Üben“ und „Kaufen“.
- **Eng.** Wird es schmal, weicht zuerst die Spalte der Aktie, dann rückt das Bild unter die Tabelle oder auf eine Karte daneben.
- **Preise.** Vorschläge kommen aus der Suche, festgehaltene Papiere werden einzeln frisch bewertet (`FittingProducts.value`). Was
  gerade keinen Kurs hat oder sich nicht berechnen lässt, behält seine Spalte und sagt den Grund.

Geöffnet wird es aus dem Fenstermenü, mit dem Knopf im Auszahlungsbild der Suche, mit „Mit anderen Scheinen vergleichen“ im
Aktienüberblick und aus den Treffern der Bank („Vergleichen“ im Menü der Zeile, auch für mehrere markierte).

## Ganze Liste

Jedes Kriterium, nach dem die Bank suchen kann, und alle ihre Treffer.

- **WKN, ISIN** findet ein einzelnes Papier, egal was sonst gesetzt ist; die übrigen Kriterien treten so lange zurück. Weil die Suche
  der Bank keine Nummer annimmt, sagt die Produktseite, was es ist, und die Liste wird nach genau diesem Basispreis und dieser
  Fälligkeit gefragt (`application.finder.ProductByNumber`). Fehlt das Papier dort, wird es trotzdem gezeigt, mit den Angaben
  seiner Seite, und die Zeile über der Liste sagt „fehlt in der Liste von comdirect“.
- **Basispreis, Schwelle und Cap gelten für ihre Aktie.** Beim Wechsel der Aktie sind sie leer und kommen mit ihr zurück; ein
  Basispreis einer anderen Aktie ließe die Liste sonst leer. Alles andere gilt für jede Aktie.
- **Ohne Treffer** steht da, was gesucht wird, mit „Zurücksetzen“.

- **Die Liste lädt von selbst**, beim Öffnen und nach jeder Änderung: 0,2 Sekunden nach einer Auswahl, 0,45 Sekunden nach dem
  Wechsel der Aktie, nie zwei Fragen zugleich. Einen Knopf „Suchen“ gibt es nicht. Links steht ein Fortschritt, solange
  gefragt wird; die alte Liste bleibt so lange stehen.
- **Felder in Spalten** (`ui.FieldGrid`). Das Formular ist das der Bank (`FinderForm`): Bekommt es dort ein Feld dazu, steht es
  hier auch. Was die Bank hinter „Mehr Kriterien“ hat, klappt hier unter demselben Namen auf.
- **Der Emittent gilt für jede Suche**, auch für die nach der Erwartung; „Kriterien zurücksetzen“ lässt ihn stehen.
- **Trefferliste.** Spalten und Reihenfolge kommen von der Bank, sortiert wird bei ihr. Wird es eng, weichen zuerst die
  Spalten, die für diese Art am wenigsten sagen. Doppelklick öffnet den Chart; Kaufen, Vergleichen, Handelsplan, Alarm und
  Watchlist stehen im Menü der Zeile; ziehen lässt sie sich auch.
- **Zeile über der Liste.** Treffer, Uhrzeit der Preise, ein Kreuz zum Zurücksetzen (nur wenn etwas gesetzt ist) und der Pfeil,
  der die Felder einklappt. Eingeklappt steht dort, was gesetzt ist. In einem niedrigen Fenster (unter 420 Pixel) sind sie von
  selbst eingeklappt, bis der Nutzer es anders wählt.
- **Vorgaben.** „⋯ → Kriterien als Standard merken“ merkt sich die Felder je Zertifikateart; damit beginnt jede neue Suche.
  Einstellungen → Firmen und Derivate zeigt sie in Worten.

`application.DerivativeFinder` hält die letzten 80 Seiten der Bank; Zurückschalten zeigt sie sofort. Älter als fünf Minuten,
wird beim nächsten Hinsehen neu gefragt.

## Von Aktie zu Aktie

Wechselt die Aktie, steht sofort da, was zu ihr zuletzt gefunden wurde, mit der Uhrzeit dieser Preise. Neu gefragt wird erst,
wenn sie älter als fünf Minuten sind, und nur für die Aktie, bei der man bleibt: Wer schnell von Aktie zu Aktie geht, löst
nicht für jede eine Suche aus (`ProductFinderView`: 0,45 Sekunden Ruhe). `FinderDesk` merkt sich die letzten 60 Antworten nach Aktie, Erwartung,
Produktart, Emittent und den Angaben aus „Mein Handel“; darunter hält die Suche die Listen der Bank fest (`FinderRows`).

## Das Fenster von anderswo öffnen

```java
context.research().find(FinderDesk.class).ifPresent(desk -> desk.open(
        FittingProducts.Request.usual(share, View.RISES).of(ProductFamily.WARRANT)
                .within(new FittingProducts.Limits(LocalDate.of(2026, 9, 18), null, 0.15))));
```

`open(request)` sucht nach dieser Aktie, Erwartung, Produktart und in diesen Grenzen: endet nach diesem Tag, höchstens dieser
Hebel, mindestens so weit weg von der Schwelle. Ist das Fenster offen, bekommt die Suche dort einen eigenen Reiter, sonst geht
es auf. `open(request, schein)` sucht Nachfolger für einen Schein: Er
steht als erste Zeile in der Liste („Bisher: Call 70 bis 20.03.26“), gerechnet mit
derselben Erwartung und demselben Einsatz wie die anderen, und bleibt dort, wie
auch immer sortiert ist. Solange sein Kurs unterwegs ist, ist die Zeile leer. Die
Grenzen stehen als kleine Marke in der Leiste; ein Klick darauf zeigt wieder alles. Auf dem JavaFX-Thread aufrufen.

Wer nur die Papiere braucht und kein Fenster, fragt den Dienst dahinter: `context.research().find(FittingProducts.class)`,
siehe [P3 Derivate](../trading-system/packages/p3-derivate.md).

## Was die Berater dazu können

`FinderTools` (`application/product`) sind zwei weitere Werkzeuge des Themas `product`, siehe auch
[Schein und Basiswert](../architecture/schein-und-basiswert.md#was-die-berater-dazu-können). Sie fragen denselben Dienst wie die
Fenster und sagen dieselben Sätze.

| Werkzeug | Antwortet auf |
|---|---|
| `product_find` | „Such mir einen Call auf SAP bis Juni mit Hebel 5“: die besten Papiere mit Kosten, Gewinn am Ziel, schlechtem Fall und dem, was dagegen spricht. Was der Nutzer offen lässt, füllt das Programm. „Hebel“ heißt, um wie viel Prozent sich das Papier bei 1 % der Aktie bewegt; gezeigt wird, was höchstens 30 % daneben liegt, sonst das Nächste |
| `product_compare` | „Welcher von denen ist besser?“: zwei bis fünf Papiere auf dieselbe Aktie, für dieselbe Erwartung und dasselbe Risiko |

Mit `show` öffnet der Berater die Suche mit derselben Frage in einem eigenen Reiter oder stellt die Papiere im Produktvergleich
nebeneinander. Keines der Werkzeuge füllt eine Order aus.

## Wo was steht

| Klasse (`demo.ui.fx.research.finder`) | Aufgabe |
| --- | --- |
| `FinderDesk` | was zu welcher Aktie gesagt, gefunden und festgehalten wurde, für alle Fenster gemeinsam; öffnet das Fenster von außen |
| `FinderDesk.Voice` | was in einem Fenster gesagt und gewählt wird, und wann ein zweites daneben für sich bleibt |
| `ProductFinderView` | die Suche nach der Erwartung: folgt der Aktie, fragt den Dienst, legt Liste, Chart und Text an ihren Platz |
| `panel.DerivativeFinderPanel` | das Fenster mit seinen Reitern: welche Suche vorn ist, was die anderen behalten (`ProductFinderView.Stand`) und was ein Reiter in ein anderes Fenster mitnimmt |
| `ExpectationBar`, `SentencePane`, `LevelField`, `SayField`, `KindBox` | die Leiste, deren Zeilen beim Suchen nicht springen; ein Feld versteht „212“, „+10 %“, „3 Monate“, „Ende Juni“, „30.3.“ (`application.finder.OpinionText`) |
| `ProductTable`, `ProductRow` | die Liste |
| `TargetChart` | der Chart mit Ziel und Stopp |
| `ProductPane`, `HandOver` | das gewählte Papier in Worten und die Wege zu Order, Übungskonto, Alarm, Watchlist, Chart |
| `PayoffView` mit `PayoffChart`, `PayoffLegend`, `AskLine` | das Auszahlungsbild und „was wäre, wenn“ |
| `ProductFigures`, `application.finder.KeyFigures` | die Kennzahlen |
| `Companion` | die Karte neben dem Fenster, wenn darin kein Platz ist |
| `ViewBox` | die Wahl zwischen ganzer Liste und Vorschlägen |
| `CriteriaView` mit `CriteriaForm`, `CriteriaHits`, `CriteriaMemory` | die ganze Liste: das Formular der Bank in Spalten, ihre Trefferliste, was davon gemerkt wird |
| `FormLine` | wie ein Feld der Bank hier heißt und was es in Worten sagt |
| `ComparisonView` | das Fenster „Produktvergleich“: stellt die Auswahl zusammen, fragt nach Vorschlägen und frischen Preisen |
| `Lineup`, `ShareRoom` | welches Papier an welchem Platz und in welcher Farbe steht; was zu einer Aktie in allen Fenstern gilt |
| `ComparisonSheet`, `ComparisonTable`, `Question` | die Zeilen mit dem besten Wert, und die Tabelle, die sie zeigt |
| `application.finder.ComparisonText`, `PriceVerdict` | der Satz „welches ist wofür am besten“; günstig, üblich oder teuer |
| `FinderPresentation`, `ComparisonPresentation` | was die Berater sehen und zeigen: Kursziel, Auszahlungsbild, jede Kennzahl unter ihrem Namen, auch die eines anderen Papiers der Liste |
| `application.finder.AnswerText` | alle Sätze; dieselben für Fenster, Vorschläge und Berater |
| `domain.finder.ProductNames` | wie ein Papier heißt |

**Eine Produktart ergänzen:** in `domain.finder.ProductFamily` mit einem Satz, wofür sie gut ist, und einem, worauf man achten
muss. Auswahl, Liste und Erklärungen lesen beide von dort.
