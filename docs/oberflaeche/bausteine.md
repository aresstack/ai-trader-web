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
| `together(…)` | wie `optional`, aber als Gruppe: Stückzahl von Geld und Brief gehen zusammen |
| `numbers(…)` | rechtsbündig, nie gekürzt (unabhängig davon, ob die Spalte bleibt) |
| `names(…)` | diese Spalten sagen alle, worum es in der Zeile geht (WKN, Name, ISIN), die wichtigste zuerst; eine steht immer da, die letzte lässt sich nicht abwählen |
| `scrolls()` | nichts Angehaktes geht, bei wenig Platz wird waagerecht gescrollt (siehe unten) |
| `offAtFirst(…)` | steht nur im Menü, bis der Nutzer sie einschaltet |
| `explain(spalte, text)` | Erklärung als Tooltip am Titel; ohne sie erklärt das Lexikon (`Terms`) den Titel, wenn es ihn kennt, mit „Mehr“ zum ganzen Eintrag |
| `menu()` | Untermenü „Spalten“ für das „⋯“-Menü des Fensters |
| `items()` | dieselben Einträge für einen eigenen Knopf „Spalten“ |
| `choose(ja/nein, spalten)` | der Nutzer hat Spalten über einen Befehl des Fensters gewählt; wird gemerkt wie ein Haken im Menü |
| `show(spalte, ja/nein)` | die Anwendung schaltet eine Spalte selbst, z. B. je nach Art der Treffer |
| `prefer(spalte, ja/nein)` | jemand zeigt auf die Spalte: Solange nimmt sie auch in einem schmalen Fenster den Platz weniger wichtiger ein; mit `scrolls()` rollt die Tabelle zu ihr |
| `wanted()` | alle gewünschten Spalten, auch die, für die gerade kein Platz ist (für die Berater) |
| `refresh()` | nach Änderungen, die die Tabelle nicht selbst meldet |
| `reload()` | die Einstellungen des Fensters kamen von außen (ein Berater, eine andere Ansicht) |

Was die Tabelle dann von selbst tut:

- Breiten nach dem Inhalt, auf das Pixel genau so breit wie das Fenster. Nichts muss seitlich gescrollt
  werden, die Tabelle beginnt immer links.
- Wird ein Kurs länger, wächst seine Spalte. Sie zittert nicht bei jedem Kurs.
- Erscheint der senkrechte Balken, werden die Zeilen schmaler und kein Querbalken bleibt stehen. JavaFX verliert die
  Bitte um eine neue Anordnung dabei manchmal, `settle` stellt sie einen Takt später noch einmal.
- Ein gekürzter Text steht ganz in seinem Tooltip. Ein eigener Tooltip der Zelle hat Vorrang.
- Rechtsklick auf die Titel: Spalten an- und abschalten, zurücksetzen. Doppelklick auf eine Trennlinie:
  wieder automatische Breite.
- Reihenfolge, gezogene Breiten, gewählte Spalten und Sortierung werden je Tabellenname gespeichert
  (`table-columns.json` im Datenordner). `null` als Name speichert nichts. Merkt sich ein Fenster seine Spalten schon
  in den eigenen Einstellungen, bringt es statt des Namens einen `ColumnMemory.Store` mit, so wie die Watchlist.

Neue Werte schreibt man in die Zeile, die schon da steht. Wer in einer `TableView` ein Element austauscht (`items.set`,
`setAll`) oder `table.refresh()` ruft, lässt JavaFX alle Zeilen neu aufbauen. Kommen die Ergebnisse nach und nach, stockt
davon jedes Mal das ganze Programm. Vorbild ist `PullbackTable`: Eine `Line` je Zeile ist zugleich der Wert, dem ihre Zellen
folgen, und `arrange` lässt Zeilen nur kommen, gehen und wandern.

Nicht genannte Spalten zählen als unwichtig, die rechte geht zuerst. Ganz ohne Angaben bleibt die erste Spalte.
Eigene `setPrefWidth`-Werte braucht es nicht mehr; sie gelten nur noch für Spalten aus Knöpfen oder Bildern, bis
diese gezeichnet sind. Spalten mit gleicher Mindest- und Höchstbreite (Stern, Symbol) bleiben fest.

