# S11: Was ein ETF-Kauf kostet

Die Rechnung hinter dem Teil „Kaufkosten“ im [ETF-Screener](../../oberflaeche/etf-screener.md): je Handelsplatz ganze Stücke,
Gebühren, Ergebnis und ab welchem Kurs der Kauf im Plus ist. Wie das Fenster aussieht und woher Liste, Kurse und Positionen
kommen, steht dort.

## Bausteine

| Modul | Paket | Inhalt |
| --- | --- | --- |
| `ai-trader-core` | `domain/research/etf` | Anteilsklasse (`EtfProduct`), Indexidentität, Aktionsbedingungen (`EtfSpecial`, `PromotionCheck`), Kostenvergleich (`EtfCostComparison`); ein ETF der Liste (`EtfFund`, `EtfArea`) |
| `ai-trader-core` | `application/research/etf` | `EtfCatalog`, `EtfPositions` und die Anschlüsse `EtfSourcePort`, `EtfMasterDataPort` |
| `ai-trader-analysis` | `analysis/research/etf` | `EtfNames` (Angaben aus dem Fondsnamen), `EtfScreener`, `EtfMatcher`, `BrokerEtfSource`, `SearchedEtfSource`, `EtfMasterData`, `EtfPromotions`, `EtfTradeCosts`, `EtfVariants`, `EtfOrderCostPreview` |
| `ai-trader-adapter-comdirect` | `adapter/comdirect/etf` | `ComdirectEtfPages` (Stammdaten je ISIN von der öffentlichen Fondsseite), `ComdirectEtfSearch` (öffentliche ETF-Suche) |
| `ai-trader-desktop` | `demo/ui/fx/research/etf` | `PurchaseDesk` und `PurchaseView` (die Kaufkosten), `EtfWorkbench` (Suche und Rechnung), `EtfFiles` (Betrag, Ziele, eigene Kosten, Aktionen) |

Gespeichert wird in `~/.ai-trader/research/etf/etf-screener.json`.

## Rechnung

- Ergebnis = Stück × (Geld − Brief) − Kaufkosten(Stück × Brief) − Verkaufskosten(Stück × Geld), vor Steuern. Die Spanne steckt
  in den beiden Kursen und wird nicht noch einmal abgezogen.
- Gekauft werden so viele ganze Stücke, wie der Betrag samt Kaufkosten erlaubt.
- „Im Plus ab“ und die Kurse für die gewünschten Gewinne werden Preisschritt für Preisschritt gesucht, die Verkaufsgebühr wird
  an jedem Schritt neu erfragt. Ist das Preisraster eines Handelsplatzes unbekannt, gilt eine Schrittweite von 0,01.
- Alles rechnet mit `BigDecimal`, die Uhr lässt sich vorgeben.
- Handelt ein Platz in einer anderen Währung, bleiben die Kurse in ihr, Betrag, Gebühren und Ergebnisse stehen in Euro
  ([Wechselkurse](../../domain/waehrungen.md)). Der Aufschlag der Bank auf den Wechselkurs ist nicht enthalten.

## Woher die Gebühren kommen

In dieser Reihenfolge, das erste zählt:

1. die eigene Angabe unter ⋯ → „Kosten und Ziele anpassen …“
2. eine ETF-Aktion, die für diesen Kauf nachweislich gilt
3. die [Preisliste von comdirect](../../domain/gebuehren.md) mit den eigenen Angaben aus den Einstellungen (`CostPlanning.fee` mit der
   Produktgruppe `ETF`)
4. wo die Preisliste nichts sagt, die unverbindliche Kostenvorschau des Brokers für genau diese Stückzahl zum Briefkurs
   (`EtfOrderCostPreview`)

Bleibt danach etwas offen, steht im Fenster, was fehlt, und es werden keine Ergebnisse gezeigt.

## ETF-Aktion

Der Nutzer trägt Aktion und Teilnehmerliste selbst ein. Geprüft werden einzeln: Teilnahme, Ausführungsart (Einmalkauf ist kein
Sparplan), Seite, Handelsplatz, Volumen, Depotmodell, Zeitraum, Nachweis. Die Aktion gilt nur, wenn alles erfüllt ist. Eine
Aktion für den Kauf überträgt sich nie auf den Verkauf.

## Suche über die Liste hinaus

Findet das Fenster etwas nicht in der Liste, fragt es die Instrumentsuche der Sitzung und danach die öffentliche ETF-Suche von
comdirect. Beide laufen unabhängig: Fällt eine aus, bleibt ihr letzter gültiger Stand, die andere arbeitet weiter. Zu jedem
Treffer liest `EtfMasterData` Kosten, Größe, Abbildung und Ausschüttung von der Fondsseite, höchstens 25 je Lauf, sieben Tage
gültig. Nach einem Fehler fragt es frühestens in einer Stunde wieder. Im Demo-Modus wird nichts gelesen.

Zieht comdirect eine Seite um, genügt `~/.ai-trader/research/etf/etf-pages.json` mit
`{"masterData": ["https://…/%s"], "search": ["https://…?q=%s"]}`; `%s` steht für ISIN oder Suchtext.

Die frühere Übernahme einer eingefügten Finviz-Tabelle und die gespeicherten ETF-Profile gibt es nicht mehr. US-Fonds darf ein
deutscher Privatanleger ohnehin meist nicht kaufen, und die Liste steht jetzt von selbst da.

## Tests

Alle mit erfundenen Daten (`DEMO…`).

| Test | Klasse |
| --- | --- |
| T09 | `EtfIndexMatchTest` |
| T10 | `EtfPromotionTest` |
| T11 | `EtfTradeCostsTest` (Rechenbeispiel: −14,40; 100,62; 101,12; 103,12; variable Verkaufsgebühr und Preisschrittwechsel getrennt) |
| T14 | `EtfSourceFailureTest` |
| Tarif, Kostenvorschau, Varianten | `EtfTariffRulesTest`, `EtfOrderCostPreviewTest`, `EtfVariantsTest`, `PurchaseDeskTest` |
| Stammdaten und Suche | `EtfMasterDataTest`, `ComdirectEtfReadersTest` |

```
./gradlew :ai-trader-core:test --tests '*research.etf*'
./gradlew :ai-trader-analysis:test --tests '*research.etf*'
./gradlew :ai-trader-adapter-comdirect:test --tests '*etf*'
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" ./gradlew :ai-trader-desktop:test --tests 'demo.ui.fx.research.etf.*'
```

## Offen

- Adressen und Beschriftungen der comdirect-Seiten sind nur gegen erfundene Seiten getestet, weil comdirect aus der
  Entwicklungsumgebung nicht erreichbar ist. Stimmt etwas nicht, bleiben Angaben leer, alles andere läuft weiter.
- Aktionen mit ihrer Liste der ETFs trägt der Nutzer von Hand ein; eine Quelle dafür gibt es nicht.
- Kürzt comdirect den Namen eines ETF ab, den die Liste nicht kennt, kann der Index unerkannt bleiben.
