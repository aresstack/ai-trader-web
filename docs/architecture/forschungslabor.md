# Forschungslabor: Berater rechnen mit Python

Der Forschungsberater beantwortet Fragen, die sich ausrechnen lassen, mit Python: Er schreibt ein Skript, das Programm
rechnet es und zeigt Tabellen, Texte und Diagramme im Fenster „Forschungslabor“. Der Nutzer kann jedes Skript ansehen,
ändern und selbst rechnen. Zu installieren ist nichts, gebraucht wird nur ein Browser (Edge ist auf jedem Windows da).

## Wie es zusammenhängt

```
Berater ─ python_run ─┐
                      ├─ Calculations ─ PythonRoom ◄─ BrowserPythonRoom ─ unsichtbarer Browser mit Pyodide
Fenster (LabPanel) ───┘       │              ▲                                     │
                       CalculationStore      └── PythonData ◄──── desk.prices(…) ──┘
```

| Baustein | Wo | Aufgabe |
|---|---|---|
| `PythonRoom` | Kern, `application.python` | Der austauschbare Rechenraum. Alles andere kennt nur dieses Interface. |
| `PythonData` | Kern | Was ein Skript vom Programm erfragen darf. Es gibt keine Frage nach Konten, Orders oder Zugangsdaten. |
| `Calculations` | Kern | Rechnet nacheinander, behält die letzten 100 Auswertungen, sagt den Fenstern Bescheid. |
| `PythonTools` | Kern | `python_run`, `python_help`, `python_results` für die Berater. Die Anleitung ist `python-guide.md` daneben. |
| `BrowserPythonRoom` | `ai-trader-adapter-python` | Python als WebAssembly (Pyodide) in einer Seite des gewählten Browsers. |
| `WebBrowser`, `BrowserChoice` | `ai-trader-adapter-browser` | Edge oder Chrome hinter einem Interface, für Anmeldung, Informer und Python. |
| `LabData`, `LabPanel`, `CalculationFiles` | Oberfläche, `demo.ui.fx.research.lab` | Daten des Programms, Fenster, Ablage unter `research/lab/<Nummer>.json`. |

Welcher Rechenraum gilt, entscheidet nur `LabFeature`. Ein anderer Weg (ein installiertes Python, ein Dienst) ist eine
weitere Umsetzung von `PythonRoom`; Werkzeuge, Fenster und Daten bleiben, wie sie sind.

## Abgeschottet

Ein Skript stammt von einem Sprachmodell, das fremde Texte liest. Deshalb kann es nur rechnen:

- Die Seite hat eine erfundene Adresse; jede ihrer Anfragen beantwortet das Programm selbst, und zwar nur mit den
  mitgelieferten Dateien. Alles andere, auch jede Adresse im Netz, endet dort. Dazu kommt eine Content Security Policy.
- Das Dateisystem, das Python sieht, liegt im Speicher und ist nach dem Schließen weg. Vom Rechner sieht es nichts.
- Der einzige Weg nach draußen ist die Frage nach Daten (`desk`), und die beantwortet `LabData` nur lesend.
- 60 Sekunden Rechenzeit (Warten auf Daten zählt nicht) und 1,5 GB Speicher je Skript, siehe `PythonLimits`. Danach wird
  angehalten, notfalls wird der Browser beendet und beim nächsten Skript neu gestartet.
- Jedes Skript beginnt leer. Der Browser läuft neben dem Programm, die Oberfläche bleibt flüssig; nach 15 Minuten ohne
  Skript wird er geschlossen.

`RoomWallsTest` prüft diese Wände in einem echten Browser.

## Daten für Skripte ergänzen

Vier Stellen, alle klein:

1. `LabData.answer(…)`: eine neue Quelle liefert einen `PythonFrame` (Spalten, `about` für das, was für die ganze Tabelle
   gilt, `origin` als Herkunft für den Nutzer). Fehlt etwas, sagt `PythonData.Missing` in einem Satz, was es stattdessen gibt.
2. `python/room/desk.py`: die Funktion, mit der ein Skript fragt, und ihr Name in `__all__`.
3. `python-guide.md`: eine Zeile dazu. Die Berater kennen nur, was dort steht; ein Test vergleicht beides, und die Beispiele
   der Anleitung laufen als Test.
4. `LabDataTest`.

Nie hinein gehören Konten, Orders, Zugangsdaten und Dateien des Nutzers.

## Diagramme

Skripte zeichnen mit matplotlib. `room.py` setzt vor jedem Lauf Farben, Schrift und Größe passend zum hellen oder dunklen
Aussehen des Programms und zur Breite des Fensters (`PythonLook`). Ein Diagramm behält die Farben, in denen es gezeichnet
wurde, bis es neu gerechnet wird. Der Berater sieht die Bilder nicht; er bekommt je Linie Anfang, Ende, kleinsten und
größten Wert als Text.

## Tests

- `ai-trader-adapter-python`: rechnet in Edge oder Chrome; ohne beide nennt `AITRADER_BROWSER=/pfad/zu/chromium` einen anderen.
  Der Bau bei GitHub nimmt so das Chrome seines Linux-Rechners, weil dessen Edge ohne die Rechte für die eigene Sandbox
  installiert ist und deshalb nicht startet.
- `demo.ui.fx.research.lab.LabApplicationTest`: ein Berater rechnet im zusammengesetzten Demo-Programm, das Ergebnis steht
  im Fenster. Bilder davon liegen danach unter `build/ui-preview/lab-*.png`.

Die mitgelieferten Dateien von Pyodide und ihre Lizenzen: [UPSTREAM.md](../../ai-trader-adapter-python/UPSTREAM.md).
