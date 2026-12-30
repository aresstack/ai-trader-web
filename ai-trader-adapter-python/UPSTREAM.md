# Die mitgelieferten Dateien von Pyodide

Unter `src/main/resources/python/pyodide/` liegt ein Auszug der offiziellen Ausgabe
[Pyodide 314.0.8](https://github.com/pyodide/pyodide/releases/tag/314.0.8): CPython 3.14.2 als WebAssembly und die Pakete,
mit denen der Forschungsberater rechnet. Alle Dateien sind unverändert. Nur `pyodide-lock.json`, die Liste der Pakete, ist
auf die mitgelieferten gekürzt, damit ein anderes `import` sofort und mit Namen scheitert.

`ShippedFilesTest` vergleicht jede Datei mit `SHA256SUMS`.

## Eine neuere Ausgabe übernehmen

```bash
python3 -I ai-trader-adapter-python/update-pyodide.py pyodide-<Version>.tar.bz2
```

Das Archiv ist das große der [Veröffentlichung](https://github.com/pyodide/pyodide/releases) (nicht `pyodide-core`). Welche
Pakete mitkommen, steht oben im Skript; was sie brauchen, kommt von selbst dazu. Danach die Tests dieses Moduls laufen
lassen und in `python-guide.md` (Kern) die Versionen von Python und pandas nachziehen, die den Beratern genannt werden.

## Lizenzen

Der Quelltext von Pyodide steht unter der [MPL 2.0](https://github.com/pyodide/pyodide/blob/main/LICENSE), CPython unter der
PSF-Lizenz. Jedes Paket bringt seinen Lizenztext in seiner `.whl`-Datei mit (Ordner `*.dist-info`).

| Lizenz | Pakete |
|---|---|
| BSD | contourpy, cycler, joblib, kiwisolver, numpy, pandas, patsy, scikit-learn, scipy, statsmodels, threadpoolctl |
| MIT | fonttools, lightgbm, pyparsing, pytz, six |
| MIT-CMU | pillow |
| Matplotlib (nach dem Vorbild der PSF-Lizenz) | matplotlib |
| Apache 2.0 oder BSD | packaging, python-dateutil |
| Apache 2.0 | tzdata |
