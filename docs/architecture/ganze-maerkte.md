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
| `SearchDesk` | Lässt die Suchen laufen. `SearchBook` kennt die fertigen und die eigenen Suchen, `SearchBells` ihre Glocken. |
| `SectorDesk` | Zerlegt einen Markt in Branchen, Teilbranchen und Aktien ([Branchen und Marktkarte](../oberflaeche/branchen-und-marktkarte.md)). |

`StockDesk`, `SearchDesk` und `SectorDesk` stehen in `context.research()`:

```java
desk.show("mein-fenster", "sp500");              // dieser Markt ist zu sehen: seine Kurse kommen zuerst
desk.listen(new StockDesk.Listener() {
    public void changed(String market) { … }     // neuer Stand, auf einem Hintergrund-Thread
});
desk.facts("sp500")                              // der neueste Stand, sofort und ohne Abruf
desk.stock(isin)                                 // eine Aktie aus einem gefragten Markt
desk.await("sp500", Duration.ofSeconds(8))       // für Werkzeuge: wartet, solange die Kurse dieses Markts noch eintreffen
searches.run(suche, "dax", Duration.ofSeconds(5))   // dasselbe für eine Suche
```

Der erste Stand erscheint nach den ersten 48 Aktien, der Rest folgt. Danach wird nur neu gelesen, was der
`HistoryKeeper` als geändert meldet. Der alte Stand bleibt sichtbar, bis der neue da ist.

Bausteine für ein weiteres Fenster über einen ganzen Markt: `MarketChoice` (Auswahl des Markts mit Stand im Tooltip),
`FocusedShare` (die Aktie im Fokus, hinter einem Optionsschein der Basiswert), `StockDetail` (Chart und Zahlen einer
Aktie), `PercentPlot` (mehrere Verläufe in Prozent seit einem Tag, ihre Farben stehen im Stylesheet des Fensters),
`StockInstruments` (eine Aktie weitergeben, ihren Chart öffnen) und `ViewMemory` (was sich ein Fenster merkt).

`ViewMemory.window(panelId)` merkt sich etwas je Fenster, auch über einen Neustart. Fenster bekommen dabei neue Kennungen.
Deshalb übernimmt jedes, was ein Fenster seiner Art mit derselben Kennung zuletzt gezeigt hat, sonst das zuletzt benutzte.

Eigene Gruppen neben den Indizes und Watchlists, etwa die ETFs eines Bereichs, trägt `StockMarkets.beside(prefix, gruppen)` ein.
Ihre Kurse sammelt dann derselbe `HistoryKeeper`, und `StockDesk` rechnet sie wie jeden Markt.

## Watchlists

Eine Watchlist zählt als Markt der Aktien darin. Steht ein Optionsschein oder Knock-out darin, zählt die Aktie
dahinter (`ProductLinks`). Fonds, Indizes und Währungen bleiben draußen.

## Sektoren und Geschäftszahlen

- `stock-sectors.tsv` (Kern) ordnet jede Aktie der angebotenen Indizes einem von elf Sektoren zu, 711 Aktien. Die
  Branche kommt aus dem gemeinsamen Unternehmensverzeichnis (`CompanyDirectory`). Kommt ein neues Indexmitglied dazu,
  schlägt `StockDeskTest.everyMemberOfTheShippedIndexesHasASectorAndAnIndustry` an: Zeile ergänzen.
- `us-figures.tsv` (adapter-sec) enthält die Geschäftszahlen der 518 US-Aktien aus den Berichten an die Börsenaufsicht
  SEC, jede in der Währung, in der ihr Unternehmen berichtet. Gerechnet wird wie im Fenster „Unternehmen“ (`SecFigures`),
  deshalb nennen Screener und Fenster dieselbe Zahl.
- Mit dieser Datei startet das Programm. Einmal am Tag, drei Minuten nach der Anmeldung, liest `FigureBook` die
  Unternehmen neu, die seither berichtet haben. Welche das sind, sagen wenige Antworten der SEC für alle zusammen
  (`SecFrames`). In den Wochen der Quartalszahlen dauert das einige Minuten, an den übrigen Tagen wenige Sekunden.
- `SecMarketFiguresSeed` (Testquellen von adapter-sec) schreibt die Datei für eine neue Fassung des Programms, das dauert
  etwa zehn Minuten. Nötig ist es nicht, sie erspart nur dem ersten Start das Nachlesen.
- Für deutsche und europäische Unternehmen gelten die gespeicherten Unternehmensseiten (`CompanyPageFigures`). Dort steht der
  Börsenwert in Euro, der Gewinn aber in der Währung, in der die Firma berichtet; alles kommt in eine Währung.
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

Wie streng Muster erkannt werden, gilt für das ganze Programm (`PatternRules`). Ändert sich das, laufen die Suchen nach
Mustern sofort neu.

## Die Glocke ist ein Alarm

Eine Suche mit Glocke ist ein Alarm der Art `screener` mit dem Profil `<Suche>@<Markt>` ([Kursalarme](kursalarme.md)).
Es gibt keine zweite Liste: Wer den Alarm in der Alarmliste löscht, schaltet die Glocke aus, und umgekehrt. Sie läuft
auch ohne offenes Fenster. `SearchBells` reicht neue Treffer an den `AlertDesk` weiter, jede Aktie je Handelstag einmal.
Was schon Treffer war, als die Glocke gesetzt oder der Markt zum ersten Mal vollständig gelesen wurde, ist keine Neuigkeit.
Eigene Suchen haben die Glocke von Anfang an, fertige nicht. `AlertSearches` bietet die Suchen im Dialog für Alarme an.

## Das Fenster

`SearchView` zeigt Suchen, Treffer und Chart. Ab 940 Punkten Breite stehen die drei nebeneinander, ab 580 werden die
Suchen zur Liste zum Aufklappen, darunter steht der Chart unter den Treffern, und unter 420 Punkten Höhe bleibt nur die
Liste. Es merkt sich Markt, Suche, Spalten, Zeitraum und Breiten (`ViewMemory`). `SearchPanel` ist das Fenster dazu und
der Reiter in der Marktübersicht. Die alte Ansicht für Listen aus Finviz (`ScreenerView`) öffnet sich über ⋯.

## Noch nicht mit einer echten Anmeldung geprüft

- wie lange der erste Durchgang für einen großen Index dauert, bis alle Suchen gefüllt sind
- ob für jede Aktie der Heimatmarkt gefunden wird (sonst fehlt der Umsatz)
