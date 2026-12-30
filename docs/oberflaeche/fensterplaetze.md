# Wo Fenster stehen

Stand: 2026-12-30. Gilt für die Fenster in der Mitte einer Perspektive. Die Seitenspalten regelt `ToolWindowLayout`.

## Was der Nutzer sieht

- Ein neues Fenster sucht sich den größten freien Platz. Ist keiner groß genug, macht ein offenes Fenster Platz und
  teilt sich in zwei. Hat auch dafür keines genug Raum, rücken alle zusammen. Erst wenn selbst das nicht reicht,
  deckt das neue Fenster ein anderes genau zu, oder mehrere Nachbarn zusammen, wenn eines zu klein ist. Halb verdeckt
  ist nie eines, und die verdeckten bleiben über die Leiste unten erreichbar.
- Schließt man ein Fenster, füllen die Nachbarn die Lücke.
- Wird das Hauptfenster kleiner oder größer, wachsen und schrumpfen alle Fenster mit. Nichts ragt über den Rand, und
  beim Vergrößern steht alles wieder wie vorher.
- Ein Fenster, das der Nutzer selbst verschoben oder gezogen hat, rührt die Automatik nicht mehr an. Es schrumpft nur
  mit, wenn das Hauptfenster kleiner wird.
- Ein Inhalt, der breiter ist als sein Fenster, wird am Rahmen abgeschnitten und liegt nie über den Nachbarn.

## Platz als Anteil: `PanelBounds`

Ein Platz merkt sich, in welcher Fläche er gemessen wurde (`areaWidth`, `areaHeight`).

| Art | Bedeutung |
|---|---|
| Anteil (`PanelBounds.share(0, 0, 0.5, 1)`, `shared()`) | von der Automatik oder einer Vorlage gesetzt |
| Pixel mit Fläche | vom Nutzer gesetzt |
| Pixel ohne Fläche | aus einer älteren Datei; wird beim ersten Anzeigen gemessen |

`bounds.in(breite, höhe, abstand)` gibt den Platz in der jetzigen Fläche. Der gespeicherte Platz ändert sich beim
Vergrößern und Verkleinern nie, deshalb geht dabei nichts verloren.

## Regeln und Größen

- `WindowPlaces` rechnet, ohne JavaFX und mit eigenem Test: `open` (Platz für ein neues Fenster), `closed` (Lücke
  füllen), `arrange` (alle ordnen: nebeneinander, großes Fenster mit Stapel, Raster).
- `PanelSize.of(art)` sagt für jede Fensterart, wie klein ihr Inhalt noch lesbar ist, wie groß er gut aussieht und ab
  wann mehr Platz nichts bringt. Das ist die einzige Stelle für Größen. Schneidet ein Fenster seinen Inhalt ab, wird
  hier die kleinste Größe erhöht.
- `WorkspaceCommandBus` wendet die Regeln im selben Schritt an, in dem ein Fenster auf- oder zugeht. Die Oberfläche
  meldet ihm nur ihre Fläche (`PlaceWindows`).
- Ein Berater oder eine andere Stelle, die ein Fenster verschiebt, nennt die Fläche mit:
  `new PanelBounds(x, y, breite, höhe, flächeBreite, flächeHöhe)`.

## Die fertigen Perspektiven: `PerspectiveTemplates`

Beim ersten Start sind alle Perspektiven gefüllt und geordnet, vom Notebook (1366×768) bis zum großen Bildschirm.

| Perspektive | Links | Mitte | Rechts |
|---|---|---|---|
| Marktüberblick | Watchlist, Indizes | Chart, darunter Kurse und Ereigniskalender | Nachrichten |
| Analyse | Watchlist | Chart, darunter derselbe Wert im Multi-Timeframe | Berater, Analysten |
| Trading | Watchlist, Depot | Chart, darunter Kurse und Markttiefe | Order |
| Depot | | Depot, daneben Chart und Nachrichten | |
| Einzelwert | Watchlist | Chart, darunter alle Börsenplätze und die Umsätze | Nachrichten |
| Derivate | Watchlist | Chart, darunter Optionsscheine und Zertifikate | |
| Weltlage | Watchlist | Weltkarte | Nachrichten |

- Eine Vorlage nennt nur Anteile: `template("market", "Marktüberblick", offene Seitenfenster, window(PanelKind.CHART, 0, 0, 1, 0.62), …)`.
  `PerspectiveTemplatesTest` prüft für jede, dass die Fläche voll ist, nichts übereinander liegt und jedes Fenster auf
  einem Notebook noch lesbar groß ist.
- Auch die Seitenspalten sind Anteile des Fensters (`ToolArrangement`, Breite bis 1), bis der Nutzer sie zieht; dann
  gelten seine Pixel. Schmaler als 240 (links) und 300 (rechts) werden sie nicht.
- „Einzelwert“ hieß früher „Handelsplatzvergleich“; die Kennung `venues` ist geblieben.

**Der erste Wert.** Eine Perspektive, die noch kein Wertpapier kennt, zeigt das zuletzt betrachtete, beim allerersten
Start das erste der Watchlist und ohne Watchlist den DAX (`StartInstrument`). Eine neue Perspektive beginnt mit dem
Wert, den man gerade ansieht.

**Ältere Anordnungen.** Wer das Programm schon benutzt, behält alles, was er selbst geändert hat. Eine Perspektive, die
nie angefasst wurde, bekommt die neue Anordnung einmal (`FormerLayouts`). Danach fasst das Programm sie nicht mehr an.
