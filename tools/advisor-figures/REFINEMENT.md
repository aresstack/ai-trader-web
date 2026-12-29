# Überarbeitung der drei Beraterfiguren

Stand: Original-GLBs aus Commit 29eca057fe0a3e64c66f855b44485c7f5ee79c73.
Während der Bearbeitung wurde auf main eine frühere alternative Politikberaterin v2 (5a4e548) übernommen. Diese ist in der Git-Historie samt früherer Messung erhalten; die gemeinsame neue Überarbeitung ersetzt sie auf diesem Zweig. Die ursprünglichen Blender-Dateien stammen aus 5.0.3. Die Überarbeitung wurde in Blender 4.3.2 aus den dazugehörigen GLB-Exporten erstellt. Die neuen Blender-Dateien enthalten gepackte Texturen, Skelett und Shape Keys.

![Vergleich der Zielporträts und drei überarbeiteten Figuren](comparison.png)

## Änderungen

- Politik: asymmetrisch gewelltes silbernes Haar, separate amberfarbene Schalbahnen mit Falten und Gewebetextur.
- Handel: kurze nach oben geschwungene Haare, heller Rundhalspullover und dunkelgrüner Blazer.
- Forschung: asymmetrische Frisur mit langer Stirnpartie, hochstehender gefütterter Kragen und Reißverschlussbahnen.
- Gemeinsam: gebogene dreidimensionale Haaroberfläche (kein flaches Porträt), hinteres Haarvolumen, leichte Überarbeitung der Augenöffnung und Haut-/Augenmaterialien, verkleinerte Mundrückwand. Vorhandene Haut, Zähne, Wimpern, Gesichtsformen und Skelett bleiben erhalten.

Die vordere Haartextur wird aus den eigenen Zielporträts gewonnen; die Seiten-/Rückentextur, Webtexturen und neuen Kleidungsstücke sind hier erzeugt. Bestehende MakeHuman-Bausteine bleiben CC0 (Quellen siehe README). Es wurden keine fremden Bild- oder 3D-Assets hinzugefügt. Neue Geometrie und prozedurale Texturen gehören wie die bestehenden Rezeptteile zum Repository.

## Prüfergebnisse

| Figur | GLB (MB, dezimal) | Exportierte Vertices | Dreiecke |
| --- | ---: | ---: | ---: |
| Politik | 5,63 | 38.540 | 72.352 |
| Handel | 4,90 | 25.316 | 46.859 |
| Forschung | 5,25 | 39.217 | 73.611 |

Die validation.json bei jeder Figur dokumentiert die Prüfung nach erneutem GLB-Import: HeadPivot bewegt Haare, eyeBlink und viseme_AA verformen das Gesicht; alle sieben geforderten Namen existieren. Keine Sparse-Accessor- oder Alpha-BLEND-Materialien. Politik und Forschung liegen bei den exportierten Vertices über dem Richtwert von ungefähr 30.000; die GLBs sind kleiner als 7 MB.

Die Vergleichsbilder zeigen echte Blender-Cycles-Renderings aus den exportierten GLBs, keine Retusche der Renderbilder und keine Aufnahmen aus jMonkeyEngine. Das zusätzliche Studiolicht unterscheidet sich von der Beleuchtung in der App. Die Ausführung in jMonkeyEngine 3.8.1 und Framerate sind noch zu prüfen. Einige sichtbare Übergänge (Haaroberfläche zu Hinterkopf, Hals/Kleidung) sowie die Gesichtsähnlichkeit bleiben weiter verbesserbar; die seitliche und rückwärtige Haartextur sind prozedural, nicht aus weiteren Referenzansichten gewonnen. Keine einzelnen physikalischen Haarsträhnen und keine Stoffsimulation.

## Bearbeiten und prüfen

Die drei Blender-Dateien direkt öffnen und mit eingebetteten Materialien weiterarbeiten. Export: GLB, Animationen aus, Morph Targets und Morph Normalen an, Sparse-Export aus.

Aus dem Repository-Root (mit eingerichteter Gradle-Umgebung):

    bash ./gradlew :ai-trader-adapter-avatar:figurePreview -Pfigure=avatars/politik.glb -Pout=tools/advisor-figures/work/refined-politik
    bash ./gradlew :ai-trader-adapter-avatar:figurePreview -Pfigure=avatars/handel.glb -Pout=tools/advisor-figures/work/refined-handel
    bash ./gradlew :ai-trader-adapter-avatar:figurePreview -Pfigure=avatars/forschung.glb -Pout=tools/advisor-figures/work/refined-forschung

Die bisherigen Rezepte und der Schutz in preview.sh bleiben erhalten. Alle drei Modelle tragen HAND_FINISHED; FORCE=1 würde die GLBs durch die Ausgangsmodelle ersetzen. Für diese Version direkt figurePreview verwenden. Die Auswahl der Standporträts in der Anwendung bleibt unverändert.

### Reproduktion der Überarbeitung

Blender 4.3.2; Python mit Pillow, NumPy und SciPy. Im Ordner tools/advisor-figures/refine:

    bash prepare-input.sh
    python prepare.py
    for name in politik handel forschung; do
      blender -b -P refine_avatars.py -- "$name"
      blender -b -P verify_render.py -- "$name" refined full
    done
    python make_sheets.py

Die Dateien entstehen in refine/output/ und werden nicht automatisch in die App kopiert.
