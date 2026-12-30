# Wo Fenster stehen

Stand: 2026-12-30. Gilt für die Fenster in der Mitte einer Perspektive. Die Seitenspalten regelt `ToolWindowLayout`.

## Was der Nutzer sieht

- Ein neues Fenster sucht sich den größten freien Platz. Ist keiner groß genug, macht ein offenes Fenster Platz und
  teilt sich in zwei. Hat auch dafür keines genug Raum, rücken alle zusammen. Erst wenn selbst das nicht reicht,
  deckt das neue Fenster ein anderes genau zu; das andere bleibt über die Leiste unten erreichbar.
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
