# Kursalarme

Das Programm beobachtet für den Benutzer Kurse und Ereignisse und sagt Bescheid. Es gibt genau einen Ort
dafür: `AlertDesk` (Kern, `application.alerts`). Wer einen Alarm setzen, zeigen oder ändern will, fragt ihn;
niemand baut eine eigene Überwachung.

## Einen Alarm setzen

```java
AlertDesk alarme = context.research().find(AlertDesk.class).orElse(null);   // leer: Eintrag ausgrauen

alarme.add(AlertRequest.below(wert, handelsplatz, new BigDecimal("48.20")).note("Dann nachkaufen."));
alarme.addAll(List.of(                                                       // ein Schritt, eine Meldung
        AlertRequest.below(wert, null, stopp).by("Handelsideen"),
        AlertRequest.above(wert, null, ziel).by("Handelsideen").atClose()));
alarme.add(AlertRequest.at(zeitpunkt).title("Demo US legt Zahlen vor").key("event:4711").until(termin));
```

- `handelsplatz` darf `null` sein. Dann gilt der, den das Programm für den Wert öffnen würde.
- `note` steht in der Meldung, `by` sagt, wer den Alarm wollte. Leer heißt: der Benutzer selbst.
- `key` ist ein eigener Name, unter dem man den Alarm wiederfindet (`find`, `remove`). Ein zweiter Alarm mit
  demselben Schlüssel ersetzt den ersten.
- `propose` statt `add`: ein Vorschlag, der erst nach dem Klick des Benutzers zählt. Berater nehmen diesen Weg.
- Kein Aufruf blockiert, alle dürfen aus dem Oberflächen-Thread kommen.

`alerts(wert)` liefert die offenen Alarme eines Werts, `views()` alle mit Stand, Kurs und Abstand, der nächste
zuerst. `onChange` meldet jede Änderung, `onHit` jeden ausgelösten Alarm, `onAdded` jeden neuen.

## Arten

Jede Art ist eine kleine Klasse in `domain.alerts.conditions`, die `AlertCondition` erfüllt, und ihr `Kind`,
das sagt, wie sie heißt und welche Angaben sie braucht. Eingabe, Fenster, Speicher und Werkzeuge der Berater
lesen nur das `Kind`. Eine neue Art braucht deshalb nur eine Zeile: `desk.kinds().register(new …Kind())`.

Eine Bedingung hält nur ihre Einstellungen. Was sie sich zwischen zwei Blicken merken muss (auf welcher Seite
der Kurs war, das Hoch seit dem Setzen), gibt sie als `AlertMemory` zurück. So übersteht es den Neustart.

| Art | wartet auf |
| --- | --- |
| `price` | Kurs über, unter, erreicht; sofort oder zum Tagesschluss |
| `change` | Prozent heute oder seit dem Setzen |
| `trailing` | Rückgang vom Hoch, das mitläuft |
| `entry` | Abstand zum Einstandskurs |
| `extreme` | neues 52-Wochen-Hoch oder -Tief |
| `volume` | ein Vielfaches des üblichen Handels |
| `pattern` | ein Muster im Tageschart: irgendein Kaufmuster, irgendein Verkaufsmuster oder ein bestimmtes |
| `knock_out` | Abstand des Basiswerts zur Schwelle eines Knock-out-Produkts |
| `order_near`, `order_done` | Kurs nahe an einer offenen Order, Order ausgeführt |
| `news`, `insider`, `analysts`, `screener` | etwas, das einmal geschieht, siehe `AlertSource` |
| `date`, `time` | ein Termin rückt näher, eine Uhrzeit ist da |

Was die Arten vom übrigen Programm wissen müssen, holen sie über `application.alerts.sources`: Schwelle und
Basiswert eines Knock-outs (`ProductBarriers`), Termine (`ComingDates`), offene und ausgeführte Orders
(`OwnOrders`), Nachrichten (`Headlines`), Insidergeschäfte (`InsiderReports`) und Bewertungen
(`AnalystRatings`). `AlertSupplies` verbindet sie mit den laufenden Diensten. Bei einem Schein zählen Nachrichten,
Termine und Zahlen des Basiswerts, denn die bewegen ihn.

`pattern` wohnt als einzige Art nicht im Kern, sondern bei der Mustererkennung (`analysis.evidence.PatternCondition`).
Sie sieht jeden fertigen Tag genau einmal an, mit denselben Regeln wie der Chart. Eine Kerzenform zählt mit ihrem
letzten Tag, eine Formation erst, wenn ein Schlusskurs sie bestätigt. Einzelne Kerzen, die alle paar Tage vorkommen
(Doji, lange Schatten), meldet sie nur, wenn man genau sie wählt. In der Meldung steht darunter, wie oft das Muster
bisher recht hatte, sobald es genug Fälle gibt.

Fehlt einer Bedingung etwas, sagt sie es mit `missing()` („Einstandskurs fehlt“, „noch kein Termin bekannt“);
im Fenster steht der Alarm dann auf „wartet“.

