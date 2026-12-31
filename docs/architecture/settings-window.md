# Einstellungsfenster

Stand: 2026-12-30. Paket `demo.ui.fx.settings` in `ai-trader-desktop`.

Die Hauptreiter stehen links untereinander, rechts steht die gewählte Seite, unten „Abbrechen“ und
„Speichern“. Jede Seite erbt von derselben Klasse `SettingsPage`. Darum sehen alle gleich aus und verhalten sich
gleich.

## Eine Einstellung ergänzen

```java
final class ExamplePage extends SettingsPage {
    private final Spinner<Integer> days = Controls.number(0, 365, stored(), 1);

    ExamplePage() {
        super("example", "Beispiel", Icons.SLIDERS);      // Id, Reiter links, Symbol
        section("Aktualisieren")                          // eine Karte mit Überschrift
                .row("Wenn älter als", "Erklärung, steht nur hinter dem kleinen i.", days, new Label("Tage"))
                .check(box, "Erklärung oder null");
    }

    @Override protected void save() { store(Controls.commit(days)); }
}
```

Eine neue Seite braucht dazu eine Zeile in `SettingsPages.create()` und eine in `SettingsTopic`: Dort steht, was man auf ihr
einstellt und mit welchen Wörtern man danach sucht, damit die Suche in der Titelleiste sie findet. Mehr ist nicht nötig:
Rahmen, Beschriftungsspalte, Rollbereich und Meldungen kommen aus der Elternklasse. Jedes Bedienelement bekommt eine Id und steht in
`SettingsWindowTest.everySettingHasItsPlace`.

| Baustein | Aufgabe |
|---|---|
| `SettingsPage` | Elternklasse: `section(…)` legt Karten an, `sheet(…)` beginnt einen weiteren Reiter innerhalb der Seite, `problem(…)` meldet, was das Speichern verhindert, `save()` speichert |
| `SettingsSection` | eine Karte mit den erlaubten Zeilenarten: `row`, `check`, `choice`, `line`, `buttons`, `wide` |
| `InfoSign` | das kleine i: Tooltip beim Zeigen, sofort beim Klick |
| `SettingsNav` | die Reiter links |
| `PagesDialog` | das gemeinsame Fenster von Einstellungen und [Einrichtung](../einrichtung.md): Reiter, Seite, Meldung, Größe, Ränder, Tasten |
| `SettingsWindow` | die Einstellungen; `show(owner, "access")` öffnet eine bestimmte Seite, `show(owner, "access/access-finnhub")` rollt dort zu einem Bedienelement; eine Seite selbst schickt mit `turnTo("access")` zu einer anderen, mit `leaveFor(…)` speichert und schließt sie das Fenster und beginnt etwas anderes |
| `SettingsPages` | Reihenfolge der Seiten und die Speicher, aus denen sie lesen |
| `AccessRows`, `AutomaticLogin`, `ModelRows`, `VoiceRows` | Karten, die Einstellungen und Einrichtung beide zeigen |
| `SettingsTopic` | je Seite ein Satz und Suchwörter für die Suche in der Titelleiste |
| `SettingsGuide` | die Einstellungen, wie ein Berater sie erklärt und zeigt |
| `settings.css` | nur die Anordnung; alle Farben kommen aus dem Thema |

## Was ein Berater davon weiß

