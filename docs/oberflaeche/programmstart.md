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
  Stück mit allen Fenstern der vorderen Perspektive. Wechselt er danach die Perspektive, kommen deren Fenster der Reihe nach;
  `PerspectiveView.complete()` baut sie sofort.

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

## Tests

- `ProgramFrameTest`: Das leere Fenster ist zu sehen, bevor es weitergeht, und steht wieder am alten Platz.
- `WindowsInTurnTest`: Reihenfolge, Plätze, sofort auf Nachfrage, nichts im Hintergrund.
- `ToolWindowLayoutTest`: Was vor seiner Reihe wieder geschlossen wurde, wird nicht gebaut.
