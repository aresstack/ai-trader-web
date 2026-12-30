# S8 · Gemeinsamer Ereigniskalender

Stand: 2026-12-30.

## Was es gibt

Ein Kalender für Berichtstermine, Telefonkonferenzen, Ex-Dividenden-Tage, Zahltage und
Wirtschaftsdaten. Jede Quelle meldet, was sie beobachtet hat; der Kalender führt Beobachtungen
desselben Ereignisses zusammen, merkt sich Terminänderungen und beantwortet, was jetzt bekannt
ist. Screener, Marktkarte, Aktienüberblick und Handelsplan lesen dieselben Ereignisse.

| Ort | Inhalt |
|---|---|
| core `domain/events` | `MarketEvent`, `EventTiming`, `EventSubject`, `EventSource`, `EventDetails`, `EventExposure`, `HoldingPeriod`, `ExDividendEffect`, `MarketSession` |
| core `application/events` (Kalender) | `EventCalendar`, `CalendarEntry`, `EarningsOutlook`, `EventWatch`, `EventAssessment`, `EventNotice`, `EventTableImport`, `CalendarUpkeep`, `ExpiryDays`, Ports `EventCalendarSource`, `EventStore` |
| core `application/events` (lesbar gemacht) | `CalendarReader`, `CalendarItem`, `CalendarItems`, `CalendarText`, `CalendarSelection`, `EconomicTopics`, `GermanMoment`, `OwnValue`, `CalendarFile` |
| core `application/events` (Quartalszahlen) | `UpcomingEvents`, `UpcomingEvent`, `EarningsHistory`, `PastReport`, `MarketReactions`, `ReportForecast`, `ReportRhythm`, Ports `InstrumentLinks`, `PastFigures` |
| adapter-demo `demo/app` | `DemoEventCalendar`, `DemoReports`, `DemoEconomy` (erfundene Termine und Zahlen, nur in der Demo) |
| desktop `demo/ui/fx/research/events` | `EventsFeature`, `EventDesk`, `DateLinks`, `OwnValues`, `EventCalendarView`, `EventImportDialog`, `JsonEventStore`, `EventCalendarHome` |

Das Ereignismodell liegt unter `domain/events` und `application/events` (nicht unter
`…/research/events`), weil es vor den Anschlussstellen der Marktrecherche zusammengeführt wurde
und andere Pakete es bereits benutzen.

## Regeln, auf die sich andere Pakete verlassen können

- **Nichts wird ergänzt, was nicht belegt ist.** Ohne belegte Uhrzeit gibt es keinen Zeitpunkt
  (`EventTiming.exactTime` ist leer), ohne eindeutiges Jahr kein Datum (nur der Originaltext).
  Belegte Uhrzeiten werden zusätzlich in Ortszeit gezeigt.
- **Quelle und Kenntniszeit** stehen an jeder Beobachtung (`EventSource.observedAt`).
- **Zusammenführen.** Gleiche Art, gleiches Unternehmen (ISIN, sonst Symbol) und gleicher Tag
  sind dasselbe Ereignis. Nennen zwei Quellen für einen Bericht Tage im Abstand bis 14 Tage,
  ist es derselbe Bericht mit Widerspruch (`CalendarEntry.conflict`). Die Rangfolge der Quellen
  entscheidet das Datum (`EventCalendar.setSourcePriority`, Standard: comdirect zuerst). Ein angekündigter
  Tag geht dabei jedem geschätzten vor, und eine Schätzung daneben ist kein Widerspruch. Eine
  nachrangige Quelle darf bei gleichem Tag die fehlende Marktphase ergänzen (`phaseSource`).
- **Verschiebung.** Nennt dieselbe Quelle für einen noch ausstehenden Bericht einen anderen Tag,
  ist das eine Verschiebung (Status „verschoben“, vorheriger Termin bleibt sichtbar). Nennt sie
  nach dem Bericht einen neuen Tag, ist es der nächste Bericht. War der erste Tag nur geschätzt,
  ist es keine Verschiebung, sondern eine Berichtigung (`EventChange.Type.CORRECTED`). Das gilt auch,
  wenn der geschätzte Tag schon ohne Bericht verstrichen ist.
