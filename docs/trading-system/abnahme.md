# Handelssystem: Abnahmenachweis

Stand: 2026-12-22, Vertragsversion `1.1.0`. Alle Fälle laufen mit synthetischen Daten
(`TradingFixtures`, Demo-Markt). Persönliche Handelsdaten sind in keinem Test enthalten.

Befehl für den vollständigen Lauf einschließlich Oberflächentests:

```
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" ./gradlew build appJar
```

## 1. Bestandene Abnahmefälle

| Fälle | Inhalt | Nachweis |
|---|---|---|
| A01–A15, B07 | Gebühren, Mengenschwelle „ab/über“, Teilverkäufe, FIFO, Gewinnschwelle, Reservierungen | `CostAcceptanceTest` (`ai-trader-adapter-demo`) |
| A16 | Start über den Java-8-Launcher, Meldung bei fehlendem Java 21 | `LauncherTest`, Jar-Starttest in der CI (`java -jar AiTrader.jar --smoke-test`) |
| B01–B03 | Einstiegsregeln S1–S5 | `EntryRulesTest` |
| B04 | Ausstiegsregeln E1–E6 | `ExitRulesTest` |
| B05, B06 | Bewertung, Szenarien, Laufzeitvergleich | `DerivativeAnalysisTest` |
| B08 | Kontowechsel und Wiederverbindung | `B08AccountSwitchAndReconnectTest` |
| B09 | Historie speichern, Import mit Vorschau | `HistoryStorageTest`, `ImportedHistoryTest` |
| B10, B11 | Wiederholungslauf, Parallelportfolio | `ReplayEvaluationTest`, `StrategyEngineTest` |
| B12 | Durchgängiger Demo-Lauf von der These bis zum Neustart, Stressverlust als Betrag gegen das Risikobudget, Demo-Einträge der Planauswahl | `TradingDeskDemoRunTest` (3 Tests) |
| Fälligkeit im Wiederholungslauf | Auszahlung laut Bedingungen am Bewertungstag, Knock-out, „Zeit ausgegangen“, kein Kauf nach Laufzeitende | `ProductExecutionTest`, `HistoryWithCostsAndTermsTest` |
| Zinsen und Dividenden | Zinskurven EUR und USD, Dividenden aus Kalender und Unternehmensdaten in der Bewertung | `DerivativeCarryTest`, `CarrySourcesTest`, `ReferenceRatesTest` |
| Katalogstrategien | 18 Chartstrategien als Einstieg und Ausstieg, einzeln und im Wiederholungslauf vergleichbar | `CatalogRulesTest`, `CatalogStrategiesReplayTest` |
| Demo-Modus der ganzen Anwendung | Start mit `--demo`, jede Fensterart öffnet, Trennen und Verbinden | `DemoBrokerTest`, `DemoModeApplicationTest` |
| Gebühren im Basiswert | Ein Lauf direkt in einer Aktie fragt den Tarif mit der Produktgruppe für Aktien | `ReplayMarketGroupTest` |
| S6-01–S6-10 | Screener: Profile, Filter, Tabellenimport, Fehlerfälle | `FinvizScreenerTest`, `ScreenerViewTest` |
| S6 eigene Berechnung | Fünf Filter aus Tageskursen ohne Finviz, nicht bewertbare Mitglieder, Tageskursspeicher | `LocalScreenerTest`, `CachedDailyHistoryTest`, `ScreenersProvidersTest`, `LocalScreenerViewTest` |
| T01, T02 | Branchenvergleich | `SectorTreeTest`, `SectorsViewTest` |
| T03–T05 | Ereigniskalender | `EventCalendarTest`, `EventCalendarViewTest` |
| T06, T07 | Nachrichten aus mehreren Quellen | `NewsMergerTest`, `NewsSourcesInteractionTest` |
| T08 | Marktkarte | `HeatMapTest`, `MapViewTest` |
| T09–T11 | ETF-Screener, Aktionen, Handelskosten | `EtfIndexMatchTest`, `EtfPromotionTest`, `EtfTradeCostsTest` |
| T12, T13 | Insidergeschäfte | `FinvizInsiderTableTest`, `SecReportsTest`, `InsiderLedgerTest` |
| T14 | Ausfall einer Quelle | `EtfSourceFailureTest`, `StockDeskTest` |

