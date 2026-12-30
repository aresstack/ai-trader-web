# S11: ETF-Screener mit Kosten bis zum Ausstieg

Stand des Pakets S11. Fenster: **Panel öffnen → ETF-Screener** (`PanelKind.ETF_SCREENER`).

## Geänderte Module

| Modul | Paket | Inhalt |
| --- | --- | --- |
| `ai-trader-core` | `domain/research/etf` | Anteilsklasse (`EtfProduct`), Indexidentität, Profil und Filter, Trefferstufe, Aktionsbedingungen (`EtfSpecial`, `PromotionCheck`), Kostenvergleich (`EtfCostComparison`) |
| `ai-trader-core` | `application/research/etf` | Ports: `EtfSourcePort`, `EtfTableReader`, `EtfProfileStore`, `EtfSpecialSource` |
| `ai-trader-analysis` | `analysis/research/etf` | `EtfNames` (Angaben aus dem Fondsnamen), `EtfMatcher`, `EtfScreener`, `BrokerEtfSource`, `ImportedEtfSource`, `EtfPromotions`, `EtfTradeCosts`, `EtfVariants` |
| `ai-trader-adapter-finviz` | `adapter/finviz/etf` | `FinvizEtfTable`: liest eine eingefügte Finviz-ETF-Tabelle (Tabulator oder CSV) |
| `ai-trader-adapter-comdirect` | `adapter/comdirect/etf` | `ComdirectEtfPages` (Stammdaten je ISIN von der öffentlichen Fondsseite), `ComdirectEtfSearch` (öffentliche ETF-Suche), `EtfPageText` |
| `ai-trader-desktop` | `demo/ui/fx/research/etf` | `EtfFeature` (Andockstelle), `EtfWorkbench`, `EtfScreenerView`, `EtfFiles`, `EtfText`; `research-etf.css` |

Außerhalb der eigenen Verzeichnisse wurde nichts geändert. Speicherort: `~/.ai-trader/research/etf/etf-screener.json` (Profile, Aktionen, Einstellungen, zuletzt eingefügte Tabelle).

## Verhalten

