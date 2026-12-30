# Investmentanalyse: Hypothesen, Teilberichte, Synthese (Issue 50)

Stand: 2026-12-28. Erster Durchstich durch das Epic: eine Hypothese wird angelegt, gegen vorhandene Daten
geprüft, das Ergebnis als versionierter Bericht gespeichert und vom Fenster wie vom KI-Assistenten gelesen.

## Bedienung

Fenster „Investmentanalyse“ (Fenster öffnen → Analyse und Nachrichten), Reiter „Hypothesen“. Der erste Reiter zeigt die
[Tagesberichte der Berater](tagesberichte.md).

| Element | Wirkung |
|---|---|
| Auswahl links oben | Hypothese wählen; „Alle Berichte“ zeigt jeden gespeicherten Bericht |
| Plus | Neue Hypothese: Aussage, Erwartung, Länder, Branchen, Wertpapiere, Widerlegungskriterien |
| Zahnrad | Hypothese ändern; die bisherige Fassung bleibt gespeichert |
| Pfeil im Kreis | Alle Berichte der Hypothese aktualisieren; gerechnet wird nur, was veraltet ist |
| Kurvensymbol | Ein einzelnes Verfahren ausführen, je Wertpapier der Hypothese oder für das gewählte Instrument |
| Auswahl rechts oben | Frühere Fassungen des gezeigten Berichts |
| Fenstermenü | Alles neu berechnen, Stündlich aktualisieren, Länderbezüge, Bericht kopieren, Datenbestand |

Jeder Befund trägt eine Marke: Fakt (beobachtet, mit Quelle), Zahl (berechnet), Ann. (Annahme, auch Schätzungen
des Anbieters), KI (Schluss eines Sprachmodells), fehlt (Datenlücke). Ein Pfeil zeigt, in welche Richtung ein
Befund für das Wertpapier weist. Veraltete Berichte stehen grau in der Liste; der Grund steht im Tooltip.

## Länderbezüge der Unternehmen

Ein Länderbezug verbindet ein Wertpapier mit einem Land und sagt, in welcher Rolle, woher die Angabe stammt und
wer sie gemacht hat.

| Art | Herkunft |
|---|---|
| Sitz laut ISIN | abgeleitet aus dem Ländercode der ISIN; Offshore-Sitze sind als solche vermerkt |
| Land laut Unternehmensprofil | abgeleitet aus den gesammelten Kennzahlen (Fenster Unternehmen) |
| im Unternehmensprofil genannt | abgeleitet: Länder, die die Beschreibung des Anbieters nennt, ohne Rolle |
| Standort, Absatzmarkt, Zulieferer, sonstiger Bezug | eingetragen, immer mit Quelle, auf Wunsch mit Anteil in Prozent |

Eingetragen wird im Dialog „Länderbezüge“ oder vom Assistenten. Ein Eintrag des Assistenten ist ein Vorschlag und
erscheint im Bericht als Annahme, bis er im Dialog mit dem Haken übernommen wird. Abgeleitetes lässt sich nicht
zurückziehen; ein ersetzter oder zurückgezogener Eintrag bleibt in der Datenbank als zurückgezogen stehen.

Das geopolitische Dossier zeigt im Abschnitt „Betroffene Unternehmen“, über welche Bezüge die Wertpapiere der
Hypothese mit ihren Ländern verbunden sind, und nennt weitere Wertpapiere mit eingetragenem Bezug zu diesen
Ländern. Ein Wertpapier ohne Bezug zu den Ländern der Hypothese ist eine Datenlücke. Geänderte Bezüge machen das
Dossier und damit die Synthese veraltet. Es wird nichts geraten: ohne Eintrag gibt es keinen Standort, keinen
Absatzmarkt und keinen Zulieferer.

## Aufbau

- `domain.insight`: `Hypothesis`, `Report` mit `ReportSection` und `Finding`, `Observation`, `DataSource`.
- `application.insight`: der Dienst `Insights`, der Katalog `AnalysisCatalog` mit der Schnittstelle
  `AnalysisMethod`, die Ports `ReportStore`, `HypothesisStore`, `ObservationStore`, `Evidence` (was ein
  Verfahren lesen darf) und `InsightModel` (Sprachmodell), dazu `InsightTools` für den Assistenten.
- `ai-trader-adapter-warehouse`: `H2Warehouse`, eine H2-Datei unter `research/insight/analysis`. Tabellen:
  `data_source`, `observation` (Quelle oder berechnet, mit Beobachtungs-, Veröffentlichungs- und Importzeit),
  `hypothesis`, `report`, `report_basis`, `country_link`. Es wird nur angefügt: korrigierte Werte, neue Fassungen und neue
  Berichte stehen neben den alten.