Beim ersten Start gibt es genau einen Alarm: „eine Order wird ausgeführt“. Er steht in der Liste und lässt sich
dort ausschalten wie jeder andere.

Jeder Knock-out-Schein im Depot oder Übungskonto bekommt von selbst einen Alarm (`by` = „Depot“, Schlüssel
`knockout:<Schein>`), so weit vor der Schwelle, wie es unter „Meldungen“ eingestellt ist. Wer ihn löscht, bekommt ihn nicht
wieder ([mehr](schein-und-basiswert.md#hinweise-zu-eigenen-scheinen)).

**Treffer einer gespeicherten Suche:** Wer Suchen ausführt, stellt `AlertSearches` bereit (Auswahl und Öffnen)
und reicht neue Treffer mit `desk.happened(…)` herein, `source` = `Happening.SCREENER`, die Suche im Detail
`profile`.

## Eingabe, Linie, Spalte

Überall, wo ein Wert steht, setzt ein Rechtsklick den Alarm: `AlertActions` hängt „Alarm …“ in das gemeinsame Menü
der Werte (`InstrumentActions`). Zeigt der Mauszeiger im Chart auf einen Kurs, steht darüber „Alarm bei 48,20 €“
und setzt ihn sofort. Wer aus einem eigenen Fenster heraus fragen will:

```java
context.research().find(AlertActions.class).ifPresent(alarme ->
        alarme.open(knopf, x, y, wert, handelsplatz, kurs));        // wert, handelsplatz, kurs dürfen null sein
```

- `AlertInput` ist die kleine Eingabe an Ort und Stelle. Was sie fragt, liest sie aus `AlertKind.fields()`; eine neue
  Art braucht keine eigene Oberfläche. Eine Art, die für den Wert nicht geht, steht grau in der Liste, mit dem Grund
  aus `unavailable()` in Klammern dahinter.
- `AlertPreset` nennt Kurse, auf die sich ein Alarm lohnt: Einstand, letztes Hoch und Tief, runde Marken, fünf Prozent.
  Der beste steht schon im Feld. `AlertPreview` sagt vor dem Setzen, wann der Alarm käme und wie weit es noch ist.
- `AlertLines` zeichnet jeden Alarm, der an einem Kurs hängt, in alle Charts des Werts (`PriceLines`), auch den, der
  gerade eingegeben wird. Ziehen ändert ihn, ein Rechtsklick auf die Linie ändert oder löscht ihn. Ausgelöste bleiben
  zwölf Stunden stehen. Die Schwelle eines Knock-outs liegt im Chart des Basiswerts.
- `AlertColumn` füllt die Spalte „Alarm“ der Watchlist mit dem nächsten Alarm; ein Klick in die Zelle öffnet die Eingabe.

## Das Fenster „Kursalarme“

`AlertsPanel` zeigt jeden Alarm als eine Zeile: Ausgelöste oben mit Uhrzeit und Kurs, dann Vorschläge, dann die
beobachteten, der nächste zuerst. Sortiert wird nach `AlertView.NEAREST_FIRST`, solange niemand auf einen Spaltentitel
klickt. Die Zeilen folgen den Kursen jede Sekunde an Ort und Stelle; umgeordnet wird nur beim Wechsel des Zustands sofort,
sonst höchstens alle fünf Sekunden, damit unter der Maus nichts wegspringt.

- **Das Symbol** links sagt den Zustand und schaltet ihn um: ausgelöst → gesehen, beobachtet → aus, erledigt oder aus → an.
  Ein Vorschlag wird mit ✓ und ✕ in seiner Zeile beantwortet. Diese Knöpfe darf kein Berater drücken.
- **Schmal** steht der Alarm unter dem Namen, sobald für die Spalte „Alarm“ kein Platz mehr ist. Breit hat er eine eigene
  Spalte, dazu kommen Kurs und die kleine Kurslinie (`AlertCourse`) der letzten 60 Tage mit der Marke darin.
- **Die Auswahl** über der Liste zeigt alle, nur überwachte, nur ausgelöste oder nur die des Werts im Fokus; ein Schein
  zählt dabei für seinen Basiswert. Sie bleibt über den Neustart (`alerts/window.json`).
- **Eine angeklickte Zeile** nimmt den Wert in den Fokus, ein Doppelklick oder „Zeigen“ führt dorthin, wo der Alarm
  hingehört. Entf löscht, die Leertaste schaltet um. Gelöschtes holt „Rückgängig“ auf der Karte zurück.
- **Die Wörter** für den Stand („noch 1,2 %“, „11:32 zu 98,40 €“) kommen aus `AlertWords`. Liste und Berater sagen so dasselbe.

Im Demo-Modus legt `DemoAlerts` beim ersten Start von jeder Sorte einen Alarm an, nahe am Kurs des Augenblicks (Kennung
`demo-…`). „Jetzt auslösen (Demo)“ im Menü einer Zeile schickt den erfundenen Kurs für 25 Sekunden über die Marke
(`DemoMarket.quote`, danach `release`) oder erfindet eine passende Nachricht. So lässt sich der ganze Weg bis zu Karte,
Ton und Ansage ansehen. Geprüft wird das Fenster mit `AlertsWindowTest`.

## Regeln der Überwachung

- **Nur der Wechsel zählt.** Ein Alarm löst aus, wenn der Kurs die Marke von der anderen Seite erreicht oder
  überspringt. Steht er beim Setzen schon jenseits, muss er erst zurück.
- **Jedes Mal** heißt: nach dem Auslösen muss der Kurs die Marke um 0,2 % verlassen, ehe sie wieder zählt.
- **Ein Abo je Handelsplatz**, egal wie viele Alarme darauf liegen (`AlertFeed`).
- **Nichts geht verloren.** Jeder Alarm weiß, bis wann er beobachtet wurde. Fehlen mehr als zwei Minuten
  (Programm aus, Rechner im Ruhezustand, Verbindung weg), geht `AlertReplay` die Zeit mit Kerzen durch und
  meldet, was dabei ausgelöst hätte, mit `missed()` und dem Zeitpunkt von damals. Innerhalb einer Kerze gilt
  die Reihenfolge Anfang, Ausschlag gegen die Richtung, Ausschlag in die Richtung, Ende. Gibt es keine Kerzen,
  zählt der nächste Kurs, ebenfalls als verpasst.
- **Nie still tot.** `AlertView.waiting()` sagt, warum gerade nicht beobachtet werden kann: Verbindung
  getrennt, Handelsplatz geschlossen, kein Kurs. Steht ein offener Handelsplatz zwei Minuten still, fragt der
  Dienst die letzten Umsätze, weil der Anbieter manchmal mit alten Kursen antwortet.
- **Der Tag gehört dem Kurs, nicht der Uhr.** Morgens vor Handelsbeginn nennen Handelsplätze noch den Kurs von
  gestern; der löst keinen Alarm „heute −5 %“ aus.
- Gespeichert wird unter `alerts/`. Eine Art, die das Programm nicht kennt, bleibt unverändert erhalten.

Geprüft wird das ohne Oberfläche mit gestellter Uhr und gestellten Kursen: `AlertDeskTest`, `AlertReplayTest`,
`AlertConditionsTest`.

## Meldungen

Was das Programm von sich aus zu sagen hat, geht über einen Weg, egal ob Alarm, ausgeführte Order, fertiger
Bericht oder Störung:

```java
context.research().find(Notifications.class).ifPresent(meldungen -> meldungen.tell(
        new Notice("bericht:" + tag, Notice.Kind.REPORT, "Morgenbericht ist fertig", "Drei Werte brauchen Aufmerksamkeit.",
                wert, clock.instant(), () -> Stagehand.get().open(PanelKind.TODAY, null))
                .offering(Notice.Action.of("Vorlesen", this::vorlesen))));
```

- Dieselbe `id` ersetzt die frühere Karte. `settle(id)` räumt sie weg, wenn die Sache anderswo erledigt wurde.
- `open` ist der Ort, zu dem ein Klick auf die Karte führt. Er darf Zeit brauchen, der Aufruf kommt nicht aus
  dem Oberflächen-Thread.
- `saying` nennt die Sätze, die ein Berater ansagt, `moving` die Richtung des Kurses für den Ton, `offering`
  kleine Knöpfe auf der Karte.

Gezeigt werden sie in `demo.ui.fx.notify`: `NoticeCenter` stapelt die Karten unten rechts und führt den
Verlauf hinter der Glocke in der Titelleiste. Alarme und Störungen bleiben stehen, bis sie jemand wegklickt,
der Rest geht nach einigen Sekunden von selbst und zählt weiter als ungelesen.

Ton, Ansage, Meldung des Betriebssystems, Wiederholen bis zur Bestätigung und Ruhezeiten stehen in
`NoticeSettings` und auf der Seite „Meldungen“ in den Einstellungen. Ist der Ton des Programms aus
(`SoundSwitch`), bleibt es still. Windows zeigt eine Meldung nur, wenn das Programm nicht im Vordergrund ist
(`WindowsNotices`); geht das nicht, steht der Grund neben der Einstellung und die Karte bleibt.

`AlertNotices` macht aus Alarmen Meldungen: ausgelöst, verpasst („während du weg warst“, alle auf einer Karte),
gesetzt (mit „Rückgängig“), vorgeschlagen (mit „Setzen“ und „Ablehnen“). Karte und Alarm werden gemeinsam
bestätigt. `AlertPlaces` weiß, wohin ein Alarm führt: zum Chart, zu den Nachrichten, zum Ereigniskalender.
Warum ein Kurs sich bewegt, sagt `AlertReason` nur, wenn es im Ereigniskalender steht.

Im ganzen Programm prüft das `AlertsInTheProgramTest`, die Karten einzeln `NoticeCenterTest` und
`AlertNoticesTest`.
