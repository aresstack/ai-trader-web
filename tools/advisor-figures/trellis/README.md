# Form templates with TRELLIS

`run.py` turns reference views (`../reference/<advisor>/*.png`) into a rigid, coloured mesh of the whole bust,
`thin.py` brings it down to a size that can be kept in the repository (`../reference/<advisor>/vorlage-*.ply`).
`build_figure.py` fits the animatable face onto such a template (`TEMPLATE` in the recipe).

Needs a Linux machine (WSL2 works) with an NVIDIA card of 16 GB: Python 3.12, torch for the card's CUDA version,
xformers, spconv, open3d, trimesh, scipy and a clone of github.com/microsoft/TRELLIS (MIT licence; the model
`microsoft/TRELLIS-image-large` is downloaded on the first run, about 6 GB). One run takes under a minute.

The first templates of the politics advisor were made with a version of `run.py` that saved no colours; their
colours were added afterwards from a second run with the same seed, which gives the same mesh. `run.py` as it is
here saves them at once; that it and `thin.py` carry them through in one go is not yet tried.

## Vorlage mit Farbe in einem Schritt

`one.py <name> <bild>` führt TRELLIS auf einer Ansicht aus, dünnt das Modell auf 120.000 Flächen aus, überträgt die
Punktfarben vom nächsten Punkt des vollen Modells und speichert `vorlage/<name>-frontal-farbe.ply`. Das ist die
Datei, die als `reference/<name>/vorlage-frontal-farbe.ply` im Rezept unter `TEMPLATE` steht.
