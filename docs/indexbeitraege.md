# Indexbeiträge im Zeitverlauf

Stand: 2026-12-22. Im Chart eines Index zeigt ein Bereich unter dem Chart, welche Titel eine Bewegung getragen, gebremst oder kaum beeinflusst haben. Jede Spalte liegt genau unter ihrer Kerze.

![Indexbeiträge unter dem Chart](screenshots/index-contributions-dark.png)

## Bedienung

- **Einschalten:** Chart eines Index öffnen (zum Beispiel aus der Marktübersicht oder über die Suche). In der Fußzeile des Charts erscheint dann der Schalter „Indexbeiträge“. Bei Aktien und anderen Instrumenten gibt es ihn nicht. Der Zustand wird je Chartfenster mit der Perspektive gespeichert, die Höhe des Bereichs lässt sich an der Trennlinie ziehen.
- **Lesen:** Oben die Gesamtzeile des Index (eigene Farbskala), darunter eine Zeile je Titel. Türkis ist ein positiver, Koralle ein negativer Beitrag, dunkel ist nahe null, schraffiert heißt „kein Kurs“. Alle Titel teilen sich eine symmetrische Skala, sie steht mit Zahl und Einheit unter der Matrix.
- **Zeitraum markieren:** in der Matrix mit der Maus ziehen, oder im Chart mit gedrückter Umschalttaste ziehen (ohne Umschalt verschiebt Ziehen wie bisher den Ausschnitt, der Zeichenmodus behält Vorrang). Doppelklick oder Esc hebt die Auswahl auf. Ohne Auswahl gilt der sichtbare Ausschnitt.
- **Reihenfolge:** Standard sind die acht größten Nettobeiträge, der Rest steht als „Übrige (n)“ in einer Summenzeile (Klick darauf zeigt alle). Wählbar sind außerdem größter Einzelimpuls (zeigt Bewegungen, die sich später aufgehoben haben), Gewicht, Branche und Alphabet. Sortiert wird nur, wenn sich Auswahl, Ausschnitt oder Daten ändern, nie durch Mausbewegung. Der Punkt vor einem Namen fixiert die Zeile.
- **Indexpunkte oder Aktie %:** „Indexpunkte“ beantwortet, wer den Index bewegt hat (Gewicht mal Kursänderung), „Aktie %“ zeigt die reine Kursänderung. „seit Beginn“ zeigt in jeder Spalte die aufgelaufene Änderung seit Beginn der Auswahl statt der Änderung des einzelnen Intervalls.
- **Verlauf:** blendet über der Matrix die Kursverläufe von bis zu drei Titeln und des Index in Prozent seit Beginn der Auswahl ein. Vorbelegt sind die ersten drei Zeilen, über das Kontextmenü einer Zeile lassen sich andere wählen.
- **Fadenkreuz:** Die Maus über einer Zelle zeigt Intervall, Indexänderung, Kurs und Rendite des Titels, Gewicht zu Beginn, Beitrag in Punkten, Kursquelle und Datenqualität. Das Fadenkreuz läuft in Chart und Matrix gemeinsam.
- **Titel öffnen:** Klick auf den Namen öffnet den Einzelchart des Titels mit demselben Zeitraum und Intervall in einem eigenen Fenster. Das Indexfenster behält dabei seine Auswahl.
- **Tastatur:** Pfeiltasten bewegen die Zelle, Umschalt + Pfeil links/rechts markiert, Eingabe öffnet den Titel, Leertaste fixiert, Esc hebt die Auswahl auf.
- **Auswahllisten:** Einheit (Indexpunkte oder Aktie %), Sicht (seit Beginn oder je Intervall), Reihenfolge (größtes Gewicht, größter Einfluss, Branche, Name) und Umfang (wichtigste 8 oder alle Titel). Vorgabe: Indexpunkte, seit Beginn, größtes Gewicht. Was die Daten nicht hergeben, ist ausgegraut und nennt den Grund, etwa „keine Gewichte“; bis dahin gilt die nächste verfügbare Auswahl, der Wunsch kehrt mit den Daten von selbst zurück.
- **Nach Branche:** je Branche eine Summenzeile in Indexpunkten mit der Zahl der steigenden und fallenden Titel (z. B. „Energie 3▲ 0▼“), die Branche mit dem größten Einfluss zuerst.
- **Branchen auf einen Blick:** Rechts oben steht je Branche ein farbiges Kästchen mit Pfeil: schräg nach oben, schräg nach unten oder nach rechts für unverändert. Gemessen wird über die markierte Spanne, sonst über die letzten 15 Kerzen (bei Tageskerzen der letzte Tag). Das Verfahren (`IndustryPulse`) funktioniert ab einem Titel:
  - *Stärke:* Bewegung der Branche (gewichteter Schnitt ihrer Titel) geteilt durch ihre übliche Schwankung für eine Spanne dieser Länge (quadratischer Mittelwert ihrer Intervallrenditen mal Wurzel der Intervallzahl). Bis zum 1,5-Fachen gilt sie als Rauschen, der Pfeil zeigt nach rechts. Zusätzlich muss die Bewegung mindestens 0,05 % betragen (Tageskerzen 0,17 %). Bei weniger als 20 Intervallen Verlauf entscheidet eine feste Schwelle (0,15 % im Tag, 0,5 % bei Tageskerzen).
  - *Eigene Bewegung:* dieselbe Rechnung für den Abstand zum übrigen Index ohne diese Branche. Schert die Branche aus, ist ihr Kästchen kräftiger gefärbt; läuft sie nur mit dem Markt, bleibt es blass.
  - *Gleichlauf:* Betrag der Summe der Titelbewegungen geteilt durch die Summe ihrer Beträge, jeder Titel in seiner eigenen üblichen Schwankung gemessen (1 = alle in dieselbe Richtung, nahe 0 = sie heben sich auf). Unter 50 % bekommt das Kästchen einen gestrichelten Rand. Trägt ein einzelner Titel mindestens 80 % der Bewegung einer Branche mit mehreren Titeln, nennt ihn der Tooltip.
  - Die Maus über dem Kästchen nennt Branche, Bewegung, Stärke, Einfluss in Punkten, Abstand zum übrigen Index und den Gleichlauf. Ein Klick zeigt unten nur diese Branche und vergleicht ihre Titel im Verlauf, ein zweiter Klick hebt das auf. Der Punkt vor jedem Titel trägt die Farbe seiner Branche. Die Farben sind fest vorgegeben und unter Zahnrad, „Branchenfarben …“ änderbar.
