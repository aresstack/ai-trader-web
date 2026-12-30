# Der Start des Programms

Stand: 2026-12-30. Gilt für die Zeit vom Doppelklick bis zum letzten gefüllten Fenster.

## Was der Nutzer sieht

1. Das Fenster des Programms steht nach gut einer Sekunde dort, wo er es verlassen hat, in den Farben seines Designs, mit
   dem Programmsymbol und „AiTrader wird geöffnet …“.
2. Dann steht der Schreibtisch: Reiter, Menü, Suche, Seitenleisten und für jedes Fenster sein Platz mit Rahmen und Namen.
   Nichts springt später noch.
3. Die Fenster füllen sich eines nach dem anderen, das größte sichtbare zuerst, danach die Seitenspalten, zuletzt die
   verdeckten und verkleinerten. Dazwischen hört das Programm auf Maus und Tastatur. Ein Klick auf einen Platz holt dieses
   Fenster sofort.

Dasselbe gilt, wenn eine Perspektive zum ersten Mal gezeigt oder ihre Anordnung zurückgesetzt wird. Ein Fenster, das der
Nutzer selbst öffnet, ist sofort da.

Kommt das Programm nicht hoch, sagt eine Meldung, wo der Grund steht, und das Programm endet. Vorher blieb dann nichts als
ein Eintrag im Protokoll.

## Wie es gebaut ist

| Schritt | Wo |
|---|---|
| Leeres Fenster, sein Platz, Verschieben, Ziehen, Maximieren | `shell/ProgramFrame` |
| Alles Weitere, sobald das leere Fenster wirklich auf dem Bildschirm ist | `ProgramFrame.whenPainted`, `AiTraderApplication.assemble` |
| Was nicht auf den Zusammenbau warten muss: Verschlüsselung, JSON, Berichtsspeicher | `EarlyStart` |
| Die Plätze der Fenster und ihre Reihenfolge | `shell/PanelHost.announce`, `shell/ComingWindow` |
| Ein Fenster je Bild | `shell/WindowQueue` |
| Fenster der Seitenspalten | `toolwindow/ToolWindowLayout.Turns`, `ToolWindowPane.fill` |
| Klassen im Voraus lesen | `ClassesAhead`, `start-classes.txt` |
| Stylesheets bereithalten und ihre Regeln schneller finden | `theme/RuleIndex` |

### Klassen im Voraus

Java liest und prüft eine Klasse, wenn sie zum ersten Mal gebraucht wird. Ein Start braucht etwa 12.000 davon, bisher eine
nach der anderen auf dem Thread der Oberfläche. `ClassesAhead` liest sie auf eigenen Threads voraus, sobald `main` beginnt:
halb so viele wie Prozessorkerne, höchstens vier. Auf Rechnern mit weniger als drei Kernen bleibt es aus.

Die Liste `start-classes.txt` stammt aus zwei echten Starts, die sich dabei jede Perspektive ansehen. Sie darf veralten: Eine
Klasse, die es nicht mehr gibt, wird übergangen, eine neue liest Java wie immer bei Bedarf. Neu anlegen:

```
gradlew :ai-trader-desktop:startClasses
```

`ClassesAheadTest` erinnert daran, wenn ein Drittel der eigenen Klassen darin nicht mehr existiert.

### Regeln der Stylesheets

Für jede neue Verbindung aus Steuerelement, Kennung und Stilklassen vergleicht JavaFX 21 diese mit allen Regeln aller
Stylesheets, und zwar Bit für Bit. Das kostete beim Start mehr als eine halbe Sekunde und einen Teil der Zeit bei jedem Fenster,
das zum ersten Mal aufgeht. `RuleIndex` tauscht die eingepackten Mengen im Verzeichnis der Regeln gegen einfache, dann geht der
Vergleich in einem Schritt. JavaFX 23 löst das selbst (JDK-8322964). Mit dem Wechsel dorthin kann die Klasse weg. Passt das
Innere von JavaFX einmal nicht mehr dazu, bleibt alles, wie JavaFX es macht, und `RuleIndexTest` wird rot.

