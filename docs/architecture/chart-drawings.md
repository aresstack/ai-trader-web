# Chart-Zeichenwerkzeuge

Zeichnungen für die manuelle technische Analyse im Kurschart: Trendlinie, paralleler Trendkanal, horizontale Linie (Unterstützung, Widerstand, Kursmarke), vertikale Zeitmarke und Rechteck.

## Bedienung

- Der Stift oben rechts im Chart öffnet die Werkzeugauswahl, nach Gruppen geordnet, darunter Linienfarbe, Strichstärke, Linienstil und Löschen.
- Im Zeichenmodus setzt ein Klick oder Ziehen die Ankerpunkte. Beim Trendkanal folgt nach der Grundlinie ein dritter Klick für die Breite. Der Modus bleibt aktiv, bis Escape gedrückt oder das Werkzeug im Menü abgewählt wird.
- Außerhalb des Zeichenmodus wählt ein Klick eine Zeichnung aus. Ziehen am Körper verschiebt sie als Ganzes, Ziehen an einem Anfasspunkt verändert sie. Beim Trendkanal ändert der mittlere Anfasspunkt der Parallele die Breite. Entf löscht die Auswahl. Ein Rechtsklick öffnet Stil und Löschen und bei allem, was ein Kurs berühren kann, zuerst „Alarm bei Berührung …“ (siehe [Kursalarme](kursalarme.md), „Gezeichnete Linien“). `ChartPanel` reicht den Eintrag über `HistoricalChartView.setDrawingActions` herein; der Chart selbst kennt keine Alarme.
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

## Erweiterte Werkzeuge (Fibonacci, Gann, Regression, Formen)

Die Werkzeugauswahl enthält zwei weitere Gruppen:

| Gruppe | Werkzeug | Anker | Verhalten |
|---|---|---|---|
| Fibonacci, Gann & Regression | Fibonacci-Retracement | 2 | Waagerechte Level 0 %, 23,6 %, 38,2 %, 50 %, 61,8 %, 78,6 %, 100 % zwischen Start (0 %) und Ende (100 %) der Bewegung, mit Kurs. Option „Fibonacci-Erweiterungen anzeigen“ ergänzt 161,8 %, 261,8 % und 423,6 %; „Nach rechts verlängern“ zieht die Level bis zum rechten Rand. |
| | Fibonacci-Fächer | 2 | Strahlen vom Start durch die Fibonacci-Teilungen der Kursspanne am Ende, bis zum Chartrand. |
| | Fibonacci-Bögen | 2 | Halbkreise um das Ende mit den Fibonacci-Anteilen der Strecke als Radius, zum Start hin geöffnet. Gemessen in Pixeln, damit sie rund bleiben. |
| | Fibonacci-Zeitzonen | 2 | Senkrechte Linien nach 1, 2, 3, 5, 8, 13 … Einheiten; die Einheit ist der Abstand der Anker in Kerzen, Nächte und Wochenenden zählen also nicht. |
| | Gann-Fächer | 2 | Die neun Gann-Winkel 1x8 bis 8x1; der zweite Anker liegt auf der 1x1-Linie und legt fest, wie viel Kurs eine Kerze wert ist. |
| | Linearer Regressionskanal | 2 | Regressionsgerade (kleinste Quadrate) über die Schlusskurse zwischen beiden Zeitpunkten; die Kanalgrenzen liegen am weitesten Ausreißer wie im früheren ProTrader. Option „Kanalbreite 2 Standardabweichungen“; „Nach rechts verlängern“ projiziert den Kanal in die Zukunft. Die Anfasspunkte liegen auf der Geraden, nur ihre Zeit zählt. |
| Formen & Text | Textanmerkung | 1 | Der Text wird beim Setzen abgefragt. |
| | Pfeil | 2 | Gefüllte Spitze am zweiten Anker, konstante Größe in Pixeln. |
| | Kreis | 2 | Mittelpunkt und Punkt auf dem Rand; bleibt bei jedem Zoom rund. |
| | Ellipse | 2 | In das Rechteck zweier gegenüberliegender Ecken eingepasst. |
| | Dreieck | 3 | Drei Klicks, transparent gefüllt. |
| | Freihandkurve | beliebig | Wird beim Ziehen aufgezeichnet und beim Abschließen ausgedünnt (Ramer-Douglas-Peucker, 1,5 px). Die beiden Enden haben Anfasspunkte; Ziehen biegt die Kurve, das andere Ende bleibt fest. |

Die Berechnungen liegen UI-unabhängig in `analysis.drawing.analytics` (`FibonacciAnalysis`, `GannFan`, `RegressionChannel`), die Werkzeuge in `analysis.drawing.advanced`; `AdvancedDrawingTools.registerInto(...)` meldet sie in `ChartDrawingTools.create()` an. Zwei generische Erweiterungspunkte von `DrawingTool` kamen dafür hinzu: `finish(...)` als letzter Schritt beim Anlegen (Freihand-Glättung) und `options()` für zusätzliche Häkchen im Zeichnungsmenü (`AttributeOption`). Die Fachlogik ist eigenständig implementiert; der frühere Java-ProTrader diente nur als fachliches Vorbild für Level, Winkel und die Kanalbreite.
