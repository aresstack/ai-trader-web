# Ereigniskalender: welche Termine zählen in dieser Woche?

Wer abends US-Aktien handelt, soll am Sonntag in einer Minute sehen, welche Berichte in der kommenden Woche zählen, und
nie unwissend am Abend vor den Zahlen kaufen. Woher die Termine kommen und wie Quellen zusammengeführt werden, steht in
[S8 · Gemeinsamer Ereigniskalender](../trading-system/packages/s8-ereigniskalender.md).

## Was das Fenster zeigt

| Teil | Inhalt |
| --- | --- |
| Leiste | eine Woche zurück, „Heute“, eine Woche weiter, Zeitraum, Auswahl, Ansicht, Stand der Daten, Menü „…“ |
| Woche | die Tage nebeneinander, darin vor der Eröffnung, während des Handels, nach Schluss; im schmalen Fenster untereinander, heute zuerst |
| Liste | jede Zeile ein Termin mit Uhrzeit, Erwartung, Ergebnis, üblicher Bewegung und Quelle; Spalten zum Einschalten, eine Spalte ohne jeden Wert verschwindet |
| Monat | ein Blatt mit den wichtigsten Namen je Tag; ein Klick auf den Tag öffnet seine Woche |
| Rechts | „Diese Woche zählt“, bis ein Termin gewählt ist, dann seine Einzelheiten; unter 560 Pixeln Breite an der Stelle der Termine |

- **Eröffnung und Schluss** meinen New York, denn dort berichten die meisten. Alle Zeiten sind deutsch, die Ortszeit steht
  im Tooltip. Ist nur „nach Handelsschluss“ bekannt, steht dort „ab 22:00 Uhr“ und keine erfundene Minute.
- **Am Wochenende** öffnet der Kalender die kommende Woche.
- **Auswahl** (`CalendarSelection`): „Meine Werte“ ist die Vorgabe, sobald Depot oder Watchlists etwas enthalten. Ein Schein
  zählt mit der Firma dahinter, Listen eines Index zählen nicht. „Wichtiges“ zeigt eigene Werte, Firmen ab 100 Mrd. $ Börsenwert,
  Notenbanken, die großen Konjunkturdaten und den großen Verfall.
- **Weitere Firmentermine** sind Hauptversammlungen, Splits, neue Aktien und Börsengänge.
- **Geschlossene Börsen:** New York und Frankfurt stehen im Kopf des Tages, alle anderen großen Börsen in einem Eintrag
  („London, Tokio und 2 weitere geschlossen“) und im Tooltip des Tages.
- **Größe:** Große Firmen und große Termine stehen größer, eigene Werte tragen eine Markierung. Passt ein Tag nicht aufs
  Blatt, führt „weitere“ in die Liste.
- **Namen**, wie man sie kennt: „IBM“ statt „International Business Machines Corp“ (`CompanyNames`). Rechtsformen fallen von
  selbst weg, besondere Namen und Schreibweisen stehen in `company-names.txt`, eine Zeile je Firma.
- **Dividenden:** Der Zahltag erscheint nur bei Aktien im Depot, denn für alle anderen zählt der Ex-Tag. Ausschüttungen von Fonds
  und Vorzugsaktien erscheinen nur, wenn man sie besitzt oder beobachtet.