- `demo.ui.fx.research.insight`: Fenster, Hypothesendialog und `DeskEvidence`, das die Tageskurse des
  Screeners, die zusammengeführten Nachrichten und die Kennzahlen des Fensters Unternehmen liest.

## Verfahren im Katalog

| Kennung | Je | Liest | Gültig |
|---|---|---|---|
| `geopolitical_dossier` | Hypothese | Schlagzeilen zu den Ländern und Branchen, nach Thema gezählt | 6 Stunden |
| `fundamental_development` | Wertpapier | gesammelte Kennzahlen, Gemeldetes getrennt von Schätzungen | 7 Tage |
| `technical_picture` | Wertpapier | Tageskurse: Renditen, Durchschnitte, Jahresspanne, Schwankung, Umsatz, Vergleichswert | 12 Stunden |
| `hypothesis_review` | Hypothese | Tageskurse der genannten Wertpapiere seit der ersten Fassung (oder ab `since`), gemessen an der erwarteten Richtung | 24 Stunden |
| `hypothesis_synthesis` | Hypothese | die Teilberichte; sortiert nach stützend und widersprechend, dazu die Einschätzung des Sprachmodells | 24 Stunden |

Ein Bericht wird wiederverwendet, solange er jünger ist als die Gültigkeit, vom selben Verfahren in derselben
Version mit denselben Parametern stammt und, bei der Synthese, auf den neuesten Fassungen seiner Teilberichte
beruht. Teilberichte je Wertpapier gehören keiner Hypothese und werden von mehreren Hypothesen geteilt.

„Stündlich aktualisieren“ im Fenstermenü (Vorgabe: aus) hält die Teilberichte offener Hypothesen aktuell, solange
das Programm läuft: zwei Minuten nach dem Start und dann jede Stunde wird gerechnet, was veraltet ist. Das
Sprachmodell wird dabei nie gefragt; eine Synthese, deren Teilberichte sich geändert haben, steht als veraltet in
der Liste, bis du sie erneuerst.

Die Synthese rechnet ohne Sprachmodell. Nur ihr letzter Abschnitt fragt das im KI-Assistenten gewählte Modell;
es bekommt ausschließlich die gespeicherten Befunde. Ohne Modell steht dort eine Datenlücke.

## Werkzeuge für den Assistenten (MCP)

`insight_methods`, `insight_sources`, `insight_hypotheses`, `insight_hypothesis_save`, `insight_run`,
`insight_refresh`, `insight_reports`, `insight_report`, `insight_report_file`, `insight_countries`,
`insight_country_link`, `insight_country_unlink`. Eine Hypothese aus einem
Werkzeug ist als Vorschlag der Maschine markiert; ein vom Assistenten abgelegter Bericht ist eine Notiz, und
jede Zeile ohne Marke gilt als Schluss des Modells. Kein Werkzeug berührt eine Order.

## Demo-Modus

Mit `--demo` legt die Anwendung beim ersten Start eine erfundene Hypothese über zwei erfundene Unternehmen an
(Titel beginnt mit „Demo:“), datiert drei Monate zurück, damit der Rückblick etwas zu messen hat.

## Grenzen und offene Punkte

- Geopolitik: Meldungen werden an Namen erkannt, nicht am Inhalt. Standorte, Absatzmärkte und Zulieferer kommen
  nur durch Einträge mit Quelle hinein; eine automatische Quelle dafür (etwa Umsatz nach Regionen aus
  Geschäftsberichten) und eine eigene geopolitische Datenquelle fehlen (eigenes Folge-Epic).
- Widerlegungskriterien: der Rückblick prüft nur Schwellen in fester Form an den Schlusskursen seit dem Starttag
  (`Kurs von <Name oder ISIN> über|unter <Kurs>`, `<Name oder ISIN> seit der Fassung über|unter <Prozent> %`;
  der Dialog fügt sie über die Zeile unter dem Textfeld ein). Freier Text bleibt die eigene Beurteilung. Ein
  erfülltes Kriterium steht im Bericht; der Stand der Hypothese wird nicht von selbst geändert.
- Keine Benachrichtigung, wenn sich an einer Hypothese etwas geändert hat.
- Kein Python und keine abgesicherte Ausführung KI-erzeugter Verfahren; der Katalog nimmt weitere
  Java-Verfahren über `AnalysisCatalog.add` auf.
- Der Rückblick misst nur den Kursverlauf seit der Fassung. Er ist kein Backtest über frühere, vergleichbare
  Lagen und belegt keine Ursache; in die Synthese geht er nicht ein, damit der Kurs nicht doppelt zählt.
  `observation` hält für einen späteren Backtest die drei Zeitpunkte fest.
- Tageskurse kommen aus dem gemeinsamen Speicher des Screeners und brauchen für neue Werte die Anmeldung beim
  Broker. Am echten Konto, mit echtem KeePass und einem echten Sprachmodell ist nichts davon geprüft.
