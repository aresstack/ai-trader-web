# Markttiefe (Marktorderbuch, Level 2)

Stand: 2026-12-15. Abgrenzung: Marktorderbuch ist nicht die Historie eigener Orders.

## Quellen

- Legacy: app/src/main/java/de/xtpro/xtpclient/application/core/marketdata/TickerL2Book.java, Blob 9672344a08366b87d26b273c8dacf3a3b2e8dbd3.
- Legacy: TickUpdates.java und TickerListener.java, siehe [Marktdaten](market-data.md).
- Web: 1995.016fbb0d66934f30.js, Marktdepth-Widget; main.db9aada47c70ba74.js, subTickerWithDepth.

## Vergleich der Buchstruktur

Legacy hält Bid- und Ask-Updates sowie separate Snapshot-Maps, Clear-Flags und einen Snapshot-Completion-Indikator. TickerL2Book baut aus Map-Werten je Seite ein sortiertes Array mittels TickComparator auf. ExtendedL2Tick enthält kumulierten Preis und Menge; ein BitSet markiert geänderte sowie weggefallene Zeilen.

Web verwendet bidBook/askBook-Arrays aus dem Ticker. Das Widget bildet Zeilen bis zum Maximum der beiden Seitenlängen, die Seiten dürfen unterschiedlich lang sein. Bei fehlender/leerer Seite wird gegebenenfalls der passende L1-Wert angezeigt. Jede Seite wird unabhängig kumuliert. Die UI kennt bidTime, bidSize, bidPrice, bidCumSize, bidCumPrice und die analogen Ask-Spalten. Preisformatierung nutzt den Instrument-Preisfaktor.

## Besonders starker Befund: identische kumulative Preislogik

Die Java-Methode sortBook und die JavaScript-Berechnung der kumulierten Buchzeilen implementieren dieselbe mathematische Logik für eine bereits geordnete Seite:

1. Ein Eintrag mit Preis null im numerischen Sinn (0) erhöht die kumulierte Marktmenge M.
2. Andere Einträge mit Menge ungleich null erhöhen die kumulierte Limitmenge L und aktualisieren deren gewichteten Mittelpreis P_L.
3. Kumulierte Menge Q = M + L.
4. Falls Q = 0, kumulierter Preis = 0. Sonst P = (L * P_L + M * aktueller Zeilenpreis) / Q.

Die Sonderbehandlung der numerischen Null ist in beiden Clients nachgewiesen. Die fachliche Interpretation als unbepreiste Marktorder wird durch die Variablennamen gestützt, muss jedoch für einzelne Handelsplätze bestätigt werden. Java sortiert vor der Berechnung; die untersuchte Web-Funktion iteriert in der erhaltenen Array-Reihenfolge. Gemeinsame Formel ist kein Nachweis identischer Reihenfolge, Datenrechte oder vollständiger Wire-Kompatibilität.

### Synthetisches Rechenbeispiel

| Zeile (Ask, angenommen aufsteigend) | Preis | Menge | Kumulierte Menge | Kumulierter Preis |
|---|---:|---:|---:|---:|
| 1 | 0 | 50 | 50 | 0 |
| 2 | 100 | 100 | 150 | 100 |
| 3 | 101 | 200 | 350 | 100.7142857143 |

Die letzte Zeile ergibt sich aus (100*100 + 101*200 + 50*101)/350. Es handelt sich nicht um tatsächliche Marktdaten oder eine Ausführungspreisgarantie.

## AiTrader-Entwurf

MarketDepthSnapshot mit ListingId, Zeitbezug, getrennten Buchseiten und Vollständigkeits-/Qualitätsinformation. BookEntry als fachliche Zeile; nicht vorschnell annehmen, dass jede Zeile bereits ein aggregiertes Preislevel ist. Eigener stateless BookDepthCalculator als unabhängig testbare Fachlogik. Sortierung und Normalisierung aus dem Providervertrag ableiten. Unbepreiste Einträge explizit modellieren statt implizit als echte Nullpreise zu behandeln, sobald die Semantik gesichert ist.

Tests: leere Seite, L1-Fallback, ungleiche Seitengröße, numerische Null, Menge null, mehrere Markt- und Limitzeilen, gewichteter Preis, Reihenfolge, Zeilenlöschung, neuer Snapshot, Feedverlust. Prüfen: Preisfaktoren, negative Preise, venueabhängige Semantik, Level-/Market-Maker-ID, tatsächliche Tiefe und Marktdatenrechte.

## Umsetzung (Ticket #7)

Stand: 2026-12-19. Lesende Markttiefe, keine Handelsaktionen.

- Fachkern `com.aresstack.aitrader.domain.depth`: `BookEntry` (Zeile, unbepreist = leerer Preis statt 0), `BookDepthCalculator` (Sortierung und Kumulation, zustandslos), `MarketDepthBook` (Snapshot, Änderungen `Upsert`/`Remove`/`Clear`, Unterbrechung), `MarketDepth` mit `DepthStatus` PENDING, AVAILABLE, NOT_PROVIDED, INTERRUPTED.
- Sortierung wie Legacy-`TickComparator`: unbepreiste Zeilen zuerst, dann bester Preis (Geld absteigend, Brief aufsteigend), bei gleichem Preis Market-Maker, dann größere Menge.
- Kumulation nach obiger Formel. Abweichung zur Anzeige: Wo beide Clients 0 als kumulierten Preis zeigen (Q = 0 oder unbepreiste Zeile), liefert der Kern einen leeren Wert; die Oberfläche zeigt „–“.
- Port: `MarketDataPort.subscribeDepth`; `MarketDepthFeed` (über `MarketOverview.subscribeMarketDepth`) legt je Abonnement ein neues Buch an. Feed-Fehler oder Änderung ohne Snapshot verwerfen das Buch (INTERRUPTED); Callbacks nach dem Schließen werden ignoriert. Instrument-, Handelsplatz- oder Verbindungswechsel erzeugen ein neues Abonnement ohne Altzeilen.
- TBMX: eigenes Topic `ticker` mit `marketDepth` = 10 und `includeDayStats` (wie subTickerWithDepth im Web-Client), getrennt vom L1-Ticker. Textdeltas werden bereits zu vollständigem JSON aufgelöst, daher ist jede Nachricht ein Snapshot; fehlende Zeilen gelten als gelöscht. Fehlen `bidBook` und `askBook`, wird NOT_PROVIDED gemeldet und kein L1-Ersatz gebildet. Preis 0 wird als unbepreist übernommen.
- Ungeprüft am Wire: Feldnamen innerhalb der Buchzeilen. Gelesen werden `price`, `size`, `time` (Epoch-ms) sowie optional `mmid` und `count`; Zeilen ohne numerischen Preis werden übersprungen. Mit einem echten Abonnement prüfen, ebenso Preisfaktor und venueabhängige Tiefe.
- Oberfläche: Fenster „Markttiefe“ (mehrfach öffnenbar, folgt der Verknüpfungsgruppe) mit Geld/Brief nebeneinander: Menge, Kurs, Σ Menge, Ø Kurs; optional Zeitspalten. Unbepreiste Zeilen heißen „billigst“ (Geld) bzw. „bestens“ (Brief).
