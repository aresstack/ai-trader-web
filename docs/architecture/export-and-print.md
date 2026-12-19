# CSV-Export und Druck

Stand: 2026-12-19. Ticket #21.

## Aufbau

| Baustein | Modul | Aufgabe |
|---|---|---|
| `application.export.CsvTable`, `CsvOptions`, `CsvWriter` | ai-trader-core | UI-unabhängige CSV-Erzeugung nach RFC 4180 (CRLF), Quoting, Dezimalkomma, Schutz gegen Formel-Injektion |
| `export.TableData` | ai-trader-desktop | Liest eine `TableView` so, wie sie angezeigt wird: sichtbare Spalten in aktueller Reihenfolge, Zeilen in aktueller Sortierung und Filterung, optional nur die Auswahl |
| `export.CsvExportDialog` | ai-trader-desktop | Trennzeichen (Semikolon, Komma, Tabulator), Kopfzeile, Dezimalkomma, Umfang (alle Zeilen/Auswahl), dann Speichern-Dialog; UTF-8 mit BOM |
| `export.PrintPages` | ai-trader-desktop | Seitenaufbau für Tabellen, Nachrichtenartikel und Charts; nur Text und Formen mit festen Schriften und Farben (schwarz auf weiß) |
| `export.PrintPreview` | ai-trader-desktop | Druckvorschau, danach Systemdruckdialog; Seiten werden für das gewählte Papierformat neu umbrochen |
| `export.ExportActions` | ai-trader-desktop | Einheitliche Menüeinträge „Als CSV exportieren …“ und „Drucken …“ für Tabellen |

Neue Tabellen (eigene Orders, Ausführungen, Time & Sales) binden Export und Druck mit `ExportActions.table(table, name)` im Options- oder Kontextmenü ein. Spalten, deren Anzeige formatiert ist (z. B. deutsche Zahlen), liefern mit `TableData.exportValue(column, row -> rohwert)` den Rohwert, damit Tabellenkalkulationen die Zahl korrekt lesen.

## Eingebunden

| Ansicht | Menü | Aktionen |
|---|---|---|
| Watchlist | Zeilen-Kontextmenü und Panel-Optionen | CSV (alle oder Auswahl), Drucken |
| Depot | Panel-Optionen | CSV, Drucken |
| Nachrichten | Panel-Optionen | Artikel drucken, Schlagzeilen drucken, Schlagzeilen als CSV |
| Chart | Panel-Optionen | Chart drucken (sichtbarer Ausschnitt), Kursdaten des sichtbaren Ausschnitts als CSV |

Keine zusätzlichen Toolbar-Buttons.

## Regeln

- Exporte und Druck entstehen nur durch eine ausdrückliche Benutzeraktion und gehen nur in eine lokal gewählte Datei bzw. an den gewählten Drucker. Keine automatische Übertragung.
- Artikeltexte sind lizenzierte Inhalte: Sie werden nur gedruckt, nicht als Datei exportiert. Für Marktdaten gelten die Nutzungsbedingungen des Datenanbieters.
- Felder, die mit `=`, `+`, `-`, `@`, Tabulator oder Wagenrücklauf beginnen und keine Zahl sind, erhalten ein vorangestelltes `'`. Zahlen wie `-1.5` oder `+1,23` bleiben unverändert.
- Fehlende Werte (auch der Anzeige-Platzhalter „–“) werden als leeres Feld geschrieben.
- Druckseiten sind vom Theme unabhängig; der Chart wird als Kopie mit heller Palette und ohne Fadenkreuz im aktuell sichtbaren Ausschnitt gedruckt.
- Tabellenspalten werden auf die Seitenbreite verteilt, Zellen brechen um, die Kopfzeile wiederholt sich auf jeder Seite. Artikel werden wortweise auf Seiten verteilt. Nichts wird abgeschnitten.

## Tests

- `CsvWriterTest` (Core): Sonderzeichen, Dezimalwerte, fehlende Felder, Formel-Injektion.
- `CsvExportFileTest` (Desktop): Datei mit UTF-8-BOM, Dateinamen, Wertkonvertierung.
- `ExportPrintRenderTest` (JavaFX, `AITRADER_FX_TEST=1`): Tabellenauszug, Seitenumbruch ohne Verlust oder Abschneiden, Artikelumbruch, Chart-Ausschnitt, pixelgleiche Ausgabe in Metallic und Dark. Seitenbilder liegen danach in `ai-trader-desktop/build/ui-preview/print-*.png`.

## Herkunft

Der alte Java-ProTrader (Miguel0888/AiTrader, `ExportSetting`) kannte nur einen vorlagenbasierten Order-Export mit optionalem Programmaufruf. Dieser Ansatz wurde nicht übernommen: kein Ausführen externer Befehle, stattdessen ein gemeinsamer, tabellenbasierter Export.
