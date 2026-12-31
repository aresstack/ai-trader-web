# Tagesberichte: die Berater melden sich von selbst

Stand: 2026-12-30. Vier kurze Berichte über Märkte, die eigenen Werte, die Weltlage und die Termine, zum Lesen (eine
Minute) und zum Anhören (zwei Minuten). Jede Zahl darin setzt das Programm ein, ein Sprachmodell darf nur formulieren.

## Bedienung

Fenster „Investmentanalyse“, Reiter „Tagesberichte“. Wer es öffnet, liest den Bericht, der zur Uhrzeit passt. Gibt es ihn noch
nicht, entsteht er in diesem Moment aus den Daten; das kostet nichts.

| Bericht | Gedacht für | Übliche Zeit | Inhalt |
|---|---|---|---|
| Morgenbericht | Handelstage | 7:30 | New York über Nacht, Asien, Vorbörse, eigene Werte, Termine des Tages |
| Vor New York | Handelstage in New York | 15:00 | der Tag bisher, Vorbörse der US-Werte, Zahlen des Tages |
| Abendbericht | Handelstage | 22:15 | Bilanz des Tages, Depot, was aus dem Morgen wurde, was morgen kommt |
| Wochenbericht | Samstag | 10:00 | Rückblick, Ausblick, was aus den Handelsideen wurde |

Sind an einem Feiertag beide Börsen geschlossen, kommt von selbst kein Bericht. Wer trotzdem hineinsieht, bekommt den
Morgenbericht, und der gilt den ganzen Tag: Er sagt, was geschlossen ist, und blickt auf den nächsten Handelstag voraus. Ruht nur
New York, gilt er bis zum Abend (`DailySchedule.fitting`).

| Element | Wirkung |
|---|---|
| Großer runder Knopf, Leertaste | Vorlesen mit den Stimmen der Berater, Pause, weiter im selben Satz |
| Pfeile daneben | einen Satz zurück, weiter zum nächsten Abschnitt |
| Fenstersymbol | beim Vorlesen geht ein Fenster mit: Chart, Schein, Termin oder Weltlage zu dem, wovon gerade die Rede ist |
| Doppelklick auf einen Satz | dort weiterlesen; Rechtsklick: ab hier vorlesen, Berater fragen, kopieren |
| Klick auf einen Namen, auf eine Zeile rechts | das passende Fenster dazu |
| Pfeil im Kreis | neu schreiben: aus Daten, kostenlos, oder von den Beratern, mit dem höchsten Preis |
| Liste links | alle Berichte nach Tagen, darüber die Suche: „Zölle letzte Woche“, „29.12.“, „Abendbericht vom Freitag“ |
| Zahnrad über der Liste | die Einstellungen der Berichte |

Auf der Seite [„Heute“](../architecture/startseite-heute.md) genügt ein Klick auf „Vorlesen“. Gibt es den Bericht noch nicht,
schreibt ihn dieser Klick aus Daten und liest ihn gleich vor; die Karte selbst schreibt nie etwas. Darunter steht, worauf der
Bericht zu achten rät, und jede Zeile führt zu ihrem Satz. Was der Morgen genannt hat, bleibt dort, bis es eingetreten sein muss
(`WatchPoint.until`): ein Termin bis zu seiner Uhrzeit, die Aussicht auf einen Markt bis zu seiner Eröffnung, eine Kursmarke bis
zum Handelsschluss in New York.

Neben jedem Abschnitt steht, worauf er sich stützt: Name, Kurs und Veränderung, mit Quelle und Uhrzeit im Tooltip. Fehlt eine
Quelle, sagt ein Warnzeichen im Kopf, welche. Ein Bericht wird nie geändert; „neu schreiben“ legt eine weitere Fassung ab.
Das geschieht von selbst, wenn ein Bericht aus Daten vor seiner Uhrzeit entstand, etwa der Abendbericht um 18 Uhr: Wer danach
hineinsieht, bekommt eine neue Fassung mit dem Handelsschluss. Einer von den Beratern hat etwas gekostet und bleibt.

## Zahlen aus Daten, Worte vom Modell

1. `DeskDailySources` liest alles nebeneinander und mit einer gemeinsamen Geduld aus dem Programm (`DailyInputs`).
2. Jeder Abschnitt macht daraus Aussagen (`DailyFact`): ein fertiger Satz mit Quelle, Zeitpunkt, Namen und dem Ort, an dem man
   mehr dazu sieht. `DailyDraft` ist mit diesen Sätzen schon ein vollständiger Bericht.
3. Sollen die Berater schreiben, bekommt das Modell nur diese Aussagen, mit einer einzigen Frage für alle Abschnitte
   (`DailyPrompt`). Was der Nutzer besitzt und wie viel es wert ist, bekommt es nie in Euro zu sehen (`DailyFact.secret`);
   diese Sätze setzt das Programm danach ein.
