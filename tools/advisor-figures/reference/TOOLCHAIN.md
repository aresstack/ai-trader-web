# Vom Porträt zur beweglichen 3D-Figur: der Weg und die Werkzeuge

Diese Datei beschreibt, wie die 3D-Figuren der Berater entstehen: welche Werkzeuge in welcher Reihenfolge laufen,
wo sie laufen, was sie brauchen und was davon erprobt ist. Erprobt ist der Weg bisher an der Politikberaterin.

Nicht wiederholt wird hier, was schon anderswo steht:

- Was eine Figur erfüllen muss, Lizenz jedes Bausteins der Figur, bekannte Schwächen:
  [../README.md](../README.md)
- Was die Bilder in diesem Ordner zeigen und wie sie benannt sind: [README.md](README.md)
- Wie das Programm die Figur zeichnet und bewegt:
  [docs/architecture/advisor-figure.md](../../../docs/architecture/advisor-figure.md)

**Stand: 29.12.2026.** Die Schritte 1 bis 4 und 7 bis 8 sind erprobt, Schritt 5 läuft und ist noch nicht
abgenommen, Schritt 6 (Farbe) kommt erst danach. Der neueste Stand der Schritte 3 bis 5 liegt auf dem
Arbeitszweig `claude/project-thread-ybc076`; bis er zusammengeführt ist, fehlen auf `main` die Formvorlagen
(`politik/vorlage-*.ply`), die Mundform-Bilder (`politik/mundformen/`) und die zugehörigen Teile von
`build_figure.py`.

## Der Weg im Überblick

```mermaid
flowchart TD
    P[1 Porträt<br/>ChatGPT] --> R[2 Acht Rundumansichten und Mundstellungen<br/>ChatGPT]
    R --> T[3 Starre Formvorlage<br/>TRELLIS unter WSL, eigener Rechner mit Grafikkarte]
    T --> D[Ausdünnen auf 120.000 Flächen, PLY]
    M[4 Beweglicher Kopf<br/>MakeHuman-Grundkörper mit Gesichtsformen] --> F
    D --> F[5 Gesicht auf die Vorlage legen,<br/>Frisur und Kleidung aus der Vorlage<br/>Blender als Python-Modul, Cloud]
    R -. Maße für Gesicht und Profil .-> M
    F --> C[6 Farbe und Haut<br/>noch offen]
    C --> G[7 Export als GLB]
    F -. graue Zwischenstände .-> G
    G --> J[8 Anzeige<br/>jMonkeyEngine, Bilder an JavaFX]
```

Der Grundgedanke: Ein Bild-zu-3D-Modell liefert eine Form, die der Person ähnlich sieht, aber starr ist (kein
Lidschlag, kein Mund). Der MakeHuman-Kopf kann sich bewegen, sieht aber von sich aus niemandem ähnlich. Also wird
der bewegliche Kopf auf die starre Form gelegt, und Frisur, Schal und Kleidung kommen als Form aus der Vorlage.

Gearbeitet wird wie ein Character Artist: erst die Form in Grau ohne Texturen (Kopf, Haare, Kleidung, ganze
Figur), jede Stufe wird angesehen, erst dann kommt Farbe.

## Werkzeuge

„Cloud“ heißt: eine gewöhnliche Linux-Umgebung ohne Grafikkarte (bei uns die Arbeitsumgebung von Claude; jeder
Linux-Rechner geht ebenso). „Eigener Rechner“ heißt: ein Windows-PC mit NVIDIA-Grafikkarte.

