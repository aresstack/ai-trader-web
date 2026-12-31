# Demo-Modus für die ganze Anwendung

Stand: 2026-12-30.

Mit `--demo` läuft die gesamte Anwendung ohne Anmeldung, ohne Brokersitzung und ohne
Netzzugriff auf frei erfundenen Daten. Gedacht ist das zum Ausprobieren, für die Entwicklung und
für automatisierte Oberflächentests.

## Start

```
java -jar AiTrader.jar --demo
./gradlew :ai-trader-desktop:run --args=--demo
```

Gleichwertig ist die VM-Option `-Daitrader.demo=true`. Das Fenster trägt im Titel den Zusatz
„Demo-Modus (erfundene Daten, keine Anmeldung)“. Die Verbindung steht sofort; „Verbindung trennen“ und
„Anmelden“ funktionieren wie sonst, nur ohne Login und photoTAN.

| Schalter | Wirkung |
|---|---|
| `--demo` oder `-Daitrader.demo=true` | Demo-Modus für alles |
| `-Daitrader.demo.time=2026-03-02T09:30:00Z` | Uhr anhalten: alle Zahlen sind dann bei jedem Lauf gleich (für Oberflächentests) |
| `-Daitrader.demo.login=later` | Die Demo wartet auf „Anmelden“: So sehen die Fenster im echten Programm zwischen Start und Anmeldung aus |
| `-Daitrader.home=<Ordner>` | eigenes Datenverzeichnis; ohne Angabe nutzt der Demo-Modus `~/.ai-trader/demo` |

`AfterTheLoginTest` öffnet jedes Fenster ohne Anmeldung, meldet sich an und vergleicht es mit einem, das erst danach
geöffnet wurde. Ein neues Fenster prüft er von selbst mit.

Mit angehaltener Uhr zählen Chart, Time & Sales und der Nachrichtenabruf ihre Zeiträume vom
Demo-Zeitpunkt aus zurück. Filter, die ein Fenster selbst am echten Datum festmacht (etwa „heute“ in
der Nachrichtenliste), zeigen dann nur etwas, wenn der Demo-Zeitpunkt in diesen Zeitraum fällt.

Der Demo-Modus schreibt nie in das normale Datenverzeichnis `~/.ai-trader`: Layouts, Watchlists
und Handelspläne der Demo bleiben getrennt von den echten. Die älteren Teilschalter
`-Daitrader.trading=demo`, `-Daitrader.livetrading=demo` und `-Daitrader.events=demo` gibt es
weiter; der Demo-Modus setzt alle drei.

## Was die Demo zeigt

Alle Fenster lesen dieselben erfundenen Daten. Chart, Watchlist, Orderticket und Handelsplan
zeigen deshalb dieselben Kurse, und das Depotfenster zeigt die Position, mit der das Handelssystem
plant.