4. `SentenceCheck` prüft jeden Satz einzeln. Er bleibt nur, wenn
   - jede Zahl, jeder Tag, jede Uhrzeit und jedes Zitat in einer Aussage über genau den Wert steht, von dem der Satz spricht. Was
     der „Call auf Demo Industrie“ verlor, ist nicht der Verlust der Aktie (`SentenceSubjects`).
   - Richtung, Tag und Stand stimmen: gestiegen oder gefallen, heute oder gestern, erwartet oder schon gemeldet
     (`SentenceClaims`). Sagt keine Aussage, ob eine Rendite auf ihren Stand gestiegen oder gefallen ist, darf auch der Satz es
     nicht behaupten.
   - keine Firma, kein Land und kein Termin auftaucht, der nicht genannt war, und nichts behauptet wird, was sich nicht prüfen
     lässt („Rekordhoch“).

   Was durchfällt, fällt weg und wird nie berichtigt. Wie viele Sätze das waren, steht im Tooltip des Verfassers, die Gründe hebt
   der Bericht auf (`DailyAuthor.dropped`).
5. Bleibt von einem Abschnitt weniger als die Hälfte, steht dort der Text aus den Daten.

Eine Prüfung, die Richtiges verwirft, macht einen bezahlten Bericht wertlos. Deshalb stehen in `model-sentences.txt` gut 300 Sätze,
so formuliert, wie Sprachmodelle schreiben, jeder als richtig oder falsch gekennzeichnet; `ModelSentencesTest` hält beides fest.
Wer eine Regel ändert oder einen falschen Satz in einem Bericht findet, trägt ihn zuerst dort ein. Auch was das Programm selbst
schreibt, muss die Prüfung in jedem Test bestehen (`DailyFixtures.draft`).

## Zwei Minuten

Ein Bericht hat höchstens etwa 275 Wörter (`DailyDraft`). Jede Zeile trägt einen Rang; wird es zu lang, geht zuerst, was am
wenigsten fehlt. Die Märkte und die Folgen der Weltlage bleiben immer, ebenso jeder Schein im Depot. Alles Weggelassene steht
weiter als Beleg neben dem Abschnitt.

## Kosten

- Ein Bericht aus Daten ist kostenlos und immer möglich.
- Von selbst kommt nichts, bis der Nutzer es unter Einstellungen → „Tagesberichte“ einschaltet: „Aus Daten, kostenlos“ oder „Von
  den Beratern geschrieben“. Jeder Bericht hat dort Haken und Uhrzeit, und der höchste Preis je Bericht steht dabei.
- Gefragt wird über [`BackgroundModel`](../architecture/ki-im-hintergrund.md), also mit der gemeinsamen Tagesgrenze (Vorgabe 10
  US-Cent) und dem sparsamen Modell. Ist die Grenze erreicht, entsteht der Bericht aus Daten und sagt, warum.
- Ein Klick auf „Von den Beratern“ zählt mit, die Grenze hält ihn nicht auf. Wählbar ist er erst, wenn der höchste Preis im Menü
  steht (`PaidItem`).
- Verpasst das Programm eine Uhrzeit, weil es nicht lief, holt es den Bericht nach, solange er noch etwas Neues sagt
  (`DailySchedule`): den Morgenbericht bis 12 Uhr, den vor New York 90 Minuten lang, den Abendbericht bis Mitternacht.

Ist ein Bericht von selbst entstanden, meldet er sich über `Notifications`, mit „Vorlesen“ auf der Karte.

## Rückblick

Unter „Worauf ich achten würde“ nennt ein Bericht Punkte, an denen man später sehen kann, ob sie eingetreten sind (`WatchPoint`):
eine Konjunkturzahl mit ihrer Erwartung, Quartalszahlen, die Richtung eines Marktes, eine Kursmarke, die halten soll, ein
gefallener Wert, der sich erholt. Punkte und Marken folgen aus Regeln, nie aus einer Vermutung des Modells. Der Abendbericht
schlägt die Punkte vom Morgen nach und sagt, was eingetreten ist und was nicht; der Wochenbericht zählt sie zusammen. Es gilt,
was zuerst gesagt wurde: Eine neue Fassung vom Mittag kann den Morgen nicht mehr verbessern (`WatchBook`). Zu Quartalszahlen
nennt er die Bewegung der Aktie nur von dem Handelstag, der auf sie antwortet, also vom nächsten, wenn sie nach Börsenschluss
kamen (`ReviewPart.answer`).

Für einen Gipfel oder eine Wahl nennt nie jemand eine Zahl, und Destatis und comdirect nennen zu deutschen Zahlen nur den Tag.
Solche Termine sagt der Bericht mit dem an, worum es geht (`politics-dates.tsv`), zählt sie aber nicht mit. Gibt es abends
Meldungen dazu, steht ihr Thema unter „Weltlage und Politik“: was im Kalender stand, wohin die Meldungen deuten und die
Überschrift, die es am besten sagt (`DailyInputs.Occasion`).

