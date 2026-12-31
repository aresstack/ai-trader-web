# Ein neues Fenster einhängen

Neue Fenster kommen ins Programm, ohne dass jemand die gemeinsamen Dateien der Oberfläche ändern muss. Dafür
gibt es vorbereitete Steckplätze und gemeinsame Anschlüsse.

## Steckplätze

| Fenster | `PanelKind` | Einstieg | Stylesheet |
|---|---|---|---|
| Heute | `TODAY` | `research.today.TodayFeature` | `research-today.css` |
| Kursalarme | `ALERTS` | `research.alerts.AlertsFeature` | `research-alerts.css` |
| Rücksetzer | `PULLBACKS` | `research.pullback.PullbackFeature` | `research-pullback.css` |
| Handelsideen | `IDEAS` | `research.ideas.IdeasFeature` | `research-ideas.css` |
| Handelstagebuch | `JOURNAL` | `research.journal.JournalFeature` | `research-journal.css` |
| Trading-Schule | `SCHOOL` | `research.school.SchoolFeature` | `research-school.css` |
| Forschungslabor | `LAB` | `research.lab.LabFeature` | `research-lab.css` |
| Aktienüberblick als Seite | `STOCK_BRIEFING` | `research.briefing.BriefingFeature` | `research-briefing.css` |
| [Datenquellen](datenquellen.md) | `DATA_SOURCES` | `research.sources.DataSourcesFeature` | `research-sources.css` |
| [Volatilität](volatilitaet.md) | `VOLATILITY` | `research.volatility.VolatilityFeature` | `research-volatility.css` |
| [Trefferquoten](../domain/trefferquoten.md#das-fenster-trefferquoten) | `HIT_RATES` | `research.evidence.EvidenceFeature` | `research-evidence.css` |
| Schein und Basiswert (nur Dienst und kleine Ansicht) | – | `research.product.ProductFeature` | `research-product.css` |
| Tagesberichte (erster Reiter von „Investmentanalyse“) | `INSIGHT` | `research.daily.DailyFeature` | `research-daily.css` |

Symbol, Platz, Größe, Menügruppe, der Satz neben dem Menüeintrag und weitere Suchwörter (`PanelAbout` im Kern) und die
Schnellfrage an die Berater sind schon da. Passt die Größe nicht zum
fertigen Inhalt, ändert man die eine Zeile in `PanelSize` (Kern, `application/workspace`), siehe
[Wo Fenster stehen](../oberflaeche/fensterplaetze.md). In `install(ResearchSetup setup)`
meldet das Feature sein Fenster an:

```java
setup.views().panel(PanelKind.TODAY, (state, context, workspace) -> new TodayPanel(context, workspace));
```

Erst damit erscheint es im Menü, in den Tastenkombinationen und bei den Beratern (`ResearchPanels.offered`). Vorher
gibt es keinen Weg zu einem leeren Fenster. Wirft `install`, bleibt nur dieses Feature aus.

`install` läuft vor dem ersten Bild auf dem JavaFX-Thread. Lange Arbeit (viele Dateien lesen, eine Datenbank öffnen, etwas
aus dem Netz holen) gehört auf `setup.environment().worker()`; was jeder Start braucht, beginnt schon `EarlyStart`.

Zeigt das Fenster ein einzelnes Wertpapier, steht seine Art in `PanelKind.instrumentBound()`. Mehr braucht es nicht: Kette, Kürzel mit
Suche, Drop-Ziel und das Merken über Neustarts erbt es dann vom gemeinsamen Rahmen (`InstrumentPanelFrame`), und sein Inhalt reagiert nur auf
`selectionChanged(…)`. Kein Fenster baut dafür eine eigene Auswahl ein. Die Kette ist als Symbol für diese
[Verknüpfung](workspace-and-commands.md#verknüpfung-der-fenster) reserviert; ein Link auf eine Webseite bekommt ein anderes.

Hat das Fenster eine Liste, aus der ein Wertpapier in andere Fenster geht, steht seine Art in `PanelKind.lists()`, und die Liste
bekommt [`ListPick`](../oberflaeche/bausteine.md#listen-die-andere-fenster-steuern-listpick): Ein Klick markiert nur, ein Doppelklick oder
Enter gibt den Wert weiter, ein gepunkteter Rahmen zeigt ihn. Die Kette im Titel erbt es ebenfalls.

Lässt sich diese Liste nach Land, Region, Index oder Branche eingrenzen, steht in `PanelKind.narrowedBy()`, wonach. Es meldet jede Wahl
des Nutzers mit `workspace.showPlace(…)` und `workspace.showBranch(…)` und übernimmt in `scopeChanged(scope)`, was in den verknüpften
Fenstern gewählt wurde. Das Kästchen „Japan ×“ in der Titelleiste macht der gemeinsame Rahmen. Fehlen für die Wahl gerade die Daten,
nennt `outOfScope()` den Grund, und das Kästchen wird grau.

Erzählt das Fenster über das Unternehmen und nicht über den Kurs, steht seine Art auch in `PanelKind.aboutUnderlying()`. Bei einem
Optionsschein bekommt es dann in `selectionChanged(…)` gleich die Aktie dahinter, siehe
[Schein und Basiswert](schein-und-basiswert.md#welche-fenster-die-aktie-hinter-dem-schein-zeigen).

Daten liegen unter `setup.folder("<name>")` und werden mit `VersionedJsonFile` geschrieben. Sie sind damit von selbst Teil
der [täglichen Sicherung](sicherung.md); was das Programm jederzeit wieder laden kann, kommt in den Unterordner `cache` und
bleibt draußen. Eine Datenbank, die offen bleibt, meldet sich bei `LiveFiles` an. Die Uhrzeit kommt aus
`setup.environment().clock()`, damit auch der Demo-Modus mit fester Zeit stimmt. Dienste stellt ein Feature mit
`setup.services().provide(X.class, …)` bereit; fremde holt es im Moment des Gebrauchs mit `find(X.class)` und kommt
mit einer leeren Antwort zurecht.

Seine Werkzeuge für die Berater meldet ein Feature ebenfalls selbst an, `AiTraderApplication` kennt sie nicht:

```java
setup.tools().register(DeskTool.of("today_read", "What the page Heute shows right now …", arguments -> …));
```

Jeder Name darf nur einmal vorkommen; ein doppelter schaltet das Feature ab, das ihn als zweites anmeldet.

## Gemeinsame Anschlüsse

Alle sind Dienste in `context.research()`, außer `Terms`, das direkt aufgerufen wird.

- **`demo.ui.fx.panel.InstrumentActions`**: die gemeinsamen Einträge im Rechtsklick-Menü eines Wertpapiers. Ein
  Feature meldet seine Einträge einmal an, ein Fenster hängt sie mit einer Zeile an sein eigenes Menü:

  ```java
  // Feature
  actions.register("alarm", 200, target -> List.of(alarmItem(target)));
  // Fenster
  InstrumentActions.attach(context.research(), menu, () -> selected().map(row ->
          new InstrumentActions.Target(row.instrument(), row.listing(), null, PanelKind.SCREENER, table)));
  ```

  Das Menü liest sich überall gleich: zuerst, wofür das Fenster da ist, dann vom Schein zur Aktie (unter 100), Handeln
  (ab 100), Ansehen (ab 300) und Fragen (ab 500), jeweils mit einem Trennstrich davor. Die Striche setzt `items(…)`
  selbst. Hat das Fenster am Ende noch Einträge für seine Liste (verschieben, entfernen, drucken), sagt
  `InstrumentActions.place()` im eigenen Menü, wo die gemeinsamen hingehören, sonst stehen sie ganz unten:

  ```java
  new ContextMenu(chart, InstrumentActions.place(), moveUp, moveDown, new SeparatorMenuItem(), remove);
  ```

  Was es gemeinsam gibt (Order, Optionsscheine, Alarm, Handelsplan, Watchlist), steht nicht noch einmal im eigenen Menü.
  Der Chart, die Suche, das Depot, die Orders und die Listen zeigen die Einträge schon; `CommonMenuTest` prüft, dass keiner
  doppelt ist. Im Chart gehört der Kurs unter dem Mauszeiger in `Target.price`: Er geht als Limit in die Order und als
  Kurs in den Alarm. Steht das Fenster für ein Wertpapier, gehört ein Knoten daraus in `Target.owner`: Daran
  erkennt „Zur Aktie …“ ([Schein und Basiswert](schein-und-basiswert.md)), welches Fenster wechselt.
- **`application.search.ProgramSearch`**: was die Suche in der Titelleiste neben den Wertpapieren findet. Fenster stehen
  von selbst darin, mit dem Satz und den Wörtern aus `PanelAbout`. Wer mehr hat, das jemand suchen könnte (Begriffe,
  gespeicherte Suchen, eigene Listen), meldet es einmal an; finden, ordnen und zeigen übernimmt die Suche
  ([Instrumentensuche](../domain/instrumentensuche.md#was-das-programm-selbst-bietet)):

  ```java
  setup.services().find(ProgramSearch.class).ifPresent(search -> search.register("searches", 450, () -> saved.stream()
          .map(one -> new ProgramEntry("Suche", one.name(), one.summary(), List.of(), () -> open(one))).toList()));
  ```

  Gefragt wird bei jedem getippten Text im Oberflächenfaden: antworten, ohne zu warten, und weglassen, was gerade nicht
  geht.
- **`demo.ui.fx.workspace.ActiveDesk`**: die Fenster, die der Nutzer gerade vor sich hat, für ein Feature, das ein Fenster
  öffnet oder ihm ein anderes Wertpapier gibt. Jedes Mal neu fragen, denn der Nutzer wechselt die Ansicht.
- **`application.notify.Notifications`**: eine Meldung an den Nutzer (`tell(new Notice(…))`), egal in welchem Fenster
  er gerade arbeitet. Wie sie erscheint, entscheidet, wer zuhört.
- **`demo.ui.fx.research.daily.Newsroom`**: die [Tagesberichte](../research/tagesberichte.md). `reports().newest()` ist der
  letzte, `reports().onReport(…)` sagt Bescheid, wenn einer entstanden ist, `show(…)` bringt ihn auf den Bildschirm.
- **`application.chart.PriceLines`**: waagerechte Preislinien im Chart. Wer Linien hat (Alarm, Order, Stopp, Ziel,
  Knock-out), meldet eine `Source` an und ruft `changed()`, wenn sich etwas ändert. Der Chart fragt und zeichnet, eine
  verschobene Linie geht an ihre Quelle zurück (`moved`). Hat der Nutzer das Fenster eines Scheins auf die Aktie umgestellt, erfährt die
  Quelle auch das (`lines(instrument, listing, window)`).
- **`application.chart.ChartEvents`**: was mit einem Wert geschehen ist, als Marken an der Zeitachse. Wer Ereignisse kennt,
  meldet eine `Source` an; der Chart zeigt sie und gibt den Klick an sie zurück
  ([Ereignisse im Chart](../oberflaeche/ereignisse-im-chart.md)).
- **`application.briefing.SecurityNotes`**: was der Nutzer und die Berater zu einem Wertpapier notiert haben, dauerhaft
  gespeichert. `of(Subject.key(instrument))` liest, `add(key, name, SecurityNote.USER, text)` schreibt, `onChange(…)`
  meldet Änderungen. Kein Fenster legt einen eigenen Speicher für Notizen an.
- **`application.news.NewsInGerman`**: fremde Überschriften auf Deutsch. `shown(headline)` zeigt die gespeicherte
  Übersetzung oder das Original, `wish(…)` bittet um die sichtbaren, `onChange(…)` meldet sie
  ([Nachrichten auf Deutsch](nachrichten-auf-deutsch.md)). Kein Fenster übersetzt selbst.
- **`application.watchlist.WatchHints`**: der eine Grund, warum ein Wert der Watchlist heute einen Blick verdient. Wer
  etwas weiß (Alarm, Termin, Idee, Verfall), meldet eine `Source` an; die Liste zeigt je Wert den dringendsten Hinweis,
  und ein Klick darauf führt in das Fenster dazu ([Watchlist](../oberflaeche/watchlist.md)).
- **`application.evidence.Evidence`**: wie oft ein Muster, ein Signal oder ein Rücksetzer in der Vergangenheit recht hatte, mit
  Fallzahl und Vergleich. Kein Fenster nennt eine eigene Quote oder gibt die Lesart aus dem Lehrbuch als Tatsache aus. Die
  fertige Karte öffnet `EvidenceCard.menuItem(context.research(), owner, subjectId, isin)`, alles Weitere steht unter
  [Trefferquoten](../domain/trefferquoten.md).
- **`demo.ui.fx.setup.access.AccessHint`**: der eine Satz, wenn dem Fenster ein Zugang fehlt, mit dem Klick, der hilft:
  `AccessHint.of("comdirect", "Der Screener sucht bei comdirect.").then(this::refresh)`
  ([Zugänge](../zugangsdaten.md)). Kein Fenster baut einen eigenen Anmeldeknopf oder Schlüsseldialog.
- **`demo.ui.fx.setup.report.Confidential`**: `Confidential.mark(balance)` an allem, was nur den Nutzer angeht (Guthaben, eigener
  Gewinn, Notizen, selbst gewählte Namen). In den Bildern von [„Etwas stimmt nicht“](problembericht.md) ist es dann abgedeckt.
  Fenster über das eigene Geld müssen nichts sagen, dort ist jede Zahl abgedeckt.
- **`demo.ui.fx.ui.Terms`**: `Terms.explain(label, "Omega")` hängt an ein Feld die Erklärung des Fachbegriffs. Die
  Worte liefert das Lexikon der [Trading-Schule](trading-schule.md); ruht die Maus auf dem Feld, zeigt eine kleine Karte
  sie, und „Mehr“ darin öffnet den ganzen Eintrag. Spaltentitel (`TableColumns`), die das Lexikon kennt, tun das von selbst.
  In einer Liste steht mit `Terms.explain(eintrag, "Doppelboden", liste)` die Karte daneben und verdeckt keinen anderen Eintrag.
  Wo nur ein Zeichen Platz hat, führt `Terms.question("Doppelboden")` als „Was ist das?“ im Rechtsklick-Menü zum Eintrag.
- **Hilfe zum Fenster**: „Hilfe“ im Menü „…“ und F1 bekommt jedes Fenster ohne eigenen Code. Was dort steht, kommt aus
  `resources/school/windows.json` (Zweck, passende Lektion, Begriffe) und den Anleitungen unter `resources/school/howto`.
- **`application.trader.TraderProfiles`** („Mein Handel“): was der Nutzer handelt, einmal gesagt und überall gültig:
  Märkte, Haltedauer, höchster Verlust und höchster Einsatz je Handel, Produkte und das bevorzugte davon, nur
  steigende Kurse, Erfahrung. Ein Vorschlag beginnt immer mit dem bevorzugten Produkt, Vorgabe sind Optionsscheine.
  `current()` liest, `change(profile -> profile.withHorizon(…))` ändert und speichert, `onChange(…)` meldet Änderungen.
  Kein Fenster speichert eigene Werte dafür. Ändern kann man sie in jedem Fenster mit einer Zeile im Menü:

  ```java
  menu.getItems().add(TraderProfilePane.menuItem(context.research(), menuButton));
  ```

  Die Stückzahl rechnet `PositionSize.of(profile, entry, stop, euroPerUnit, costs)`, damit zu demselben Handel überall
  dieselbe Zahl steht. Das Ergebnis sagt auch, was die Zahl begrenzt hat: der Verlust bis zum Stopp oder der Einsatz.
