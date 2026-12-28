# Investmentanalyse: Hypothesen, Teilberichte, Synthese (Issue 50)

Stand: 2026-12-28. Erster Durchstich durch das Epic: eine Hypothese wird angelegt, gegen vorhandene Daten
geprüft, das Ergebnis als versionierter Bericht gespeichert und vom Fenster wie vom KI-Assistenten gelesen.

## Bedienung

Fenster „Investmentanalyse“ (Panel öffnen → Analyse und Nachrichten).

| Element | Wirkung |
|---|---|
| Auswahl links oben | Hypothese wählen; „Alle Berichte“ zeigt jeden gespeicherten Bericht |
| Plus | Neue Hypothese: Aussage, Erwartung, Länder, Branchen, Wertpapiere, Widerlegungskriterien |
| Zahnrad | Hypothese ändern; die bisherige Fassung bleibt gespeichert |
| Pfeil im Kreis | Alle Berichte der Hypothese aktualisieren; gerechnet wird nur, was veraltet ist |
| Kurvensymbol | Ein einzelnes Verfahren ausführen, je Wertpapier der Hypothese oder für das gewählte Instrument |
| Auswahl rechts oben | Frühere Fassungen des gezeigten Berichts |
| Fenstermenü | Alles neu berechnen, Bericht kopieren, Datenbestand |

Jeder Befund trägt eine Marke: Fakt (beobachtet, mit Quelle), Zahl (berechnet), Ann. (Annahme, auch Schätzungen
des Anbieters), KI (Schluss eines Sprachmodells), fehlt (Datenlücke). Ein Pfeil zeigt, in welche Richtung ein
Befund für das Wertpapier weist. Veraltete Berichte stehen grau in der Liste; der Grund steht im Tooltip.

## Aufbau

- `domain.insight`: `Hypothesis`, `Report` mit `ReportSection` und `Finding`, `Observation`, `DataSource`.
- `application.insight`: der Dienst `Insights`, der Katalog `AnalysisCatalog` mit der Schnittstelle
  `AnalysisMethod`, die Ports `ReportStore`, `HypothesisStore`, `ObservationStore`, `Evidence` (was ein
  Verfahren lesen darf) und `InsightModel` (Sprachmodell), dazu `InsightTools` für den Assistenten.
- `ai-trader-adapter-warehouse`: `H2Warehouse`, eine H2-Datei unter `research/insight/analysis`. Tabellen:
  `data_source`, `observation` (Quelle oder berechnet, mit Beobachtungs-, Veröffentlichungs- und Importzeit),
  `hypothesis`, `report`, `report_basis`. Es wird nur angefügt: korrigierte Werte, neue Fassungen und neue
  Berichte stehen neben den alten.
- `demo.ui.fx.research.insight`: Fenster, Hypothesendialog und `DeskEvidence`, das die Tageskurse des
  Screeners, die zusammengeführten Nachrichten und die Kennzahlen des Fensters Unternehmen liest.

## Verfahren im Katalog

| Kennung | Je | Liest | Gültig |
|---|---|---|---|
| `geopolitical_dossier` | Hypothese | Schlagzeilen zu den Ländern und Branchen, nach Thema gezählt | 6 Stunden |
| `fundamental_development` | Wertpapier | gesammelte Kennzahlen, Gemeldetes getrennt von Schätzungen | 7 Tage |
| `technical_picture` | Wertpapier | Tageskurse: Renditen, Durchschnitte, Jahresspanne, Schwankung, Umsatz, Vergleichswert | 12 Stunden |
| `hypothesis_synthesis` | Hypothese | die Teilberichte; sortiert nach stützend und widersprechend, dazu die Einschätzung des Sprachmodells | 24 Stunden |

Ein Bericht wird wiederverwendet, solange er jünger ist als die Gültigkeit, vom selben Verfahren in derselben
Version mit denselben Parametern stammt und, bei der Synthese, auf den neuesten Fassungen seiner Teilberichte
beruht. Teilberichte je Wertpapier gehören keiner Hypothese und werden von mehreren Hypothesen geteilt.

Die Synthese rechnet ohne Sprachmodell. Nur ihr letzter Abschnitt fragt das im KI-Assistenten gewählte Modell;
es bekommt ausschließlich die gespeicherten Befunde. Ohne Modell steht dort eine Datenlücke.

## Werkzeuge für den Assistenten (MCP)

`insight_methods`, `insight_sources`, `insight_hypotheses`, `insight_hypothesis_save`, `insight_run`,
`insight_refresh`, `insight_reports`, `insight_report`, `insight_report_file`. Eine Hypothese aus einem
Werkzeug ist als Vorschlag der Maschine markiert; ein vom Assistenten abgelegter Bericht ist eine Notiz, und
jede Zeile ohne Marke gilt als Schluss des Modells. Kein Werkzeug berührt eine Order.

## Grenzen und offene Punkte

- Geopolitik: Meldungen werden an Namen erkannt, nicht am Inhalt. Standorte, Absatzmärkte und Zulieferer der
  Unternehmen sind nicht hinterlegt; eine eigene geopolitische Datenquelle fehlt (eigenes Folge-Epic).
- Widerlegungskriterien sind freier Text und werden nicht automatisch geprüft.
- Kein Zeitplan: Berichte entstehen auf Knopfdruck oder durch den Assistenten, nicht als Tagesbericht.
- Kein Python und keine abgesicherte Ausführung KI-erzeugter Verfahren; der Katalog nimmt weitere
  Java-Verfahren über `AnalysisCatalog.add` auf.
- Kein Backtest der Hypothese; `observation` hält dafür die drei Zeitpunkte fest.
- Tageskurse kommen aus dem gemeinsamen Speicher des Screeners und brauchen für neue Werte die Anmeldung beim
  Broker. Am echten Konto, mit echtem KeePass und einem echten Sprachmodell ist nichts davon geprüft.
