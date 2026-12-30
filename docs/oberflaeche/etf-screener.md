# ETF-Screener

Das Fenster `ETF_SCREENER` beantwortet drei Fragen: Welche ETFs gibt es für eine Region, eine Branche oder ein Thema? Worin
unterscheiden sie sich? Was kostet der Kauf? Beim Öffnen stehen die größten ETFs für die ganze Welt da, drei davon schon im
Vergleich. Niemand muss vorher etwas einstellen, einfügen oder suchen.

![ETF-Screener](../screenshots/etf-screener-metal.png)

Das Bild stammt aus dem Demo-Modus mit erfundenen ETFs, Unternehmen und Kursen.

## Was man sieht

- **Bereiche:** Regionen, Branchen und Themen, dahinter die Veränderung ihres größten ETF in einem Jahr. In einem schmaleren
  Fenster wird die Liste zum Aufklappmenü.
- **Tabelle:** Name, Kosten, Größe, Veränderung in einem Jahr und ob der ETF ausschüttet, der größte zuerst. Verlauf, Kurs,
  Heute, Index, Abbildung, ISIN und WKN holt ein Rechtsklick auf die Spaltentitel dazu.
- **Vergleich:** der gewählte ETF neben bis zu drei angehakten, im Chart und Zeile für Zeile. Der beste Wert einer Zeile ist
  fett. Solange nichts angehakt ist, schlägt das Programm zwei passende vor: andere Indizes desselben Bereichs mit derselben
  Behandlung der Dividenden, sonst andere Anbieter. Ein ETF behält seine Farbe, solange er im Vergleich ist.
- **Größte Positionen:** die zehn größten Unternehmen je ETF und wie viele davon alle gemeinsam haben. Ein Klick auf ein
  Unternehmen öffnet seinen Chart.
- **Kaufkosten**, anfangs zugeklappt: je Handelsplatz Geld, Brief, Gebühr und ab welchem Kurs der Kauf im Plus ist, für einen
  frei gewählten Betrag. Der günstigste Handelsplatz ist fett. Solange der Teil offen ist, werden die Kurse alle 30 Sekunden
  neu gelesen. Unter ⋯ stehen eigene Kosten, Gewinnziele und ETF-Aktionen
  ([wie gerechnet wird](../trading-system/packages/s11-etf-screener.md)). Eine Order gibt das Fenster nicht auf.
- **Suche** nach Name, Index, Anbieter, ISIN oder WKN. Was nicht in der Liste steht, wird bei comdirect gesucht.
- **Filter** nach Kosten, Größe, Swap und Anbieter hinter dem Trichter. Wer ihn ausschaltet, schaltet auch die Filter aus:
  Was man nicht sieht, blendet nichts aus.

Das Fenster folgt dem Wertpapier im Fokus, wenn es ein ETF ist, und merkt sich Bereich, Auswahl, Häkchen, Filter, Zeitraum
und Breiten.

## Woher die Zahlen kommen

| Angabe | Quelle |
|---|---|
| Welche ETFs es gibt, dazu Kosten, Größe, Index, Abbildung | `etf-list.tsv` im Kern: 282 ETFs in 30 Bereichen, öffentliche Angaben der Anbieter mit Datum. Kosten und Größe der verglichenen ETFs liest das Programm von der Fondsseite bei comdirect nach und behält sie sieben Tage. |
| Kurse, Veränderung, Chart | Tageskurse aus dem gemeinsamen Bestand ([Tageskurse](../architecture/tageskurse.md)), je Bereich eine Gruppe `etf:<BEREICH>`. Zehn Jahre werden nur für die verglichenen ETFs gelesen. |
| Größte Positionen | `index-positions.tsv` im Kern: die zehn größten Werte je Index mit Gewicht und Stand, aus den Datenblättern der Indexanbieter. |
| Kaufkosten | Kurse der Sitzung, Gebühren in dieser Reihenfolge: eigene Angabe, geprüfte Aktion, [Preisliste von comdirect](../domain/gebuehren.md), unverbindliche Kostenvorschau des Brokers. |

Beträge in fremder Währung rechnet `CurrencyRates` in Euro um. Was niemand weiß, bleibt leer oder ein Strich und zählt bei
keinem Filter und keinem Bestwert mit.

## Abweichung vom Index

Die Verläufe der Indizes mit Dividenden gibt es nicht frei. „Zum Index“ wird deshalb geschätzt: Alle thesaurierenden ETFs auf
denselben Index werden um ihre Kosten bereinigt, ihr mittlerer Verlauf steht für den Index (`IndexGap.estimated`). Solche
Werte tragen ein „≈“, und der Tooltip sagt, aus wie vielen ETFs geschätzt wurde. Nur wo der Kurs eines passenden Index bekannt
ist, wird direkt gemessen. Ausschüttende ETFs bekommen einen Strich, weil ihrem Kurs die Dividenden fehlen.

## Die Listen pflegen

`etf-list.tsv` und `index-positions.tsv` liegen in `ai-trader-core/src/main/resources/com/aresstack/aitrader/application/research/etf/`.
Der Kopf jeder Datei erklärt ihre Spalten. Eine Zeile mehr genügt für einen weiteren ETF. `EtfCatalogTest` prüft ISIN,
Bereich, Reihenfolge und Gewichte und ob die großen ETFs ihre Positionen haben. Das Programm selbst liest keine
Vergleichsseiten im Netz.

## Aufbau im Code

| Baustein | Aufgabe |
|---|---|
| `EtfCatalog`, `EtfPositions` (core) | Die beiden Listen. |
| `FundCourse`, `IndexGap`, `FundLines`, `SharedPositions` (analysis) | Verlauf, Abweichung vom Index, gemeinsamer Zeitraum im Chart, gemeinsame Positionen. |
| `EtfDesk` | Der eine Stand für Fenster, Berater und Suche: ETFs eines Bereichs, Treffer der Suche, Vergleich. Rechnet im Hintergrund und meldet Änderungen. |
| `EtfView` | Ordnet die Teile je nach Breite an. |
| `FundTable`, `FundChart`, `FundCompare`, `PurchaseView` | Tabelle, Chart, Vergleich, Kaufkosten. |
| `Lineup` | Welche ETFs nebeneinanderstehen und in welcher Farbe. |

Andere Fenster führen hierher, indem sie den ETF auswählen (`StockInstruments.select`) und das Fenster öffnen. Die Suche in
der Titelleiste kennt jeden Bereich („ETFs Technologie“). Die Berater haben `etf_search` und `etf_compare`, beide auch ohne
offenes Fenster.

## Noch nicht mit einer echten Anmeldung geprüft

- ob comdirect jeden der 282 ETFs unter seiner ISIN findet und wie lange der erste Durchgang dauert
- ob die Kostenvorschau für jeden Handelsplatz antwortet, auch für den Verkauf
- die Suche über die Liste hinaus und die Fondsseiten von comdirect
- wie comdirect Gold und andere Rohstoffe einordnet, die rechtlich keine Fonds sind