- **Geschätzte Berichte** (Status „geschätzt“) stehen auf dem Tag, mit dem zu rechnen ist: Kennt das
  Programm die früheren Berichte der Firma, ist das seine eigene Schätzung (`setForecast`), sonst die
  der Quelle. Verstreicht der Tag ohne Ergebnis, war es keiner, und der Eintrag fällt weg.
- **Was eine Tabelle weglässt, nimmt sie nicht zurück.** Der Screener nennt zu einem Treffer nur den
  Tag, unter demselben Quellennamen wie die Kalenderseite. Dass der Tag geschätzt ist und was erwartet
  wird, bleibt stehen (`MarketEvent.completedBy`).
- **Termine mit Titel.** Wirtschaftsdaten, Notenbanksitzungen, Politik und Verfallstage gehören zu
  einem Land; dort sind zwei Termine nur derselbe, wenn auch ihr Titel gleich ist
  (`EventKind.titled()`, `EventDetails.Economic.title()`).
- **Gestrichene Termine.** Liest eine Quelle einen Zeitraum vollständig und nennt einen künftigen
  Termin mit Titel dort nicht mehr, verschwindet er aus dem Kalender (Status „nicht mehr genannt“,
  `EventStatus.WITHDRAWN`). Nennt ihn eine andere Quelle weiter oder dieselbe später wieder, steht er
  wieder da. Ohne diese Regel bliebe eine verlegte Rede an ihrem alten und an ihrem neuen Tag stehen.
- **Was sich täglich ändert,** vor allem der Börsenwert eines Unternehmens, wird an Ort und Stelle
  erneuert und zählt nicht als neue Beobachtung. So wächst die Datei nicht mit jedem Tag.
- **Aufbewahrung.** Berichte bleiben 400 Tage im Kalender, alles andere 130 Tage. Das reicht für den
  letzten Bericht des Vorjahres und die letzte Veröffentlichung jeder Kennzahl.
- **Hinweise an Leser.** `onChange` meldet Terminänderungen; mit leerer Liste heißt der Aufruf „kein
  Termin hat sich verschoben, aber es ist etwas Neues bekannt“, zum Beispiel ein Ergebnis.
- **Nächster Bericht.** `EventCalendar.earnings(symbolOderIsin)` liefert einen vergangenen Termin
  nie als nächsten Bericht.
- **ISIN und Kürzel.** Finviz nennt nur Kürzel. Wer nach einer ISIN fragt (`earnings`, `eventsOf`,
  `EventWatch`), bekommt auch, was unter dem zugehörigen Kürzel steht (`setTickerOfIsin`).
- **Ex-Tag und Zahltag** sind zwei Ereignisse. `ExDividendEffect` stellt Dividende und
  unbereinigte Veränderung nebeneinander und rechnet bei bereinigten oder unbekannten Kursen
  nichts ein zweites Mal heraus. Es erklärt nie den Kursverlust.
- **Haltezeitraum.** `EventExposure.of(timing, holding)` vergleicht als Zeitpunkte und liefert
  innerhalb, außerhalb, möglicherweise oder unbekannt. `EventWatch` prüft bei jeder
  Terminänderung erneut und erzeugt je Änderung genau einen Hinweis. Ein geschätzter Bericht kann
  zehn Tage früher oder später kommen und liegt deshalb meist nur „möglicherweise“ darin; rät eine
  Quelle einen anderen Tag als zuvor, ist das keinen Hinweis wert. Die ursprüngliche
  Einschätzung (`EventAssessment`) bleibt unverändert. Ein Hinweis sperrt keine Order.
- **Abdeckung.** Für Zeiträume ohne Abdeckung durch eine Quelle zeigt die Ansicht, dass ein
  leerer Tag kein Beleg für einen ereignisfreien Tag ist.
