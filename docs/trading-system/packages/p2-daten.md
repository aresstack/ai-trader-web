# P2 Daten: Datenversorgung des Handelssystems

Stand: 2026-12-22. Umsetzung der Einhängepunkte `ComdirectTradingData.create` und
`DemoTradingData.create` hinter `TradingData`. Verträge unverändert (`TradingContracts` wie von
der Integration geliefert).

## Aufbau

```
TradingData  ◄──  FeedTradingData (core, application.trading.data)
                    │  SharedQuotes + QuoteReading     Kurse je Listing geteilt, Qualität je Feld
                    │  SharedBars + BarAssembler       Historie je Listing und Anfrage geteilt
                    │  AccountReading + ExecutionLedger  Konto, Generationen, Ausführungen einmal
                    │  GuardedOrderCosts, CostInquiry  Kostenauskunft nur für den aktuellen Stand
                    │  SheetUnderlyings, QuotedFxRates, VenueCalendars
                    ▼
        DataSources: die bestehenden Ports der Anwendung
        ├─ live:  ComdirectConnection (TBMX-Ports), OwnOrderFeed, InformerProductSheets
        └─ demo:  DemoDataSupply (DemoMarket, DemoAccount, DemoOrderCosts)
```

Live und Demo laufen auf demselben `FeedTradingData`. Was mit dem Demo-Adapter getestet ist
(geteilte Abos, Qualität, Generationen, Kostenwächter, Ausführungen genau einmal), ist der Code,
der auch an der Brokersitzung läuft. Es gibt keinen zweiten Login, keinen zweiten Orderstrom und
keine zweite Depotwahrheit: Positionen kommen vom `AccountDataPort` der Verbindung, Orders und
Ausführungen vom einen `OwnOrderFeed`, das Konto aus der Auswahl der Anwendung.

## Regeln, auf die sich die anderen Pakete verlassen können

### Kurse (`QuoteSnapshot`, je Feld ein `Sourced`)

| Angabe | Bedeutung |
|---|---|
| `asOf` | Kurszeit der Quelle für genau dieses Feld; Geld, Brief und Letzter haben eigene Zeiten. `null`, wenn die Quelle keine nennt. |
| `source` | `comdirect Web-ProTrader` bzw. `Demo`. |
| `delay` | Bekannte Verzögerung: 0 bei Echtzeit, `null` bei verzögerten Plätzen (der Anbieter nennt die Dauer nicht). |
| `LIVE` / `DELAYED` | Aus `qualityId` des Tickers: `realtime` bzw. `delayed`. Ein unbekannter Wert gilt als verzögert und steht in `note`. Damit ist je Listing ablesbar, ob der Platz in Echtzeit freigeschaltet ist. |
| `STALE` | Strom unterbrochen oder Sitzung getrennt (letzter Wert bleibt sichtbar), oder Geld/Brief älter als das Frischefenster (5 Minuten). Ein verzögerter Platz meldet jeden Kurs erst nach gut einer Viertelstunde; dort beginnt das Fenster deshalb nach der üblichen Verzögerung (zusammen 20 Minuten). „Letzter“ altert nicht von selbst; sein Alter steht in `asOf`. |
| `FIXTURE` | Demo-Daten. Ein Demo-Platz, der sich als verzögert ausgibt, bleibt `DELAYED`. |
| `UNAVAILABLE` | Nichts geliefert; der Grund steht in `note`. Nie ein Nullkurs. |

`QuoteSnapshot.tradable()` ist nur bei frischem Geld und Brief wahr. Geld- und Briefvolumen tragen
dieselbe Herkunft wie ihr Preis.

### Geteilte Abos

Ein Anbieterabo je Listing (Kurse) bzw. je Listing und Anfrage (Historie) für alle Leser. Ein
später Leser erhält sofort den letzten Stand. Das Anbieterabo endet mit dem letzten Leser;
`TradingData.close()` gibt alles frei. Bricht ein Strom ab, bleibt das Abo des Lesers bestehen: er
erhält den letzten Wert als `STALE` und nach der Wiederverbindung ohne eigenes Zutun wieder
frische Werte. `onError` meldet nur, dass ein Abo gar nicht geöffnet werden konnte.

### Kerzen (`BarSeries`)

- Aufsteigend nach Zeit, jede Kerze einmal; bei doppelter Lieferung gilt die spätere.
- Ein Snapshot ersetzt den Bereich, den er abdeckt. Ältere Kerzen außerhalb bleiben; liegt
  zwischen altem und neuem Bestand ein unbekannter Abschnitt, ist `gaps` gesetzt.
- Ändert sich eine bereits abgeschlossene Kerze, zählt ihre `revision` hoch. Eine Kerze, die sich
  ändert, solange sie läuft, ist keine Korrektur.
