# Kennzahlen-Chart

Fenster **Kennzahlen-Chart** (☰ → Panel öffnen → Analyse): die Jahreskennzahlen des gewählten Wertpapiers als
Verlauf über die Geschäftsjahre, darüber der Kurs auf derselben Zeitachse. Das Fenster folgt der
Instrumentauswahl und den Verknüpfungsgruppen wie das Fenster Unternehmen.

## Bedienung

- **Kennzahlen** (Dropdown): Gruppen Bewertung, Ertragslage, Bilanz, Cashflow, Dividende, Weitere. Es erscheinen
  nur Gruppen und Kennzahlen, die der Anbieter für dieses Wertpapier nennt. Eine Kennzahl mit nur einem Jahr oder
  mit wechselnder Währung ist grau und nicht wählbar.
- Die Auswahl gilt für alle Wertpapiere und bleibt über Neustarts erhalten. Ohne eigene Auswahl sind die ersten
  zwei Kennzahlen vorbelegt.
- Maus über einem Jahr: die Statuszeile nennt die Werte wörtlich wie beim Anbieter und seit wann sie gelesen sind.

## Was gezeichnet wird

- Quelle sind die gespeicherten Aufnahmen des Comdirect Informer (`SecurityInformation`), dieselben wie im
  Fenster Unternehmen. Es gibt keinen zweiten Abrufweg.
- Ein Balken je Geschäftsjahr. Gemeldete Jahre sind gefüllt, Schätzungen des Anbieters blass und gestrichelt mit
  „e“. Ein Jahr ohne Wert bleibt leer. Es wird nichts interpoliert.
- Aus dem Kurs wird keine Kennzahl zurückgerechnet (kein „historisches KGV“ aus heutigem Wissen).
- Der Anbieter nennt Geschäftsjahre, aber keine Veröffentlichungstage. Der Balken liegt deshalb über dem
  Kalenderjahr; bei abweichendem Geschäftsjahr („2023/24“) über dem Jahr, in dem es endet. Als Ersatz für den
  Veröffentlichungstag führt jeder Wert den Zeitpunkt, zu dem er hier zuerst gelesen wurde.
- „Mio.“ und „Mrd.“ werden für die Achse ausmultipliziert, die Statuszeile zeigt den Originaltext.

## Code

- Core: `application.fundamentals.FundamentalHistory` (ohne JavaFX, auch für KI/MCP lesbar).
- Desktop: `demo.ui.fx.informer.FundamentalChartView`, `demo.ui.fx.panel.FundamentalChartPanel`,
  `PanelKind.FUNDAMENTAL_CHART`.

## Offen

- Einbau in das normale Chartfenster (als Unterchart über die Indikator-Auswahl).
- Quartalszahlen und Veröffentlichungstage liefert die Quelle nicht.
- Abruf echter Informer-Seiten ist aus der Cloud nicht prüfbar (comdirect.de gesperrt); geprüft mit Fixtures und
  Demo-Daten.