Die Regeln der Verteilung stehen in `ColumnFit` (ohne JavaFX, eigener Test), das Messen in `TextWidths`,
der Zugriff auf beide Tabellenarten in `TableGrid`, das Gedächtnis in `ColumnMemory`.

### Depot und Aufträge: nichts verschwindet

Wo der Nutzer Werte nachschlägt, ist eine Spalte, die von selbst geht, ein Ärgernis. Depot und Auftragsliste nehmen deshalb
`InstrumentColumns` mit den Spalten WKN, Name und ISIN:

```java
private final InstrumentColumns<Row> instruments = new InstrumentColumns<>(Row::instrument, Row::name, () -> links);
table.getColumns().addAll(instruments.columns());
instruments.install(TableColumns.of(table, "positions")).numbers(…).install();
row.setTooltip(new Tooltip(instruments.describe(item)));
```

- Eine der drei steht immer da, die letzte lässt sich nicht abwählen. Anfangs ist es nur die WKN. Sind mehrere angehakt und es
  wird eng, bleibt die WKN; fehlt sie einem Papier, steht dort die ISIN oder der Name.
- Alle übrigen Spalten bleiben, solange sie angehakt sind. Die erste Spalte steht beim Scrollen still.
- In den Buchungen des Übungskontos kommt ein Papier mehrmals vor. Dort steht die Zeit vorn und still: `names(time)` nach
  `install`.
- Ein Schein heißt nach dem, was er ist: „Call auf Demo Chemie 70,00 €, bis 20.03.2026“ (`ProductText.name`).

Gewinn und Verlust (`price-up`, `price-down`) behalten ihre Farbe auch in der markierten Zeile. Das steht einmal in
`aitrader.css`, kein Fenster braucht eine eigene Regel dafür.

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
- Ein Knopf sagt ein oder zwei Wörter. Ein Weg woandershin, der mehr braucht („Umsätze von Demo Industrie zeigen“), steht als
  Link darunter: `empty.getChildren().add(link)`.
- In einem niedrigen Fenster verschwindet zuerst das Symbol. Der Satz und was darunter steht bleiben.
- Ein leeres Fenster ist die Ausnahme. Beim Nachladen bleibt der alte Inhalt stehen.

## Titelleiste eines Fensters: `PanelHeader`

Alle Fenster haben dieselbe Leiste: in der Mitte, in den Seitenspalten und abgedockt. Ein Fenster stellt nur bereit, was
hinein soll (`WorkspacePanel`): `titleLead()` vor dem Namen, `headerControls()` für eigene Bedienelemente,
`headerCentre()` und `titleControls()` für ein Fenster mit etwas in der Mitte, `options()` für das Menü „⋯“.

Ganz rechts steht in jedem Fenster das Schließen, direkt links daneben das Minimieren. Davor stehen von links nach rechts
„⋯“, Aktualisieren, Abdocken und Maximieren. In der Seitenspalte hat die Leiste keinen Knopf zum Aktualisieren, dort ist es
der erste Eintrag in „⋯“ (`PerspectiveView`). Ein Berater findet jeden dieser Knöpfe auch, wenn er im Menü steckt.

Nie ragt etwas über den Rand, und die Leiste wirkt nicht gequetscht: Solange noch ein Knopf weichen kann, bleiben 24 px
Luft davor. Wird es eng, weicht immer in dieser Reihenfolge:

1. Aktualisieren, dann Abdocken, dann Maximieren (im Seitenfenster: „Als Fenster in die Mitte“)
2. Auswahlfelder werden schmaler (bis 90 px)
3. was hinter dem Namen steht („Kurse: Demo Chemie AG“) wird gekürzt
4. die eigenen Bedienelemente des Fensters, das letzte zuerst
5. der Name wird gekürzt und fällt mit seinem Strich weg, wenn keine drei Buchstaben mehr passen
6. Zahlen, die kein Menü ersetzen kann, etwa Kurs und Prozent im Chart. Sie stehen dann in der Karte unter dem Kürzel

