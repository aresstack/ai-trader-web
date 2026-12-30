# Investmentanalyse: Hypothesen

Stand: 2026-12-30. Eine Hypothese ist eine Vermutung des Nutzers („Neue Zölle belasten Technologiewerte“). Das Programm misst
sie an den Kursen seit dem Tag, an dem sie aufgestellt wurde, sammelt, was dafür und was dagegen spricht, und sagt Bescheid,
wenn eintritt, was sie widerlegt.

## Bedienung

Fenster „Investmentanalyse“ (Fenster öffnen → Analyse und Nachrichten), Reiter „Hypothesen“. Der erste Reiter zeigt die
[Tagesberichte der Berater](tagesberichte.md).

Links stehen alle Hypothesen mit ihrem Stand („Fallende Kurse · 2 von 2 wie erwartet“). Ein Warnzeichen steht dabei, wenn ein
Kriterium dagegen eingetreten oder der Zeitraum vorbei ist. In einem schmalen Fenster liegt die Liste hinter dem Knopf links im
Kopf. Berichte, die zu keiner Hypothese gehören, stehen darunter.

| Auf der Seite | Inhalt |
|---|---|
| Kopf | erwartete Richtung, bis wann, seit wann; Stand wählen (offen, bestätigt, widerlegt …), ändern, neu prüfen |
| Kurse seit dem … | je Wertpapier Kurs damals und heute, Verlauf und ob er wie erwartet lief; der Knopf rechts sucht Optionsscheine mit dieser Richtung und der Zeit, die noch bleibt |
| Dafür, Dagegen | berechnete Befunde als Sätze, mit Quelle und Stand |
| Widerlegt, wenn | jedes Kriterium und ob es eingetreten ist, mit Tag und Kurs; was sich nicht messen lässt, prüft der Nutzer selbst |
| Einschätzung der Berater | nur wenn sie jemand angefordert hat |
| Berichte dazu | Nachrichtenlage, Kursbild und Kennzahlen zum Aufklappen, mit früheren Fassungen |
| Was noch fehlt | Datenlücken, zugeklappt |

„Neu“ und der Stift öffnen denselben Dialog. Wertpapiere werden mit Namen, WKN oder ISIN gesucht, ein Optionsschein steht für
seinen Basiswert. Kennt das Programm den nicht sicher, fragt es unter der Suche, worauf sich der Schein bezieht, bei mehreren
der Reihe nach. Kriterien, die das Programm misst, stellt der Nutzer aus Wertpapier, Bewegung und Zahl zusammen („Demo US Corp
steigt um mehr als 10 %“); daneben gehen eigene Worte. Jede Änderung ist eine neue Fassung, gemessen wird weiter ab der ersten.

Im Fenstermenü: kopieren, Länderbezüge, „Stündlich aktualisieren“, Datenbestand. Das Fenster merkt sich Reiter und Hypothese.

## Was kostet und was nicht

- Wer eine Hypothese aufschlägt, bekommt sie auf dem neuesten Stand: gerechnet wird von selbst und nur, was veraltet ist. Das
  kostet nichts. Zuerst kommen die Kurse, dann Nachrichten und Firmenzahlen. Eine abgeschlossene Hypothese bleibt, wie sie ist.
- Das Sprachmodell fragt nur „Mit Einschätzung der Berater“ hinter dem runden Pfeil. Wählbar ist das erst, wenn der höchste
  Preis dasteht (`PaidItem`), und die Einschätzung sagt selbst, wenn es seither neuere Daten gibt. Gefragt wird über
  [`BackgroundModel`](../architecture/ki-im-hintergrund.md). Es bekommt die Hypothese und die gespeicherten Befunde, aber
  nichts aus dem Depot.
- „Stündlich aktualisieren“ (Vorgabe: aus) rechnet zwei Minuten nach dem Start und dann jede Stunde alle offenen Hypothesen
  nach, ohne Sprachmodell. Tritt dabei ein, was eine widerlegt, kommt genau eine Meldung (`Notifications`); ihr Klick öffnet die
  Hypothese. Den Stand ändert immer nur der Nutzer.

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
- `application.insight`: der Dienst `Insights` (`refresh` rechnet kostenlos, `assess` fragt das Modell, `price` nennt vorher
  den Preis, `upkeep` ist die stündliche Runde), der Katalog `AnalysisCatalog` mit der Schnittstelle `AnalysisMethod`, die Ports
  `ReportStore`, `HypothesisStore`, `ObservationStore`, `Evidence` (was ein Verfahren lesen darf) und `InsightModel`
  (Sprachmodell), dazu `InsightTools` für den Assistenten. `HypothesisPage` ist, was über eine Hypothese gespeichert ist, fertig
  zum Lesen: Kurse (`PriceCourse`), Befunde, Kriterien (`Criterion`), Einschätzung (`Assessment`), Lücken. `HypothesisWords` sagt
  es in den Worten, die Fenster, kopierter Text und Berater gemeinsam haben.
- `ai-trader-adapter-warehouse`: `H2Warehouse`, eine H2-Datei unter `research/insight/analysis`. Tabellen:
  `data_source`, `observation` (Quelle oder berechnet, mit Beobachtungs-, Veröffentlichungs- und Importzeit),
  `hypothesis`, `report`, `report_basis`, `country_link`. Es wird nur angefügt: korrigierte Werte, neue Fassungen und neue
  Berichte stehen neben den alten.
- `demo.ui.fx.research.insight`: `HypothesesArea` mit Liste (`HypothesisList`) und Seite (`HypothesisView`), der Dialog
  (`HypothesisDialog`, `CriteriaEditor`), `InsightUpkeep` für die Runden und `DeskEvidence`, das die Tageskurse des
  Screeners, die zusammengeführten Nachrichten und die Kennzahlen des Fensters Unternehmen liest. Andere Fenster öffnen eine
  Hypothese über `WindowMemory.want(id)`.

