# Kennzahlen-Chart

Er steht im Fenster [Unternehmen](oberflaeche/unternehmen.md) im Reiter **Kennzahlen** (☰ → Fenster öffnen → Analyse →
Kennzahlen): die Jahreskennzahlen des gewählten Wertpapiers als Verlauf über die Geschäftsjahre, darüber der Kurs auf
derselben Zeitachse.

## Bedienung

- **Zahlen wählen** (Dropdown): Gruppen Bewertung, Ertragslage, Bilanz, Cashflow, Dividende, Weitere. Es erscheinen
  nur Gruppen und Kennzahlen, die der Anbieter für dieses Wertpapier nennt. Eine Kennzahl mit nur einem Jahr oder
  mit wechselnder Währung ist grau und nicht wählbar.
- Die Auswahl gilt für alle Wertpapiere und bleibt über Neustarts erhalten. Ohne eigene Auswahl sind die ersten
  zwei Kennzahlen vorbelegt.
- Maus über einem Jahr: die Zeile unter dem Chart nennt die Werte wörtlich wie beim Anbieter und seit wann sie gelesen sind.

## Was gezeichnet wird

- Quelle sind die gespeicherten Aufnahmen des Comdirect Informer (`SecurityInformation`), dieselben wie in den anderen
  Reitern. Es gibt keinen zweiten Abrufweg.
- Ein Balken je Geschäftsjahr. Gemeldete Jahre sind gefüllt, Schätzungen des Anbieters blass und gestrichelt mit
  „e“. Ein Jahr ohne Wert bleibt leer. Es wird nichts interpoliert.
- Aus dem Kurs wird keine Kennzahl zurückgerechnet (kein „historisches KGV“ aus heutigem Wissen).
- Der Anbieter nennt Geschäftsjahre, aber keine Veröffentlichungstage. Der Balken liegt deshalb über dem
  Kalenderjahr; bei abweichendem Geschäftsjahr („2023/24“) über dem Jahr, in dem es endet. Als Ersatz für den
  Veröffentlichungstag führt jeder Wert den Zeitpunkt, zu dem er hier zuerst gelesen wurde.
- „Mio.“ und „Mrd.“ werden für die Achse ausmultipliziert, die Zeile darunter zeigt den Originaltext.

## Im normalen Chartfenster

Zehn Kennzahlen stehen in der Indikator-Auswahl des Charts (Suchwort „Kennzahl“, Marke „Kennzahl“ rechts in der
Liste): Umsatz, Gewinn (Jahresüberschuss), EPS, Dividende, Dividendenrendite, KGV, KBV, KUV, Eigenkapitalquote,
Cashflow. Sie verhalten sich wie jeder Indikator: eigenes Kästchen oben links, Klick blendet aus, Rechtsklick
ändert Farbe oder entfernt, gespeichert mit dem Fenster und in [Chartvorlagen](architecture/chart-vorlagen.md), für die Berater über
`chart_indicator` erreichbar.

- Gezeichnet wird im unteren Bereich des Charts auf dessen Zeitachse: der Wert eines Geschäftsjahres liegt flach
  über allen Kerzen dieses Jahres und springt am Jahreswechsel. Gemeldete Jahre als Linie, Schätzungen des
  Anbieters gepunktet. Ein Jahr ohne Wert bleibt leer.
- Hat das Wertpapier eine Kennzahl nicht (Index, Fonds, Derivat, oder der Anbieter nennt sie nicht), ist der
  Eintrag in der Liste grau und nicht wählbar; ein schon gewähltes Kästchen wird grau und bekommt keine leere
  Fläche.
- Sobald eine Kennzahl gewählt ist, werden fehlende oder veraltete Daten einmal je Wertpapier von selbst gelesen.
- Welche Zeile des Anbieters zu welcher Kennzahl gehört, steht in `FundamentalIndicators` (Analysis). Alle übrigen
  Zeilen des Anbieters gibt es weiter im Fenster Unternehmen.

## Code

- Core: `application.fundamentals.FundamentalHistory` (ohne JavaFX, auch für KI/MCP lesbar).
- Analysis: `indicator.FundamentalIndicators`, `IndicatorType.FUND_*`, `IndicatorContext.fundamentals`.
- Desktop: `HistoricalChartView.setFundamentals`, `demo.ui.fx.informer.FundamentalChartView` im Reiter
  `demo.ui.fx.research.company.FiguresTab`, Eintrag im Menü `PanelKind.FUNDAMENTAL_CHART`.

## Offen

- Quartalszahlen und Veröffentlichungstage liefert die Quelle nicht.
- Abruf echter Informer-Seiten ist aus der Cloud nicht prüfbar (comdirect.de gesperrt); geprüft mit Fixtures und
  Demo-Daten.
