# Optionsscheine und Zertifikate finden

Wer nur einen Satz im Kopf hat („Die Aktie steigt in drei Monaten um zehn Prozent“), findet in den Fenstern
„Optionsscheine“ und „Zertifikate“ das passende Papier und sieht, was es im schlechten Fall kostet. Die Kriterien der
Bank braucht er dafür nicht; sie stehen hinter dem Trichter „Alle Kriterien“.

## Was das Fenster zeigt

| Teil | Inhalt |
| --- | --- |
| Leiste | der Satz: steigt, fällt oder bleibt gleich, auf welchen Kurs, bis wann, mit welchem Stopp; dazu Einsatz und Risiko aus „Mein Handel“, Produktart, Emittent |
| Liste | je Zeile ein Papier: was herauskommt, wenn das Ziel erreicht wird, im schlechten Fall und wenn nichts passiert, und ab welchem Kurs man im Plus ist |
| Chart | die Aktie bis heute, der übliche Schwankungsraum, Ziel und Stopp zum Ziehen, die Marken des gewählten Papiers |
| Unten | das gewählte Papier in Worten, was dagegen spricht, und wohin es weitergeht: Üben, Kaufen, Alarm, Watchlist, Chart, Seite der Bank |
| Auszahlungsbild | Gewinn oder Verlust über dem Kurs der Aktie, für das gewählte Papier, die festgehaltenen und die Aktie selbst |
| Kennzahlen | Basispreis, Restlaufzeit, Innerer Wert, Omega, Barriere, Kupon … unter den Namen des Lexikons, nur was für diese Art etwas bedeutet |

- **Sofort gefüllt.** Die Vorgaben kommen aus „Mein Handel“ und aus der Schwankung der Aktie: übliche Haltedauer, ein Ziel,
  das der Kurs in dieser Zeit oft erreicht, ein Stopp, eine Stückzahl, bei der der schlechte Fall höchstens das erlaubte
  Risiko kostet. Der Emittent ist der zuletzt gewählte.
- **Grau und schwarz.** Was das Programm eingesetzt hat, steht grau in der Leiste, was der Nutzer gesagt hat, schwarz. Ein
  leeres Feld heißt: wieder die Vorgabe.
- **Beide Fenster, ein Satz.** Was zu einer Aktie gesagt wurde, gilt in beiden Fenstern und bleibt für diese Aktie, bis
  das Programm endet.
- **Haken und Ausrufezeichen.** Der Haken heißt: Alle Faustregeln (`domain.finder.ProductRules`) sind eingehalten. Beim
  Ausrufezeichen steht unten, welche nicht.
- **Eine Art, viele Arten.** Bei einer Art ist es eine einfache Liste. Bei mehreren steht von jeder das Beste, darunter die
  nächsten; „27 weitere“ öffnet alle.
- **Scheine und Zertifikate als Auswahl.** Steht im Fenster ein Schein, sucht es Papiere zu dessen Aktie (`ProductLinks`).
- **Index.** Kurse stehen in Punkten, Beträge in Euro. Die Aktie zum Vergleich entfällt.
- **Schmal und niedrig.** Der Chart steht ab 760 Pixel Breite neben der Liste, sonst ab 520 Pixel Höhe darüber, sonst öffnet
  ihn der Knopf neben dem Kursziel. Auszahlungsbild und Kennzahlen stehen im Fenster, wo Platz ist, sonst auf einer Karte
  daneben, die beim Blättern in der Liste offen bleibt. In einem niedrigen Fenster bleibt unten eine Zeile.

## Was wäre, wenn

Das Auszahlungsbild beginnt mit der Erwartung: Kurs und Tag aus der Leiste, Schwankung wie heute. Ein Klick ins Bild fragt
nach einem anderen Kurs, die Linien darunter nach einem anderen Tag oder einer anderen Schwankung. Darüber steht für jedes
Papier, was es dann bringt. Der Knopf rechts oben führt zurück zur Erwartung. Liste und Bild rechnen mit demselben Kern
(`DerivativeAnalysis.purchase`), darum stehen am Ziel in beiden dieselben Beträge.