| Bereich | Demo-Daten |
|---|---|
| Suche, Watchlist | 12 erfundene Aktien („Demo Industrie AG“ bis „Demo Logistik AG“), 60 erfundene US-Aktien in Dollar, Optionsscheine und Zertifikate auf jede davon, EUR/USD; Suche nach Name, WKN, Symbol und ISIN. Beim ersten Start legt die Demo die Watchlists „Demo-Werte“ und „Demo-US-Werte“ (nach Branchen gruppiert) an, jeder Wert seit einer bis elf Wochen beobachtet, und stellt Demo Industrie AG in den Fokus. Auch die Listen, die sich selbst füllen, haben Inhalt: Depot, größte Bewegung, Zahlen dieser Woche, Ideen und Rücksetzer. |
| Chart, Multi-Timeframe | Tageskerzen seit Januar 2025, bei den US-Aktien seit 2015; Intraday-Kerzen der letzten zwei Wochen; bei laufender Uhr alle zwei Sekunden ein neuer Stand. Die US-Aktien handeln nur von 15:30 bis 22:00 Uhr und nicht an New Yorker Feiertagen; davor gilt wie an einer echten Börse der letzte Schlusskurs. |
| Kurse, Börsenplätze | je Demo-Aktie mehrere Handelsplätze mit eigenen Kursen, Spannen und Handelszeiten: Heimatbörse, Demo gettex, Demo Frankfurt (verzögert), Demo Tradegate (alter Kurs), bei US-Aktien auch die Musterbank im Direkthandel. Optionsscheine gibt es beim Emittenten und in Demo Stuttgart; ihre Spanne wächst, solange die Heimatbörse der Aktie geschlossen ist. Nach Handelsschluss stellt niemand mehr Kurse: Demo Xetra nur bis 17:30 Uhr, die übrigen deutschen Plätze und die Emittenten bis 22:00 Uhr. Abends und nachts sieht man deshalb dieselben alten Kurse wie bei der Bank |
| Markttiefe | ein Orderbuch, das sich mit dem Kurs bewegt, je Handelsplatz anders dicht, mit einzelnen großen Orders an runden Preisen (`DemoBook`); ein Handelsplatz meldet bewusst „kein Orderbuch“, ebenso der Emittent der Optionsscheine |
| Time & Sales | Einzelumsätze, die zusammen genau das Volumen der Kerzen ergeben (`DemoTape`): am Morgen und am Schluss dichter, ab und zu ein großer Block, bei Scheinen nur einige am Tag, beim Emittenten keine |
| Depot, Orders, Statuszeile | zwei Demo-Depots, im ersten die Referenzposition, ein Turbo, ein Call in seinen letzten Wochen und zwei Aktien; bewertet zum laufenden Geldkurs |
| Übungskonto | beginnt mit sechs Wochen Handel: Positionen, offene Orders, Buchungen und ein Verlauf, gerechnet mit den Kursen, die der Chart für diese Tage zeigt (`DemoPractice`) |
| Nachrichten | erfundene Meldungen der letzten zwei Wochen, jede beginnt mit „Simulierte Meldung“ |
| Unternehmen, Analysten | erfundene Kennzahlen, Dividenden und Einstufungen für alle Demo-Aktien; für jedes andere Wertpapier „nicht verfügbar“ |
| Optionsscheine, Zertifikate | je Demo-Aktie rund 2.000 Produkte aller Arten von drei erfundenen Emittenten, dazu Produkte auf die beiden Indizes und drei Baskets; Suche nach der Erwartung und mit denselben Kriterien wie das Original; der Produktvergleich stellt bis zu fünf davon nebeneinander |
| Marktübersicht, Index-Watchlists | „Demo-Index 12“ (Deutschland) und „Demo-US-Index“ (USA, 60 Firmen, 11 Branchen), dazu ein Index je Branche, alle mit Kursen; mit der Weltkugel verknüpft wie die echten; die mitgelieferte echte Indexsammlung wird im Demo-Modus nicht geladen |
| Handelssystem | wie bisher mit `-Daitrader.trading=demo` (siehe [Demo-Klickpfad](trading-system/packages/p6-oberflaeche.md)) |
| Insidergeschäfte | erfundene Käufe, Verkäufe und Zuteilungen je Demo-Aktie; die US-Aktien melden wie echte, mit Teilkäufen, eingelösten Optionen, Steuern und angekündigten Verkäufen aus einem Jahr. Die SEC wird im Demo-Modus nicht abgefragt |
| Screener | das Rücksetzer-Profil startet mit einer erfundenen Trefferliste aus drei Demo-Aktien; das selbst berechnete Profil „Demo-Index · Rücksetzer“ findet die Demo-Aktie DEMO-C aus ihrem Kursverlauf |
| Rücksetzer | an jedem Tag gefallene US-Werte mit wechselnden Gründen (Gewinnwarnung, Herabstufung, Klage, Zölle, neue Aktien, geplatzte Übernahme, Chefwechsel, Insiderverkäufe, Zahlen), dazu Dividendenabschläge und Fälle, zu denen sich kein Grund findet; zehn Jahre Kurse für die Vergleichsfälle (`DemoSetbacks`, `DemoCases`) |
| ETF-Screener | 44 erfundene ETFs in 18 Bereichen (`DemoEtfs`) mit Kosten, Größe, größten Positionen, zehn Jahren Kursen, die zu ihrem Index passen (`DemoFundPrices`), und zwei Handelsplätzen; es wird keine Fondsseite gelesen |
| Gebühren | erfundene Demo-Preisliste: Aktien 4,90 EUR, ETFs 1,90 EUR je Order an jedem Handelsplatz, im Direkthandel und in New York eigene Gebühren, dazu Regeln für die Optionsscheine und Zertifikate der drei Demo-Emittenten. Was comdirect wirklich nimmt, steht in [Gebühren](domain/gebuehren.md) |
| LiveTrading, Branchen, Marktkarte, Kursquellen | die vorhandenen Demo-Daten dieser Fenster |
| Tagesberichte | beim ersten Start die Berichte der Tage davor, jeder mit den Daten seines Tages, danach wie im echten Programm; immer aus Daten, denn ein Sprachmodell gibt es hier nicht (`EarlierDays`) |
| Ereigniskalender, Warnungen vor Zahlen | jede erfundene Firma berichtet einmal im Quartal mit Erwartung und Ergebnis, der Kurs springt am passenden Tag; dazu rund 450 kleine Firmen nur für den Kalender, Dividenden, Hauptversammlungen und Konjunkturdaten. Alles hängt nur vom Datum ab, jede Woche ist gefüllt |

Die Namen der Werte an der Demo-Xetra beginnen mit „Demo“, die US-Firmen tragen Fantasienamen. Alle ISINs
haben den nicht vergebenen Ländercode `XX` mit korrekter Prüfziffer und können deshalb kein echtes Wertpapier
meinen.