JavaFX vergisst ein Stylesheet, sobald keine Szene es mehr benutzt, auch dann, wenn das Hauptfenster nur einen anderen Inhalt
bekommt. `RuleIndex` behält deshalb eine Szene, die niemand sieht. So werden die Stylesheets nur einmal gelesen.

## Regeln

- Vor dem leeren Fenster geschieht nur, was dafür nötig ist. Es enthält absichtlich kein Bedienelement: Das erste
  `Control` lässt JavaFX sein ganzes Stylesheet lesen.
- JavaFX malt in einem eigenen Thread und holt sich das fertige Bild über die Ereignisse des Oberflächen-Threads ab. Wer
  diesen zu früh beschäftigt, lässt ein weißes Fenster stehen. Deshalb `whenPainted`.
- Wer ein Fenster braucht, fragt danach (`PanelRegistry.existing`, `PanelHost.widget`, `PanelHost.panelNode`). Ist es noch
  nicht an der Reihe, wird es dafür gebaut. Wer nur wissen will, ob es offen ist, fragt den `WorkspaceState`.
- Im Hintergrund wird nichts gebaut: Die Reihe läuft nur, solange die Perspektive auf dem Bildschirm ist.
- Was ein Fenster beim Bauen lädt, lädt es im Hintergrund. Je länger sein Konstruktor dauert, desto länger steht das
  Programm in diesem Moment still.
- Ein Test, der `new AiTraderApplication().start(stage)` aufruft (auch über `DemoDesk`), bekommt das Programm in einem
  Stück mit allen Fenstern der vorderen Perspektive. `DemoDesk.run` wartet auch nach einem Wechsel der Perspektive auf deren
  Fenster. Wer den Befehl selbst an die Perspektiven gibt, wartet darauf oder ruft `PerspectiveView.complete()`.
- Ein Stylesheet für das ganze Programm gehört in die Liste in `ThemeManager`, nicht an ein einzelnes Fenster. Nur dann liegt es
  bereit, und seine Regeln werden schnell gefunden.

## Nachsehen, wie lange es dauert

Jeder Start schreibt drei Zeilen in das Protokoll (`aitrader-0.log`), gezählt ab dem Beginn dieses Java:

```
Start: the window is on the screen after 1180 ms
Start: the desk stands after 4300 ms
Start: every window has its content after 5900 ms
```

Stand der Oberflächen-Thread zwischendurch länger als 150 ms still, steht daneben, womit er beschäftigt war
(`UiStallWatch`). Die Zahlen hier stammen aus dem Demo-Modus auf vier geteilten Prozessorkernen ohne Grafikkarte. Vorher
kam das Fenster dort nach 4,6 Sekunden („Heute“) oder 6,6 Sekunden („Trading“).

Rechenzeit des Oberflächen-Threads, bis alle Fenster gefüllt sind, auf derselben Maschine:

| Start mit | ohne | mit schnellen Regeln | dazu Klassen im Voraus |
|---|---|---|---|
| „Heute“ | 3,6 s | 3,4 s | 2,6 s |
| „Trading“ | 5,1 s | 4,6 s | 3,7 s |

## Tests

- `ProgramFrameTest`: Das leere Fenster ist zu sehen, bevor es weitergeht, und steht wieder am alten Platz.
- `WindowsInTurnTest`: Reihenfolge, Plätze, sofort auf Nachfrage, nichts im Hintergrund.
- `ToolWindowLayoutTest`: Was vor seiner Reihe wieder geschlossen wurde, wird nicht gebaut.
- `ClassesAheadTest`: Die Liste der Klassen passt noch zum Programm.
- `RuleIndexTest`: Es gelten dieselben Regeln wie vorher, und die Stylesheets bleiben beim Tausch des Inhalts bereit.
- Der Rauchtest (`--smoke-test`) baut jede Perspektive mit allen Fenstern und scheitert, wenn dabei ein Fehler auftritt.