| Werkzeug | Wofür | Version | Lizenz | Läuft wo |
| --- | --- | --- | --- | --- |
| ChatGPT (Bilderzeugung) | Porträts, Rundumansichten, Mundstellungen | nicht festgehalten | eigene Bilder, siehe Hinweis unten | im Browser |
| TRELLIS von Microsoft, Modell `TRELLIS-image-large` | Starre 3D-Form aus Bildern | erste Fassung (nicht TRELLIS.2), Quelltext `microsoft/TRELLIS` im Stand `193e0502` | MIT für Code und Modell | eigener Rechner, in WSL |
| WSL 2 mit Ubuntu 24.04 | Linux auf dem Windows-PC, weil TRELLIS nur unter Linux getestet ist | Ubuntu 24.04.5 LTS; Fassung von WSL selbst nicht festgehalten | Teil von Windows; Ubuntu frei | eigener Rechner |
| Python-Umgebung für TRELLIS | Laufzeit | Python 3.12.3, PyTorch 2.7.1 (CUDA 12.8), xformers 0.0.31, spconv (cu126), open3d | BSD, Apache 2.0, MIT | eigener Rechner, in WSL |
| nvdiffrast und weitere Bausteine von NVIDIA | Von TRELLIS mitinstalliert | wie von TRELLIS vorgegeben | eigene Lizenzen von NVIDIA; betrifft nur das Werkzeug, nicht das erzeugte Netz | eigener Rechner, in WSL |
| MakeHuman-Grundkörper, Formen und Teile | Beweglicher Kopf mit Gesichtsformen, Augen, Zähne | Quelltext von MPFB (`makehumancommunity/mpfb2`, Hauptzweig) und CC0-Pakete | CC0 (Einzelheiten in [../README.md](../README.md)) | Cloud |
| Blender als Python-Modul (`bpy`) | Figur zusammenbauen, GLB und `.blend` schreiben | 5.3.1 mit Python 3.13 | GPL, nur Werkzeug | Cloud |
| numpy, Pillow, scipy, trimesh | Rechnen, Bilder, Vorlage laden und Gesicht anpassen | aktuelle Fassungen aus PyPI | BSD, MIT und ähnlich | Cloud |
| jMonkeyEngine | Zeichnet die Figur in Echtzeit in ein unsichtbares Bild | 3.8.1-stable | BSD (3 Klauseln) | im Programm |
| JavaFX | Zeigt die Bilder im Beraterfenster | wie im Programm, Java 21 | GPL 2 mit Classpath-Ausnahme | im Programm |
| Xvfb mit Mesa (llvmpipe) | Vorschau und Tests ohne Bildschirm und ohne Grafikkarte | aus der Linux-Distribution | MIT | Cloud |

Hinweis zu den erzeugten Bildern: Die Porträts und alle daraus erzeugten Ansichten sind eigene Bilder des
Projekts. Sie sind keine Fotos echter Personen und keine vermessenen Aufnahmen.

Geprüft und verworfen: TRELLIS.2 (bessere Qualität, braucht aber offiziell 24 GB Grafikspeicher),
Hunyuan3D (die Lizenz schließt die EU ausdrücklich aus). Als leichte Ausweichlösung notiert, nicht erprobt:
TripoSG (MIT, etwa 8 GB Grafikspeicher).

## Die Schritte

### 1 Porträt (erprobt)

Ein Porträt je Berater, mit ChatGPT erzeugt. Alle drei stehen in [../portraits.png](../portraits.png). Das
Porträt ist das Ziel, an dem jede Figur gemessen wird.

### 2 Rundumansichten und Mundstellungen (erprobt)

Aus dem Porträt erzeugt ChatGPT acht Ansichten rund um den Kopf im Abstand von 45 Grad. Dabei soll sich nur die
Kamera bewegen, nicht Frisur, Mimik, Haltung oder Licht. Die Ansichten liegen je Berater in diesem Ordner
(`politik/`, `handel/`, `forschung/`), gleiche Dateinamen bedeuten gleiche Blickrichtung.

Für die Politikberaterin gibt es zusätzlich `politik/mundformen/`: jede Gesichtsform der Figur (`viseme_AA`,
`viseme_EE`, `viseme_OO`, `viseme_FV`, `viseme_MBP`, `viseme_UH`, `eyeBlink`) und die Ruhestellung, je von vorn
und im Profil.

Zu beachten:

- Es sind erzeugte Bilder. Winkel sind Sollwerte, Haare und Falten können sich von Ansicht zu Ansicht leicht
  unterscheiden.
- Die Serie der Forschungsberaterin drehte sich andersherum als die beiden anderen. Die Dateien sind deshalb nach
  dem benannt, was sie zeigen. Vor dem Ablegen jede Serie darauf prüfen.