- **Trefferstufen.** Direkter Treffer nur bei gleichem Index (Familie und Zusätze wie "ex USA") und erfüllten Filtern. MSCI World, MSCI World ex USA, ACWI und FTSE All-World sind getrennte Indizes. Abweichende Produkte stehen getrennt als Alternative; fehlt eine Angabe, bleibt der Treffer "ungeprüft". Ein US-Produkt wird nie stillschweigend durch einen UCITS-ETF ersetzt. Gehebelte und inverse Produkte sind eigens markiert und nie direkte Treffer.
- **Quellen laufen unabhängig.** Fällt eine aus oder liefert sie eine leere Seite, bleibt ihr letzter gültiger Stand mit Warnung stehen; die anderen Quellen und die Kostenrechnung arbeiten weiter.
- **Handelbare Varianten.** Je Handelsplatz Brief, Geld, Zeit, Spread, ganze Stückzahl, Restbudget, Kauf- und Verkaufskosten, Ergebnis bei sofortigem Verkauf, nötiger Geldkurs für Kostendeckung und für die gewählten Gewinnziele (Vorgabe 10 und 50 EUR).
- **Rechnung.** Ergebnis = Stück × (Geld − Brief) − Kaufkosten(Stück × Brief) − Verkaufskosten(Stück × Geld), nach Handelskosten und vor Steuern. Der Spread steckt in den beiden Kursen und wird nicht noch einmal abgezogen. Zielkurse werden Preisschritt für Preisschritt gesucht, die Verkaufsgebühr wird an jedem Schritt neu erfragt. Alles in `BigDecimal`, Uhr injizierbar.
- **Gebühren.** Reihenfolge: eigene Angabe im Fenster → geprüfte ETF-Aktion → `CostPlanning.fee` (P1) mit Produktgruppe `ETF`, Handelsplatz = Börsenkennung, Emittent = Fondsanbieter. Es gibt keinen zweiten Gebührenrechner. Unbekannte Gebühren bleiben "offen"; dann werden keine Ergebnisse gerechnet.
- **Orderkostenvorschau.** Für die gewählte Variante fragt das Fenster von selbst die unverbindliche Kostenvorschau des Brokers für genau diese Stückzahl zum Briefkurs. Weicht sie von der Rechnung ab, steht das als Warnung da; die Rechnung wird nicht ersetzt. Ohne Quelle steht der Grund im Fenster.
- **Stammdaten von selbst.** Nach jeder Suche liest das Fenster im Hintergrund für die gezeigten Anteilsklassen die öffentliche comdirect-Fondsseite (`EtfMasterData`, höchstens 25 je Lauf) und zeigt die Treffer mit laufenden Kosten, Fondsvolumen, Replikation, Ertragsverwendung, Fondswährung, Fondsgesellschaft und Benchmark erneut. Eine genannte Angabe ersetzt die aus dem Namen gelesene und trägt die Herkunft `comdirect-Stammdaten`. Gelesenes bleibt sieben Tage gültig und liegt in `etf-master-data.json`; ältere Angaben bleiben in Gebrauch, wenn das Nachlesen scheitert. Eine fehlgeschlagene Anteilsklasse wird frühestens nach einer Stunde wieder gefragt. Im Demo-Modus wird nichts gelesen.
- **ETF-Suche bei comdirect.** Die öffentliche Suche ist eine dritte Quelle neben der Instrumentsuche der Sitzung und der eingefügten Tabelle. Sie liefert Treffer mit ISIN und, wo die Trefferliste sie nennt, Kosten und Volumen. Erkennt sie den Seitenaufbau nicht, meldet nur diese Quelle einen Fehler.
- **Seitenadressen ändern.** Zieht comdirect eine Seite um, genügt `~/.ai-trader/research/etf/etf-pages.json` mit `{"masterData": ["https://…/%s"], "search": ["https://…?q=%s"]}`; `%s` steht für ISIN bzw. Suchtext.
- **Profile.** ETF-Profile liegen in der Profilverwaltung des Aktien-Screeners (`Screeners`, `ScreenerProfile`, `JsonScreenerStore`), in einer eigenen Instanz mit der Datei `~/.ai-trader/research/etf/profiles.json` und dem Anbieter `etf`. So erscheinen sie nie unter den Aktien-Screenern. Jede Vorgabe ist ein Filtercode `schlüssel=wert` (`EtfProfileShelf`). Profile aus der früheren eigenen Ablage werden beim ersten Start übernommen.
- **Tarifregeln für ETFs.** Der Screener fragt mit Produktgruppe `ETF` und nennt den Handelsplatz als `Kennung|Name`, sodass eine Regel beides nennen darf. Das Tarifmodell von P1 braucht dafür keine Änderung; die Tarifvorlage trägt ungeprüfte Platzhalterregeln.
- **ETF-Aktion.** Der Nutzer trägt Aktion und Teilnehmerliste selbst ein. Geprüft werden einzeln: Teilnahme, Ausführungsart (Einmalkauf ≠ Sparplan), Seite, Handelsplatz, Volumen (ab/über), Depotmodell, Zeitraum, Nachweis. Die Aktion gilt nur, wenn alle Bedingungen erfüllt sind. Eine Kaufaktion überträgt sich nie auf den Verkauf.

## Zugriffswege je Quelle

| Quelle | Zugriff | Status |
| --- | --- | --- |
| comdirect-Universum (Instrumentsuche, Kurse je Handelsplatz) | automatischer Abruf über die angemeldete Sitzung | nur Fixture; live unverifiziert |
| Finviz-ETF-Screener | Tabellenimport (Einfügen aus der Zwischenablage) und externer Link | Leser mit synthetischer Tabelle getestet; kein programmatischer Abruf der kostenlosen Seite |
| Tarif und Gebühren | `CostPlanning` (P1) oder eigene Angabe | Demo-Tarif synthetisch; Live-Tarif gilt bis zur Bestätigung als unbekannt |
| ETF-Aktionen und Teilnehmerliste | Eingabe durch den Nutzer | fehlt als Datenquelle |
| Laufende Kosten, Fondsvolumen, Replikation, Ertragsverwendung, Benchmark | automatischer Abruf der öffentlichen comdirect-Fondsseite je ISIN; zusätzlich aus der eingefügten Tabelle | nur Fixture (erfundene Seiten); Adressen und Beschriftungen der echten Seite unverifiziert |
| comdirect-ETF-Suche | automatischer Abruf der öffentlichen Suche | nur Fixture; Adresse und Aufbau der Trefferliste unverifiziert |
| Orderkostenvorschau des Brokers | automatisch je gewählter Variante über `TradingData.brokerCosts()` (nur lesend) | nur Fixture; live meldet der Port "nicht verfügbar", bis der Datenvertrag der Kostenauskunft belegt ist |
| Währungsumrechnung | gemeinsamer Dienst `CurrencyRates` ([Wechselkurse](../../domain/waehrungen.md)) | Kurse bleiben in der Handelswährung, Volumen, Gebühren und Ergebnisse stehen in der Budgetwährung; der Kurs steht im Hinweis. Ein Aufschlag der Bank auf den Wechselkurs ist nicht enthalten |