- **Ausfall.** Scheitert eine Quelle oder liefert sie leer, bleibt der letzte gültige Stand
  erhalten und der Zustand der Quelle wird als Warnung gezeigt (`SourceState`).

## Für andere Pakete

```java
// Was passiert mit diesem Wert in der geplanten Haltedauer? Auch für Scheine: ihr letzter Tag und die Zahlen des Basiswerts.
UpcomingEvents dates = context.research().findOr(UpcomingEvents.class, UpcomingEvents.none());
dates.between(instrument, heute, ausstieg);        // nach Tag sortiert, jeder Eintrag mit fertigem Satz (sentence)
dates.warnings(instrument, heute, ausstieg);       // nur, wovor man gewarnt sein will
dates.nextReport(instrument);                      // nächster Bericht, dates.reportsKnown(instrument, tag): ist bis dahin überhaupt etwas gelesen?
dates.market(heute, ausstieg);                     // Notenbanken, wichtige Konjunkturdaten, großer Verfall
dates.history(instrument);                         // die letzten Berichte und die übliche Bewegung, bei Scheinen die des Basiswerts
context.research().find(EventViews.class);         // fertige Warnzeile und Sprung in den Kalender

// Der Kalender, wie ein Mensch ihn liest: ein Eintrag je Termin, deutsche Zeit, eigene Werte markiert.
CalendarReader reader = context.research().find(CalendarReader.class).orElseThrow();
reader.between(montag, sonntag).stream().filter(CalendarSelection.IMPORTANT::shows).map(item -> CalendarText.line(item, heute));

// Die letzten Berichte eines Unternehmens mit der Bewegung danach („bewegt sich im Schnitt um 6 %, zuletzt −9 %“).
EarningsHistory history = context.research().find(EarningsHistory.class).orElseThrow();
history.known(subject);  history.request(subject);  history.onChange(subject -> ...);

EventCalendar calendar = context.research().find(EventCalendar.class).orElse(null);
calendar.record(List.of(MarketEvent.earnings(subject, EventTiming.us(tag, MarketPhase.AFTER_CLOSE).withRawText("Jan 20/a"), EventStatus.UNKNOWN, source)));
calendar.earnings("SYMBOL");                       // Zustand, nächster Termin, Quelle je Feld, Widerspruch
context.research().find(EventWatch.class);         // Haltezeitraum eines Plans beobachten
```

`UpcomingEvents`, `CalendarReader` und `EarningsHistory.known` warten nie auf das Netz. Sie antworten mit dem, was
bekannt ist, und melden über `onChange`, wenn sich die Antwort ändert. Wer Tage zeigt, die der Kalender noch nicht kennt,
sagt es mit `CalendarReader.readFirst(von, bis)`: Dann kommen sie vor allem anderen dran.

**Wem ein Termin gehört.** `DateLinks` fragt den gemeinsamen Dienst `ProductLinks` nach dem Basiswert eines Scheins und
ergänzt das US-Kürzel. Kommen mehrere Basiswerte in Frage, zählen alle: Ein Termin zu viel kostet einen Blick, ein
fehlender kann eine Position kosten. `OwnValues` sammelt Depot, Basiswerte und Watchlists; Listen, die einen Index
abbilden, zählen nicht als eigene Werte.

Für den Handelsplan: `EventWatch.watch(planId, subject, holding)` liefert die Einschätzung zum
Planzeitpunkt (unveränderlich, mit Quelle und Kenntniszeit je Ereignis), `current(planId)` die
heutige, `takeNotices()` die Hinweise seit der letzten Abfrage.

## Zugriffswege

Geprüft am 2026-12-22 aus der Entwicklungsumgebung. comdirect.de ist von dort nicht erreichbar,
finviz.com seit dem Nachmittag schon.