- Die Mundbilder zeigen die Endstellung einer Form. Beim Sprechen ist nur ein Teil davon zu sehen. Aus ihnen
  werden nicht mehrere Köpfe gebaut, sie leiten nur an, wie der eine Kopf verformt wird.

### 3 Starre Formvorlage mit TRELLIS (erprobt)

TRELLIS erzeugt aus den Ansichten eine rundum geschlossene 3D-Form der ganzen Büste: Gesicht, Frisur, Ohrringe,
Schal und Blazer. Für die Politikberaterin gibt es zwei Vorlagen:

| Datei | Eingabe | Beobachtung |
| --- | --- | --- |
| `politik/vorlage-frontal.ply` | nur `politik/000_frontal.png` (`pipeline.run`) | Gesicht schärfer; diese nutzt das Rezept |
| `politik/vorlage-rundum.ply` | alle acht Ansichten (`pipeline.run_multi_image`) | Frisur rundum besser, Gesicht etwas weicher, kleine Löcher im Haar |

Einstellungen beider Läufe: Startwert `seed=1`, Ausgabe nur das Netz (`formats=['mesh']`), Zahl der Schritte und
Stärke der Führung nicht gesetzt, also die Vorgabe von TRELLIS.

Gemessen: ein Lauf dauert unter einer Minute und belegt etwa 11 GB Grafikspeicher. Gespeichert wird nur das
Netz (ohne Farbe), als PLY mit z nach oben. Danach wird es mit open3d (`simplify_quadric_decimation`) auf
120.000 Flächen ausgedünnt (je Datei etwa 3 MB), damit es ins Repository passt. Die Eingabe mit mehreren Bildern ist bei TRELLIS ein Verfahren ohne eigenes
Training und liefert laut dessen Beschreibung nicht für jede Eingabe das beste Ergebnis; das deckt sich mit der
Beobachtung oben.

Ansehen lässt sich eine Vorlage in Grau mit `ply2glb.py` und der Vorschau des Programms (`figurePreview`).

Die Vorlage ist starr: Augen und Mund sind geschlossene Wülste, die Schädelform unter dem Haar fehlt.

### 4 Beweglicher Kopf auf MakeHuman-Basis (erprobt)

`build_figure.py` baut aus einem Rezept (`politik.py`, `handel.py`, `forschung.py`) den Kopf aus dem freien
MakeHuman-Grundkörper. Der bringt mit, was die Vorlage nicht hat: Lider, Lippen, Mundinneres, Zähne, Augen, ein
Halsgelenk für die Kopfdrehung und die Gesichtsformen für Lidschlag und Mundbewegung (gemischt aus den
MakeHuman-Paketen `faceunits01` und `visemes02`).

Die Proportionen werden an den Ansichten gemessen und im Rezept in Augenabständen angegeben: `FACE` (Nasenspitze,
Mund, Kinn, Breite von Wangen und Kiefer, aus der Frontalansicht) und `PROFILE` (Umrisslinie von Stirn bis Kinn,
aus der Profilansicht). `fit_face` und `fit_profile` ziehen den Kopf darauf.

Graue Zwischenstände: `STAGE=head` (bloßer Kopf) und `STAGE=clay` (ganze Figur) vor `preview.sh`, mit
`round-30`, `round-90`, `round-180` als Posen für gedrehte Ansichten.

### 5 Gesicht auf die Vorlage legen (Arbeitsstand, ändert sich gerade, noch nicht abgenommen)

`fit_template` in `build_figure.py`, eingeschaltet durch `TEMPLATE` im Rezept:

1. Die Vorlage wird auf Größe und Lage des Kopfes gebracht: erst grob über Nasenspitze und Nasenwurzel, dann
   über die beste starre Passung des Gesichts.
2. Die Haut des Gesichts wird in mehreren Durchgängen entlang ihrer Normalen auf die Vorlage gezogen. Jeder Durchgang wird über das Netz
   geglättet, damit Lider, Lippen und Mundinneres ihrer Umgebung folgen und das Netz geordnet bleibt.
3. Lider und Lippen werden nicht auf die Vorlage gezogen, weil sie dort nur Wülste sind.
4. Am Rand taucht das Gesicht leicht unter die Vorlage, damit keine Lücke und keine Kante zu sehen ist.