## Tests

Alle mit synthetischen Daten (`DEMO…`).

| Test | Klasse |
| --- | --- |
| T09 | `EtfIndexMatchTest` |
| T10 | `EtfPromotionTest` |
| T11 | `EtfTradeCostsTest` (Rechenbeispiel: −14,40; 100,62; 101,12; 103,12; variable Verkaufsgebühr und Preisschrittwechsel getrennt) |
| T14 | `EtfSourceFailureTest` |
| Tarifregeln | `EtfTariffRulesTest` (echte Tarifauswahl von P1 mit synthetischem ETF-Tarif) |
| Kostenvorschau | `EtfOrderCostPreviewTest` |
| Profilverwaltung | `EtfProfileShelfTest` |
| Stammdaten und Suche | `EtfMasterDataTest`, `ComdirectEtfReadersTest` |
| weitere | `ImportedEtfSourceTest`, `EtfVariantsTest`, `FinvizEtfTableTest`, `EtfWorkbenchTest`, `EtfScreenerViewTest` (FX) |

Befehle:

```
./gradlew :ai-trader-analysis:test --tests '*research.etf*'
./gradlew :ai-trader-adapter-finviz:test --tests '*etf*'
./gradlew :ai-trader-adapter-comdirect:test --tests '*etf*'
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" ./gradlew :ai-trader-desktop:test --tests 'demo.ui.fx.research.etf.*'
```

## Einschränkungen und offene Punkte

- Die Leser der comdirect-Seiten sind gegen erfundene Seiten getestet, weil comdirect aus der Entwicklungsumgebung nicht erreichbar ist. Ob die Adressen (`/inf/etfs/<ISIN>`, Suche) und die Beschriftungen stimmen, zeigt erst ein Lauf am Rechner des Nutzers. Stimmt etwas nicht, bleiben die Angaben "offen" und die Quellenzeile nennt den Grund; alles andere läuft weiter.
- Von Hand bleiben: ETF-Aktionen mit Teilnehmerliste, echte Tarifsätze, Depotmodell. Der Tagesumsatz kommt weiter nur aus der eingefügten Tabelle.

- Echte Sätze für die Produktgruppe `ETF` muss der Nutzer in seiner Tarifdatei eintragen und bestätigen; bis dahin bleiben Gebühren "offen" und die eigenen Angaben im Fenster sind der Ausweg.
- Angaben zur Anteilsklasse stammen aus dem Fondsnamen. Kürzt comdirect Namen ab, bleibt der Index unerkannt und der Treffer "ungeprüft". Das Namensformat ist live nicht belegt.
- Zeilen ohne ISIN (US-Ticker aus Finviz) werden nicht bei comdirect nachgeschlagen und bleiben "ungeprüft".
- Ist das Preisraster eines Handelsplatzes unbekannt, wird mit Schrittweite 0,01 gerechnet und das im Fenster gesagt.
- `FinvizEtfTable` enthält eine eigene Zeilentrennung, die der aus S6 gleicht; Zusammenlegen ist Sache der Integration.
- Der Filter für das Fondsvolumen rechnet mit dem heutigen Wechselkurs um; nur ohne Kurs bleibt der Treffer "ungeprüft".
- Es wird keine Order aufgegeben; das Fenster rechnet nur.