- **Geschätzte Tage** heißen auch so: „Tag geschätzt“. Ist die Uhrzeit offen, steht daneben, wann die Firma sonst berichtet
  („bisher meist nach Börsenschluss“), wenn ihre letzten Berichte eindeutig sind. Das Programm schätzt den Tag auch selbst
  und meist genauer als die Quelle, siehe [Wenn noch niemand den Tag kennt](#wenn-noch-niemand-den-tag-kennt).
- **Ein Eintrag je Termin.** Zwölf Zeilen eines Arbeitsmarktberichts sind ein Termin, ebenso Bericht und Telefonkonferenz.
  Nennen zwei Quellen für denselben Bericht verschiedene Tage, steht er einmal da, am bestätigten Tag, mit dem Hinweis „Die
  Quellen sind sich nicht einig“. Schätzt die eine nur und kennt die andere den angekündigten Tag, gilt der angekündigte, ohne
  Hinweis. Gleichnamige Firmen hält ihre Rechtsform auseinander.
- **Herkunft:** Die Quelle steht im Tooltip, unten in den Einzelheiten und als Spalte der Liste. Das Zeichen „i“ oben sagt je
  Quelle, wie viele Termine ab heute sie nennt und wann sie gelesen wurde.
- Ansicht, Auswahl, Spalten und Breiten bleiben über einen Neustart erhalten (`research/events/view.properties`).

### Nur ein Land oder eine Branche

Am Ende der Auswahl stehen „Land“ und „Branche“, hinter jedem Eintrag die Zahl der Termine in den gezeigten Tagen. Die Wahl gilt auch in
Marktübersicht, Weltlage und Nachrichten, soweit sie mit dem Kalender verknüpft sind, und umgekehrt
([Zweite Stufe: Ort und Branche](../architecture/workspace-and-commands.md#verknüpfung-der-fenster)). Was gilt, steht im Titel und geht dort
mit einem Klick weg.

- **Wohin ein Termin gehört**, sagt `CalendarScope`: eine Firma in das Land, aus dem sie geführt wird, und in das, in dem ihre Aktie zu
  Hause ist; ein Schein dorthin, wo die Firma dahinter steht; ein Konjunkturtermin in sein Land, einer des Euroraums in jedes Land davon.
  Nennt eine Quelle die Branche auf Englisch, übersetzt sie `IndustryNames` (`industry-names.txt`).
- **Ein Index** aus der Marktübersicht zeigt die Firmen darin und die Konjunktur der Länder, aus denen die meisten kommen.
- **„Meine Werte“ ohne einen Wert von dort** ist grau und nennt den Grund. Der Kalender zeigt dann „Wichtiges“ und sagt es einmal.
- **Notenbanken, Konjunktur und Verfallstage** gelten für alle Branchen. „Branche“ ist dabei grau, ebenso das Kästchen im Titel.
- **Eine leere Woche** nennt den nächsten Termin von dort, mit einem Knopf dorthin (`EmptyPage`).
- **Rechts** stehen bei einer Einschränkung auch die kleineren Termine, denn in einem Land ist selten einer groß.

### Einzelheiten eines Berichts

Erwartung, Ergebnis und Überraschung, nach dem Bericht ein Satz, was war. Darunter die letzten acht Berichte als Balken:
die Bewegung danach, dazu der Satz „bewegt sich nach Zahlen meist um 6 %, zuletzt um −9 %“. „Meist“ ist der Median, damit
ein einzelner Sprung nicht die Regel macht. Gerechnet wird vom letzten Schlusskurs vor dem Bericht zum ersten danach
(`ReportReactions`). Ist nicht bekannt, ob vor oder nach dem Handel berichtet wurde, zählen zwei Handelstage, und das
steht auch dort. Ohne eigene Tageskurse gilt bei den neuesten Berichten die Bewegung, die Finviz dazu nennt. So steht sie bei
jeder Firma, auch wenn nie jemand ihren Chart geöffnet hat.

Vor dem Bericht steht dort auch „Was das für dich heißt“ (`ReportStakes`), solange der Nutzer etwas von der Firma hat:

- Aktien im Depot: „Deine 25 Aktien: üblich sind danach etwa ±251 €.“
- Scheine im Depot und auf der Watchlist: was ein Verkauf nach dem üblichen Sprung nach oben, ohne Bewegung und nach dem
  Sprung nach unten bringt, und wie weit die Aktie steigen muss, damit der Schein mehr wert ist als jetzt. „Warum verliert er
  ohne Bewegung?“ öffnet die Lektion dazu. Gerechnet wird an einer Stelle, siehe
  [Was die Quartalszahlen aus einem Schein machen](../architecture/schein-und-basiswert.md#was-die-quartalszahlen-aus-einem-schein-machen).

### Einzelheiten eines Konjunkturtermins

Was gemessen wird, warum es zählt, letzter Wert, Erwartung, Ergebnis, und was Dow, Dax und Dollar am Tag der letzten
Veröffentlichung gemacht haben. Die Texte stehen in `EconomicTopics` (`economic-topics.txt`); ein unbekannter Termin behält seinen
Originaltitel und bekommt keine erfundene Erklärung. Auf der Kachel steht nur ein Wert der Zeile, um die es geht: Beim
Außenhandel sprechen die Ausfuhren allein nicht für den Saldo.

### Politik und Notenbanken

Zinsentscheide, Wahlen, Gipfel und Fristen kommen aus dem Politik-Kalender, einer gepflegten Liste mit Quellen
([Weltlage](../architecture/weltlage.md#politik-kalender-2026-12-30)). Unter „Worum es geht“ steht zu jedem Termin, was
geschieht und warum es für Kurse zählt; die Quelle ist ein Link auf die Seite, auf der der Tag steht. Nennt eine andere Quelle
zum selben Zinsentscheid die erwartete Zahl, ist es ein Eintrag mit beidem. „Der Tag steht noch nicht endgültig fest“ heißt
es, solange er nur erwartet wird.

### Einzelheiten der übrigen Firmentermine

Was der Tag für einen Aktionär bedeutet: bis wann man für die Dividende kaufen muss, ab wann die Aktie nach einer deutschen
Hauptversammlung ohne Dividende gehandelt wird, was bei einem Split mit Kurs, Kursalarmen und Scheinen geschieht
(`CapitalStep`, `CalendarText.consequence`). Die Worte der Quelle bleiben stehen, wo sie mehr sagen als die Art des Termins.
Eine Firma vor ihrem ersten Handelstag ist nur mit ihrem Namen bekannt (`EventSubject.named`) und hat noch keinen Chart.

### Letzter Tag eigener Scheine

Jeder Schein im Depot oder auf einer Watchlist steht mit seinem letzten Tag im Kalender (`ProductEnd`, Gruppe „Letzter Tag“).
Beim Turbo ohne Laufzeit gibt es keinen. Die Einzelheiten zeigen daneben, wie der Schein steht und was er bis dahin noch
braucht (`ProductView`). Der Tag kommt aus den Bedingungen des Scheins, nicht aus einer Kalenderquelle, und wird deshalb nicht
gespeichert.

### Wenn noch niemand den Tag kennt

Die Kalenderseiten reichen fünf Wochen voraus. Wer heute einen Schein mit drei Monaten Laufzeit kauft, will trotzdem wissen,
dass Zahlen dazwischenliegen. Und auch innerhalb der fünf Wochen haben die meisten Firmen ihren Tag noch nicht angekündigt;
Finviz rät dann ein Vierteljahr nach dem letzten Bericht. Bei Jahreszahlen ist das zwei bis vier Wochen zu früh, denn die
brauchen länger als die eines Quartals.

Das Programm schätzt deshalb selbst, aus den früheren Berichten der Firma (`ReportRhythm`): Firmen berichten jedes Jahr in
denselben Wochen, also zählt, was vor einem Jahr auf den damaligen Bericht folgte. An den echten Meldungen von 100 US-Firmen
aus fünf Jahren gemessen liegen 98 von 100 Schätzungen höchstens zehn Tage daneben und drei von vier höchstens drei Tage.
Geschätzt wird für eigene Werte und für jede Firma ab 10 Mrd. $ Börsenwert, deren Tag die Quelle nur rät.

- Der Satz nennt immer den Grund: „Quartalszahlen voraussichtlich um den 29. Januar, vor einem Jahr kamen sie am 30. Januar.“
- Gewarnt wird auch, wenn der geschätzte Tag bis zu zehn Tage hinter dem geplanten Ausstieg liegt.
- Sobald eine Quelle den Tag angekündigt nennt, ist die Schätzung weg. Das zählt nicht als Verschiebung: „Verschoben“ steht nur
  da, wenn die Firma selbst einen anderen Tag genannt hatte.
- Ein überfälliger Bericht eines eigenen Werts wandert zwei Wochen lang mit dem heutigen Tag mit und verschwindet dann. Ein
  geratener Tag, an dem nichts kam, verschwindet am übernächsten Morgen.
- „Erinnere mich“ gibt es für eine Schätzung nicht, denn an dem Tag geschieht meist nichts.
- Ohne frühere Meldungen gibt es keine Schätzung. Das betrifft Firmen, die nicht bei der US-Börsenaufsicht berichten, solange der
  Kalender ihre Berichte nicht ein Jahr lang selbst gesehen hat.

### Handeln aus dem Kalender

Rechtsklick auf einen Namen öffnet dasselbe Menü wie überall (`InstrumentActions`), dazu „Erinnere mich“ (ein Kursalarm mit
Zeit, `ReminderTime`) und „Als Kalenderdatei speichern“ (`CalendarFile`, für Outlook oder das Handy). Das Menü „…“ speichert
alle gezeigten Termine. Ein Doppelklick auf einen Termin zeigt die Firma in allen verknüpften Fenstern, ein Klick nur die Einzelheiten.

## Warnen, bevor es weh tut

Im Orderfenster steht direkt über den Knöpfen, was in die geplante Haltedauer fällt (`DatesAhead`). Ohne Termin nimmt die Zeile
keinen Platz weg, beim Verkaufen erscheint sie nicht. Ein Klick öffnet den Termin im Kalender. Handelsplan und Handelsidee
nennen dieselben Termine mit denselben Worten.

| Wertpapier | Gewarnt wird vor |
| --- | --- |
| Aktie | Quartalszahlen in der Haltedauer, angekündigt oder geschätzt, mit der üblichen Bewegung danach, Splits und neue Aktien |
| Schein auf eine Aktie | den Zahlen der Firma dahinter, ihren Splits und neuen Aktien, dem letzten Tag des Scheins |
| Schein auf Index, Gold, Währung | dem letzten Tag des Scheins, dazu Notenbanken und großen Konjunkturdaten bis zum nächsten Werktag |
| Index, Fonds | Notenbanken und großen Konjunkturdaten bis zum nächsten Werktag |

- Die Haltedauer kommt aus „Mein Handel“ (`TraderProfiles`), wenn das Fenster keinen Ausstieg kennt.
- Bei einem Schein sagt die Zeile auch, was die Zahlen mit seinem Preis machen: „Kaufst du vorher, muss die Aktie danach um
  etwa 1,5 % steigen, damit du im Plus bist.“ Kommen die Zahlen, während hier niemand handelt, steht im Tooltip, dass ein Stopp
  den Sprung nicht aufhält.
- Weiß der Kalender nichts über die Firma, sagt die Zeile das. Kein Termin gefunden ist keine Entwarnung
  (`UpcomingEvents.reportsKnown`).
- Eine Warnung sperrt nichts.

## Für andere Fenster

```java
// Die fertige Warnzeile: ein JavaFX-Knoten, der sich selbst aktuell hält.
Optional<EventViews> views = context.research().find(EventViews.class);
DatesAhead ahead = views.get().ahead(workspace);
ahead.show(instrument);              // übliche Haltedauer; show(instrument, ausstieg) mit eigenem Ende; show(null) leert sie
ahead.close();                       // mit dem Fenster

// Der Sprung in den Kalender, auf genau diesen Termin. Es nimmt ihn der Kalender, der auf dem Bildschirm steht oder als
// Nächster dorthin kommt, nie einer in einer anderen Perspektive.
views.get().open(workspace, upcomingEvent);
views.get().open(workspace, schluessel);     // CalendarItem.key(), auch der Teil hinter „event:“ eines Alarms

// Nur die Antworten, ohne Oberfläche.
UpcomingEvents dates = context.research().findOr(UpcomingEvents.class, UpcomingEvents.none());
dates.warnings(instrument, heute, ausstieg); // was in der Tabelle oben steht, jeder Eintrag mit fertigem Satz (sentence)
dates.nextReport(instrument);
dates.history(instrument);                   // die letzten Berichte mit üblicher Bewegung, soweit gelesen; prepare liest sie
dates.readHistory(instrument);               // dasselbe, wartet darauf; nur auf einem Hintergrund-Thread
dates.reports(instrument);                   // steht dahinter überhaupt eine Firma, die berichtet?
event.outcome(situation);                    // was dieser Bericht aus einem Schein macht (ReportOutcome), mit fertigen Sätzen
```

`between`, `warnings`, `nextReport` und `history` warten nie. Sie antworten mit dem, was bekannt ist, und `onChange` meldet,
wenn sich die Antwort geändert haben kann.

## Für die Berater

`calendar_events` und `earnings_history` lesen dasselbe ohne Fenster, siehe
[Berater lesen Daten ohne Fenster](../architecture/berater-daten.md). Im Fenster selbst können sie jeden Termin nennen,
wählen und einrahmen und „Land“ und „Branche“ einstellen (`EventPresentation`).

## Was offen ist

- Die Bewegungen nach früheren Berichten brauchen Tageskurse, also eine Anmeldung bei comdirect. Vorher sagt das Fenster
  das und holt sie danach von selbst nach.
- Früher gemeldete Ergebnisse kennt der Kalender nur, soweit er sie selbst gelesen hat oder ein Anbieter sie liefert
  (`PastFigures`).
- Berichte europäischer Firmen außerhalb Deutschlands gibt es für eigene Werte und die Mitglieder von DAX und Euro Stoxx 50,
  soweit comdirect sie nennt.
- Ob comdirects Kalender so antwortet wie erwartet, zeigt nur der Rechner von Angelo: Das Zeichen „i“ und eine Zeile je Abruf im
  Protokoll (`comdirect-Kalender: …`) sagen, was kam und welche Worte nicht verstanden wurden.