Kette, Kürzel, „⋯“, Minimieren und Schließen bleiben immer, ebenso worauf eine Liste eingegrenzt ist („Japan ×“, `ScopeChips`). Schmaler als sie zusammen (`PanelHeader.leastWidth`, mindestens
200 px, ein Chart 240 px) lässt sich ein Fenster nicht ziehen. In einem Fenster mit etwas in der Mitte bleibt auch das stehen.

- **Was weicht, steht im Menü „⋯“**, ohne dass das Fenster etwas dafür tut (`ControlMenu`): ein Knopf als Befehl, ein
  Schalter mit Haken, eine Auswahl als Untermenü mit ihrem Wert. Es steht dort ganz oben, vor den Einträgen des Fensters.
  Die Einträge bedienen das Bedienelement selbst. Sein Name kommt aus `setAccessibleText`, der Beschriftung oder der ersten
  Zeile des Tooltips.
- **Eine Zahl kann in keinem Menü stehen.** Wer eine in die Leiste setzt, gibt sie mit
  `PanelHeader.orInCard(anzeige, () -> dieselbeNochEinmal)` hinein. Solange sie keinen Platz hat, zeigt die Karte unter dem
  Kürzel (`InstrumentCard`) sie direkt unter dem Namen, und sie läuft dort weiter mit.
- Bietet `options()` dasselbe schon an, bekommt das Bedienelement `PanelHeader.alsoInMenu(...)`, sonst stünde es doppelt da.
- Rechtsklick auf die Leiste öffnet dasselbe Menü. Gibt es nichts anzubieten, fehlt der Knopf „⋯“.
- Die Leiste blendet nichts am Bedienelement selbst aus. Ob es überhaupt da ist, sagt weiter das Fenster mit
  `setVisible`/`setManaged`.
- Zeigen die Berater auf eine Einstellung, die gerade keinen Platz hat, rahmen sie „⋯“ ein und sagen, wo sie steht
  (`PanelHeader.whereToFind`).

Die Reihenfolge steht in `PanelHeader.decide`, das Verteilen der Breite in `BarFit` (ohne JavaFX, eigener Test).

## Namen und Werte: `Facts` und `RangeBar`

`Facts` setzt Paare aus Name und Wert so in Spalten, wie das Fenster Platz hat: breit mehrere nebeneinander, schmal
untereinander. In einer Seitenspalte, die für eine gemeinsame Flucht zu schmal ist, stehen die Werte am rechten Rand.
Kein Wert wird gekürzt. `RangeBar` zeigt, wo ein Wert zwischen zwei Grenzen liegt, etwa der Kurs
zwischen Tagestief und Tageshoch.

```java
Facts facts = new Facts();
Label volume = facts.add("Volumen");          // die Beschriftung für den Wert, wird bei jedem Kurs nur neu beschrieben
RangeBar day = new RangeBar();
day.set(97.56, 98.33, 98.62);
```

## Zeilen, die Platz machen: `FitColumn`

Blöcke untereinander, jeder so breit wie das Fenster und so hoch, wie er sein muss. Ist das Fenster zu niedrig, wird nichts
abgeschnitten oder gescrollt: Ganze Blöcke gehen, der mit der höchsten Zahl zuerst, und kommen mit dem Platz zurück. Das
Gegenstück für die Breite ist `FitRow`.

```java
FitColumn column = new FitColumn(6);          // so weit rücken die Blöcke höchstens auseinander, wenn Platz übrig ist
column.add(price).add(day, 1).add(year, 2);   // ohne Zahl: bleibt immer; das Jahr geht vor dem Tag
```

Ob ein Block überhaupt gebraucht wird, sagt das Fenster wie sonst mit `setManaged`.

## Farben und Aufleuchten der Kurse: `PriceMovement` und `PriceGlow`

Der Nutzer wählt einmal für das ganze Programm Rot und Grün oder Rot und Blau. **Stylesheets** brauchen nichts zu tun, solange
sie `-at-up` und `-at-down` benutzen. Was aus einem anderen Grund grün ist, etwa der Knopf „Kauf“ oder „Verbunden“, steht als
Ausnahme in `price-blue.css`. **Wer selbst malt,** fragt nach der Farbe und malt neu, wenn das Thema wechselt:

```java
Color up = PriceMovement.get().rising(Color.web("#35b88a"), dark);
ThemeManager.get().onChange(theme -> draw());
```

`PriceGlow` lässt einen Kurs kurz aufleuchten, so wie der Nutzer es eingestellt hat: bei jedem Kurs, nur bei Änderung oder nie.
Das Licht liegt hinter der Zahl und verschiebt nichts.

```java
PriceGlow light = new PriceGlow(label);       // kommt anstelle des Labels in das Fenster
label.setText("101,95 €");
light.price(listing.id(), price, time);       // der erste Kurs eines anderen Werts oder Platzes ist keine Bewegung
```

## Inhalt im Rahmen halten: `FittedContent`

Gibt dem Inhalt eines Fensters genau den Platz, den das Fenster hat. Was trotzdem nicht passt, endet am Rand und liegt
nie über dem Nachbarn. Fenster der Mitte und Seitenfenster benutzen ihn schon, ein neues Fenster braucht nichts zu tun.

## Listen, die andere Fenster steuern: `ListPick`

Eine Liste, aus der ein Wertpapier in andere Fenster geht (Watchlist, Depot, Screener, Kalender …), verhält sich überall gleich:

| Der Nutzer | Was geschieht |
|---|---|
| klickt einmal oder benutzt die Pfeiltasten | die Zeile ist markiert, sonst nichts. Was das Fenster in sich selbst zeigt, folgt der Markierung |
| klickt doppelt oder drückt Enter | der Wert geht an alle Fenster, die der Liste folgen, siehe [Verknüpfung der Fenster](../architecture/workspace-and-commands.md#verknüpfung-der-fenster) |
| markiert danach eine andere Zeile | der **gepunktete Rahmen** bleibt an der Zeile, deren Wert die anderen Fenster zeigen |

```java
table.setRowFactory(…);                                                         // zuerst die eigenen Zeilen
ListPick.in(table, workspace, row -> InstrumentTransfer.of(row.instrument(), row.listing()));   // TableView, ListView, TreeTableView
ListPick.tiles(this, workspace, this::shown, value).tile(kachel, zeile);        // Zeilen, die Kacheln sind
```

- `workspace` ist der, den das Fenster bekommen hat: Er weiß, welche Kette die Liste hat. Kein Fenster setzt selbst eine Gruppe.
- `null` als Wert heißt: Diese Zeile steht für kein Wertpapier, etwa eine Überschrift. Mit `everyRow()` lässt sie sich trotzdem
  wählen, und `does((zeile, chart) -> …)` sagt, was dann geschieht. `does` braucht auch, wer den Wert erst suchen muss; `chart`
  geht unverändert an `workspace.pick(…)`.
- Stehen mehrere Zeilen für denselben Wert, unterscheidet sie `by(…)` (zwei Orders für eine Aktie) und bevorzugt `prefer(…)`
  welche (kommende Termine). `also(…)` rahmt eine Zeile ein, die kein Wertpapier ist, etwa das Land, auf das die Listen
  eingegrenzt sind.
- `pick(zeile)` tut dasselbe wie der Doppelklick, für einen Eintrag im Menü.
- Der Rahmen ist ein Hintergrundbild am Zustand `:picked` (`aitrader.css`, „Picked rows“). Er verschiebt weder Text noch Zeilen.
  Er sagt immer, was die verknüpften Fenster jetzt zeigen: Wechselt der Wert woanders, wandert er mit oder verschwindet.
- Knöpfe in einer Zeile, Strg- und Umschaltklick lösen nichts aus. Berater und Lektionen wählen eine Zeile wie der Nutzer, siehe
  [Berater führen vor](../architecture/berater-praesentation.md).

## Farbe einer gewählten Zeile

Die Schriftfarbe einer gewählten Zeile setzt man an der Zelle (`.table-row-cell:filled:selected .table-cell`), nie am
Text darin (`… .text { -fx-fill }`). JavaFX nimmt eine Farbe, die am Text gesetzt war, beim Abwählen nicht zurück, und
die Zeile behält schwarze Schrift.

## Kleine Kurslinie: `Sparkline`

Der Verlauf eines Kurses in der Höhe einer Tabellenzeile, ohne Achsen und Zahlen. Grün, wenn er über dem
Vergleichskurs endet, rot darunter, grau bei keinem Unterschied; eine feine Linie zeigt den Vergleichskurs.

```java
Sparkline day = new Sparkline();
day.show(places, closes, previousClose);   // places: 0 = Handelsbeginn, 1 = Handelsschluss
day.show(closes, previousClose);           // gleiche Abstände über die ganze Breite
day.around(closes, known);                 // was ein Zeitpunkt aus dem Kurs gemacht hat, z. B. eine Meldung
day.clear();                               // nichts bekannt; der Platz in der Zeile bleibt
```

Mit `places` füllt ein halber Handelstag die halbe Breite. Die Größe bestimmt der Besitzer (`setPrefSize`), in einer
Tabelle ist die Spalte schmal und fest. Farben kommen aus dem Theme, ein Wechsel wirkt sofort.

Bei `around` ist `known` die Stelle des letzten Kurses vor dem Zeitpunkt. Der Verlauf davor ist blass, ein feiner Strich
markiert die Stelle, und Farbe und Fläche gelten nur für das, was danach kam. Verglichen wird mit dem Kurs an dieser Stelle.

## Tooltips in Menüs: `MenuTips`

JavaFX kennt keine Tooltips an Menüeinträgen. `MenuTips.tip(eintrag, "Ein Satz.")` gibt einem Eintrag einen, egal in welches
Menü er kommt, und gibt den Eintrag zurück:

```java
menu.getItems().add(MenuTips.tip(item, "Stellt die Fenster wieder so hin, wie die Perspektive mitgeliefert wurde."));
```

Er steht neben dem Menü und verdeckt keinen Eintrag. Er geht auch an ausgegrauten Einträgen, dort sagt er, warum es
gerade nicht geht. Die Wartezeit ist die des ganzen Programms.

## Tooltips in Tabellen: `CellTip`

Jeder `Tooltip` ist ein eigenes kleines Fenster, dessen Stil beim Anlegen nachgeschlagen wird. `setTooltip(new Tooltip(…))` in
`updateItem` kostet darum mehr als der ganze Rest der Tabelle, bei jedem Öffnen und bei jedem Scrollen. Mit `CellTip` teilen
sich alle Zeilen und Zellen einen einzigen, und gefragt wird erst, wenn die Maus darauf steht:

```java
private final CellTip tips = new CellTip();                                  // einer je Tabelle

tips.on(this, () -> getItem() == null ? "" : getItem().reason());            // im Konstruktor der Zelle oder der Zeile
```

- Ein leerer Text heißt: kein Tooltip.
- Zeile, Zelle und ein Knopf darin dürfen jeweils etwas sagen; es spricht immer, was am weitesten innen liegt. Das gilt im
  ganzen Programm, auch für gewöhnliche Tooltips (`TooltipDelay`); JavaFX selbst zeigt immer nur den äußeren.
- Einen gekürzten Text zeigt `TableColumns` weiterhin von selbst, `CellTip` stellt ihn vor die eigenen Worte.

## Karte eines Wertpapiers: `InstrumentCard`

`InstrumentCard.install(feld, () -> instrument, links)` zeigt, sobald die Maus auf dem Feld ruht, Name, WKN und ISIN mit je einem
Knopf zum Kopieren, bei einem Schein auch Art, Basiswert, Basispreis und Laufzeit. `links` sind die `ProductLinks` aus
`context.research()`. In der Titelleiste jedes Fensters ist sie schon da. Die Karte steht unter dem Feld, bei wenig Platz darüber,
und bleibt immer ganz auf dem Bildschirm.

## Der Stern: `StarButton` und `Stars`

Für „auf die Watchlist“ gibt es im ganzen Programm einen Weg. Welche Liste gemeint ist, entscheidet der Stern selbst, die
Regel steht in [watchlist.md](watchlist.md#der-stern-auf-die-liste-und-wieder-herunter).

```java
var star = new StarButton(context, workspace, () -> InstrumentTransfer.of(instrument));   // Knopf, sagt immer den Stand
star.refresh();                                                                           // wenn er für einen anderen Wert steht
menu.getItems().add(Stars.of(context).entry(workspace, value));                           // Eintrag für ein Rechtsklick-Menü
Stars.of(context).add(node, workspace, value);                                            // für eine Taste: nur hinzufügen
```

Ein Rechtsklick-Menü, das `InstrumentActions` benutzt, hat den Eintrag schon. In einer Tabellenzelle bekommt der Knopf dazu die Klasse
`row-button`; sie macht jeden `IconButton` klein genug für eine Zeile.

## Karte am Fensternamen: `titleCard`

Was man nur ab und zu wissen will, muss nicht dauernd im Fenster stehen. `WorkspacePanel.titleCard()` gibt den Inhalt
einer Karte, die unter dem Fensternamen aufklappt, solange die Maus dort oder auf der Karte ruht. Sie wird bei jedem
Öffnen neu gefragt; `null` heißt nichts. Dahinter steht `HoverIntent`: öffnet nach der eingestellten Tooltip-Wartezeit,
überbrückt den Weg vom Auslöser zur Karte und schließt, wenn die Maus beides verlassen hat. Für alles andere, das nur
unter der Maus aufgehen soll, ist es ebenfalls gedacht (Karte eines Landes auf der Weltkugel).

## Eines auswählen: `ChoiceMenu`

Dropdown, das die aktuelle Wahl zeigt. Fehlen die Daten zu einem Eintrag, wird er mit `setAvailable` ausgegraut und nennt
den Grund. Der Wunsch bleibt gemerkt und gilt wieder, sobald es geht.

```java
ChoiceMenu<Scope> menu = new ChoiceMenu<Scope>("Welche Nachrichten").add(Scope.ALL, "Alles").add(Scope.MINE, "Meine Werte");
menu.entries(topics.stream().map(topic -> new ChoiceMenu.Entry<>(topic, topic.label(), "3 neu", topic.describe())).toList());
menu.commands(List.of(follow, cancel));      // „Thema verfolgen …“, „„Zinsen“ abbestellen …“
menu.setOnChosen(this::choose);
```

- `entries`: Einträge, die kommen und gehen, etwa eigene Listen des Nutzers. Sie stehen unter den festen. Eine offene Liste
  ändert sich nicht unter der Maus. Verschwindet der gewählte Eintrag, gilt der erste mögliche.
- `commands`: was man hier sonst noch tun kann, am Ende der Liste.
- Zugeklappt steht nur der Name da, ohne die Anzahl, und nach 28 Zeichen gekürzt (`setLongest`); der Tooltip nennt ihn
  ganz.

## Neben jedem Eintrag etwas sagen: `NotedComboBox`

Eine `CompactComboBox`, deren offene Liste rechts neben jedem Eintrag ein paar Worte zeigt, etwa wie viel an einem Handelsplatz
gehandelt wird. Zugeklappt steht nur der Name da, und die Auswahl wird davon nicht breiter. Findet sie in einer Titelzeile
keinen Platz, zeigt das Menü „⋯“ dasselbe.

```java
venues.lookedAtProperty().addListener((o, before, looking) -> listen());      // nur dann nachsehen, wenn jemand hinsieht
venues.notesProperty().set(Map.of(xetra, new Note("49.567 Stück", false), hamburg, new Note("geschlossen", true)));
```

`faded` macht einen Eintrag blasser, wählen kann man ihn trotzdem.

## Mehreres auswählen: `MultiChoiceMenu`

Ein Dropdown mit Haken, das offen bleibt, solange man wählt, und die Auswahl im Klartext zeigt („USA, Deutschland“, bei
allen „Alle Märkte“). Der letzte Haken lässt sich nicht wegnehmen, eine leere Auswahl gibt es also nicht. Für genau eine
Wahl gibt es `CompactComboBox` und `ChoiceMenu`.

```java
var markets = new MultiChoiceMenu<Market>("Wo gesucht wird", "Alle Märkte").add(Market.USA, "USA").add(Market.GERMANY, "Deutschland");
markets.setChosen(profile.markets());
markets.setOnChosen(chosen -> …);
```

Für einen Filter mit vielen Einträgen gibt es `narrowing()`: Kein Haken heißt dann „alles“, und der Nutzer hakt an, was er
sehen will, statt alles andere abzuwählen. Der erste Eintrag nimmt alle Haken weg, `divide()` setzt eine Trennlinie.
`group(titel, einträge)` hängt eine zweite Auswahl als Untermenü an und darf jederzeit neu gerufen werden: Ist die Liste
gerade offen, kommen die neuen Einträge, sobald sie zugeht. Was `setChosen` nennt, bevor es den Eintrag gibt, bleibt
vorgemerkt.

Damit ein Berater eine solche Auswahl liest und einstellt („Zinsen, Unternehmen“, „nur Zinsen“, „Zinsen aus“), nennt das
Fenster sie einmal: `AdvisorMay.choose(themes, themes::choices)`.

In allen Menüs heißt ein eckiges Kästchen „mehrere möglich“ und ein runder Punkt „genau eins“.

```java
var themes = new MultiChoiceMenu<String>("Welche Themen", "Alle Themen").narrowing().add("Zinsen", "Zinsen").add("Chips", "Chips");
```

## Reiter: `TabPane` und `TabRow`

Reiter sehen in jedem Fenster gleich aus: flach wie die Ansichten in „Unternehmen“, der vordere getönt, ohne Kante zu dem,
was darunter steht. Das kommt aus `aitrader.css`, ein Fenster gestaltet seine Reiter nicht selbst.

- **Feste Reiter** (immer dieselben, etwa in den Einstellungen): ein gewöhnliches `TabPane`.
- **Reiter, die der Nutzer öffnet und schließt**: `TabRow`.
- **Feste Ansichten, die ein eigenes Fenster bekommen können**, wie in „Unternehmen“: eine eigene Zeile auf Grundlage von `TabStrip`.

```java
TabRow row = new TabRow("Suchen").setOnShow(this::show).setOnClose(this::close).setOnNew(this::open);
row.show(List.of(new TabRow.Tab("1", "Arvenix Systems", "ARVX", chain), new TabRow.Tab("2", "Demo Industrie AG", "DEMOA1", null)), "1");
```

Die Zeile zeigt nur, was `show` ihr gibt, und meldet Klicks; was dann gilt, sagt das Fenster mit dem nächsten `show`. Wird es
eng, stehen hinten zuerst die Kurznamen, vorn zuletzt; was dann noch keinen Platz hat, steht in einer Liste am Ende. Der
vordere Reiter bleibt immer zu sehen. `lead` ist das, was vor dem Namen steht, etwa die Kette. `setMore` ergänzt das
Rechtsklickmenü. Ist nur ein Reiter offen, hat er kein Kreuz.

- **Reiter mit je einem Wertpapier und einer Kette** (Fenster mit `PanelKind.tabbed()`): `WindowTabs` füllt die Zeile fertig aus.

```java
WindowTabs tabs = new WindowTabs(state.panelId(), workspace, context);
layout.setTop(tabs.row());      // beim Schließen des Fensters: tabs.close()
```

Namen, Ketten, Plus, Kreuz, Rechtsklickmenü mit den Farben und der Neustart kommen damit von selbst. Ein Klick auf die Kette löst den Reiter,
der nächste verknüpft ihn wieder. Was der vordere Reiter zeigt, hört das Fenster wie immer über `selectionChanged`; welcher es ist, sagt
`PanelState.tab()` in `apply`. Ein Reiter über einen Schein heißt wie die Aktie dahinter. Die Regeln stehen unter
[Verknüpfung der Fenster](../architecture/workspace-and-commands.md#verknüpfung-der-fenster).

**Mit der Maus bewegen.** Jede Zeile, die von `TabStrip` erbt, kann das: Reiter umordnen, herausziehen und in ein anderes Fenster legen.
Sie sagt dafür nur, welche Reiter sie hat (`order`), wie sie heißen (`label`) und wo sie stehen (`place`). Das Fenster gibt sie mit
`WorkspacePanel.tabStrip()` her; Griff, Ziele, Rechtsklick und Tasten kommen dann von selbst. Was ein Fenster sonst noch dafür braucht,
steht unter [Reiter herausnehmen](reiter.md#im-code).

## Formular in Spalten: `FieldGrid`

Viele Felder untereinander und nebeneinander, ohne dass etwas schief steht: die Namen in einer Spalte, daneben die Felder,
alle gleich breit. Ein breites Fenster zeigt bis zu vier solche Spalten, ein schmales eine; gelesen wird von oben nach unten.

```java
FieldGrid form = new FieldGrid();
form.add("Emittent", issuer);
form.add("Basispreis", FieldGrid.range(from, to));      // zwei Felder mit „bis“ dazwischen, zusammen so breit wie eines
form.add("Spread in %", "Spread", FieldGrid.beside(sign, value));   // das Lexikon kennt den Begriff unter „Spread“
```

Zwei Formulare untereinander, von denen das zweite zugeklappt sein kann, stehen mit `first.alignWith(second)` in denselben
Spalten. Gleich lautende Lexikonbegriffe erklären sich beim Überfahren des Namens von selbst.

## Ruhe, wenn niemand hinsieht: `OnScreen`

Eine Ansicht im Hintergrund gehört nicht zum Fenster: `PerspectiveHost` hebt sie auf und setzt sie beim Umschalten unverändert
wieder ein, so lange ist `getScene()` dort null. Nicht gewählte Reiter und zugeklappte Teile bleiben im Fenster und sind nur
verdeckt. Was dort von selbst zeichnet oder sich bewegt, kostet mit jedem Bild Zeit, und die fehlt dem Fenster, das der Nutzer
gerade bedient. Deshalb gilt: Wer selbst zeichnet, blinkt oder regelmäßig nachfragt, tut das nur, solange er zu sehen ist.

```java
OnScreen.follow(this, seen -> { if (seen) pulse.play(); else pulse.stop(); });   // meldet Kommen und Gehen
if (OnScreen.seen(this)) pulse.play();                                           // der Stand jetzt
```

Ein Fenster, das alles neu schreibt, sobald es etwas Neues gibt, tut das über `WhenSeen`: sofort, wenn man es sieht, sonst
einmal, wenn es wieder ins Bild kommt, egal wie oft es bis dahin verlangt wurde. Nach der Anmeldung meldet sich jede Quelle
mehrmals; ohne das schreiben alle Fenster für niemanden, und das sichtbare wartet auf sie.

```java
private final WhenSeen writing = new WhenSeen(this, this::write);   // writing.run() statt write(), in close() writing.forget()
```

Daten dürfen weiter ankommen, nur das Bild wartet. Ein Diagramm, das über `chart.FramePaint` zeichnet, braucht nichts weiter:
Verdeckt zeichnet es gar nicht, und sobald es zu sehen ist, einmal mit dem neuesten Stand.

## Farbe, die mit dem Kurs wechselt: `StyleSwitch`

Jede Änderung an `getStyleClass()` lässt JavaFX alle Regeln für den Knoten und alles darin neu suchen, auch wenn am Ende dieselbe
Farbe herauskommt. Erst wegnehmen, dann wieder setzen heißt: zweimal bei jedem Kurs.

```java
StyleSwitch.move(change, percent);                            // grün über null, rot darunter, bei null keine Farbe
StyleSwitch.choose(row, "urgent", "urgent", "calm", "done");  // eine aus einer Gruppe, null für keine davon
StyleSwitch.set(row, "chosen", chosen);                       // eine für sich, an oder aus
```

Alle drei fassen den Knoten nur an, wenn sich wirklich etwas ändert, und dann ein einziges Mal.

Aus demselben Grund bekommt kein Fenster einen Schatten über `-fx-effect`: Damit wird bei jedem neuen Kurs das ganze Fenster
gezeichnet und weichgerechnet. Der Schatten von `.tool-window` und `.panel-frame` besteht aus weichen Rändern im Hintergrund. Für
kleine Karten, die nur kurz erscheinen, ist `-fx-effect` in Ordnung.