`STAGE=shell` setzt die graue Gesamtfigur zusammen: Nur das Gesicht ist die bewegliche Haut. Frisur, Ohren,
Ohrringe, Schal und Blazer sind die Form der Vorlage. Das Gesicht liegt im Mittel (Median) auf 0,035 Augenabstände
an der Vorlage. Kopfdrehung, Lidschlag und Mundformen laufen damit in der Anzeige des Programms, ohne
Grafikkarte gerechnet mit 23 bis 26 Bildern je Sekunde.

Noch offen an diesem Schritt: die Naht zwischen Gesicht und Vorlage, Augen und Lippen, ein Spalt unter dem Kinn,
Kragen und Schal von hinten, und vor allem die Mundbewegung, die noch eigenartig aussieht und an den
Mundform-Bildern ausgerichtet werden soll. Das Gesicht der starren Vorlage ist ihr bisher ähnlicher als der
daraufgelegte bewegliche Kopf.

### 6 Farbe und Haut (offen)

Kommt erst, wenn die graue Figur abgenommen ist. Wie die Farbe auf die neue Form kommt, ist noch nicht
entschieden und nicht erprobt.

### 7 Export als GLB (erprobt)

Blender schreibt die Figur als glTF-Binärdatei nach
`ai-trader-adapter-avatar/src/main/resources/avatars/<berater>.glb`. Wichtig ist `export_try_sparse_sk=False`,
sonst bewegt sich im Programm kein Gesicht. Alle Anforderungen an die Datei stehen in [../README.md](../README.md).

### 8 Anzeige im Programm (erprobt)

jMonkeyEngine zeichnet die Figur in ein unsichtbares Bild von 640 x 800 Punkten mit durchsichtigem Grund und
reicht jedes fertige Bild an JavaFX weiter. Einzelheiten in
[docs/architecture/advisor-figure.md](../../../docs/architecture/advisor-figure.md). Voreingestellt ist die Figur, das
Standporträt ist wählbar (Einstellungen, Reiter „Berater“, „Darstellung der Berater“). Auf einem Windows-Rechner mit echter
Grafikkarte ist die Anzeige noch nicht geprüft.

## Einrichten

### Bauen und Vorschau (Cloud oder Linux-Rechner, keine Grafikkarte nötig)

```
tools/advisor-figures/fetch_assets.sh                      # einmal: etwa 650 MB nach work/, richtet bpy ein
xvfb-run -a tools/advisor-figures/preview.sh politik       # baut, legt die Figur ins Programm, zeichnet sheet.png
```

Für Schritt 5 braucht die Umgebung zusätzlich `scipy` und `trimesh`; `fetch_assets.sh` installiert sie noch
nicht (`work/venv/bin/pip install scipy trimesh`). Die Pakete von MakeHuman kommen von
`files.makehumancommunity.org`; dieser Rechnername muss erreichbar sein.

### TRELLIS (eigener Rechner)

Bedarf, so gemessen:

| | |
| --- | --- |
| Grafikkarte | NVIDIA mit 16 GB Grafikspeicher (erprobt mit einer RTX 5080); ein Lauf belegt etwa 11 GB |
| Platz | etwa 16 GB für Ubuntu, Python-Umgebung und Modell zusammen |
| Zeit | unter einer Minute je Lauf |
| Betriebssystem | Linux; unter Windows über WSL 2 |

Was gemacht wurde:

1. Eine eigene WSL-Distribution Ubuntu 24.04 anlegen. Vorhandene Distributionen bleiben unberührt. Die
   Distribution lässt sich später samt Inhalt wieder entfernen.
2. Prüfen, dass die Distribution die Grafikkarte sieht (`nvidia-smi`).
3. TRELLIS in einen eigenen Ordner laden (`git clone --recurse-submodules https://github.com/microsoft/TRELLIS`).
4. Eine Python-Umgebung mit Python 3.12 anlegen (venv, nicht das von TRELLIS vorgeschlagene Conda) und PyTorch
   2.7.1 für CUDA 12.8, xformers 0.0.31, spconv und open3d installieren. Die von TRELLIS vorgegebene ältere
   PyTorch-Fassung kennt die RTX-50-Karten nicht.
