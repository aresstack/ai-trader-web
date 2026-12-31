# Wo Fenster stehen

Stand: 2026-12-31. Gilt für die Fenster in der Mitte einer Perspektive. Die Seitenspalten regelt `ToolWindowLayout`.

## Was der Nutzer sieht

- Ein neues Fenster sucht sich den größten freien Platz. Ist keiner groß genug, macht ein offenes Fenster Platz und
  teilt sich in zwei. Hat auch dafür keines genug Raum, rücken alle zusammen. Erst wenn selbst das nicht reicht,
  deckt das neue Fenster ein anderes genau zu, oder mehrere Nachbarn zusammen, wenn eines zu klein ist. Halb verdeckt
  ist nie eines, und die verdeckten bleiben über die Leiste unten erreichbar.
- Seiten, auf denen man liest und arbeitet (Trading-Schule, Handelsideen, Aktienüberblick, Forschungslabor), gehen nie als
  kleine Ecke neben dem Chart auf. Wo sie nicht mindestens gut halb so groß sein können, wie sie gern wären, legen sie sich
  über andere. Auf einem Notebook füllen sie so die ganze Mitte.
- Ist ein Fenster maximiert und ein neues geht auf, kehrt das maximierte an seinen Platz zurück, und beide stehen
  nebeneinander.
- Die Fläche ist immer gefüllt. Schließt man ein Fenster, füllen die Nachbarn die Lücke. Ein kleines Fenster wie „Kurse“
  wird dabei größer, als es müsste, und gibt diesen Platz als Erstes wieder her, wenn das nächste Fenster aufgeht.
- Einem abgedockten oder minimierten Fenster bleibt sein Platz in der Mitte frei. Schließt man es, füllen ihn ebenfalls die Nachbarn.
- **Ein Reiter, den man über einem Fenster loslässt**, bekommt die Hälfte dieses Fensters, an der Seite, auf die man zeigt. Ist es für
  zwei zu klein, rücken alle zusammen, und der Reiter steht an der gewünschten Seite. Ohne gewählten Platz (Menü, Tasten) sucht er
  sich freien Platz, sonst teilt sich sein altes Fenster. Legt man ihn zurück, stehen alle wieder wie davor. Alles Weitere steht unter
  [Reiter herausnehmen](reiter.md).
- **Fenster neben dem Programm** bleiben stehen, wenn man die Perspektive wechselt, und arbeiten weiter. Nach einem Neustart sind sie
  wieder auf demselben Bildschirm am selben Platz, auch maximiert. Fehlt der Bildschirm, kommen sie über dem Programm hoch.
- ☰ → „Fenster öffnen“ und ein Rechtsklick auf die freie Fläche zeigen dieselbe Liste. Zeigt man auf einen Eintrag,
  steht daneben in einem Satz, wozu das Fenster da ist.
- ☰ → „Fenster anordnen“ stellt alle Fenster der Mitte nebeneinander, das aktive groß mit den übrigen daneben oder in ein
  Raster (Strg+Umschalt+1, 2, 3). „Anordnung zurücksetzen“ stellt eine mitgelieferte Perspektive wieder so hin wie beim
  ersten Start; das geht auch mit einem Rechtsklick auf ihren Reiter. Fenster derselben Art behalten dabei ihre
  Einstellungen und ihr Wertpapier.
- Wird das Hauptfenster kleiner oder größer, wachsen und schrumpfen alle Fenster mit. Nichts ragt über den Rand, und
  beim Vergrößern steht alles wieder wie vorher.
- Welches Fenster vorn liegt, bleibt über den Neustart erhalten (`WorkspaceState.stack`, in der Datei `layer`). Ein
  maximiertes deckt die anderen danach genauso zu wie vorher.
- Ein Fenster, das der Nutzer selbst verschoben oder gezogen hat, rührt die Automatik nicht mehr an. Es schrumpft nur
  mit, wenn das Hauptfenster kleiner wird.