| Daten | Weg | Stand |
|---|---|---|
| Berichtstermine (Wochenliste, Sortierung nach Marktkapitalisierung) | Tabellenimport: im Browser kopierte Tabelle oder CSV-Datei über „Tabelle einfügen …“ | nur Fixture |
| Berichtstermine aus dem Screener | automatisch: `ScreenerEvents` meldet die Termine eines übernommenen Laufs an `EventCalendar.record` | nur Fixture |
| Ex-Dividenden-Tage und Zahltage | Tabellenimport | nur Fixture |
| Wirtschaftsdaten | Tabellenimport | nur Fixture |
| Dividendentermine aus dem comdirect Informer | nicht übernommen: der Informer liefert ein Datum, ohne zu sagen, ob es Ex-Tag oder Zahltag ist | fehlt |
| Automatischer Abruf der öffentlichen Finviz-Kalenderseiten | `adapter.finviz.calendar.FinvizCalendar`, siehe Abschnitt „Automatische Versorgung“ | Probelauf gegen die echten Seiten am 2026-12-22, Tests nur mit erfundenen Seiten |

### Automatische Versorgung

Seit dem Nachtrag vom 2026-12-22 füllt sich der Kalender ohne Einfügen von Hand und ohne
Abonnement. `FinvizCalendar` liest die drei öffentlichen Kalenderseiten
`finviz.com/calendar/earnings`, `/dividends` und `/economic`. Jede Seite trägt ihre Zeilen als
JSON-Block in sich; gelesen wird nur dieser Block.

Geprüft am 2026-12-22: Die Seiten sind ohne Anmeldung erreichbar. `robots.txt` schließt
`/export`, `/search` und die Screener-Adressen aus, die Kalenderseiten nicht. Veröffentlichte
Nutzungsbedingungen, die den Abruf ausdrücklich erlauben oder verbieten, waren nicht zu finden.
Es gibt also keine ausdrückliche Erlaubnis. Der Abruf ist deshalb bewusst sparsam gebaut und
lässt sich mit `-Daitrader.events.finviz=off` abschalten:

- Abgerufen werden die Tage um heute (4 zurück, 9 voraus) und, einmal am Tag und ohne Dividenden, die
  Wochen danach bis 35 Tage voraus. Das geschieht auch ohne geöffneten Kalender (`CalendarUpkeep`),
  denn eine Order kann nur vor einem Bericht warnen, den schon jemand gelesen hat. Zeigt ein
  Fenster andere Tage, werden sie sofort gelesen, höchstens 7 Tage zurück. Nur die Wirtschaftsdaten
  gehen 45 Tage zurück, weil eine Monatszahl mit der vorigen verglichen wird: eine Anfrage je Woche,
  danach nie wieder.
- Jeder Wert trägt den Zeitraum, zu dem er gehört: Der Wert „zuvor“ gehört zum Monat oder Quartal
  davor. Nennt die Seite nur „Q4“, ist das letzte vierte Quartal gemeint, das bei der
  Veröffentlichung schon begonnen hatte.
- Berichtstermine und Ex-Tage: eine Anfrage je Börsentag, Wirtschaftsdaten: eine Anfrage je Woche.
  Wochenenden werden nicht abgefragt.
- **Volle Tage:** Eine Seite zeigt höchstens 50 Zeilen ihres Tages, eine Seitennummer in der Adresse bleibt ohne
  Wirkung (geprüft am 2026-12-30). In der Berichtszeit sind es 100 bis 200 Firmen am Tag. Die Seite sortiert aber nach jeder
  ihrer Spalten, und deshalb wird ein voller Tag in mehreren Reihenfolgen gelesen, bis jede Zeile einmal da war: bei Berichten bis
  zu acht, die größten Firmen zuerst, bei Dividenden bis zu vier. Zuerst kommen die größten Firmen aller Tage, dann der Rest,
  nächste Tage zuerst.
- Ein Tag, von dem nicht jede Zeile gelesen ist, gilt nie als bekannt (`EventFeed.gaps`). Fehlt eine Firma dort, sagt die Order
  „Wann die nächsten Quartalszahlen kommen, ist nicht bekannt“ und gibt keine Entwarnung.
