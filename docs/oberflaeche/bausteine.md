# Bausteine der Oberfläche

Stand: 2026-12-30. Alle Bausteine liegen in `ai-trader-desktop`, Paket `demo.ui.fx.ui`. Wer ein Fenster
baut oder umbaut, nimmt sie, statt Spaltenbreiten, Ausrichtung oder leere Fenster selbst zu lösen.

## Tabellen: `TableColumns`

Eine Tabelle sagt nur, was in ihr wichtig ist. Der Rest ist überall gleich.

```java
TableColumns.of(table, "news")            // Name, unter dem die Wahl des Nutzers gespeichert wird
        .always(time)                     // bleibt immer, wird nie gekürzt
        .fills(headline)                  // bleibt auch und nimmt den Platz, der übrig ist
        .optional(source, category)       // geht bei wenig Platz, die zuletzt genannte zuerst
        .numbers(price, change)           // rechtsbündig, Titel und Einträge
        .explain(change, "Seit dem Schluss des letzten Handelstags.")
        .install();
```

`install()` ruft man auf, wenn die Spalten in der Tabelle stehen. Für `TreeTableView` gilt dasselbe.

| Aufruf | Bedeutung |
|---|---|
| `always(…)` | Name, Kurs, Veränderung, Zeit: gehen nie und werden nie gekürzt |
| `fills(spalte)` | der Text, der den Rest bekommt (Überschrift, Name); wird als erster gekürzt |
| `optional(…)` | gehen, wenn es eng wird, und kommen von selbst zurück; Reihenfolge = Wichtigkeit |
| `numbers(…)` | rechtsbündig, nie gekürzt (unabhängig davon, ob die Spalte bleibt) |
| `offAtFirst(…)` | steht nur im Menü, bis der Nutzer sie einschaltet |
| `explain(spalte, text)` | Erklärung als Tooltip am Titel; ohne sie erklärt das Lexikon (`Terms`) den Titel, wenn es ihn kennt, mit „Mehr“ zum ganzen Eintrag |
| `menu()` | Untermenü „Spalten“ für das „⋯“-Menü des Fensters |
| `show(spalte, ja/nein)` | die Anwendung schaltet eine Spalte selbst, z. B. je nach Art der Treffer |
| `wanted()` | alle gewünschten Spalten, auch die, für die gerade kein Platz ist (für die Berater) |
| `refresh()` | nach Änderungen, die die Tabelle nicht selbst meldet |

Was die Tabelle dann von selbst tut:

- Breiten nach dem Inhalt, auf das Pixel genau so breit wie das Fenster. Nichts muss seitlich gescrollt
  werden, die Tabelle beginnt immer links.
- Wird ein Kurs länger, wächst seine Spalte. Sie zittert nicht bei jedem Kurs.
- Ein gekürzter Text steht ganz in seinem Tooltip. Ein eigener Tooltip der Zelle hat Vorrang.
- Rechtsklick auf die Titel: Spalten an- und abschalten, zurücksetzen. Doppelklick auf eine Trennlinie:
  wieder automatische Breite.
- Reihenfolge, gezogene Breiten, gewählte Spalten und Sortierung werden je Tabellenname gespeichert
  (`table-columns.json` im Datenordner). `null` als Name speichert nichts.

Nicht genannte Spalten zählen als unwichtig, die rechte geht zuerst. Ganz ohne Angaben bleibt die erste Spalte.
Eigene `setPrefWidth`-Werte braucht es nicht mehr; sie gelten nur noch für Spalten aus Knöpfen oder Bildern, bis
diese gezeichnet sind. Spalten mit gleicher Mindest- und Höchstbreite (Stern, Symbol) bleiben fest.

Die Regeln der Verteilung stehen in `ColumnFit` (ohne JavaFX, eigener Test), das Messen in `TextWidths`,
der Zugriff auf beide Tabellenarten in `TableGrid`, das Gedächtnis in `ColumnMemory`.

## Nichts zu zeigen: `EmptyState`

Ein Symbol, ein Satz, höchstens eine Handlung.

```java
var empty = new EmptyState(Icons.STAR, "Diese Watchlist ist noch leer.").action("Wert suchen", this::openSearch);
table.setPlaceholder(empty);
empty.loading("Kurse werden geladen");                         // es kommt gleich etwas
empty.show(Icons.PLUG, "Keine Verbindung.").reason("Die Sitzung ist um 22:00 Uhr abgelaufen.");
```

- Der Satz spricht den Nutzer in seinen Worten an: keine Technik, keine Punkte am Ende einer Aufzählung von
  Fehlern. Ein längerer Grund gehört in `reason` und erscheint als Tooltip.
- In einem niedrigen Fenster verschwindet zuerst das Symbol, Satz und Knopf bleiben.
- Ein leeres Fenster ist die Ausnahme. Beim Nachladen bleibt der alte Inhalt stehen.

## Kleine Kurslinie: `Sparkline`

Der Verlauf eines Kurses in der Höhe einer Tabellenzeile, ohne Achsen und Zahlen. Grün, wenn er über dem
Vergleichskurs endet, rot darunter, grau bei keinem Unterschied; eine feine Linie zeigt den Vergleichskurs.

```java
Sparkline day = new Sparkline();
day.show(places, closes, previousClose);   // places: 0 = Handelsbeginn, 1 = Handelsschluss
day.show(closes, previousClose);           // gleiche Abstände über die ganze Breite
day.clear();                               // nichts bekannt; der Platz in der Zeile bleibt
```

Mit `places` füllt ein halber Handelstag die halbe Breite. Die Größe bestimmt der Besitzer (`setPrefSize`), in einer
Tabelle ist die Spalte schmal und fest. Farben kommen aus dem Theme, ein Wechsel wirkt sofort.

## Mehreres auswählen: `MultiChoiceMenu`

Ein Dropdown mit Haken, das offen bleibt, solange man wählt, und die Auswahl im Klartext zeigt („USA, Deutschland“, bei
allen „Alle Märkte“). Der letzte Haken lässt sich nicht wegnehmen, eine leere Auswahl gibt es also nicht. Für genau eine
Wahl gibt es `CompactComboBox` und `ChoiceMenu`.

```java
var markets = new MultiChoiceMenu<Market>("Wo gesucht wird", "Alle Märkte").add(Market.USA, "USA").add(Market.GERMANY, "Deutschland");
markets.setChosen(profile.markets());
markets.setOnChosen(chosen -> …);
```