### Der US-Markt der Demo

`DemoUsCompanies` nennt die 60 Firmen (Name, Kürzel, Branche, Unterbranche, Börsenwert, Dividende, KGV),
`DemoUsPrices` rechnet ihre Kurse. Der Kurs eines Tages hängt nur von der Aktie und vom Datum ab, nie von „heute“:
Was gestern gespeichert wurde, stimmt morgen noch, und zehn Jahre Tageskurse lassen sich sammeln wie echte. An jedem
Handelstag fällt mindestens eine Aktie deutlich, jede meldet einmal im Quartal Zahlen, und immer sind einige
überverkauft, nahe am Jahrestief oder auf einem neuen Hoch. Eine fertige Suche im Screener findet deshalb an (fast)
jedem Tag etwas. Der Stand des Index ist die Summe seiner Mitglieder.

### Optionsscheine und Zertifikate der Demo

`DemoDerivatives` ist kein gespeicherter Bestand, sondern eine Regel: Aus der WKN folgen Emittent, Basiswert, Art,
Basispreis und Laufzeit. Dieselbe WKN meint deshalb bei jedem Start dasselbe Produkt, auch im Depot oder auf der
Watchlist von gestern. Es gibt klassische und Discount-Optionsscheine, Turbos mit und ohne Laufzeitende, Mini
Futures, Faktor-, Discount-, Bonus- und Reverse-Bonus-, Express-, Outperformance-, Sprint-, Kapitalschutz-, Index-
und Basket-Zertifikate und Aktienanleihen.

`DemoPaper` rechnet die Kurse mit denselben Formeln, mit denen das Programm Produkte bewertet
(`domain.trading.derivative.pricing`). Kurs, Trefferliste, Datenblatt und Chart eines Produkts passen zusammen und
folgen dem Basiswert. Wird eine Knock-out-Schwelle erreicht, endet das Produkt in genau dieser Minute und hat danach
keinen Geld- und Briefkurs mehr. Die Emittenten unterscheiden sich in Spanne und Preisaufschlag, „Demo Emittent“ ist
der günstigste.

Ein Beispielprodukt für einen Test liefert `DemoBroker.derivatives().example("DEMO-ARVX", ProductType.CLASSIC_CALL)`:
nahe am Kurs, mindestens ein halbes Jahr Restlaufzeit oder endlos.

## Einschränkungen

- Zusätzliche Nachrichtenanbieter (Finviz, Feeds, SEC) werden im Demo-Modus nicht abgefragt; an
  ihrer Stelle stehen einige erfundene englische Schlagzeilen („Simulated headline“).
- Orders gehen im Demo-Modus nur in die erfundenen Demo-Depots oder ins Übungskonto. Beide führen nach denselben
  Regeln aus (`OrderMatching`): Kauf zum Briefkurs, Verkauf zum Geldkurs, mit Demo-Gebühren. Die Demo-Depots beginnen bei
  jedem Start neu, das Übungskonto bleibt erhalten.
- Die Login-Einstellungen bleiben erreichbar, werden im Demo-Modus aber nicht benutzt.

## Für Entwickler und Tests

- `ai-trader-adapter-demo`, Paket `adapter/demo/app`: `DemoBroker` bündelt alle Quellen
  (Sitzung, `DemoAppMarket`, `DemoNews`, `DemoSecurityInfo`, `DemoDerivativeFinder`, `DemoIndexes`,
  Firmenlisten `DemoCompanies` und `DemoUsCompanies`) auf der vorhandenen `DemoDataSupply` des Handelssystems.
  Eigene Tageskurse und Handelszeiten bekommt ein Wert über `DemoMarket.course(...)`.
- `ai-trader-desktop`: `DemoMode` (Schalter, Uhr, Erstbefüllung) und `AppSources` (alle äußeren
  Quellen als ein Bündel, `live(...)` oder `demo(...)`). `AiTraderApplication` baut die Anwendung
  nur auf diesem Bündel auf; ein Fenster kann so nicht halb am Broker und halb an der Demo hängen.
- Neue Fenster brauchen nichts Eigenes, solange sie über `DesktopContext` lesen. Eine neue äußere
  Quelle gehört als Port in `AppSources` und bekommt ihr Gegenstück im `DemoBroker`.
- Tests: `DemoBrokerTest` (Quellen: vollständig, untereinander stimmig, wiederholbar), `DemoDerivativesTest`
  (Optionsscheine und Zertifikate) und
  `DemoModeApplicationTest` (startet die zusammengebaute Anwendung im Demo-Modus, öffnet jede
  Fensterart, trennt und verbindet neu; Bildschirmfoto unter
  `ai-trader-desktop/build/ui-preview/demo-mode-application.png`).
- Ein Oberflächentest von außen startet mit
  `--demo -Daitrader.demo.time=… -Daitrader.home=<leerer Ordner>` und findet dann immer denselben
  Zustand vor.