- Zwischen zwei Anfragen liegen 1,5 Sekunden, je Abruf höchstens 24 Anfragen. Ein längerer
  Zeitraum füllt sich in mehreren Abrufen, nächste Tage zuerst; der nächste folgt nach 90 Sekunden. Der erste
  Durchgang vor der Berichtszeit braucht rund 130 Anfragen und ist nach gut zehn Minuten fertig.
- Eine gelesene Seite wird erst wieder geholt, wenn sich ihr Inhalt ändern kann: heutige und
  gestrige Berichtstermine und die laufende Wirtschaftswoche nach einer Stunde, künftige Tage nach
  zwölf Stunden, Ex-Tage nach einem Tag, vergangene Tage nicht mehr, sobald sie drei Tage alt
  gelesen wurden. Der Rest eines vollen Tages folgt seltener: heute und gestern nach zweieinhalb Stunden, sonst einmal am
  Tag. Die Zeitpunkte stehen in `research/events/finviz-fetches.properties`.
- Zu einem Bericht nennt die Seite auch, wie der Kurs am ersten Handelstag danach reagiert hat
  (`EventDetails.Earnings.reaction`). Übernommen wird die Zahl erst, wenn dieser Tag vorbei ist.
- Lehnt Finviz ab (HTTP 403 oder 429), ruht der Abruf 30 Minuten. Bricht ein Abruf mittendrin ab, bleibt das
  Gelesene und der Kalender meldet „Abruf unvollständig“. Bei jedem Fehler bleibt der
  letzte gültige Stand stehen und der Kalender nennt den Grund.
- `CalendarUpkeep` sieht alle 15 Minuten nach; was wirklich geholt wird, entscheidet jede Quelle nach
  den Regeln oben. Es läuft immer nur ein Abruf.

Grenzen: nur US-Werte mit US-Ticker (keine ISIN, die Zuordnung zu comdirect-Werten läuft über die
Verknüpfung des Screeners), Wirtschaftsdaten nur für die USA, die Uhrzeit eines Berichts nur als
„vor Handelsbeginn“ oder „nach Handelsschluss“, Beträge in US-Dollar. Seiten einzelner Aktien,
Screener- und Exportadressen ruft der Kalender nie ab. Die Handelsschnittstelle von comdirect liefert
keine künftigen Termine, der öffentliche Börsenkalender schon (nächster Abschnitt); amtliche
US-Quellen (BLS, BEA, Fed) sind nicht gebaut.

Abfrage per ISIN: Wer den Kalender mit einer ISIN fragt (Positionsabgleich, Derivatebewertung,
Handelsplan), findet auch Einträge, die nur einen Ticker tragen, sofern der ISIN ein Ticker sicher
zugeordnet ist: von Hand (`research/news/symbols.json`) oder über die Verknüpfung des Screeners
(`EventCalendar.setTickerOfIsin`, angeschlossen in `EventsFeature`). Ein unbestätigter Vorschlag
aus der SEC-Liste zählt nicht, und ein Eintrag mit eigener, anderer ISIN wird nie über den Ticker
zugeordnet. Ohne Zuordnung bleibt der Wert ohne Termine; geraten wird nicht.

### Frühere Berichte eines Unternehmens (seit 2026-12-30)

`NewsFeature` stellt zwei Dienste bereit, die jedes Fenster über `setup.services()` findet:

- `ReportDays`: wann ein US-Unternehmen seine Ergebnisse veröffentlicht hat, auf die Minute, aus den
  Meldungen 8-K unter Punkt 2.02 bei der SEC. Kennt die SEC das Symbol nicht, ist die Liste leer.
- `PastFigures`: die letzten zwölf Quartale mit Gewinn je Aktie und Umsatz, wie das Unternehmen sie
  der SEC gemeldet hat, mit dem wahren letzten Tag des Quartals. Mit einem Schlüssel für Finnhub kommt
  für die letzten vier Quartale die Erwartung der Analysten dazu (`QuarterResults`). Finnhub nennt zu
  einem Quartal ein Datum, das bei verschobenen Geschäftsjahren nicht das Quartalsende ist. Zugeordnet
  wird deshalb über Geschäftsjahr und Quartalsnummer, und nur, wenn die Ergebnisse zu denen des
  Unternehmens passen. Sonst bleibt die Erwartung leer.