- Die letzte Kerze ist unfertig, bis ihr Intervall nach der Uhr vorbei ist (Endzeit des Anbieters,
  sonst Sitzungsende bei Tageskerzen, sonst Intervalllänge). Nur `closedCandles()` darf ein Signal
  bestätigen.
- Zone und Kalender kommen aus `TradingData.calendar(exchangeId)`, die Qualität vom Kursstrom des
  Listings.

### Konto (`AccountState`)

- Jeder Kontowechsel und jeder Verbindungsverlust beginnt eine neue `generation`. In einer neuen
  Generation ist nichts bekannt, bis der Broker es neu geliefert hat: `positionsKnown` erst nach
  einem Positionsabruf in dieser Generation, `orderState == CURRENT` nur, solange der Orderstrom
  dieses Kontos live läuft. Wird der Orderstrom aktuell, werden die Positionen noch einmal gelesen.
- Unterbrochener Orderstrom: Orders bleiben als `STALE` sichtbar. Fehlgeschlagener Positionsabruf:
  `positionsKnown == false` und keine Positionen. In beiden Fällen ist `reconciled()` falsch, also
  gibt es keine freien Stücke.
- Kein gewähltes Konto ist `AccountState.none`, nicht ein leeres Depot.
- Ausführungen zählen genau einmal (`ExecutionLedger`). Der Broker liefert Ausführungen ohne
  Kennung; erkannt wird über Order, Menge, Preis und Zeit:
  1. Im ersten Snapshot nach Verbindung, Wiederverbindung oder Neuladen zählt eine Ausführung mit
     Zeit so oft wie zuvor bekannt; eine weitere Kopie nur, wenn sie neu ist.
  2. Übersteigt die Summe die vom Broker gemeldete kumulierte Menge (ersatzweise die Ordermenge),
     fallen überzählige identische Kopien weg.
  3. Eine verworfene Kopie bleibt verworfen, solange der Broker sie weiter meldet.
  Zwei gleiche Ausführungen, die im laufenden Strom nacheinander eintreffen, bleiben zwei. Im
  Zweifel wird zugunsten von weniger Ausgeführtem entschieden, also mehr Reserviertem; der Bestand
  selbst kommt immer aus dem Depot.
- `FeedTradingData.executions()` liefert die bereinigten Ausführungen (Zusatz zur Schnittstelle).

### Kostenauskunft

- `TradingData.brokerCosts()` lässt eine Antwort nur durch, wenn Konto-Generation und
  Orderparameter noch die der Anfrage sind und die Anfrage nicht geschlossen wurde. Alles andere
  wird verworfen und gezählt (`discardedCostAnswers()`).
- `CostInquiry` ist der Baustein für eine Ordervorschau: `invalidate()` bei jeder Änderung von
  Parameter, Listing oder Konto entfernt die alte Auskunft sofort, nicht erst mit der neuen
  Antwort. Status: keine, angefragt, bestätigt, fehlgeschlagen, nicht verfügbar.
- Live ist die Auskunft nicht verfügbar (Vertrag des TBMX-Dienstes `costs` unbestätigt); es wird
  nichts gesendet. Im Demo-Modus antwortet `DemoOrderCosts` mit dem Demo-Tarif. Manuell erfasste
  Kosten laufen über die Tarifregeln des Kostenpakets.

### Stammdaten

- `instrument(ref)`: Broker-ID direkt, sonst Suche nach ISIN bzw. WKN; nur ein einzelner exakter
  Treffer identifiziert das Instrument.
- `productSheet(ref)`: Detailseite des Informers wörtlich (Zeilen aller Tabellen in
  Seitenreihenfolge, Platzhalter ausgelassen, erstes Vorkommen eines Labels gilt). Nur eine Seite,
  die WKN oder ISIN des angefragten Papiers zeigt, zählt. Gelesene Seiten werden sechs Stunden
  gehalten, nicht lesbare nach zwei Minuten erneut versucht.
- `underlying(ref)`: Aktie, Index, Fonds, Anleihe sind ihr eigener Basiswert. Sonst aus dem
  Produktblatt: ISIN/WKN des Basiswerts, ersatzweise der Name über die Brokersuche. Ein einzelner
  Treffer mit genau diesem Namen ist eindeutig, mehrere Treffer bleiben `AMBIGUOUS` mit Kandidaten,
  keiner ist `UNKNOWN`. Kennung: `ISIN:…`, sonst `WKN:…`, sonst `ID:…`.
- `fxRate(basis, quote)`: Mitte aus Geld und Brief des Währungspaars aus der Brokersuche, sonst
  dessen letzter Kurs; nur das Gegenpaar vorhanden: Kehrwert. Ohne Treffer der Referenzkurs der EZB
  mit seinem Tag, sonst kein Kurs, nie 1 (`docs/domain/waehrungen.md`).