- Ein Inhalt, der breiter ist als sein Fenster, wird am Rahmen abgeschnitten und liegt nie über den Nachbarn.

## Platz als Anteil: `PanelBounds`

Ein Platz merkt sich, in welcher Fläche er gemessen wurde (`areaWidth`, `areaHeight`).

| Art | Bedeutung |
|---|---|
| Anteil (`PanelBounds.share(0, 0, 0.5, 1)`, `shared()`) | von der Automatik oder einer Vorlage gesetzt |
| Pixel mit Fläche | vom Nutzer gesetzt |
| Pixel ohne Fläche | aus einer älteren Datei; wird beim ersten Anzeigen gemessen |

`bounds.in(breite, höhe, abstand)` gibt den Platz in der jetzigen Fläche. Der gespeicherte Platz ändert sich beim
Vergrößern und Verkleinern nie, deshalb geht dabei nichts verloren.

## Regeln und Größen

- `WindowPlaces` rechnet, ohne JavaFX und mit eigenem Test: `open` (Platz für ein neues Fenster), `beside` (Platz neben einem
  bestimmten), `closed` (Lücke füllen), `arrange` (alle ordnen: nebeneinander, großes Fenster mit Stapel, Raster). Plätze auf den
  Bildschirmen, für Fenster neben dem Programm, rechnet `ScreenPlaces`.
- `PanelSize.of(art)` sagt für jede Fensterart, wie klein ihr Inhalt noch lesbar ist, wie groß er gut aussieht und ab
  wann mehr Platz nichts bringt. Das ist die einzige Stelle für Größen. Schneidet ein Fenster seinen Inhalt ab, wird
  hier die kleinste Größe erhöht.
- `WorkspaceCommandBus` wendet die Regeln im selben Schritt an, in dem ein Fenster auf- oder zugeht. Die Oberfläche
  meldet ihm nur ihre Fläche (`PlaceWindows`).
- Ein Berater oder eine andere Stelle, die ein Fenster verschiebt, nennt die Fläche mit:
  `new PanelBounds(x, y, breite, höhe, flächeBreite, flächeHöhe)`.

## Rückgängig

Nach dem Schließen eines Fensters oder einer Perspektive, nach dem Löschen aus der Watchlist oder einer ganzen Liste, nach dem
Verschieben eines Reiters und nach dem Anordnen steht unten in der Mitte acht Sekunden lang ein Hinweis: „Kurse „DEMO AG“
geschlossen · Rückgängig“.
Strg+Z und ☰ → „Rückgängig“ gehen auch später noch, Schritt für Schritt bis zu 30 Schritte zurück, bis das Programm beendet
wird.

- Zurück kommt das Fenster mit seinen Einstellungen, seinem Wertpapier und an seinem Platz. Steht dort inzwischen ein
  anderes, sucht es sich einen neuen. Werte einer Watchlist kommen an ihre alte Stelle in der Liste.
- Ein Reiter kommt in sein altes Fenster an seine alte Stelle, und dieses hat wieder seine frühere Größe. Ketten, die beim
  Herausnehmen durchgestrichen wurden, sind wieder verknüpft.
- Mehrere Werte, die kurz nacheinander aus einer Liste verschwinden, sind ein Schritt.
- Eine Order ist nie dabei: Der Weg zurück gilt nur für die Anordnung und die Watchlists.

`WayBack` merkt sich vor einem Befehl, wie es war, und legt danach einen Schritt in `UndoHistory`. Ein neuer Befehl, der sich
zurücknehmen lassen soll, bekommt dort einen Zweig, mehr nicht: Hinweis, Menü und Taste kommen von selbst. Ein Schritt, der
nichts mehr zurückzunehmen hat, sagt `false`, dann ist der davor an der Reihe.

## Die fertigen Perspektiven: `PerspectiveTemplates`

Beim ersten Start sind alle Perspektiven gefüllt und geordnet, vom Notebook (1366×768) bis zum großen Bildschirm. Ihre
Reiter folgen dem Ablauf der Arbeit: sehen, was los ist, einen Wert verstehen, den Handel planen, das Produkt finden,
handeln, nach dem Depot sehen.