5. Das Modell `microsoft/TRELLIS-image-large` lädt TRELLIS beim ersten Lauf selbst von Hugging Face.
6. Ein kleines Laufskript ruft `TrellisImageTo3DPipeline` mit einem Bild oder mit mehreren auf und speichert nur
   das Netz als PLY. Ein zweites dünnt es aus.

Stolpersteine auf der RTX 5080:

- Vor dem Lauf `ATTN_BACKEND=sdpa` und `SPARSE_ATTN_BACKEND=xformers` setzen.
- Ein schneller Rechenkern von xformers (FA3) scheitert auf dieser Karte und muss abgeschaltet werden
  (`_set_use_fa3(False)`).
- `kaolin` ließ sich nicht einrichten und ist durch einen leeren Ersatz vertreten. Für das reine Netz wird es
  nicht gebraucht.

Noch nicht im Repository: das Laufskript und das Ausdünnskript. Die Einstellungen stehen oben bei Schritt 3;
bis die Skripte abgelegt sind, lassen sich die beiden Vorlagen aber nicht auf Knopfdruck neu erzeugen.

Die Vorlagen kommen als Dateien ins Repository (`<berater>/vorlage-*.ply`). Wer nur baut, braucht TRELLIS also
nicht.

## Irrwege

Diese Versuche stehen hier, weil sie Zeit gekostet haben und der Grund, warum sie scheitern, lehrreich ist.

| Versuch | Was herauskam | Lehre |
| --- | --- | --- |
| Form aus dem Gedächtnis modellieren: MakeHuman-Regler nach Augenmaß stellen, bis es dem Porträt ähnelt | Ein beliebiges Gesicht, das der Person nicht ähnelt | Ähnlichkeit braucht eine Vorlage in 3D oder wenigstens Maße aus mehreren Ansichten |
| Sofort die fertige farbige Figur bauen | Fehler in der Form waren unter Farbe und Haar nicht zu erkennen | Erst die Form in Grau, Stufe für Stufe ansehen, dann Farbe |
| Das Porträt von vorn auf das Gesicht projizieren und in die Haut einbacken | Stimmt nur genau von vorn; an Schläfen und Wangen verwischt es, Lider tragen verschmierte Farbe, der Schatten des Porträts wird mitgebacken | Farbe ersetzt keine Form |
| Haare als Kappe mit ausgeschnittener Textur, per Formel gewellt | Sitzt wie eine Haube, harte Kante an der Stirn | Haare brauchen eigenes Volumen |
| Lose Strähnen und Haarkarten errechnen | Strähnen wurden zu Scherben, Karten enden eckig | Frisur als Form aus der Vorlage nehmen |
| Haare und Details nur von vorn aufsetzen | Sieht frontal gut aus und bricht bei jeder Drehung zusammen | Jede Stufe rundum prüfen (`round-N`) |
| Kopf nur an Frontal- und Profilbild anpassen (`fit_face`, `fit_profile`) | Maße stimmen, die Person ist trotzdem nicht zu erkennen: spitze Ohren, eingefallene Wangen, eckiges Profil | Zwei Umrisse legen eine Form nicht fest; als Vorbereitung für Schritt 5 bleiben die Maße nützlich |

## Offen

- Schritt 5 abschließen: Nähte, Augen, Lippen, Mundbewegung nach den Mundform-Bildern.
- Schritt 6: Farbe und Haut auf der neuen Form.
- Den Weg auf Handel und Forschung übertragen. Für beide gibt es Ansichten, aber noch keine Vorlage und keine
  Mundform-Bilder.
- Laufskript und Ausdünnskript von TRELLIS ins Repository legen; `scipy` und `trimesh` in `fetch_assets.sh` aufnehmen.
- Bau der Figuren als GitHub Action. Noch nicht begonnen. Bauen und Vorschau brauchen keine Grafikkarte und
  eignen sich dafür; TRELLIS braucht eine und bliebe ein Schritt auf dem eigenen Rechner, solange die Vorlagen als
  Dateien im Repository liegen.
- Anzeige auf Windows mit echter Grafikkarte prüfen.
