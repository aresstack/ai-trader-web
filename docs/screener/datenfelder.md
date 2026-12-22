# Datenfelder: Finviz und comdirect im Vergleich

Stand 22.12.2026. „comdirect im Trader“ meint, was der Trader heute über den Web-ProTrader (TBMX)
und den Informer tatsächlich erfasst, nicht alles, was comdirect irgendwo anzeigt. Die
Finviz-Spalten sind die öffentlich dokumentierten Bereiche; welche Spalten ein Lauf wirklich
liefert, hängt von der gewählten Ansicht ab und steht nach jedem Lauf in der Spaltenauswahl.

| Bereich | comdirect im Trader | Finviz | Lücke | Geschlossen durch |
|---|---|---|---|---|
| Kurse, Geld/Brief, Markttiefe, Times & Sales | ja, maßgeblich | verzögert (Aktien 1 Minute) | keine | – (Finviz-Kurse werden nicht verwendet) |
| Charts und Historie | ja | nur als Bild | keine | – |
| Derivate (Optionsscheine, Zertifikate) | ja, Finder und LiveTrading | US-Optionen, 15 Minuten verzögert | keine | – |
| Nachrichten | ja (TBMX, deutschsprachig) | internationale Quellen | internationale Meldungen | eigenes Arbeitspaket (S9) |
| Stammdaten (Name, WKN, ISIN, Börsenplätze) | ja | Ticker, Börse, Sektor, Branche, Land | US-Ticker fehlt bei comdirect | Screener: gespeicherte Zuordnung Ticker → Instrument |
| Indexzugehörigkeit | ja (Informer, 128 Indizes) | Indexfilter | keine | Indexmitglieder sichern die Ticker-Zuordnung ab |
| Unternehmensprofil, Bilanz- und Ertragskennzahlen je Jahr | ja (Informer) | Kennzahlen als Screener-Spalten (KGV, PEG, ROA, ROE, ROIC, Margen, Verschuldung) | Kennzahlen als Filter und im Quervergleich vieler Aktien | Screener: Spalten einblendbar |
| Dividenden | ja (Historie) | Rendite, Termine im Kalender | Ex-Tag als Ereignis | eigenes Arbeitspaket (S8) |
| Schätzungen | ja (Informer, nur mit Kundensitzung) | EPS- und Umsatzschätzung, tatsächliche Werte | Vergleich Schätzung/Ergebnis | eigenes Arbeitspaket (S8) |
| **Berichtstermine (Earnings Date)** | **nein** | ja, mit vor-/nachbörslich | Termin und Marktphase | **Screener: Earnings-Spalte, Quelle je Feld** |
| Earnings Surprise | nein | ja | vollständig | eigenes Arbeitspaket (S8) |
| Analysten | ja (Einstufungen, Kursziele, Konsens) | Empfehlung, Kursziel, Änderungen | Verlauf der Änderungen | offen |
| Insidertransaktionen | nein | ja (Form 4) | vollständig | eigenes Arbeitspaket (S12) |
| Institutionelle Beteiligung | nein | ja | vollständig | Screener-Spalte, wenn die Ansicht sie enthält |
| Short Float, Short Ratio | nein | ja | vollständig | Screener-Spalte, wenn die Ansicht sie enthält |
| Technische Kennzahlen (RSI, SMA, ATR, relatives Volumen) | selbst berechnet im Chart (Ta4j) | als Filter und Spalten für alle US-Aktien | Filter über ein ganzes Aktienuniversum | Eigene Berechnung über die Indexmitglieder (ohne Finviz), oder Übernahme der Finviz-Treffermenge |
| Aktien-Screener | nein | ja | für technische Filter keine mehr; Kennzahlenfilter (KGV, Margen …) nur über Finviz | **Screener (S6)**: eigene Berechnung für Kurs-, Trend- und Volumenfilter |
| Branchen- und Sektorvergleich | Branchenindizes (Informer) | Groups | Performancevergleich | eigenes Arbeitspaket (S7) |

## Was S6 davon übernimmt

- Treffermenge und Rang des Screeners.
- Berichtstermin je Treffer. comdirect liefert im Trader bisher keinen Berichtstermin; der Port
  `EarningsCalendarPort` ist dafür vorbereitet. Sobald dort ein Termin vorliegt, hat er Vorrang und
  Finviz ergänzt nur noch fehlende Angaben.
- Alle weiteren Spalten der gewählten Ansicht, einblendbar auf Wunsch. In der Ansicht „Financial“
  sind das laut Finviz unter anderem Marktkapitalisierung, Dividende, ROA, ROE, ROIC, Liquiditäts-
  und Verschuldungsgrade, Margen, Kurs, Veränderung und Volumen. Kurs und Veränderung aus Finviz
  sind als Stand des Laufs zu lesen; der aktuelle Kurs kommt von comdirect.