- `priceGrid(listing)`: aus den Ordermöglichkeiten des Handelsplatzes; live unbekannt.
- `calendar(exchangeId)`: Montag bis Freitag, Zone Europe/Berlin. Handelszeiten und Feiertage als
  feste Regel für Xetra (`ETR`) und Frankfurt (`FRA`), sonst `holidaysKnown() == false`.

## Datenpfade

Stand je Pfad wie in `TradingData.paths()` ausgegeben (`ComdirectDataPaths`).

| Pfad | Stand | Worauf es beruht, was fehlt |
|---|---|---|
| Kurse (TBMX `ticker`) | Live belegt | In angemeldeter Sitzung beobachtet (`docs/analysis/2026-12-15-live-market-data-proof-of-concept.md`). Als Qualität wurde nur `realtime` live gesehen, `delayed` stammt aus der Client-Analyse. |
| Kerzenhistorie (TBMX `aggregateHistory`) | Live belegt | Aggregatliste live gelesen. Unbelegt: Bedeutung von `expectedClosingTime`/`lastAggregateEndTime`, Verhalten des laufenden Abos nach Reconnect, Lückenfreiheit. |
| Depotpositionen (TBMX `portfolio`) | unverifiziert | Feldnamen und Typen live erhoben, Feldwerte und Währung der Einstandskosten nicht bestätigt, Decoder nur synthetisch getestet. |
| Eigene Orders und Ausführungen | nur Fixture | Nichtleere Orderantwort noch nie beobachtet. Ausführungen ohne Kennung. |
| Kostenauskunft (TBMX `costs`) | fehlt | Vertrag unbestätigt, es wird nichts gesendet. Ersatz: Tarifregeln, Demo-Testadapter. |
| Produktstammdaten (Informer-Detailseite) | unverifiziert | Adresse nach dem Muster der Finder-Trefferlinks; Seitenaufbau und Labels nur mit synthetischer Seite getestet. |
| Basiswert-Zuordnung | unverifiziert | Hängt am Produktblatt und an der Brokersuche; live nicht geprüft. |
| Wechselkurse | Live belegt (EUR/USD) | In angemeldeter Sitzung am 29.12.2026 gelesen, gefunden über die WKN 965275. Andere Paare sind unbelegt; dort gilt der Referenzkurs der EZB. |
| Preisraster | fehlt | Ordermöglichkeiten (`createCaps`/`tradeExchanges`) unbestätigt. |
| Fundamentaldaten (Informer) | Live belegt | Öffentliche Seiten live gelesen; Prognose und Analysten nur mit Websitzung der Anmeldung. |
| Handelskalender | unverifiziert | Feste Regel, keine Quelle im Brokerzugang. |
| Wiederverbindung der Feeds | nur Fixture | Mit dem Demo-Adapter getestet; mehrstündiger Live-Test der Sitzung steht aus. |
| Alle Pfade im Demo-Modus | nur Fixture | Synthetische Daten; Fundamentaldaten fehlen dort. |

## Demo-Daten

`DemoDataSupply.create(environment)` liefert die Datenversorgung samt Steuerung; `DemoTradingData`
gibt deren `data()` an den Desk. Mit fester Uhr und direktem Worker ist jeder Lauf deterministisch.

| Baustein | Inhalt | Steuerung für Tests und Demo |
|---|---|---|
| `DemoMarket` | Basiswert `DEMO-A` an drei Plätzen (Echtzeit, verzögert, 30 Minuten alt), US-Basiswert, vier Produkte der gemeinsamen Fixtures, ein Produkt mit mehrdeutigem Basiswert, `EUR/USD`. Kurse und Kerzen sind eine reine Funktion von Uhr und Instrument. | `quote(...)`, `history(...)`, `tick()`, `outage()`, `restore()` |
| `DemoAccount` | Zwei Depots; das erste mit der Referenzposition der Fixtures. | `workingOrder`, `fill`, `replayLastExecution`, `requestCancel`, `confirmCancel`, `position`, `outage`, `restore` |
| `DemoOrderCosts` | Testadapter der Kostenauskunft mit dem Demo-Tarif. | `hold()`, `release()` für verspätete Antworten |
| `DemoDataSupply` | Kontowahl und Verbindung. | `selectAccount`, `disconnect`, `reconnect` |

Produktblätter der Demo tragen die Labels `WKN`, `Name`, `Typ`, `Emittent`, `Basiswert`,
`WKN Basiswert`, `Basiswertkurs`, `Basispreis`, `Cap` bzw. `Knock-out-Schwelle`,
`Bezugsverhältnis`, `Bewertungstag`, `Fälligkeit`, `Mindestbetrag`, `Währung Basiswert`,
`Währung`; die Zahlen entsprechen den Produktbedingungen aus `TradingFixtures`.