| Perspektive | Links | Mitte | Rechts |
|---|---|---|---|
| Heute | | Die Startseite auf der ganzen Fläche, siehe `docs/architecture/startseite-heute.md` | |
| Marktüberblick | Marktübersicht | Marktkarte, darunter Chart und Ereigniskalender | Nachrichten zu dem Wert im Chart |
| Weltlage | Watchlist | Weltkarte | Nachrichten |
| Analyse | Watchlist | Chart über ein Jahr, darunter der Aktienüberblick | Berater, Nachrichten |
| Handel planen | Watchlist, Screener | Strategien über dem Chart eines halben Jahres, daneben der Handelsplan | |
| Derivate | Watchlist | Chart, darunter Optionsscheine und Zertifikate | |
| Trading | Watchlist, Depot | Chart, darunter Börsenplätze und Markttiefe | Order |
| Depot | | Depot, daneben Chart und Nachrichten | |

- Eine Vorlage nennt nur Anteile: `template("market", "Marktüberblick", offene Seitenfenster, window(PanelKind.CHART, 0, 0.55, 0.45, 0.45), …)`.
  Ein Seitenfenster an einem anderen Platz oder mit eigenen Einstellungen setzt `docked(…)`.
  `PerspectiveTemplatesTest` prüft für jede, dass die Fläche voll ist, nichts übereinander liegt, jedes Fenster auf
  einem Notebook noch lesbar groß ist und keine zwei fast dasselbe zeigen.
- „Handel planen“ geht von links nach rechts: ein Wert aus Watchlist oder Screener, welche Strategie sich bei ihm bewährt
  hat, der Plan. Strategien und Handelsplan hängen wie der Chart an der Kette ohne Farbe, eine Wahl erreicht also alle drei.
- Auch die Seitenspalten sind Anteile des Fensters (`ToolArrangement`, Breite bis 1), bis der Nutzer sie zieht; dann
  gelten seine Pixel. Schmaler als 240 (links) und 300 (rechts) werden sie nicht.

**Eine Perspektive aufgeben.** Sie wandert in `PerspectiveTemplates` von `all()` nach `retired()`. Neue Nutzer sehen sie
nicht mehr, wer sie offen hat, behält sie samt „Anordnung zurücksetzen“. Zurück geht es mit derselben Zeile in die andere
Richtung. So ist es mit „Einzelwert“ (Kennung `venues`): Der Kurs steht heute in der Titelleiste des Charts, die
Börsenplätze gehören zu „Trading“, alles Wissenswerte zu einer Aktie zu „Analyse“.

**Der erste Wert.** Eine Perspektive, die noch kein Wertpapier kennt, zeigt das zuletzt betrachtete, beim allerersten
Start das erste der Watchlist und ohne Watchlist den DAX (`StartInstrument`). Eine neue Perspektive beginnt mit dem
Wert, den man gerade ansieht.

**Ältere Anordnungen.** Wer das Programm schon benutzt, behält alles, was er selbst geändert hat. Eine Perspektive, die
nie angefasst wurde, bekommt die neue Anordnung einmal (`FormerLayouts`). Danach fasst das Programm sie nicht mehr an.
Ebenso einmal geht im Marktüberblick das Nachrichtenfenster von „Wichtiges“, womit er am 30.12.2026 kam, auf „Dieser Wert“
über, weil es sonst neben dem Chart stehen bliebe. Wer danach „Wichtiges“ wählt, behält es.

**Eine neue Perspektive im Programm.** Sie erscheint einmal bei allen, auch bei denen, die schon eine eigene Anordnung
haben (`Perspectives.introduce`), gleich hinter der nächsten offenen, die in der Reihe vor ihr steht. Alle anderen bleiben
dabei, wie und wo sie sind. Wer sie schließt, sieht sie nicht wieder; das Programm merkt sich, was es schon vorgestellt hat.
