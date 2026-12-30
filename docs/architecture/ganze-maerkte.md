# Ganze Märkte: ein Datenstand für Screener, Branchen und Marktkarte

Wer hunderte Aktien auf einmal ansieht, rechnet nicht selbst. Alles kommt aus einem Datenstand, der im Hintergrund
entsteht und aktuell bleibt. Er baut auf den [Tageskursen ganzer Märkte](tageskurse.md) auf.

| Baustein | Aufgabe |
|---|---|
| `StockMarkets` | Welche Märkte es gibt: die Indizes und jede Watchlist, in der eine Aktie steht (`list:<id>`). |
| `StockSectors` | Sektor und Branche je Aktie, mit dem Programm ausgeliefert. |
| `StockFiguresPort` | Aktienzahl, Umsatz, Gewinn, Dividende, Eigenkapital je Unternehmen. |
| `StockFacts` | Eine Aktie: ihre Tageskerzen, ihr Unternehmen und alles, was daraus folgt (Indikatoren, Muster, Kennzahlen). |
| `MarketFacts` | Ein Markt: seine Aktien, der gemeinsame Handelstag, Branche und Markt im Vergleich, Termine. |
| `StockDesk` | Hält `MarketFacts` für jeden gefragten Markt aktuell und sagt, wenn sich etwas geändert hat. |
| `SearchDesk` | Lässt die Suchen laufen und meldet neue Treffer. `SearchBook` kennt die fertigen und die eigenen Suchen. |

`StockDesk` und `SearchDesk` stehen in `context.research()`:

```java
desk.show("mein-fenster", "sp500");              // dieser Markt ist zu sehen: seine Kurse kommen zuerst
desk.listen(new StockDesk.Listener() {
    public void changed(String market) { … }     // neuer Stand, auf einem Hintergrund-Thread
});
desk.facts("sp500")                              // der neueste Stand, sofort und ohne Abruf
desk.stock(isin)                                 // eine Aktie aus einem gefragten Markt
searches.run(suche, "dax", Duration.ofSeconds(5))   // für Werkzeuge, die auf eine Antwort warten dürfen
```

Der erste Stand erscheint nach den ersten 48 Aktien, der Rest folgt. Danach wird nur neu gelesen, was der
`HistoryKeeper` als geändert meldet. Der alte Stand bleibt sichtbar, bis der neue da ist.

## Watchlists

Eine Watchlist zählt als Markt der Aktien darin. Steht ein Optionsschein oder Knock-out darin, zählt die Aktie
dahinter (`ProductLinks`). Fonds, Indizes und Währungen bleiben draußen.

## Sektoren und Geschäftszahlen

- `stock-sectors.tsv` (Kern) ordnet jede Aktie der angebotenen Indizes einem von elf Sektoren zu, 711 Aktien. Die
  Branche kommt aus dem gemeinsamen Unternehmensverzeichnis (`CompanyDirectory`). Kommt ein neues Indexmitglied dazu,
  schlägt `StockDeskTest.everyMemberOfTheShippedIndexesHasASectorAndAnIndustry` an: Zeile ergänzen.
- `us-figures.tsv` (adapter-sec) enthält die Geschäftszahlen von 517 US-Unternehmen aus den Meldungen an die
  Börsenaufsicht SEC. `SecMarketFiguresSeed` (Testquellen von adapter-sec) schreibt die Datei neu, das dauert knapp
  eine Minute. Im Programm holt `FigureBook` die Zahlen einmal in der Woche frisch, drei Minuten nach der Anmeldung.
- Für deutsche und europäische Unternehmen gelten die gespeicherten Unternehmensseiten (`CompanyPageFigures`).
- Was niemand weiß, bleibt unbekannt. Eine unbekannte Zahl macht nie einen Treffer und schließt nie stillschweigend
  aus: `SearchResult.assessed` sagt, für wie viele Aktien die Suche etwas sagen konnte.

## Suchen

Eine Suche ist eine Liste von Bedingungen, die alle gelten müssen. Gespeichert und von den Beratern geschrieben
werden sie in einer Kurzform, der Nutzer liest immer den deutschen Satz (`ConditionText.describe`):

```
change <= -4                          Veränderung am Tag: höchstens −4 %
price >= sma(200)                     Kurs: mindestens SMA 200
rsi(14) between 30 and 45
sma(50) crosses above sma(200) within 10
sma(200) rises 20
pattern bullish in 5: double-bottom|hammer
sector: Technologie|Halbleiter
```

Links und rechts stehen eine Zahl, ein Maß (`Measure`) oder ein Indikator des Charts mit seinen Einstellungen. Die
fertigen Suchen stehen in `ReadySearches`. Ein Treffer ist „neu“, wenn die Aktie am Handelstag davor noch keiner war.

Hat eine Suche die Glocke, läuft sie auch ohne offenes Fenster in dem Markt mit, in dem die Glocke gesetzt wurde.
Jede Aktie wird je Handelstag einmal gemeldet, mehrere neue Treffer in einer Meldung (`Notifications`). Eigene Suchen
haben die Glocke von Anfang an, fertige nicht.

## Noch nicht mit einer echten Anmeldung geprüft

- wie lange der erste Durchgang für einen großen Index dauert, bis alle Suchen gefüllt sind
- ob für jede Aktie der Heimatmarkt gefunden wird (sonst fehlt der Umsatz)
