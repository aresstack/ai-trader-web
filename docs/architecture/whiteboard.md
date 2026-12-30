# Whiteboard

Ein Fenster wie jedes andere („Fenster öffnen → Analyse und Nachrichten → Whiteboard“), auf dem Berater und
Nutzer gemeinsam zeichnen. Alles darauf ist SVG: Die Fläche ist eine Liste einzelner SVG-Elemente, jedes mit
eigener Id und der Angabe, wer es gezeichnet hat. Damit lässt sich die Zeichnung einem Modell so übergeben,
wie sie ist, und ein Modell kann einzelne Elemente ändern, ohne das ganze Bild neu zu schicken.

## Aufbau

| Wo | Was |
|---|---|
| `application.whiteboard.Whiteboard` (core) | die Fläche: 1600 × 900 Einheiten (16:9), Elemente in Zeichenreihenfolge, Rückgängig, Datei `<home>/whiteboard/whiteboard.svg` |
| `SvgReader` / `SvgWriter` (core) | SVG lesen und schreiben; der Leser ist die Sicherheitsgrenze |
| `WhiteboardTools` (core) | `whiteboard_draw`, `whiteboard_read`, `whiteboard_erase` in der `DeskToolbox`, also für die Modelle im Programm und über MCP |
| `TableSketch` (core) | eine Tabelle als Schaubild: Auftrag an ein Modell, und das eigene Layout als Folie |
| `demo.ui.fx.whiteboard` (desktop) | `WhiteboardView` (Fenster, Zeichnen mit der Maus), `BoardShapes` (Element → JavaFX-Knoten), `WhiteboardDesk` (die eine Fläche des laufenden Programms) |

Es gibt keinen Browser und keine SVG-Bibliothek dahinter: ein `rect` wird ein Rechteck, ein `path` ein Pfad,
`text` wird Text. Deshalb ist jedes Element anklickbar, verschiebbar und löschbar.

## SVG ist fremde Daten

Was ein Modell, eine Datei oder die Zwischenablage liefert, liest `SvgReader`. Durch kommen nur `rect`,
`circle`, `ellipse`, `line`, `polyline`, `polygon`, `path` und `text`; Gruppen (`g`) werden aufgelöst, ihre
Mitglieder nehmen Farben und `transform` der Gruppe mit. Nicht gelesen werden Skripte, Bilder, `foreignObject`,
`use`, Style-Elemente, Verläufe, Verweise (`url(...)`, `href`) und Ereignis-Attribute; ein Dokument mit DOCTYPE
wird abgelehnt. Was weggelassen wurde, steht in der Antwort des Werkzeugs, damit das Modell es weiß.

Ein ganzes `<svg viewBox=…>` wird in die Fläche eingepasst, einzelne Elemente gelten als schon in den Einheiten
der Fläche gezeichnet. Eine Farbe, die ein Element nicht nennt (oder `currentColor`), ist die Tinte der Fläche
und folgt dem Theme; so ist eine Zeichnung hell wie dunkel lesbar. `marker-end` zeichnet eine Pfeilspitze.

## Wer was darf

- Ein Berater fügt Elemente hinzu, ersetzt eigene (gleiche Id) und entfernt eigene. Was der Nutzer gezeichnet
  hat, kann er weder ändern noch löschen; nimmt er eine Id des Nutzers, bekommt sein Element eine andere.
- Der Nutzer darf alles: Freihand, Pfeil, Kasten, Ellipse, Text, Farbe, auswählen, verschieben, löschen,
  alles wegwischen. Jede Änderung, auch die eines Beraters, lässt sich rückgängig machen (Strg+Z).
- SVG kommt auch über das Fenstermenü (einfügen, kopieren, speichern), mit Strg+V und als hineingezogene Datei.

## Der Berater zeichnet

`whiteboard_draw(svg, clear?)` öffnet das Fenster von selbst. `AdvisorBrief` nennt das Werkzeug, sobald die
Werkzeuge angeboten sind. Das Fenster ist `Presentable`: `view_read` nennt die Elemente mit Id, `view_point`
rahmt eines ein.

## Tabelle als Schaubild

An jeder Tabelle einer Berater-Antwort (`AdvisorDetails`) sitzt oben rechts ein Knopf „Auf dem Whiteboard
anzeigen“. Der Klick öffnet das Whiteboard sofort, die Werkzeugzeile zeigt, dass gezeichnet wird, und erst dann
wird das gewählte Modell gefragt (`TableSketch.brief` und `request`: alle Aussagen und Zahlen unverändert,
nichts dazu erfinden). Ist kein Modell gewählt oder lässt sich seine Antwort nicht zeichnen, legt das Programm
die Tabelle selbst als Folie aus (`TableSketch.svg`). Das neue Bild ersetzt, was Berater vorher gezeichnet
haben; was der Nutzer gezeichnet hat, bleibt.

## Offen

- Mermaid und Draw.io als Eingang (würden nach SVG übersetzt).
- Mehrere Seiten oder mehrere Whiteboards; bisher gibt es eine Fläche.
- Elemente in der Größe ziehen, mehrere auswählen, Text mit mehreren Zeilen eintippen.
- Mit einem echten Modell ist das Zeichnen noch nicht ausprobiert (in der Cloud gibt es keinen Schlüssel).
