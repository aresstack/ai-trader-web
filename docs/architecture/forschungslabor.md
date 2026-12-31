# Forschungslabor: Berater rechnen mit Python

Der Forschungsberater beantwortet Fragen, die sich ausrechnen lassen, mit Python: Er schreibt ein Skript, das Programm
rechnet es und zeigt Tabellen, Texte und Diagramme im Fenster „Forschungslabor“. Der Nutzer kann jedes Skript ansehen,
ändern und selbst rechnen. Zu installieren ist nichts, gebraucht wird nur ein Browser (Edge ist auf jedem Windows da).

Wer kein Python kann und keinen Berater fragen will, klickt auf eine der [fertigen Fragen](#fertige-fragen): Sie rechnen
ohne Sprachmodell und ohne Schlüssel und antworten in Sätzen.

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
| `ReadyQuestion` | Kern | Die fertigen Fragen. Jede ist ein Skript unter `resources/…/python/questions/`. |
| `PythonTools` | Kern | `python_run`, `python_question`, `python_help`, `python_results` für die Berater. Die Anleitung ist `python-guide.md` daneben. |
| `BrowserPythonRoom` | `ai-trader-adapter-python` | Python als WebAssembly (Pyodide) in einer Seite des gewählten Browsers. |
| `WebBrowser`, `BrowserChoice` | `ai-trader-adapter-browser` | Edge oder Chrome hinter einem Interface, für Anmeldung, Informer und Python. |
| `LabData`, `LabPanel`, `QuestionPage`, `AskLab`, `CalculationFiles` | Oberfläche, `demo.ui.fx.research.lab` | Daten des Programms, Fenster, Seite mit den Fragen, Menüeintrag dorthin, Ablage unter `research/lab/<Nummer>.json`. |

Welcher Rechenraum gilt, entscheidet nur `LabFeature`. Ein anderer Weg (ein installiertes Python, ein Dienst) ist eine
weitere Umsetzung von `PythonRoom`; Werkzeuge, Fenster und Daten bleiben, wie sie sind.

## Fertige Fragen

Das leere Fenster und das Plus zeigen Fragen, die schon ausprobiert sind. Ein Klick rechnet, die Antwort beginnt mit einem
Satz, der sagt, was die Zahlen heißen; Diagramm und Tabelle stehen darunter.

| Kennung | Frage | Worüber |
|---|---|---|
| `setbacks` | Wie tief fällt der Kurs, bevor er dreht? | alles mit einem Kurs |
| `moves` | Wie weit bewegt sich der Kurs in einer Woche, einem Monat, drei Monaten? | alles mit einem Kurs |
| `earnings` | Was geschah nach den letzten Quartalszahlen? | Aktien |
| `slump` | Wie ging es nach einem Tag mit starkem Minus weiter? | alles mit einem Kurs |
| `volatility` | Schwankt der Kurs zurzeit stärker als üblich? | alles mit einem Kurs |
| `hours` | Wann bewegt sich der Kurs am meisten? | alles mit einem Kurs |
| `market` | Kommt die Bewegung vom Markt oder von der Aktie selbst? | Aktien |
| `product` | Wie oft hätte sich so ein Schein gelohnt? | Optionsscheine, Knock-outs, Zertifikate |
| `together` | Laufen die Werte im Gleichschritt? | Depot, Watchlists, kleine Indizes |

- **Wovon sie handeln**, steht über den Fragen: das Wertpapier, das der Nutzer gerade ansieht. Der Name ist der Link zur
  Suche, und jedes Wertpapier lässt sich auf die Seite ziehen. Bei einem Schein oder Zertifikat zählt die Aktie dahinter
  (`ProductLinks`), auch im Depot. Nur `product` fragt nach dem Papier selbst; seine Nummer steht hinter dem Namen.
- **„Im Forschungslabor fragen“** im Rechtsklick-Menü jedes Wertpapiers führt zu den Fragen über genau dieses (`AskLab`),
  auch wenn die anderen Fenster etwas anderes zeigen.
- **Dieselbe Frage zum selben Wert** ersetzt ihre frühere Antwort. Diese steht sofort da, bis die neue kommt.
- **Was gerade nicht geht**, ist grau, und der Tooltip nennt den Grund.
- **Berater** stellen dieselben Fragen mit `python_question`, das kostet kein selbst geschriebenes Skript. Ihre Antwort
  erscheint wie jede andere im Fenster.
- Hinter jeder Antwort steht ihr Skript. Wer mag, ändert es und rechnet es als eigenes.
- **„Berater fragen“** im Rechtsklick-Menü eines Ergebnisses gibt es dem Forschungsberater mit: den Satz mit der Antwort, die
  angeklickte Tabelle oder das angeklickte Diagramm und die Nummer, unter der er das Skript findet (`LabPage.attachment`,
  `CalculationText.asked`). Das geht auch mit einem Skript, das nicht fertig geworden ist.

### Eine Frage ergänzen

1. `questions/<kennung>.py`: Die erste Zeile ist die Frage, der Kommentar darunter der Tooltip (was gerechnet wird, aus
   welcher Zeit), `wert = "…"` oder `liste = "…"` das, worum es geht.
2. `ReadyQuestion`: eine Konstante mit demselben Namen. Ihre Stelle in der Liste ist ihre Stelle im Fenster.
3. `QuestionPage.icon`: ihr Symbol.
4. `ReadyQuestionsTest`: die Frage an einen erfundenen Markt, dessen Antwort man kennt, und an die Ränder: ein neuer Wert
   mit wenigen Tagen, einer, der sich kaum bewegt, einer, der nur fällt.

So antwortet ein Skript: zuerst der Satz mit der Antwort, dann, wie viele Fälle dahinterstehen. „Üblicherweise“ heißt
Median. Sind es zu wenige Fälle, sagt es das (`desk.DataError`) und rät nicht. Es beschreibt, was war, und empfiehlt nichts.
Ein Index hat keine Währung (`attrs["currency"]` ist leer), zählt in Punkten und bekommt seinen Artikel: „der DAX“.

Ob ein Unterschied Zufall sein kann, misst ein Skript an der Streuung der Fälle selbst (`slump`: Wilcoxon-Test), nicht am
Vergleich mit zufällig gezogenen Tagen. Unruhige Tage kommen in Gruppen, und nach einem Kurssturz schwankt alles stärker. An
Kursen ohne jeden Zusammenhang nachgestellt (2026-12-30, dreimal 400 Reihen über zehn Jahre) meldete der Vergleich mit
Zufallstagen in 32 bis 37 von 100 Reihen ein Muster, wo es 10 sein dürften; der Test an den Fällen in 6 bis 10.

Alle Fragen sind mit echten Kursen durchgesehen: S&P 500, Nasdaq, Google, Öl und EUR/USD, auch mitten in der Krise von 2008.
Erfundene Kurse zeigen nicht, was dort auffiel: mehrere Stürze in einer Woche, ein Abstieg in Stufen, vier Nachkommastellen.

### Wie `product` rechnet

`desk.product(…)` gibt dem Skript als Tabelle, was ein Verkauf bei jedem Kurs der Aktie an jedem späteren Tag bringt. Das ist
dieselbe Rechnung wie in den Fenstern (`ProductSituations`, `ProductCurve`), aber immer die eines Kaufs von jetzt: Ob der
Nutzer das Papier hat und was er bezahlt hat, erfährt kein Skript. Das Skript lässt die Aktie von jetzt an laufen wie in
jedem gleich langen Zeitraum der letzten zehn Jahre und liest in der Tabelle ab, was dabei herausgekommen wäre.

- Gehalten wird bis zum letzten Tag, längstens ein Jahr; ein Papier ohne letzten Tag einen Monat. Die Tabelle nennt die
  anderen Fristen.
- Ob die Barriere unterwegs berührt wurde, sagen Tageshoch und Tagestief. Danach bleibt von einem Knock-out nur sein
  Mindestbetrag, meist nichts.
- Die Tabelle reicht von einem Fünftel bis zum Dreifachen des Kurses. Stieg die Aktie in einem der Zeiträume weiter, geht es
  über ihren Rand geradeaus weiter.
- Gebühren gehen ab: die der [Preisliste](../domain/gebuehren.md) für den Einsatz, den der Nutzer unter „Mein Handel“ je Trade
  angibt. Die Auszahlung am letzten Tag kostet nichts. Auch die Aktie zum Vergleich zahlt ihre Gebühren.
- Ein Faktor-Zertifikat rechnet mit der Bewegung jedes einzelnen Tages, höchstens drei Monate weit: Zinsen fehlen darin.
- Ein Express-Zertifikat kann vorzeitig enden; dafür passt die Rechnung nicht, und das sagt die Antwort.
- Die Zeiträume überschneiden sich, und die Aktie ist in ihnen meist gestiegen. Beides steht dabei.

## Abgeschottet

Ein Skript stammt von einem Sprachmodell, das fremde Texte liest. Deshalb kann es nur rechnen:

- Die Seite hat eine erfundene Adresse; jede ihrer Anfragen beantwortet das Programm selbst, und zwar nur mit den
  mitgelieferten Dateien. Alles andere, auch jede Adresse im Netz, endet dort. Dazu kommt eine Content Security Policy.
- Das Dateisystem, das Python sieht, liegt im Speicher und ist nach dem Schließen weg. Vom Rechner sieht es nichts.
- Der einzige Weg nach draußen ist die Frage nach Daten (`desk`), und die beantwortet `LabData` nur lesend.
- 60 Sekunden Rechenzeit (Warten auf Daten zählt nicht) und 1,5 GB Speicher je Skript, siehe `PythonLimits`. Danach wird
  angehalten wie mit „Anhalten“, und was das Skript bis dahin gezeigt hat, bleibt stehen. Nur wenn es drei Sekunden lang
  nicht hört, etwa mitten in einer großen Rechnung von numpy, wird Python beendet und neu gestartet; dann fehlt auch das
  schon Gezeigte.
- Jedes Skript beginnt leer, auch bei Einstellungen von numpy, pandas und `decimal`: Ein Ergebnis hängt nie davon ab, was
  vorher gerechnet wurde. Der Browser läuft neben dem Programm, die Oberfläche bleibt flüssig; nach 15 Minuten ohne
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

Nie hinein gehören Konten, Orders, Zugangsdaten und Dateien des Nutzers. Vom Depot erfährt ein Skript nur, welche Aktien
darin liegen (`desk.members("Mein Depot")`), nie Stückzahl, Wert oder Konto.

Was ein Name bedeutet, entscheidet `LabNames`: erst Indizes, dann die Aktien, die das Programm kennt, dann die Suche des
Brokers. Von etwa 8.000 US-Firmen kennt das Programm nur Symbol und Namen. Ihre Aktie sucht `NamedShare` beim Broker und
nimmt sie nur, wenn der Name passt. An 2.513 US-Aktien mit bekannter ISIN geprüft (2026-12-30, Namen aus
`known-instruments.tsv`): 85 % gefunden, keine Aktie einer anderen Firma. Sonst sagt die Meldung, dass die ISIN hilft.

Womit eine Aktie verglichen wird, sagt `desk.prices(…).attrs["index"]`: derselbe Index wie in Chart und Beraterbericht
(`ComparisonPartners`).

## Was aus den Gewohnheiten der Sprachmodelle wird

Modelle schreiben Skripte wie für ein eigenes Notebook. `room.py` und das Fenster machen daraus, was in das Programm passt,
statt es in der Anleitung zu verbieten:

- **Diagramme** (matplotlib): Farben, Schrift und Größe richten sich vor jedem Lauf nach dem hellen oder dunklen Aussehen
  und der Breite des Fensters (`PythonLook`), auch wenn das Skript `figsize=(14, 8)`, `tight_layout()` oder einen fertigen
  Stil verlangt. Zu lange Titel gehen in der nächsten Zeile weiter, Namen unter Balken werden gedreht, Daten auf der Achse
  werden weniger. Ein Diagramm behält seine Farben, bis es neu gerechnet wird. Der Berater sieht die Bilder nicht; er
  bekommt je Linie Anfang, Ende, kleinsten und größten Wert als Text.
- **Tabellen**: `print(tabelle)` zeigt eine richtige Tabelle. Zeilennummern, die nach dem Sortieren nichts mehr sagen,
  fallen weg. `LabWords` übersetzt die Spaltennamen des Programms und von pandas für den Nutzer; Skript und Berater
  sehen weiter die kurzen.
- **Zahlen in Sätzen** liest der Nutzer wie überall im Programm: Aus `12.3` wird 12,3, aus `2,674` wird 2.674.
- **Text in Spalten**, etwa die Zusammenfassung einer Regression, bricht nicht um.
- **Fehler** nennen, was es stattdessen gibt: die Spalten der Tabelle, die Funktionen von `desk` und ihre Angaben.

## Tests

- `ai-trader-adapter-python`: rechnet in Edge oder Chrome; ohne beide nennt `AITRADER_BROWSER=/pfad/zu/chromium` einen anderen.
  Der Bau bei GitHub nimmt so das Chrome seines Linux-Rechners, weil dessen Edge ohne die Rechte für die eigene Sandbox
  installiert ist und deshalb nicht startet.
- `ReadyQuestionsTest` dort: alle fertigen Fragen in echtem Python, mit einem erfundenen Markt.
- `demo.ui.fx.research.lab.LabApplicationTest`: Im zusammengesetzten Demo-Programm beantwortet ein Klick eine Frage, und ein
  Berater rechnet; beides steht im Fenster. Bilder davon liegen danach unter `build/ui-preview/lab-*.png`.

Die mitgelieferten Dateien von Pyodide und ihre Lizenzen: [UPSTREAM.md](../../ai-trader-adapter-python/UPSTREAM.md).