- **Zahlen und Hinweise:** Über der Matrix steht kein Text. Summen der Spanne, größte Treiber, die letzten Kerzen, Abdeckung, Herkunft der Gewichte und die Erklärung der Linien stehen unter Zahnrad, „Zahlen und Hinweise“. Fehlen Daten (keine Gewichte, Titel ohne Kurs), erscheint in der Leiste ein Warnzeichen, das den Grund nennt und dieselben Angaben öffnet.
- **Branchen-Einteilung:** Die feinen Branchennamen der comdirect-Stammdaten werden zu wenigen breiten Branchen zusammengefasst (`IndustryGroups`, nach Stichworten; z. B. Versorger und Energie zu „Energie & Versorger“). Siemens Energy ist fest dieser Branche zugeordnet. Ein Name, auf den kein Stichwort passt, bleibt wie geliefert. Die Ansicht zeigt, was sich gemeinsam bewegt, nicht warum.
- **Mausrad:** Das Rad blättert überall im Bereich durch die Liste der Titel. Mit Strg über der Matrix zoomt es die gemeinsame Zeitachse an der Mausposition, mit Umschalt schiebt es sie nach links und rechts, wie im Chart darüber.
- **Kursquelle der Titel:** Gelesen wird am Heimatmarkt des Index (DAX-Familie und EURO STOXX: Xetra, sonst Frankfurt; US-Indizes: NYSE/Nasdaq), weil dort in jedem Intervall gehandelt wird. Gibt es dort keine Notierung, gilt der übliche bevorzugte Handelsplatz. Innerhalb eines Tages bedeutet ein Intervall ohne Kerze zwischen erster und letzter Kerze „kein Umsatz, Kurs unverändert“ und wird neutral gezeigt; schraffiert bleibt nur, wo wirklich kein Kurs bekannt ist. Bei Tageskerzen bleibt ein fehlender Tag schraffiert.
- **Zahnrad im Bereich:** Farben für Rot-Grün-Schwäche (Blau/Orange), Werte als Tabelle, CSV-Export.

Die Zeile über der Matrix fasst die Auswahl zusammen: Indexänderung, Summe der positiven und der negativen Beiträge, Differenz, Zahl der steigenden, fallenden, unveränderten Titel und der Titel ohne Kurs, dazu die größten Treiber und Gegenkräfte. Darunter steht die Datenabdeckung.

Ein rechnerischer Beitrag sagt, welcher Kurs den Index bewegt hat. Er erklärt keine wirtschaftliche Ursache.

## Rechnung

