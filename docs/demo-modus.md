# Demo-Modus für die ganze Anwendung

Stand: 2026-12-22.

Mit `--demo` läuft die gesamte Anwendung ohne Anmeldung, ohne Brokersitzung und ohne
Netzzugriff auf frei erfundenen Daten. Gedacht ist das zum Ausprobieren, für die Entwicklung und
für automatisierte Oberflächentests.

## Start

```
java -jar AiTrader.jar --demo
./gradlew :ai-trader-desktop:run --args=--demo
```

Gleichwertig ist die VM-Option `-Daitrader.demo=true`. Das Fenster trägt im Titel den Zusatz
„Demo-Modus (erfundene Daten, keine Anmeldung)“. Die Verbindung steht sofort; „Trennen“ und
„Verbinden“ funktionieren wie sonst, nur ohne Login und photoTAN.

| Schalter | Wirkung |
|---|---|
| `--demo` oder `-Daitrader.demo=true` | Demo-Modus für alles |
| `-Daitrader.demo.time=2026-03-02T09:30:00Z` | Uhr anhalten: alle Zahlen sind dann bei jedem Lauf gleich (für Oberflächentests) |
| `-Daitrader.home=<Ordner>` | eigenes Datenverzeichnis; ohne Angabe nutzt der Demo-Modus `~/.ai-trader/demo` |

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
| Suche, Watchlist | 12 erfundene Aktien („Demo Industrie AG“ bis „Demo Logistik AG“), 5 Demo-Derivate, EUR/USD; Suche nach Name, WKN, Symbol und ISIN. Beim ersten Start legt die Demo die Watchlist „Demo-Werte“ an und stellt Demo Industrie AG in den Fokus. |
| Chart, Multi-Timeframe | Tageskerzen seit Januar 2025, Intraday-Kerzen der letzten zwei Wochen; bei laufender Uhr alle zwei Sekunden ein neuer Stand |
| Kurse, Börsenplätze | drei Handelsplätze je Demo-Basiswert: Echtzeit, verzögert, veralteter Kurs; mit Vortag, Eröffnung, Hoch, Tief |
| Markttiefe, Time & Sales | Orderbuch und Einzelumsätze aus demselben Kursverlauf; ein Handelsplatz meldet bewusst „kein Orderbuch“ |
| Depot, Orders, Statuszeile | zwei Demo-Depots, Referenzposition im ersten |
| Nachrichten | erfundene Meldungen der letzten zwei Wochen, jede beginnt mit „Simulierte Meldung“ |
| Unternehmen, Analysten | erfundene Kennzahlen, Dividenden und Einstufungen für die 12 Demo-Aktien; für jedes andere Wertpapier „nicht verfügbar“ |
| Optionsscheine, Zertifikate | Finder über die Demo-Derivate; Treffer lassen sich in Produktvergleich und Handelsplan übernehmen |
| Marktübersicht, Index-Watchlists | „Demo-Index 12“ und je ein Branchenindex; die mitgelieferte echte Indexsammlung wird im Demo-Modus nicht geladen |
| Handelssystem | wie bisher mit `-Daitrader.trading=demo` (siehe [Demo-Klickpfad](trading-system/packages/p6-oberflaeche.md)) |
| Insidergeschäfte | erfundene Käufe, Verkäufe und Zuteilungen der letzten drei Monate je Demo-Aktie; die SEC wird im Demo-Modus nicht abgefragt |
| ETF-Screener | fünf erfundene Fonds (vier auf den Weltindex, einer auf einen Euro-Index) mit Stammdaten, laufenden Kosten und zwei Handelsplätzen; es wird keine Fondsseite gelesen |
| Gebühren | erfundenes Demo-Preisverzeichnis: Aktien 4,90 EUR, ETFs 1,90 EUR je Order an jedem Handelsplatz, dazu die bisherigen Regeln für die Demo-Optionsscheine; kein echter Tarif |
| LiveTrading, Ereigniskalender, Branchen, Marktkarte, Kursquellen | die vorhandenen Demo-Daten dieser Fenster |

Alle Namen beginnen mit „Demo“. Die ISINs tragen den nicht vergebenen Ländercode `XX` mit
korrekter Prüfziffer und können deshalb kein echtes Wertpapier meinen.

## Einschränkungen

- Der Screener hat noch keine eigenen Demo-Treffer. Das Fenster öffnet sich und ist bedienbar,
  bleibt aber leer, bis man dort selbst etwas einfügt. Die Demo-Aktie DEMO-C trägt bereits den
  Kursverlauf eines Rücksetzers, damit der selbst berechnete Screener sie finden kann.
- Zusätzliche Nachrichtenanbieter (Finviz, Feeds, SEC) werden im Demo-Modus nicht abgefragt; an
  ihrer Stelle stehen einige erfundene englische Schlagzeilen („Simulated headline“).
- Es gibt im Demo-Modus keine Orderfunktion. Das Demo-Depot ändert sich nur durch Testskripte
  (`DemoBroker.supply()`), nie durch eine Order aus der Oberfläche. Verbindliche Orders bleiben wie
  überall gesperrt.
- Die Login-Einstellungen bleiben erreichbar, werden im Demo-Modus aber nicht benutzt.

## Für Entwickler und Tests

- `ai-trader-adapter-demo`, Paket `adapter/demo/app`: `DemoBroker` bündelt alle Quellen
  (Sitzung, `DemoAppMarket`, `DemoNews`, `DemoSecurityInfo`, `DemoDerivativeFinder`, `DemoIndexes`,
  Firmenliste `DemoCompanies`) auf der vorhandenen `DemoDataSupply` des Handelssystems.
- `ai-trader-desktop`: `DemoMode` (Schalter, Uhr, Erstbefüllung) und `AppSources` (alle äußeren
  Quellen als ein Bündel, `live(...)` oder `demo(...)`). `AiTraderApplication` baut die Anwendung
  nur auf diesem Bündel auf; ein Fenster kann so nicht halb am Broker und halb an der Demo hängen.
- Neue Fenster brauchen nichts Eigenes, solange sie über `DesktopContext` lesen. Eine neue äußere
  Quelle gehört als Port in `AppSources` und bekommt ihr Gegenstück im `DemoBroker`.
- Tests: `DemoBrokerTest` (Quellen: vollständig, untereinander stimmig, wiederholbar) und
  `DemoModeApplicationTest` (startet die zusammengebaute Anwendung im Demo-Modus, öffnet jede
  Fensterart, trennt und verbindet neu; Bildschirmfoto unter
  `ai-trader-desktop/build/ui-preview/demo-mode-application.png`).
- Ein Oberflächentest von außen startet mit
  `--demo -Daitrader.demo.time=… -Daitrader.home=<leerer Ordner>` und findet dann immer denselben
  Zustand vor.