### Geschätzte Berichte (seit 2026-12-30)

`ReportForecast` steht vor `ReportDays` und merkt sich die Antworten in `research/events/report-days.properties`. Daraus und aus
den Berichten, die der Kalender selbst gesehen hat, rechnet `ReportRhythm` den nächsten Bericht aus, sobald jemand danach fragt.
Gespeichert wird eine Schätzung nie; sie ist ein `CalendarEntry` mit der Quelle „eigene Schätzung“ und dem Status geschätzt.
`next` nennt einen Bericht, zu dem keine Quelle etwas sagt, `better` setzt einen nur geratenen auf den besseren Tag.

- **Regel:** der Bericht, der vor einem Jahr auf das Gegenstück des letzten Berichts folgte, plus 364 Tage. Zahlen, denen innerhalb
  von 45 Tagen weitere folgen, zählen nicht (Auslieferungen eines Autobauers, Ausblick im Januar). Fehlt ein Quartal in der
  Vorgeschichte oder passt der letzte Bericht zu keinem Vorjahr, gibt es keine Schätzung.
- **Messung** an den Meldungen 8-K (Punkt 2.02) von 100 US-Firmen aus fünf Jahren: 98 von 100 Schätzungen höchstens zehn Tage
  daneben, 75 höchstens drei. Bei jungen Firmen mit nur vier bekannten Berichten 97 und 73. Der bloße Abstand der letzten zwei
  Berichte trifft nur in 66 von 100 Fällen auf zehn Tage genau.
- **Was Finviz rät** („(Est.)“), ist genau dieser bloße Abstand. Am 2026-12-30 standen dort Coca-Cola auf dem 27. Januar statt um den
  9. Februar, Amazon eine Woche zu früh, Intel acht Tage zu spät; von 515 Berichten ab 10 Mrd. $ waren 36 angekündigt. Gegen die
  neun angekündigten, die sich vergleichen ließen, lag die eigene Schätzung achtmal höchstens zwei Tage daneben, einmal fünf.
- **Wo sie nicht gilt:** Hat die Firma einen Tag angekündigt und wieder zurückgenommen oder ist sie später dran als vor einem
  Jahr, bleibt es beim Tag der Quelle.
- **Abrufe:** im Hintergrund, eine Firma nach der anderen, wenn keine Quelle ihren nächsten Bericht angekündigt nennt: zuerst alle
  eigenen Werte, dann je Runde des Kalenders 40 Firmen ab 10 Mrd. $ Börsenwert, die größten zuerst. Eine Antwort gilt 30 Tage, ab
  zehn Tagen vor dem geschätzten Bericht einen Tag, am Tag selbst sechs Stunden. Nach drei Fehlern nacheinander ruht die Runde.
  Wer die Vorgeschichte einer Firma öffnet, etwa im Orderfenster, bringt der Schätzung dasselbe bei, ohne zweiten Abruf.
- **Wer sie liest:** alle Leser des Kalenders, denn `EventCalendar` fragt bei jedem geratenen Bericht nach (`setForecast`). Berichte, zu
  denen keine Quelle etwas sagt, kennen `UpcomingEvents` (`UpcomingEvent.guessed`) und damit Order, Handelsplan, Scheinbegleiter und
  Berater, `EventWatch` für laufende Pläne und `CalendarReader.between` für die eigenen Werte.

### Deutsche Termine (seit 2026-12-28)

Zwei weitere Quellen laufen neben Finviz, ohne Schlüssel und ohne Anmeldung:

| Quelle | Was | Abruf | Bedingungen (geprüft 2026-12-28) |
|---|---|---|---|
| comdirect Börsenkalender (`adapter.comdirect.events.ComdirectCalendar`) | alle Firmentermine aus Deutschland (`/inf/boersentermine/deutschland.html`), Konjunkturtermine großer Volkswirtschaften (`konjunkturtermine.html`), geschlossene Börsen (`boersenfeiertage.html`), seit 2026-12-30 dazu mit dem Filter von `boersenkalender.html` ein Jahr Termine jedes eigenen Werts und jedes Mitglieds von DAX und Euro Stoxx 50 außerhalb Deutschlands sowie Splits, neue Aktien und Börsengänge aus den USA | Listen frühestens alle 6 Stunden, Feiertage und einzelne Firmen alle 3 Tage, 2 Sekunden Pause, höchstens 14 Anfragen je Abruf | Nutzungsbedingungen erlauben Abrufen und Speichern zum privaten, nicht kommerziellen Gebrauch, solange andere Besucher nicht beeinträchtigt werden; `robots.txt` lässt den Kalender und die Übersichtsseite eines Werts offen |
| Statistisches Bundesamt (`adapter.feeds.events.DestatisCalendar`) | Veröffentlichungstermine der amtlichen Statistik (Preise, BIP, Aufträge, Produktion, Außenhandel, Arbeitsmarkt) | eine Seite (zehn Termine) je Abruf, 30 Sekunden Abstand wie in `robots.txt` verlangt, jede Seite frühestens nach 12 Stunden erneut, 35 Tage voraus | Impressum: Vervielfältigung und Verbreitung mit Quellennachweis gestattet; `robots.txt` gibt das Suchformular des Kalenders frei |

Einzelheiten:

- Der comdirect-Kalender nennt ein Unternehmen nur mit comdirects eigener Nummer. Die ISIN steht
  auf der Übersichtsseite des Unternehmens; sie wird je Unternehmen einmal gelesen und in
  `research/events/comdirect-fetches.properties` behalten. Ohne ISIN wird ein Termin nicht
  übernommen, der Kalender nennt die Zahl.
- Eine Dividende wird nur übernommen, wenn ihre Zeile sagt, ob der Tag der Ex-Tag oder der Zahltag ist.
  Aufsichtsratssitzungen, Konferenzen und Treffen mit Investoren bleiben weg; das Protokoll zählt sie.
- Der Filter wird über seine sichtbaren Beschriftungen ausgefüllt (`InformerForm`: „1 Jahr“, „Name/WKN“, „Kapitalmaßnahmen“,
  „Neuemission“, „USA“), nie über Feldnamen. Fehlt eine Beschriftung oder zeigt die Seite dreimal nacheinander Termine
  anderer Firmen, werden bis zum nächsten Start die Länderlisten (Frankreich, Großbritannien, Schweiz, Österreich,
  Luxemburg) gelesen, soweit dort gesuchte Firmen zu Hause sind. Das Protokoll hält das Formular fest.
- Die Seite antwortet mit 403 oder 429: Dann ruht jeder Abruf von comdirects Informer 30 Minuten (`InformerPages`).
  Es gibt keinen zweiten Weg an einer Ablehnung vorbei.
- Eigene Arten haben Hauptversammlung, Split, Kapitalmaßnahme, Börsengang und geschlossene Börse (`EventKind`).
- „(bestätigt)“ wird als bestätigt geführt, „(unbestätigt)“ als geschätzt. Bei Destatis ist ein
  „Schlusstermin“ (spätester Tag) geschätzt.
- Beide Quellen nennen nur den Tag. Eine Uhrzeit wird nicht ergänzt, auch nicht die bei Destatis
  übliche (8:00 Uhr).
- US-Konjunkturtermine und die Listen der Berichte von US-Firmen von comdirect bleiben weg, solange Finviz sie liefert. Eigene
  US-Werte werden einzeln gefragt, und dort zählen auch die Berichte, denn comdirect nennt ein Jahr und Finviz fünf Wochen.
  Sie tragen ISIN und US-Kürzel, damit beide Quellen von demselben Bericht sprechen und Finviz die Uhrzeit ergänzen kann.
- Abschalten: `-Daitrader.events.comdirect=off`, `-Daitrader.events.destatis=off`.
- Nicht gebaut: Eurostat (die veröffentlichte Kalenderadresse `calendar_EN.ics` antwortete am
  2026-12-28 mit 404), Bundesbank-Statistiktermine (nur als Seite, kein Exportformat), EQS News
  (Impressum: nur persönlicher Gebrauch, Speichern in Datenbanken nur mit schriftlicher Zustimmung).