Für jeden Titel `j` und jedes Intervall `i` zwischen zwei zeitgleichen Schlusskursen gilt:

`Beitrag[j,i] = Indexstand zu Beginn × wirksames Anfangsgewicht × Rendite des Titels`

Beispiel bei 25.000 Punkten: 10 % Gewicht und −2 % ergeben −50 Punkte, 1 % Gewicht und −5 % ergeben −12,5 Punkte.

- Verglichen werden nur Schlusskurse derselben Kerze mit dem vorherigen Schlusskurs desselben Titels, nie Hochs oder Tiefs verschiedener Zeitpunkte.
- Zwischen zwei Indexanpassungen werden die Gewichte mit den Kursen fortgeschrieben. Rechnerisch ist das je Titel ein fester Faktor „Indexpunkte je Kurseinheit“.
- Über längere Auswahlen werden Punktbeiträge addiert und Renditen geometrisch verkettet.
- Die erste Spalte nach einer Handelspause (Nacht, Wochenende, Feiertag) enthält die Eröffnungslücke. Sie ist mit einer gestrichelten Linie markiert und im Fadenkreuz benannt.
- Der Index wird unabhängig von den Titeln geladen. „Differenz zum Index“ ist die beobachtete Indexänderung minus die Summe aller berechneten Beiträge und steht getrennt von „Übrige“.
- Bekannte Gewichte werden nie auf 100 % hochgerechnet. Ein fehlender Kurs zählt nicht als „unverändert“: Die Zelle bleibt schraffiert, der nächste Kurs wird mit dem letzten bekannten verglichen.
- Ein Titel zählt nur, solange er Mitglied ist. Die Zeiträume kommen aus den gespeicherten vollständigen Mitgliederlisten. Als Zeitpunkt eines Wechsels gilt der Moment, in dem die Anwendung ihn bemerkt hat, nicht das Wirksamkeitsdatum des Indexanbieters.
- Splits und Ausschüttungen kann die Rechnung berücksichtigen (Split ohne Wertänderung, Ausschüttung je nach Kurs- oder Performanceindex), bekommt dafür aber noch keine Daten, siehe unten.

## Daten und was sie hergeben

| Baustein | Quelle heute | Einschränkung |
|---|---|---|
| Ist das Instrument ein Index? | gespeicherter Indexkatalog, Abgleich über ISIN, sonst über den Namen | nur Indizes, die der Katalog kennt |
| Mitglieder und Zeiträume | gespeicherte Mitgliederlisten des Informers, fehlende Liste wird einmal von selbst geholt | Wechsel erst ab dem Tag, an dem die Anwendung zwei verschiedene vollständige Listen hat |
| Kursreihen der Titel | Brokerverbindung, bevorzugter Handelsplatz wie überall, nur der Zeitraum des Charts, vier Abrufe gleichzeitig | Reihen werden 60 Sekunden (Tageskerzen 15 Minuten) wiederverwendet, Bereinigung um Splits und Ausschüttungen ist nicht geprüft |
| Gewichte | comdirect liefert keine, weder aktuell noch historisch | siehe nächster Abschnitt |

### Gewichte

Die Mitgliederlisten des comdirect Informers enthalten ISIN, Name und Kennungen, aber kein Gewicht und keine Stückzahl. Historische Gewichte mit Gültigkeitsdatum gibt es dort ebenfalls nicht. Geprüft am Datenmodell der erfassten Listen und an der Sammlung im Projekt `stock` (dort ausdrücklich „keine Gewichte erfasst“), nicht an einer angemeldeten Sitzung.

Deshalb gilt:

1. Liefert eine Quelle veröffentlichte Gewichte (Anschluss `IndexWeightPort`), werden sie verwendet. Angebunden ist heute nur der Demo-Index.
2. Sonst wird geschätzt: Anteil an der Summe der Marktkapitalisierungen aus den gespeicherten comdirect-Stammdaten. Das ist die gesamte Kapitalisierung von heute, ohne Streubesitz und ohne Kappung, und sie wird mit den Kursen auf den Zeitraum zurückgerechnet. Die Ansicht schreibt „Gewichte geschätzt“ dazu. Geschätzt wird, sobald mindestens 80 % der aktuellen Titel eine Kapitalisierung haben. Liegen sie in verschiedenen Währungen vor, wird in die häufigste umgerechnet ([Wechselkurse](domain/waehrungen.md)); Titel ohne Kapitalisierung bleiben ohne Gewicht und stehen in der Differenzzeile, die Ansicht nennt ihre Zahl. Fehlen mehr, steht der Grund in der Zeile „Abdeckung“. Fehlende Stammdaten der Indextitel liest die Ansicht im Hintergrund selbst nach (ein Unternehmen alle paar Sekunden, nicht bei „nur manuell“) und rechnet danach von selbst mit Punkten weiter.
3. Dow Jones und Nikkei 225 sind preisgewichtet: Das Gewicht ist der Anteil an der Kurssumme, auch hier in einer Währung.
4. Fehlt das alles, zeigt die Ansicht nur „Aktie %“.