- **Bis zu fünf Papiere.** Der Ring am Ende der Zeile (oder „Im Auszahlungsbild behalten“ im Menü der Zeile) hält ein Papier
  im Bild fest. Es behält seine Farbe, bis es wieder herausgenommen wird, und steht im Fenster für Optionsscheine und in dem
  für Zertifikate. Das gewählte Papier ist immer dabei, die Aktie selbst immer grau.
- **Rechenweg.** `ProductPurchase.sell(kurs, tag, schwankung)` sagt, was der Kauf dann wert ist, nach Spanne und Gebühren.
  Eine Barriere zählt für jeden Kurs, der auf dem Weg dorthin berührt würde. `Payoff.frame(...)` legt den Ausschnitt fest,
  `Payoff.line(...)` eine Linie.

## Von Aktie zu Aktie

Wechselt die Aktie, steht sofort da, was zu ihr zuletzt gefunden wurde, mit der Uhrzeit dieser Preise. Neu gefragt wird erst,
wenn sie älter als fünf Minuten sind, und nur für die Aktie, bei der man bleibt: Wer die Watchlist durchklickt, löst keine
Suchen aus (`ProductFinderView`: 0,45 Sekunden Ruhe). `FinderDesk` merkt sich die letzten 60 Antworten nach Aktie, Erwartung,
Produktart, Emittent und den Angaben aus „Mein Handel“; darunter hält die Suche die Listen der Bank fest (`FinderRows`).

## Das Fenster von anderswo öffnen

```java
context.research().find(FinderDesk.class).ifPresent(desk -> desk.open(
        FittingProducts.Request.usual(share, View.RISES).of(ProductFamily.WARRANT)
                .within(new FittingProducts.Limits(LocalDate.of(2026, 9, 18), null, 0.15))));
```

`open(request)` öffnet ein neues Fenster mit dieser Aktie, Erwartung, Produktart und diesen Grenzen: endet nach diesem Tag,
höchstens dieser Hebel, mindestens so weit weg von der Schwelle. `open(request, schein)` sucht Nachfolger für einen Schein. Die
Grenzen stehen als kleine Marke in der Leiste; ein Klick darauf zeigt wieder alles. Auf dem JavaFX-Thread aufrufen.

Wer nur die Papiere braucht und kein Fenster, fragt den Dienst dahinter: `context.research().find(FittingProducts.class)`,
siehe [P3 Derivate](../trading-system/packages/p3-derivate.md).

## Wo was steht

| Klasse (`demo.ui.fx.research.finder`) | Aufgabe |
| --- | --- |
| `FinderDesk` | was zu welcher Aktie gesagt, gefunden und festgehalten wurde, für beide Fenster gemeinsam; öffnet das Fenster von außen |
| `ProductFinderView` | das Fenster: folgt der Aktie, fragt die Suche, legt Liste, Chart und Text an ihren Platz |
| `ExpectationBar`, `SayField`, `KindBox` | die Leiste; ein Feld versteht „212“, „+10 %“, „3 Monate“, „30.3.“ (`application.finder.OpinionText`) |
| `ProductTable`, `ProductRow` | die Liste |
| `TargetChart` | der Chart mit Ziel und Stopp |
| `ProductPane`, `HandOver` | das gewählte Papier in Worten und die Wege zu Order, Übungskonto, Alarm, Watchlist, Chart |
| `PayoffView` mit `PayoffChart`, `PayoffLegend`, `AskLine` | das Auszahlungsbild und „was wäre, wenn“ |
| `ProductFigures`, `application.finder.KeyFigures` | die Kennzahlen |
| `Companion` | die Karte neben dem Fenster, wenn darin kein Platz ist |
| `FinderPresentation` | was die Berater sehen und zeigen: Kursziel, Auszahlungsbild, jede Kennzahl unter ihrem Namen, auch die eines anderen Papiers der Liste |
| `application.finder.AnswerText` | alle Sätze; dieselben für Fenster, Vorschläge und Berater |
| `domain.finder.ProductNames` | wie ein Papier heißt |

**Eine Produktart ergänzen:** in `domain.finder.ProductFamily` mit einem Satz, wofür sie gut ist, und einem, worauf man achten
muss. Auswahl, Liste und Erklärungen lesen beide von dort.