- Offen: Der Abruf wurde mit dem Aufbau der echten Seiten vom 2026-12-28 geprüft, aber nicht aus
  der Anwendung heraus gegen die Server (in der Cloud-Umgebung nicht erreichbar).

Der Tabellenimport bleibt als Rückfallweg.

Der Tabellenimport erkennt die üblichen englischen und deutschen Spaltennamen (z. B. Ticker,
Company, Date, Time, Market Cap, Sector, Industry, Ex-Dividend Date, Payment Date, Dividend,
Country, Event, Previous, Consensus, Actual), die Anhänge `/a` und `/b` sowie BMO und AMC.

## Bedienung

Was das Fenster zeigt, wie es warnt und wie andere Fenster es öffnen, steht in
[Ereigniskalender: welche Termine zählen in dieser Woche?](../../oberflaeche/ereigniskalender.md).

„Tabelle einfügen …“ im Menü „…“ nimmt eine kopierte Tabelle oder eine CSV-Datei. In der Demo sind alle Termine und Zahlen
erfunden (`DemoEventCalendar`); sie fragt keine fremde Quelle.

Daten: `~/.ai-trader/research/events/calendar.json`.

## Abnahme

Synthetische Daten. Befehle:

```
./gradlew :ai-trader-core:test --tests '*EventCalendarTest' --tests '*EventTableImportTest'
AITRADER_FX_TEST=1 xvfb-run -a ./gradlew :ai-trader-desktop:test --tests 'demo.ui.fx.research.events.*'
```

| Test | Nachweis |
|---|---|
| T03 | `EventCalendarTest.t03_*` (Ausstieg am Vorabend außerhalb, Ausstieg am Berichtstag vor US-Schluss außerhalb, unklarer Ausstieg am selben Abend möglicherweise, über Nacht innerhalb); die Warnung vor dem Kauf: `UpcomingEventsTest`, im Orderfenster `DatesAheadTest` |
| T04 | `EventCalendarTest.t04_*` (genau ein Hinweis trotz dreifacher Meldung, ursprüngliche Einschätzung unverändert) |
| T05 | `EventCalendarTest.t05_*` (zwei Ereignisse, keine doppelte Bereinigung), Import `EventTableImportTest.dividendRowsGiveSeparateExAndPaymentEvents` |
| T14 | `EventCalendarTest.t14_*` (Ausfall, leere Lieferung, defekter Speicher) und in der Ansicht; ein Fehler in `EventsFeature.install` lässt laut `ResearchAssembly` alle anderen Pakete laufen |

## Einschränkungen und offene Punkte

- Feiertage und verkürzte Tage sind für New York und Frankfurt hinterlegt (`ExchangeDay`, im Kopf des Tages), andere Märkte
  haben nur ganze Tage.
- „Meine Werte“ zählt jede Position mit ihrer eigenen Kennung und mit ihrem Basiswert (`ProductLinks`, im Hintergrund
  aufgelöst, mehrdeutige Basiswerte mit allen Kandidaten). Der Abgleich läuft über ISIN oder US-Kürzel: Ein Termin, den eine
  Quelle nur mit US-Kürzel liefert, wird einem Wert erst zugeordnet, wenn das Kürzel zu seiner ISIN bekannt ist. Mit echten
  Depotdaten ist die Zuordnung noch nicht geprüft.
- `ExDividendEffect` ist als Rechnung fertig, hängt aber noch nicht an der Trefferliste des Screeners.
- Der Screener liest Termine weiter in seinem eigenen Modell (`EarningsInfo`) ein; `ScreenerEvents` überträgt sie beim Übernehmen eines Laufs in das gemeinsame Ereignismodell.
- Ein Symbol allein kann mehrdeutig sein; der Kalender gleicht über die ISIN ab, sobald eine Quelle sie mitliefert.