Was zwischen zwei Handelstagen geschieht, bewegt erst die nächste Eröffnung und steht deshalb im Bericht davor: Eine Wahl am
Sonntag nennen der Abendbericht vom Freitag und der Wochenbericht (`DatePart.span`). Eine Wahl, die für Kurse kaum zählt, nennt
keiner.

Auf die Richtung eines Index weist ein Bericht nur hin, wenn die Vorgaben deutlich sind und der Index vor der Eröffnung nicht
selbst schon in die andere Richtung steht (`WatchPart`).

## Optionsscheine

Zu jedem Schein im Depot nennt der Bericht den Basiswert und was ihn bewegt hat, die Bewegung des Scheins, die Zeit bis zum Ende
oder den Abstand zum Knock-out und ob ein Wechsel ansteht (`ProductLinks`, `ProductSituations`, siehe
[Schein und Basiswert](../architecture/schein-und-basiswert.md)). Ausführlich, mit Gewinnschwelle und Wertverlust je Tag, stehen
höchstens zwei darin, zuerst die, bei denen etwas zu entscheiden ist: kurze Restlaufzeit, naher Knock-out oder der Rat der
Handelsideen, zu verkaufen.
Das gilt auch, wenn die Berater schreiben: Lässt das Modell einen Schein weg, setzt das Programm den Satz dazu ein.

## Aufbau

- `domain.briefing.daily`: Bericht, Abschnitt, Satz, Aussage, Punkt und Ausgang.
- `application.daily`: je Abschnitt eine Klasse (`MarketPart`, `ValuePart`, `WorldPart`, `ReviewPart`, `DatePart`, `WatchPart`),
  das Lesen der Daten (`…Reader`), Prüfung, Zeitplan, Suche und Werkzeuge. `DailyReports` ist der Dienst nach außen.
- `ai-trader-adapter-warehouse`: `H2DailyReports`, eine H2-Datei unter `research/daily`.
- `demo.ui.fx.research.daily`: `Newsroom` (schreibt, meldet, kennt den Zeitplan; `research().find(Newsroom.class)`), `DailyArea`
  mit `ArchiveList` und `ReportPage`, `ReportReader` zum Vorlesen, `ReportPlaces` für das Fenster, das mitgeht.
- `demo.ui.fx.settings.ReportsPage`: die Einstellungen.

**Eine Aussage ergänzen:** den Wert in `DailyInputs` aufnehmen, ihn in einem `…Reader` lesen und in der Klasse des Abschnitts mit
`PartDraft` zu einem Satz machen. Zahlen und Tage schreibt nur `DailyText`; dann erkennt die Prüfung sie in jeder Schreibweise
wieder. Was fehlt, bleibt leer, nichts wird geraten.

**Einen Bericht zeigen:** `newsroom.show(DailyKind.EVENING)` oder, mit Vorlesen, `newsroom.show(id, true)`. Wer das Fenster selbst
nach vorn holt, sagt mit `newsroom.expect(new ReportWish(id, vorlesen, aussage))`, was es zeigen soll. Es antwortet nur das
Fenster, das man gerade sieht.

## Werkzeuge der Berater

`report_read` liest einen Bericht oder alle Sätze mit einem Wort, auch über einen Zeitraum; so beantworten die Berater „Was hast
du letzte Woche dazu gesagt?“. `report_create` schreibt einen neuen Bericht aus Daten, mit `worded` von den Beratern (nur auf
ausdrücklichen Wunsch und innerhalb der Tagesgrenze). Vorlesen, Blättern und Suchen gehen über die Knöpfe des Fensters.

## Demo-Modus

Mit `--demo` rechnen die Berichte mit dem erfundenen Markt. Beim ersten Start entstehen die Berichte der Tage davor, jeder mit den
Daten seines Tages, damit Suche und Rückblick etwas zu zeigen haben. Ein Sprachmodell gibt es dort nicht.

## Grenzen

- Vorbörsliche Kurse der US-Werte sind Kurse deutscher Handelsplätze und stehen so auch im Satz. Für den Nasdaq 100 und den
  S&P 500 ist es die Indikation einer Bank.
- Warum ein Wert gefallen ist, sagt der Bericht nur, wenn Nachricht, Zahlen, Dividendenabschlag oder eine Bewertung dazu
  vorliegen. Sonst schweigt er.
- Weltlage und Folgen für Branchen kommen aus dem Dienst hinter dem Fenster „Weltlage“ und sind so gut wie dieser.
- Mit dem echten Zugang ist noch nichts geprüft, auch nicht Antwortzeiten und Umfang der echten Kurse am frühen Morgen.
