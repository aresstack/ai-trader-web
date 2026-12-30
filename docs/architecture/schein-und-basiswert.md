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
| `KNOWN` | Basiswert bekannt | `underlying()`, `listing()`, `terms()` |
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

1. Die Kategorie des Brokers sagt, ob das Wertpapier für sich steht (`ProductKinds`, die einzige Stelle dafür).
2. Die Produktseite nennt Basispreis, Barriere, Daten und den Basiswert, bei comdirect mit der ISIN im Link.
3. Steht dort nur ein Name, sucht der Broker danach. Passen mehrere, entscheidet der Nutzer.

Es läuft immer nur ein Nachschlagen, denn eine Produktseite wird mit einem unsichtbaren Browser gelesen. Der Basiswert
wird für immer gemerkt (`research/product/links.json`), die Bedingungen werden aufgefrischt: täglich bei Produkten ohne
Ende, weil der Emittent Basispreis und Barriere jeden Tag anpasst, sonst wöchentlich, nach dem Verfall gar nicht mehr.