Fragt der Nutzer „Wo stelle ich den Ton um?“, zeigt ihm ein Berater die Stelle
([Fenster neben der Arbeitsfläche](berater-praesentation.md#fenster-neben-der-arbeitsfläche)). `SettingsGuide` liest dafür die Seiten: Jede
Zeile einer Karte ist damit bekannt, mit ihrem Namen, der Erklärung hinter dem i und ihrem Platz. Eine neue Einstellung braucht nichts
weiter, solange sie auf ihrer Karte einen eigenen Namen hat.

- **`told()`**: Ob ein Berater lesen darf, worauf Schalter, Auswahl und Zahlen der Seite stehen. Ohne eigenes Wort: nein. So bleibt es
  bei Zugängen, Anmeldung, Sicherung, Ton und „Mein Handel“ (dafür gibt es `trader_profile`).
- **Getipptes** erfährt er auf keiner Seite, auch nicht, wenn sie `told()` erlaubt.
- **`line(…)`** ist für Listen des Nutzers und bleibt ungenannt; was immer da ist, etwa eine Taste, kommt mit `entry(…)` hinein.
- **`wide(…)`** mit einem eigenen Baustein: Er sagt mit `SettingsSection.Described` selbst, wie er heißt und wie es steht (`AccessRow`).

## Regeln

- Jede Seite liegt in genau einem Rollbereich. Er rollt nur senkrecht, der Balken erscheint nur, wenn das Fenster
  zu niedrig ist. Seitlich rollt nichts: Was zu breit ist, bricht um.
- Das Fenster öffnet so hoch wie seine höchste Seite, nie größer als der Bildschirm. Eine lange Liste
  (`longList()`, zurzeit die Tastenkombinationen und die Toleranzen der Muster) zählt dabei nicht mit und rollt.
- Das Fenster lässt sich an jedem Rand ziehen, kleinstens 700 × 320. Größe und zuletzt gewählte Seite bleiben gemerkt.
- Keine Erklärtexte auf der Fläche, nur hinter dem i. Was nicht möglich ist, ist grau.
- „Speichern“ prüft zuerst alle Seiten. Meldet eine ein Problem, kommt sie nach vorn, die Meldung steht unten, und
  nichts wird gespeichert. „Abbrechen“ lässt die gespeicherten Werte, wie sie sind. Ausnahmen gelten sofort, weil man
  sie nur so beurteilen kann: Thema, Zeilenabstand, Tooltip-Wartezeit, Ausgabegerät, Zugänge, Sterne der Modelle, Sicherung.
- Tasten: Pfeile in der Reiterliste, Strg+Tab und Strg+Bild↑/Bild↓ von überall, Esc bricht ab.

## Was wo steht

| Reiter | Inhalt | gespeichert in |
|---|---|---|
| Allgemein | Suchfeld beim Reinklicken verbreitern, Wartezeit der Tooltips; öffnet die [Einrichtung](../einrichtung.md) noch einmal | Preferences |
| Darstellung | Thema, [Schriftgröße und Zeilenabstand](#schriftgröße-und-zeilenabstand), Fensterraster | Preferences, `snap-layout.json` |
| Chart | [Vorlage](chart-vorlagen.md) für neue Charts je Art von Wertpapier, Zeiträume und Farben | `chart-templates.json`, `timeframes.json` |
| Muster | Strenge der Mustererkennung, was davon abweicht; eigene Reiter: jede Toleranz der Kerzenmuster und der Formationen | `patterns.json` |
| Handelsplatz | bevorzugter Platz (sonst „Automatisch“ nach Art), Handelsplatz des Charts | `defaults.json` |
| Mein Handel | Märkte, Haltedauer, Produkte, Bevorzugtes, höchster Verlust und Einsatz je Handel, Erfahrung | `research/trader/profile.json` |
| Gebühren | was eine Order kostet, Rabatt und fester Preis je Order, eigene Regeln statt der Preisliste ([mehr](../domain/gebuehren.md)) | `trading/fees/conditions.json`, `trading/fees/tariff.json` |
| Firmen und Derivate | Alter der Firmendaten, ab wann Bewertungen von Analysten blasser stehen, Standardkriterien für Optionsscheine und Zertifikate | Preferences, `briefing/ratings.json`, `finder-defaults.json` |
| Ton | Ausgabegerät | Preferences |
| Meldungen | Ton und Ansage der Alarme, Klingeln bis zur Bestätigung, Windows-Benachrichtigung, Frage nach Stopp und Ziel, Ruhezeit; wann sich Scheine melden | `research/alerts/notice-settings.json`, `research/product/settings.json` |
| Berater | drei Reiter. Modelle: Sprachmodelle, Dienst, Forschung durch Claude. Stimmen: wer vorliest, mit welcher Stimme (der Lautsprecher spielt sie vor), Telefon, weitere Stimmen laden. Rechte und Kosten: was ein Berater löschen darf, [Tagesgrenze und Kosten](ki-im-hintergrund.md) | `assistant/models.json`, `assistant/voices.json`, Preferences |
| Tagesberichte | ob Berichte von selbst kommen und wer sie schreibt (vorgegeben: aus), jeder Bericht mit Haken und Uhrzeit, höchster Preis je Bericht, Fenster beim Vorlesen ([mehr](../research/tagesberichte.md)) | `research/daily/settings.json` |
| Tastenkombinationen | Belegung aller Befehle | `shortcuts.json` |
| Zugänge | KeePass koppeln, Schlüssel und Adressen aller Anbieter, Zustand und Prüfung ([mehr](../zugangsdaten.md)); gilt sofort | KeePass, die Speicher der Anbieter |
| Anmeldung | automatische Anmeldung und ihr KeePass-Eintrag, Wahl des Browsers (Edge oder Chrome, auch für Informer und Python), Sitzung; eigener Reiter: Anmeldeseite (woran das Programm die Felder erkennt) | Preferences |
| Sicherung | tägliche Kopie der eigenen Daten, Ordner dafür, Stand zurückholen, Umzug ([mehr](sicherung.md)); gilt sofort | `backup.json` |

„Mein Handel“ gibt es auch als kleine Karte am Rand der Fenster (`TraderProfilePane`). Beide zeigen die Felder aus
`TraderFields`. Die Karte übernimmt sofort, die Seite erst beim Speichern, und nur, was dort geändert wurde.

Ein anderes Fenster öffnet eine Seite mit
`context.research().find(SettingsWindow.class).ifPresent(settings -> settings.show(owner, "backup"))`.

Die Zeiträume und Farben bearbeitet auch der Dialog hinter „Darstellung“ in der Multi-Timeframe-Ansicht; beide verwenden
`TimeframeChoice`. Die dort gewählten Bezugslinien bleiben beim Speichern erhalten.

Die Strenge der Mustererkennung steht auch als Auswahl in anderen Fenstern bereit (`StrictnessChoice.live()`). Dort gilt sie
sofort, auf der Seite „Muster“ erst beim Speichern.

## Schriftgröße und Zeilenabstand

**Schriftgröße** (`ProgramSize`) vergrößert das ganze Programm: Schrift, Symbole und Diagramme zusammen, zusätzlich zur
Vergrößerung in Windows. JavaFX liest diese Größe nur einmal, bevor sein Toolkit startet. Darum gilt eine neue Größe erst
ab dem nächsten Start (der Link „Neu starten“ steht daneben) und dann auf allen Bildschirmen. Bei 100 % bestimmt Windows
die Größe, für jeden Bildschirm einzeln. Bleibt auf dem Bildschirm weniger Platz als 1000 × 500 Punkte, passt eine
Perspektive mit zwei Seitenspalten nicht mehr hinein; dann ist die Größe in der Liste grau. Passt die gewählte später auf
keinen Bildschirm mehr, nimmt der nächste Start die größte, die noch passt.

**Zeilenabstand** (`RowHeight`) ändert sofort die Höhe der Zeilen in allen Tabellen und Listen. Die Stylesheets nennen
nur die normale Höhe (`-fx-cell-size`), die anderen leitet `ThemeManager` daraus ab. Eine neue Tabelle folgt also von
selbst. Steht ihre Höhe im Code, dann so:

```java
table.fixedCellSizeProperty().bind(ThemeManager.get().row(24));
```

Zahlen richtet die Stilklasse `number` nach rechts aus, nicht `setAlignment`: In weiten Zeilen gewinnt das Stylesheet.

So sieht man auf jedem Rechner, wie ein Fenster auf einem hochauflösenden Bildschirm aussieht: das Programm mit
`-Dglass.win.uiScale=1.5` starten, unter Linux mit `-Dglass.gtk.uiScale=1.5`.

## Tests

`SettingsWindowTest` (mit `AITRADER_FX_TEST=1`) prüft jede Seite bei großem, kleinem und kleinstem Fenster: Balken nur
bei Bedarf, nichts abgeschnitten, das Ende erreichbar. Dazu Speichern und Wiederlesen aller Werte, Abbrechen,
Meldungen, Tasten und das Ziehen an den Rändern. Was für jede Seite gelten muss, steht in `PagesOnScreen`; ein neuer
Test einer Seite erbt davon. `SettingsGuideTest` prüft, dass ein Berater jede Einstellung findet und nichts Getipptes erfährt.
`MemoryPreferences` hält die Preferences des Rechners aus den Tests heraus.
