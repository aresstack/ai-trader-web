# AI Trader – alternative Politikberaterin

## Installation

`politik.glb` in `ai-trader-adapter-avatar/src/main/resources/avatars/politik.glb` übernehmen, **nach einem Backup der aktuellen Datei**. Der Java-Code muss für den Austausch des Modells nicht geändert werden; die Datei wurde jedoch nicht in der laufenden JavaFX-/jMonkeyEngine-Anwendung getestet. 3D ist nach dem Stand der Repository-Dokumentation über `-Daitrader.advisor.figure=true` aktivierbar. Der Engine-Test lautet `./gradlew :ai-trader-adapter-avatar:figurePreview -Pfigure=avatars/politik.glb -Pout=<ordner>`.

## Lieferumfang

- `politik.glb`: exportierte glTF-Binärdatei, alle Texturen eingebettet.
- `politik.blend`: bearbeitbare Blender-4.3.2-Datei, Texturen gepackt.
- `vorschau.png`: Porträtvorlage und vier tatsächliche Renderings der reimportierten GLB.
- `verification.json`: gemessene Geometrie- und Animationsdaten.

## Basis und Änderungen

Basis: `aresstack/ai-trader-web`, Arbeitsbranch `claude/project-thread-ybc076`, Commit `5d908be42452a6dcbad7dc9870ef348225e51652`, Blob `37b8f370c1727993d258bae79529bf8d9ce7b19f`. Kein Commit/Push durchgeführt. Der MakeHuman-Grundkörper, die Gesichtsformen, Augen, Zähne, Wimpern, Blazer und ursprüngliche Textur bleiben aus der Basis. Laut `tools/advisor-figures/README.md` sind die MakeHuman-Bausteine CC0; die dort beschriebenen eigenen Komponenten bleiben unter den jeweiligen Projektbedingungen. Die Haartextur basiert auf dem bereits für den AI Trader erstellten eigenen Porträt; die Kopfoberfläche, Haarlinie, Flyaways, Stofffalten und Halsabdeckung sind neu modelliert.

## Validierung

- GLB erneut importiert, in Ruhe, aus Seitenansicht, mit Blinzeln und offenem Mund gerendert.
- HeadPivot und Root als Skelettjoints; alle 14 Modellteile skinned.
- Sieben originale Shape Keys erhalten, kein zusätzliches `jawOpen` (optional laut Projektvorgabe).
- 101,572 Dreiecke, 59,685 Export-Vertices, 9.98 MB. Keine Sparse-Accessors (jMonkeyEngine-Kompatibilitätsanforderung).
- Geprüft: Kopfdrehung verschiebt die Haargeometrie, Mundform verändert die Gesichtsgeometrie.

## Grenzen

Haar wirkt besonders seitlich weiterhin stilisiert, die Kopfoberfläche ist keine individuelle physikalische Haar- oder Stoffs­imulation. Die Schattierung der face-projizierten Haut, die Ränder der Lider und der offene Ärmelansatz bleiben Schwachstellen. Die Vorschau wurde mit Blender Cycles gerendert; der Look und die Performance in jMonkeyEngine 3.8.1 müssen separat gemessen werden.
