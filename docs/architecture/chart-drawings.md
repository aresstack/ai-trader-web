# Chart-Zeichenwerkzeuge

Zeichnungen für die manuelle technische Analyse im Kurschart: Trendlinie, paralleler Trendkanal, horizontale Linie (Unterstützung, Widerstand, Kursmarke), vertikale Zeitmarke und Rechteck.

## Bedienung

- Der Stift-Button in der Fußleiste des Charts öffnet die Werkzeugauswahl, nach Gruppen geordnet, darunter Linienfarbe, Strichstärke, Linienstil und Löschen.
- Im Zeichenmodus setzt ein Klick oder Ziehen die Ankerpunkte. Beim Trendkanal folgt nach der Grundlinie ein dritter Klick für die Breite. Der Modus bleibt aktiv, bis Escape gedrückt oder das Werkzeug im Menü abgewählt wird.
- Außerhalb des Zeichenmodus wählt ein Klick eine Zeichnung aus. Ziehen am Körper verschiebt sie als Ganzes, Ziehen an einem Anfasspunkt verändert sie. Beim Trendkanal ändert der mittlere Anfasspunkt der Parallele die Breite. Entf löscht die Auswahl, ein Rechtsklick öffnet Stil und Löschen.
- Ein Klick ins Leere verhält sich wie bisher: Ziehen verschiebt den Chart, das Mausrad zoomt, ein Doppelklick setzt die Ansicht zurück.

## Architektur

| Teil | Ort | Aufgabe |
|---|---|---|
| Modell | `ai-trader-analysis`, `analysis.drawing` | `Drawing` mit Ankern als `ChartPoint(Instant, Kurs)`, `DrawingStyle`, Attribute |
| Werkzeuge | `DrawingTool`, Registry `DrawingTools` | Ankerzahl, Gruppe, Icon und die Bildschirm-Shapes einer Zeichnung |
| Abbildung | `TradingTimeAxis`, `ChartProjection` | Zeit auf den komprimierten Kerzenindex (ohne Nächte und Wochenenden) und zurück |
| Bearbeitung | `DrawingEditing`, `DrawingHitTest` | Verschieben, Anfasspunkte, Kanalbreite, Treffertest auf Shapes |
| Persistenz | Port `DrawingStore`, `JsonDrawingStore` im Desktop | eine Datei `drawings.json` im Datenverzeichnis, Schlüssel Instrument und Handelsplatz |
| Darstellung | `DrawingLayer`, `DrawingMenu` im Desktop | Zeichnen auf dem Canvas, Mausgesten, Menü |

Zeichnungen speichern nie Bildschirmkoordinaten. Ein Zeitpunkt wird bei jedem Rendern über die Zeitachse des aktuellen Intervalls in einen Kerzenindex umgerechnet. Deshalb bleiben Zeichnungen beim Zoomen, Verschieben, Intervallwechsel und Neuladen an Zeit und Kurs gebunden. Neue Werkzeuge (z. B. Fibonacci) implementieren nur `DrawingTool` und werden in `ChartDrawingTools.create()` registriert; Darstellung, Auswahl, Bearbeitung und Speicherung funktionieren dann ohne weitere Änderungen. Zeichnungen unbekannter Werkzeuge bleiben in der Datei erhalten.