## 2. Nur mit Testdaten belegt

Diese Teile rechnen und zeigen richtig auf Fixtures; ein Lauf gegen echte Daten steht aus.

- Gebühren im Live-Betrieb: kommen aus der mitgelieferten [Preisliste von comdirect](../domain/gebuehren.md) und
  heißen „geschätzt“, weil noch keine echte Kostenauskunft der Bank damit verglichen ist.
- Depot, Orders, Produktblatt, Basiswert und Wechselkurs über die Brokersitzung: Lesepfade sind
  gebaut, brauchen aber einen Lesetest in einer angemeldeten Sitzung.
- Import der Umsatzübersicht und der Steuerdetails: Spaltenlayout aus Beschreibung, nicht an einer
  echten Exportdatei geprüft.
- Bewertung: Volatilität wird aus Geld und Brief abgeleitet. Zinsen kommen aus den öffentlichen
  Kurven der EZB (EUR) und des US-Schatzamts (USD), Dividenden aus Ereigniskalender und
  gespeicherten Unternehmensdaten; der Abruf der Kurven ist nur gegen nachgebildete Antworten
  geprüft. Discount-Zertifikate und Bonuspapiere haben kein Modell.
- Fälligkeit im Wiederholungslauf: mit Testkursen belegt. Auszahlungen in Fremdwährung zählen zum
  Referenzkurs der EZB vom Bewertungstag, siehe `docs/domain/waehrungen.md`.
- Ereigniskalender: füllt sich automatisch aus den öffentlichen Finviz-Kalenderseiten (Probelauf
  am 2026-12-22, Tests mit erfundenen Seiten); eine ausdrückliche Erlaubnis des Anbieters gibt es
  nicht, abschaltbar mit `-Daitrader.events.finviz=off`.
- Nachrichten: öffentliche RSS-Feeds (Federal Reserve, EZB, SEC) und SEC-Pflichtmeldungen werden
  automatisch gelesen; im Betrieb über längere Zeit ungeprüft.
- Screener-Übernahme, Insidertabelle und Branchentabellen von Finviz: nur über eingefügte
  Tabellen oder Testantworten geprüft.
- Branchen und Marktkarte füllen sich für die comdirect-Indizes selbst aus den Indexdaten der
  Marktübersicht; die Ladezeit für rund 100 Mitglieder ist live ungeprüft.
- Indexmitglieder und ETF-Stammdaten über die Brokersitzung: Ladezeit und Feldnamen ungeprüft.
- Selbst berechneter Screener: mit erfundenen Tageskursen geprüft. Ob die Brokersitzung für
  S&P-500-Werte einen Handelsplatz in USD mit Volumen liefert, ob die Historie bereinigt ist und
  wie lange der erste Lauf mit rund 500 Abrufen dauert, zeigt erst ein Lauf in angemeldeter Sitzung.

## 3. Nicht belegt

- Abruf gegen SEC EDGAR und die Zinsquellen im echten Betrieb.
- Kostenauskunft und Preisraster des Brokers für ein konkretes Produkt.
- Kursquellen der Emittenten: bewusst nicht angebunden (Nutzungsbedingungen).
- Die Katalogstrategien Greedy, Rob Booker ADX Breakout und Technical Ratings (nicht eindeutig
  definiert, nicht umgesetzt).

## 4. Sicherheit

Das Handelssystem erzeugt Entwürfe und simulierte Ausführungen. Aus keinem seiner Fenster ist eine
verbindliche Orderfunktion erreichbar; „Order vorbereiten“ füllt nur das Orderfenster vor, dessen
Absenden weiterhin gesperrt ist.

## 5. Erster Test im Demo-Modus

Start mit `java -jar AiTrader.jar --demo`. Seit dem anwendungsweiten Demo-Modus
([../demo-modus.md](../demo-modus.md)) laufen auch Suche, Chart und Depot ohne Anmeldung auf den
Demo-Daten. Die VM-Option `-Daitrader.trading=demo` stellt wie bisher nur das Handelssystem um. Der Klickpfad steht in
[packages/p6-oberflaeche.md](packages/p6-oberflaeche.md), Abschnitt „Demo-Klickpfad“.