Die Demo-Kurse bewegen sich nur mit der Uhr. Es läuft kein eigener Taktgeber; wer in der
laufenden Demo neue Werte will, liest erneut oder ruft `DemoMarket.tick()`.

## Tests

| Test | Modul | Inhalt |
|---|---|---|
| `B08AccountSwitchAndReconnectTest` | adapter-demo | Abnahme B08: Kontowechsel während einer Kostenanfrage (Antwort verworfen), anderes Konto zeigt nichts vom vorigen, Reconnect mit doppelter Teilausführung (genau einmal gezählt, mit und ohne kumulierte Brokermenge), kein Zustand weist mehr als die wirklich freien Stücke aus. |
| `DemoDataSupplyTest` | adapter-demo | Identitäten, Basiswert eindeutig/mehrdeutig/unbekannt, Produktblatt, Qualität je Feld und je Platz, ein Abo für mehrere Leser, Ausfall und Wiederaufnahme für Kurse und Historie, unfertige Kerze, gleiche Daten für alle Leser, Kontozustände, Wechselkurs, Preisraster, Kalender, Pfade, Freigabe aller Abos. |
| `BarAssemblerTest` | core | Duplikate, Reihenfolge, unfertige Kerze, Korrekturzählung, Bereichsersetzung, Lücke, Tageskerze bis Sitzungsende. |
| `ExecutionLedgerTest` | core | Regeln für doppelte Ausführungen. |
| `CostInquiryTest` | core | Sofortige Ungültigkeit, verspätete Antworten nach Mengen-, Limit-, Platz- und Papierwechsel, Generationswechsel, fremder Entwurf, unbestätigter Vertrag. |
| `VenueCalendarsTest` | core | Ostern, Feiertage, Sitzungszeiten, unbekannte Feiertage. |
| `InformerProductSheetsTest` | adapter-comdirect | Seite wörtlich, Adressfolge, fremdes Papier, Login-Umleitung. |

Ausgeführt:

```
bash gradlew :ai-trader-core:test --tests '*trading.data*'
bash gradlew :ai-trader-adapter-demo:test
bash gradlew :ai-trader-adapter-comdirect:test --tests '*InformerProductSheets*'
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" bash gradlew build
```

Voller Build mit JavaFX-Tests am 2026-12-22 nach Einmischen von `develop`: grün.

## Demo-Klickpfad

P2 hat keine eigene Oberfläche. Mit `--demo` oder `-Daitrader.trading=demo` starten; die Panels des
Handelssystems (Menü ☰ → Panel öffnen → Handelsplan, Produktvergleich, Positionsüberwachung,
Strategien, Auswertung) lesen dann die Demo-Daten: Referenzposition im ersten Demo-Depot, Kurse
und Kerzen von `DEMO-A` und den Demo-Produkten.

## Einschränkungen und offene Punkte

1. **Live nichts neu belegt.** Aus der Entwicklungsumgebung ist comdirect nicht erreichbar, und
   automatisierte Anmeldungen sind ausgeschlossen. Die neuen Live-Pfade Produktblatt und Basiswert
   sind deshalb „unverifiziert“ und brauchen einen Lesetest in einer angemeldeten Sitzung.
2. **Kostenauskunft live fehlt** bis zu einem dokumentierten `costs`-Vertrag.
3. **Preisraster live fehlt**; Limits bleiben ungeprüft, bis die Ordermöglichkeiten bestätigt sind.
4. **Ausführungen ohne Kennung.** Die Regeln oben sind eine Festlegung. Zwei echte gleiche
   Teilausführungen mit identischer Zeit direkt nach einer Wiederverbindung würden als eine
   gezählt; das wirkt in Richtung „mehr reserviert“. Sobald eine echte Orderantwort vorliegt,
   sollte geprüft werden, ob der Broker eine Ausführungskennung liefert.
5. **Frischefenster 5 Minuten** für Geld und Brief ist eine Festlegung, ebenso dass „Letzter“
   nicht altert.
6. **Mehrdeutiger Basiswert** lässt sich noch nicht von Hand festlegen; dafür bräuchte es eine
   gespeicherte Zuordnung und eine Bedienung im Desktop.
7. **Handelskalender** nur für Xetra und Frankfurt mit Feiertagen; Sitzungszeiten der übrigen
   Plätze pauschal 8 bis 22 Uhr.
8. **Depotwährung:** Einstandskosten werden wie geliefert durchgereicht; ihre Währung ist live
   nicht bestätigt.
9. **Wiederaufnahme der Feeds** wird durch Ereignisse des Kontostroms und durch Lesezugriffe
   angestoßen, nicht durch einen eigenen Zeitgeber.