Wie gut die Schätzung ist, zeigt die Zeile „Differenz zum Index“ für jede Spalte und jede Auswahl.

DAX-Performanceindex und DAX-Kursindex sind in der Rechnung getrennt behandelbar (`IndexVariant`). Solange keine Ausschüttungsdaten angebunden sind, wirkt der Unterschied nur über die Differenzzeile. Der Abgleich mit dem STOXX DAX Equity Index Methodology Guide steht aus: Die Seite ist aus der Entwicklungsumgebung nicht erreichbar.

## Aufbau

- `ai-trader-analysis`, Paket `analysis.contribution`: Rechnung (`IndexContributionCalculator`, `ContributionMatrix`), Laden (`IndexContributions`) und die drei schmalen Anschlüsse `MemberPricePort`, `IndexMembershipPort`, `IndexWeightPort`. Ohne JavaFX.
- `ai-trader-desktop`, Paket `demo.ui.fx.chart`: `IndexContributionPane` (Darstellung), `DesktopIndexContributions` (Anschlüsse auf Indexkatalog, Broker und Stammdaten). `CandleChart` meldet seine Zeitachse nach jedem Zeichnen (`TimeView`), daraus ergibt sich die Deckungsgleichheit bei Zoom, Verschieben, Pausen und Intervallwechsel.
- Laden läuft nie auf dem JavaFX-Thread. Beim Wechsel von Index, Zeitraum oder Intervall wird die alte Anfrage verworfen und die Matrix sofort geleert.
- Demo-Modus: „Demo-Index 12“ ist als Chart aufrufbar, sein Stand ist die Summe aus Kurs mal Indexfaktor seiner zwölf Titel. Die Gewichte sind dort exakt, die Differenz ist null.

## Abnahme

| Fall | Erwartung | Stand |
|---|---|---|
| A | −50 und −12,5 Punkte, Rangfolge in Prozent und Punkten verschieden | automatischer Test |
| B | +60 und −60 ergeben netto null, beide bleiben sichtbar, kein Teilen durch null | automatischer Test |
| C | Index −90, bekannt −85, sichtbar −70: Übrige −15, Differenz −5 | automatischer Test |
| D | −30 und danach +30: netto null, beide Zellen und größter Impuls sichtbar | automatischer Test |
| E | neuer Titel trägt erst ab Wirksamkeit bei | automatischer Test, auch für die Ableitung aus den Mitgliederlisten |
| F | Split 2:1 ohne Absturz, Ausschüttung je Indexvariante | automatischer Test der Rechnung, im Betrieb fehlen die Daten dazu |
| G | ohne Gewichte bleibt die Prozentansicht, fehlender Kurs ist nicht 0 % | automatischer Test |
| H | Wochenende, Zoom, Fadenkreuz, Intervallwechsel deckungsgleich | Oberflächentest auf dem Demo-Index |
| I | Indexwechsel während des Ladens zeigt keine alten Beiträge | automatischer Test und Oberflächentest |
| J | historischer DAX-Abschnitt in angemeldeter Sitzung mit Quellen, Gewichtssumme, Differenz | **offen**, braucht eine echte Anmeldung |

Tests: `IndexContributionCalculatorTest`, `IndexContributionsTest` (Analyse), `IndexContributionViewTest` (Desktop, mit `AITRADER_FX_TEST=1`).

## Offen

- Fall J: Prüfung am echten DAX. Dabei zeigt sich auch, ob die Brokerhistorie bereinigt ist, wie lange das Laden von 40 Reihen dauert und wie groß die Differenz mit geschätzten Gewichten ausfällt.
- Veröffentlichte Gewichte und ihre Historie: Es gibt den Anschluss, aber keine Quelle.
- Daten zu Splits und Ausschüttungen sind nicht angebunden.
- Nicht umgesetzt: Summen je Branche als eigene Zeilen (es gibt die Sortierung nach Branche) und das Öffnen der Nachrichten zum markierten Zeitraum.
- Die Anzeigeoptionen (Einheit, Reihenfolge, Farben) gelten für alle Chartfenster gemeinsam, nur Ein/Aus wird je Fenster gespeichert.