Gemessen wird nur an Schlusskursen: `DeskEvidence` lässt den Handelstag weg, der beim Lesen noch lief (`SessionTimes`). Ein
Kriterium wie „schließt über 90 €“ kann deshalb nie während des Tages eintreten. Der Rückblick legt die Schlusskurse seit der
ersten Fassung im Datenbestand ab; daher misst die Seite auch eine alte Hypothese vom ersten Tag an. Eine Nachrichtenquelle,
die nicht antwortet, wird als Lücke genannt. Dass es keine Meldungen gibt, ist dagegen eine Antwort. Firmenzahlen liest es wie
das Fenster Unternehmen, wenn sie fehlen oder älter sind, als die Einstellungen erlauben; steht dort „nur manuell“, nimmt es,
was da ist.

## Verfahren im Katalog

| Kennung | Je | Liest | Gültig |
|---|---|---|---|
| `geopolitical_dossier` | Hypothese | Schlagzeilen zu den Ländern und Branchen, nach Thema gezählt | 6 Stunden |
| `fundamental_development` | Wertpapier | gesammelte Kennzahlen, Gemeldetes getrennt von Schätzungen | 7 Tage |
| `technical_picture` | Wertpapier | Tageskurse: Renditen, Durchschnitte, Jahresspanne, Schwankung, Umsatz, Vergleichswert | 12 Stunden |
| `hypothesis_review` | Hypothese | Tageskurse der genannten Wertpapiere seit der ersten Fassung (oder ab `since`), gemessen an der erwarteten Richtung | 24 Stunden |
| `hypothesis_synthesis` | Hypothese | die Teilberichte; sortiert nach stützend und widersprechend, auf Wunsch mit der Einschätzung des Sprachmodells | 24 Stunden |

Ein Bericht wird wiederverwendet, solange er jünger ist als die Gültigkeit, Daten gefunden hat, von jedem Wertpapier den
neuesten Schlusskurs kennt (New York schließt später als Frankfurt), vom selben Verfahren in derselben Version mit denselben
Parametern stammt und, bei der Synthese, auf den neuesten Fassungen seiner Teilberichte beruht. Ein neuer Versuch, der nichts
Neues bringt oder keine Daten findet, wird keine neue Fassung. Teilberichte je Wertpapier gehören keiner Hypothese und werden
von mehreren Hypothesen geteilt.

Jeder Befund trägt seine Art: Fakt (beobachtet, mit Quelle), Zahl (berechnet), Annahme (auch Schätzungen des Anbieters), Schluss
eines Sprachmodells oder Datenlücke. Die Seite zeigt die Quelle darunter und Annahmen als solche, der kopierte Text ebenso.

## Werkzeuge für den Assistenten (MCP)

`insight_methods`, `insight_sources`, `insight_hypotheses`, `insight_hypothesis` (die ganze Seite als Text),
`insight_hypothesis_save`, `insight_run`, `insight_refresh`, `insight_reports`, `insight_report`, `insight_report_file`,
`insight_countries`, `insight_country_link`, `insight_country_unlink`. `insight_refresh` rechnet kostenlos; nur mit `assessed`
fragt es ein Sprachmodell. Eine Hypothese aus einem Werkzeug ist als Vorschlag eines Beraters markiert; ein vom Assistenten
abgelegter Bericht ist eine Notiz, und jede Zeile ohne Marke gilt als Schluss des Modells. Kein Werkzeug berührt eine Order.

## Demo-Modus

Mit `--demo` legt die Anwendung beim ersten Start eine erfundene Hypothese über zwei erfundene Unternehmen an („Zölle belasten
Technologiewerte“), datiert drei Monate zurück, damit es etwas zu messen gibt.

## Grenzen und offene Punkte

- Geopolitik: Meldungen werden an Namen erkannt, nicht am Inhalt. Standorte, Absatzmärkte und Zulieferer kommen
  nur durch Einträge mit Quelle hinein; eine automatische Quelle dafür (etwa Umsatz nach Regionen aus
  Geschäftsberichten) und eine eigene geopolitische Datenquelle fehlen (eigenes Folge-Epic).
- Widerlegungskriterien: gemessen werden nur Schwellen an den Schlusskursen seit dem Starttag. Der Dialog baut sie aus
  Auswahllisten; gespeichert werden sie in fester Form (`Kurs von <Name oder ISIN> über|unter <Kurs>`, `<Name oder ISIN> seit
  der Fassung über|unter <Prozent> %`), die auch ein Berater schreiben kann. Freier Text bleibt die eigene Beurteilung.
- Gemeldet wird nur, was eine Hypothese widerlegt, und nur in der stündlichen Runde. Dass ihr Zeitraum vorbei ist, steht in der
  Liste.
- Kein Python und keine abgesicherte Ausführung KI-erzeugter Verfahren; der Katalog nimmt weitere
  Java-Verfahren über `AnalysisCatalog.add` auf.
- Der Rückblick misst nur den Kursverlauf seit der Fassung. Er ist kein Backtest über frühere, vergleichbare
  Lagen und belegt keine Ursache; in die Synthese geht er nicht ein, damit der Kurs nicht doppelt zählt.
  `observation` hält für einen späteren Backtest die drei Zeitpunkte fest.
- Tageskurse kommen aus dem gemeinsamen Speicher des Screeners und brauchen für neue Werte die Anmeldung beim
  Broker. Am echten Konto, mit echten Firmenzahlen und einem echten Sprachmodell ist nichts davon geprüft.
