# Berater zeigen im Programm

Ein Berater (ein Modell im Programm oder ein Assistent von außen über MCP) kann jedes Fenster öffnen, lesen,
bedienen und darin etwas einrahmen, wie bei einer Präsentation. Die Werkzeuge stehen in derselben
`DeskToolbox` wie `desk_screenshot` und `desk_state`.

## Werkzeuge

| Werkzeug | Wirkung |
|---|---|
| `view_list` | Perspektiven, offene Fenster der aktiven Perspektive und die Fensterarten, die sich öffnen lassen |
| `view_open(kind, instrument?)` | öffnet ein Fenster oder holt es nach vorn; ein Chart desselben Werts wird nicht doppelt geöffnet. Auch Handelsplan, Strategien und Rücksetzer gehen zu einem Wertpapier auf. Mit dem Namen einer Perspektive wechselt es dorthin |
| `view_window(panel, action, tab?, into?)` | schließen, maximieren, wiederherstellen, minimieren; „herauslösen“ gibt einem Reiter ein eigenes Fenster, „zurücklegen“ legt ihn in ein anderes, siehe [Reiter herausnehmen](../oberflaeche/reiter.md) |
| `view_read(panel, rows?, from?, containing?)` | Einstellungen mit ihren Wahlmöglichkeiten, Knöpfe und Menüs, Tabellen zeilenweise, Texte, und was das Fenster malt (z. B. erkannte Muster mit Id) |
| `view_set(panel, setting, value)` | stellt eine Einstellung wie der Nutzer: Auswahl, Filtertext, Datum, Schalter, Reiter; „leer“ leert ein Feld. Die Antwort sagt, was daraus geworden ist, siehe [Was aus einer Eingabe wird](#was-aus-einer-eingabe-wird) |
| `view_press(panel, button)` | rahmt einen Knopf ein und drückt ihn, aber nur, wenn das Fenster ihn freigegeben hat (`AdvisorMay.press`) |
| `view_point(panel, target, table?, select?)` | holt das Fenster nach vorn, rollt das Ziel in Sicht und rahmt es ein |
| `view_point_end` | nimmt den Rahmen weg |
| `view_steps(title, steps)` | zeigt mehrere Handgriffe in einem Zug: je Schritt ein Satz und das, was dabei geschieht, siehe [In mehreren Schritten](#in-mehreren-schritten) |

`programm` als `panel` ist das Hauptfenster selbst: Menü, Suche, Perspektiven, Seitenleisten, Statusleiste.
`einstellungen` sind die Einstellungen, siehe [Fenster neben der Arbeitsfläche](#fenster-neben-der-arbeitsfläche).

| Werkzeug | Wirkung |
|---|---|
| `whiteboard_draw`, `whiteboard_read`, `whiteboard_erase` | zeichnet auf dem [Whiteboard](whiteboard.md), liest es und entfernt eigene Elemente |
| `chart_read(panel, candles?)` | Intervall und Spanne der Kerzen, Indikatoren (auch die wählbaren), Zeichnungen mit Id und Urheber, Zeichenwerkzeuge, Hervorhebungen, auf Wunsch die letzten Kerzen |
| `chart_draw(panel, tool, points, text?, colour?, dash?, extend?)` | zeichnet mit einem Zeichenwerkzeug des Charts; Anker als `Zeit Kurs; Zeit Kurs` |
| `chart_erase(panel, drawings)` | löscht Zeichnungen: eigene frei, die des Nutzers nach dessen Einstellung |
| `chart_indicator(panel, indicator, show?, parameters?)` | blendet einen Indikator ein (fügt ihn nötigenfalls hinzu) oder aus |
| `chart_compare(panel, with?, show?)` | stellt in Prozent daneben, was `with` nennt: `index`, `branche`, `basiswert` oder ein Name, eine WKN, eine ISIN; sagt, was jeder Kurs seit dem Anfang des Bildes gemacht hat und wer besser lief. Ohne `with` nur lesen, mit `show=false` wieder wegnehmen |
| `chart_highlight(panel, pattern, colour?)` | lässt alle Muster einer Art in einer Neonfarbe leuchten |
| `chart_highlight_end(panel, highlight?)` | nimmt eine Hervorhebung oder alle wieder weg |

Ziel von `view_point` ist eines davon:

- die Id eines gemalten Elements (Muster, Kachel, Handelsplatz),
- eine Zeilennummer oder Worte einer Zeile; `Zeile 2 > Kurs` ist eine einzelne Zelle,
- der Name einer Einstellung, eines Knopfs, eines Reiters oder einer Spalte,
- ein Weg in ein Menü: `Optionen > Drucken`, `Chart-Einstellungen > Intervall`, `Zeile 2 > Rechtsklick > Chart öffnen`.
  Das Menü geht auf, der Eintrag ist markiert, ausgewählt wird nichts; es schließt sich mit dem Rahmen.
  Der Name des Eintrags allein reicht auch: `Nebeneinander` findet den Weg `Menü > Fenster anordnen > Nebeneinander`,
- was in einem Auswahlfeld oder Menü zur Wahl steht, z. B. „Limit“: eingerahmt ist dann das Feld „Ordertyp“,
- ein Wort aus den Texten des Fensters.

Gibt es das Ziel nicht, nennt die Antwort, was ähnlich heißt. Die Antwort nennt auch, was das Programm selbst zu dem Ziel erklärt (Tooltip, Begriff aus dem Lexikon). So kann ein
Berater ein Bedienelement erklären, das er nicht kennt.

### Was aus einer Eingabe wird

Viele Fenster rechnen erst, wenn eine halbe Sekunde nichts mehr getippt wird. `view_set` und `view_press` warten deshalb, bis
das Fenster fertig ist, und lesen dann nach, was im Feld steht: aus „70“ wird „70 € (+10 %)“. Lehnt das Fenster den Wert ab,
stellt `view_set` den alten zurück und sagt warum. Ablehnen heißt: Das Feld trägt `refused`, `invalid` oder `wrong` als
Stilklasse oder Pseudoklasse, oder es sagt den Grund mit `AdvisorMay.refuses(feld, grund)`.

## Wer die Werkzeuge benutzt

- Ein Assistent von außen über MCP (der Forschungsberater): alle Werkzeuge der `DeskToolbox`.
- Die Modelle im Programm (Politik, Handel, auch das gründliche zweite Modell): `OpenAiCompatibleAdvisorModel`
  bietet ihnen dieselbe Toolbox an und führt ihre Aufrufe aus, bis zu zehn Runden je Antwort. Ausgenommen sind
  die Werkzeuge für den Assistenten von außen (`advisor_say`, `advisor_asked`, `work_wait`, `work_done`) und
  `desk_screenshot`, weil diese Modelle kein Bild ansehen (`Staff.offered`). Kurse, Nachrichten und Depot liest
  ein Berater so aus den Fenstern; `AdvisorBrief` sagt ihm das nur, wenn die Werkzeuge wirklich angeboten sind.
  Ein Werkzeug, das scheitert, meldet dem Modell den Grund in Worten.

## Fenster neben der Arbeitsfläche

Die Einstellungen sind kein Fenster der Arbeitsfläche, und was darin getippt wird, geht keinen Berater etwas an. Sie sind ein
`GuidedWindow`: Ein Berater liest, was sich dort einstellen lässt (`view_read` mit `einstellungen`, auch wenn sie zu sind),
und zeigt die Stelle (`view_point`, `view_steps`). Eintragen, drücken und speichern kann nur der Nutzer.

- **Finden**: mit dem Weg („Meldungen > Ton“) oder mit eigenen Worten („Finnhub“, „wo trage ich den Schlüssel ein“).
- **Zeigen**: Die Einstellungen öffnen sich neben dem Programm statt davor, lassen das Beraterfenster frei und schlagen die
  richtige Seite auf. Zeigt der Berater danach etwas auf der Arbeitsfläche, gehen sie von selbst zu, solange der Nutzer
  nichts darin getan hat. Hat er das, schließt nur er sie, und gespeichert wird nur, woran er etwas getan hat.
- **Verschweigen**: Was in einem Feld steht, kommt nie heraus. Was ein Schalter oder eine Auswahl anzeigt, nur auf Seiten,
  die das erlauben (`SettingsPage.told()`), siehe [Einstellungsfenster](settings-window.md#was-ein-berater-davon-weiß).

Ein weiteres solches Fenster meldet sich mit `Stagehand.get().guide(…)` an.

## Dasselbe aus dem Programm heraus: `Stagehand`

Die Werkzeuge `view_*` sind nur die Hülle um `demo.ui.fx.present.Stagehand`. Wer im Programm etwas öffnen, stellen oder
zeigen will, ohne dass ein Modell beteiligt ist (die Trading-Schule, eine geführte Einrichtung), ruft es direkt:

```java
Stagehand hands = Stagehand.get();
String chart = hands.open("chart", "Demo Bank AG");        // gibt die Fenster-Id
String before = hands.value(chart, "Zeitraum").orElse(""); // zum Zurückstellen
hands.set(chart, "Zeitraum", "1 Jahr");
hands.point(chart, "Chart-Einstellungen > Intervall", "");
hands.missing(chart, "Kopf-Schulter");                     // leer, wenn es das gibt, sonst der Grund in Worten
hands.selected("news", "");                                // die gewählte Zeile
hands.window("news");                                      // die Id, solange das Fenster zu sehen ist
```

- Ein Fenster meint man mit seiner Id oder, solange nur eines seiner Art offen ist, mit der Art. `programm` (auch `main`)
  ist das Hauptfenster.
- Was öffnet, stellt oder zeigt, wartet, bis es zu sehen ist, und gehört deshalb auf einen eigenen Thread, nie auf den
  JavaFX-Thread. Nachsehen (`value`, `selected`, `missing`, `window`) geht von überall.
- Im Hauptfenster tippt `set` in die Suche oben Buchstabe für Buchstabe und wartet, bis die Treffer erscheinen:
  `hands.set("programm", "Name, Symbol, ISIN oder WKN", "Siem")`. So sieht der Nutzer zu, statt vor einem fertigen Ergebnis zu stehen.
- Zurückstellen geht ohne Warten: `putBack(fenster, einstellung, wert)`. Was das Fenster daraus lädt, will dann niemand sehen.
- Was nicht geht, sagt eine `IllegalArgumentException` in Worten für den Nutzer. `missing`, `missingSetting` und
  `missingButton` prüfen dasselbe vorher, ohne etwas zu rahmen oder zu ändern. So findet ein Test, dass ein Fenster
  umgebaut wurde und eine Lektion ins Leere zeigt.
- Die Grenzen unten gelten hier genauso.

## In mehreren Schritten

Ein Ablauf (`Walkthrough`) ist eine Liste von Schritten (`Step`): ein Satz, dazu beliebig viele Handgriffe (`Move`: öffnen,
schließen, stellen, drücken, wählen, einrahmen, ein anderes Werkzeug, eigener Code) und worauf der nächste Schritt wartet
(`Until`). Er ist nur Daten. `WalkthroughPlayer` spielt ihn ab, immer nur einen; ein neuer beendet den laufenden.

```java
Walkthrough tour = new Walkthrough("Zeitraum umstellen", List.of(
        Step.of("Das ist der Chart.", Move.open("chart", "Demo Bank AG")),
        Step.of("Hier stellst du den Zeitraum um.", Move.set("chart", "Zeitraum", "6 Monate")),
        Step.of("Jetzt du: Nimm ein Jahr.", Move.point("chart", "Zeitraum")).until(Until.stands("chart", "Zeitraum", "1 Jahr"))));
WalkthroughPlayer player = new WalkthroughPlayer(tour, Narrator.aloud(voice, whose)); // oder Narrator.silent()
StepCard.show(player);                                                                // die Karte neben dem Rahmen
player.onChange(now -> …);                                                            // Schritt, Text, Stand, Wartezeit
player.start();                                                                       // next, back, pause, resume, end
```

- **Takt**: `Until.said()` geht weiter, wenn der Satz gesprochen ist, ohne Stimme nach der Zeit, die man zum Lesen braucht.
  `click()` und `told()` warten auf „Weiter“ des Nutzers oder des Programms, alle anderen auf das, was der Nutzer in den
  Fenstern tut: ein Fenster öffnen, eine Einstellung stellen, eine Zeile wählen, einen Knopf drücken, `when(…)` für den Rest.
  Einen Wert versteht der Ablauf wie `view_set`: Der Anfang einer Auswahl genügt, 0,5 und 0,50 sind dasselbe. Gibt es den Wert
  nicht, sagt er das vor dem Satz. Schließt der Nutzer die Einstellungen, in denen er etwas tun sollte, geht es weiter.
- **Ohne Stille**: Auf ein Fenster, das nur geöffnet und eingerahmt wird, wartet der Satz höchstens gut eine Sekunde; der Rest
  darf währenddessen nachladen. Wird im selben Schritt darin gearbeitet, wartet der Ablauf bis zu sechs Sekunden, bis alles da ist.
- **Alles auf einmal**: Satz, Stimme, Karte und Rahmen wechseln im selben Augenblick. Bis das Nächste gefunden und in Sicht
  gerollt ist, bleiben Satz und Rahmen des vorigen Schritts stehen. Muss erst ein Fenster aufgehen, kommt der Satz sofort und der
  alte Rahmen geht; der neue folgt, sobald das Fenster da ist. `SHOWING` heißt also bei einem offenen Fenster: Der Rahmen steht.
- **Mit Geduld**: Weiter, zurück, anhalten und beenden gehen jederzeit, auf der Karte oder aus dem Programm. Während eines
  Ablaufs bleibt der Rahmen stehen, wenn der Nutzer klickt.
- **Was es nicht gibt**: Ein Handgriff ohne Ziel wird ausgelassen und steht mit Grund in `problems()`; mit
  `stopAtProblem(true)` endet der Ablauf dort, bevor der Satz gesagt ist. `Walkthrough.problems()` prüft einen Ablauf vorher,
  ohne etwas zu sagen oder zu rahmen, etwa in einem Test.
- **Die Karte** (`StepCard`) steht neben dem Rahmen, nie auf ihm, und meidet offene Menüs, die Treffer der Suche, die
  Hinweiskarten und das Beraterfenster. Ist das Fenster kaum breiter als sie, etwa eine Liste in der Seitenspalte, steht sie
  daneben und nicht darauf. Lassen die Einstellungen auf einem kleinen Bildschirm nur einen Streifen des Programms frei, wird
  sie so schmal wie der Streifen. Der Nutzer
  kann sie wegschieben, Esc beendet. Wer den Ablauf spielt, kann je Schritt etwas Eigenes daraufstellen, etwa ein Bild oder
  eine Frage: `StepCard.show(player, now -> knoten)`. Geht der Rahmen, bleibt sie, wo sie steht. Ist gar kein Fenster offen, kann
  sie mit dem Bild dessen, der spricht, zur Tafel in der Mitte werden: `StepCard.showBeside(player, knoten, now -> sprecher)`.

### `view_steps`: ein Berater zeigt etwas in Schritten

Jeder Schritt ist ein flacher Eintrag mit den Namen, die das Modell von den anderen Werkzeugen kennt (`StepScript`): `say`
und dazu `window`, `instrument`, `set` und `value`, `press`, `select`, `point`, `table`, `tool` und `arguments`. Mit
`user` macht der Nutzer den Handgriff selbst: Er wird eingerahmt, und der nächste Schritt wartet darauf. `panel`, `setting`,
`button`, `row` und `target` gelten auch, denn so heißt dasselbe bei den anderen Werkzeugen.

Der Aufruf gehört zur Antwort des Beraters. `AdvisorTelling` ist die Antwort, die gerade gegeben wird: Das Werkzeug schreibt
jeden Satz hinein, sobald sein Schritt beginnt, also steht er in der Sprechblase und wird vorgelesen wie jeder andere. Wer
vorliest (das Beraterfenster oder das Telefonat), meldet sich dort als `Reader`; daran sieht der Ablauf, wann der Satz zu
Ende ist, und beim Überspringen verstummt die Stimme. Liest niemand vor, zählt die Lesezeit. Das Werkzeug antwortet erst,
wenn alles gezeigt ist, und sagt dem Modell, was übersprungen, beendet oder nicht gefunden wurde. Fragt der Nutzer
dazwischen etwas, endet der Ablauf und der Berater antwortet darauf.

Ein Assistent von außen kann auf ein Werkzeug nicht minutenlang warten: Für ihn läuft der Ablauf allein weiter, zum Lesen
auf der Karte, und `view_steps` ohne `steps` sagt, wie weit er ist und am Ende, wie er ausging.

## Wie ein Fenster dazu kommt

Nichts, in den meisten Fällen. `PanelReader` liest ein Fenster aus dem, woraus es gebaut ist: Tabellen, Listen
und Bäume werden Zeilen aus Text (so wie sie auf dem Bildschirm stehen, auch herausgerollte Zeilen und Spalten, für
die gerade kein Platz ist), Auswahlfelder, Text- und Datumsfelder, Schalter, Auswahlmenüs, aufklappbare Bereiche und
Reiter werden Einstellungen, Knöpfe, Links und Befehlsmenüs lassen sich nennen und zeigen. Zeigt ein Berater auf eine
Spalte, für die kein Platz ist, nimmt sie in einem schmalen Fenster den Platz weniger wichtiger ein, bis der Rahmen geht.
Eine Tabelle, die der Nutzer seitlich rollt (Depot, Aufträge), rollt zu ihr, bis die ganze Spalte neben der ersten zu sehen ist.

Ein Bedienelement heißt so, wie der Nutzer es liest (`Captions`): nach der Beschriftung davor oder darüber, auch
„Laufzeit bis“ für das zweite Datum einer Zeile; sonst nach der ersten Zeile seines Tooltips, seinem Platzhalter oder
seiner Id. Ein `setAccessibleText` geht allem vor. Ein neues Fenster ist damit ohne eigenen Code lesbar und bedienbar. Es braucht nur:

1. **Beschriftung oder Tooltip an jedem Bedienelement.** Was weder das eine noch das andere hat, versteht auch der
   Nutzer nicht. Wo die Beschriftung etwas anderes meint, gibt `setAccessibleText` den Namen. Dasselbe gilt für Tabellen:
   Steht keine Überschrift direkt darüber und hat das Fenster mehrere, nennt `setAccessibleText`, was in ihr steht. Eine
   Reihe von Knöpfen, von denen einer gedrückt ist, heißt nach der Beschriftung davor oder mit
   `AdvisorMay.name(gruppe, "Karte zeigt")`.
2. **`AdvisorMay.press(knopf)` an jedem Knopf, der nur holt, rechnet oder blättert** (Suchen, Neu laden, Tag zurück).
   Ein Berater kann dann eine Suche von den Kriterien bis zum Ergebnis vorführen. Nie an einem Knopf, der eine Order
   sendet, ändert oder streicht, etwas des Nutzers löscht oder das Programm umstellt.
3. **`AdvisorMay.open(knopf, menü)` an einem Knopf, der ein eigenes Kontextmenü öffnet.** Dann kann der Berater sagen,
   was darin steht, und es zum Zeigen öffnen. Füllt sich das Menü erst beim Öffnen, übergibt man eine Funktion, die
   die Einträge liefert. `MenuButton` und `ValueChip` gehen von selbst.
4. **`AdvisorMay.choose(knopf, einträge)` an einem Knopf, in dessen Menü genau eines gewählt ist.** Er wird damit eine
   Einstellung wie eine Auswahlliste.
5. **`AdvisorMay.pick(liste, was)` an einer Liste, in der erst der Klick etwas auslöst und nicht schon die Auswahl.**
   Listen, die andere Fenster steuern, haben das mit `ListPick` von selbst: Wählt ein Berater oder eine Lektion eine Zeile,
   geht ihr Wert wie beim Doppelklick des Nutzers an alle verknüpften Fenster, nur öffnet sich dabei kein Chart.
6. **`AdvisorMay.refuses(feld, grund)` an einem Feld, das nicht alles annimmt.** Der Berater erfährt dann in deinen Worten,
   was daran nicht stimmt, und kann es richtigstellen.
7. **`setAccessibleRole(AccessibleRole.LIST_ITEM)` an jeder Karte, wenn das Fenster seine Zeilen als Karten zeichnet**, wie
   die Positionsüberwachung. Karten lesen sich dann wie die Zeilen einer Tabelle, `Zeile 2` zeigt auf die zweite, und
   Auswählen wirkt wie ein Klick darauf.

Jedes Fenster mit Wertpapier hat zwei Einstellungen in der Titelleiste, um die es sich nicht kümmern muss:
„Verknüpfung“ (die Kette) und „Instrument“ (das Kürzel, `InstrumentTitle`). `view_set` mit „Instrument“ nimmt Name, WKN
oder ISIN und löst wie beim Nutzer die Verknüpfung, siehe
[Verknüpfung der Fenster](workspace-and-commands.md#verknüpfung-der-fenster).

Gleich benannte Knöpfe unterscheidet die Überschrift des Teils, in dem sie stehen: „Karte verschieben (Ideen)“. Als
Überschrift gilt ein `Label` ganz oben oder in der obersten Zeile, dessen Stilklasse `title` oder `heading` enthält. In einer
Tabellenspalte ohne Überschrift ist ein Zeichen mit Tooltip ein Knopf in jeder Zeile („Im Chart ansehen“); sagt der Tooltip
zuerst, wie es steht, und dann `Klick: …`, ist das Zeichen ein Wert der Zeile („Wird beobachtet“).

`PanelReaderTest` zeigt an einem erfundenen Fenster, was daraus wird. **`EveryWindowTest` prüft jedes Fenster des Programms**,
auch ein neues, ohne dass es jemand einträgt: Es muss sich öffnen und etwas Lesbares zeigen, und jede Einstellung, jeder Knopf
und jede Tabelle braucht einen Namen, der ein Name ist (keine Id, kein Zeichen, keine Adresse) und zu genau diesem Element
führt. Zeigt ein Berater darauf, muss der Rahmen zu sehen sein: Was in einem Fenster auch in voller Größe über den Rand
hinausragt, erreicht auch der Nutzer nicht. Dazu muss jedes Thema der Werkzeuge beschrieben sein, siehe
[Themen](desk-tools.md#ein-neues-werkzeug). Schlägt er fehl, steht in der Meldung, was wo fehlt und welche Zeile es behebt.

Kennwortfelder werden nie gelesen, genannt oder gestellt.

Nur was ein Fenster selbst malt, muss es selbst sagen: `WorkspacePanel.presentable()` liefert ein
`Presentable` mit

- `items()`: was sich benennen und zeigen lässt (Id und Text),
- `show(id)`: bringt es in Sicht und markiert es auf die Art des Fensters; liefert die Fläche für den Rahmen,
- `release()`: nimmt die Markierung zurück,
- `choices()`: Einstellungen, die nicht als Bedienelement auf der Fläche liegen (beim Chart Zeitraum, Intervall
  und Darstellung, die im Einstellungsmenü stehen), und in `where`, worauf man zeigt, wenn jemand fragt, wo das geht.

Der Chart ist das erste Beispiel (`ChartPresentation`): Seine Elemente sind die erkannten Muster. `show`
verschiebt den Ausschnitt, bis das Muster ganz zu sehen ist, und zeichnet dessen Linien wie unter der Maus. Welche
Muster der Chart sucht und ob der Nutzer sie ausgeblendet hat, bleibt unberührt.

## Im Chart zeichnen, Indikatoren schalten, Muster leuchten lassen

`ChartTools` (registriert aus `ViewTools.register`) arbeitet auf dem Chart eines Fensters
(`ChartPresentation.view()`).

- **Zeichnen**: `chart_draw` legt eine `Drawing` mit den Werkzeugen der `DrawingTools`-Registry an, also mit
  jedem Werkzeug, das auch der Nutzer hat. Sie trägt das Attribut `by=advisor` (`DrawingLayer.byAdvisor`), wird
  wie jede Zeichnung je Wert gespeichert, und der Nutzer kann sie verschieben, umfärben und löschen. Eine
  waagerechte Linie nimmt einen Kurs allein, eine senkrechte eine Zeit allein.
- **Indikatoren**: Einblenden fügt hinzu, was fehlt (`HistoricalChartView.showIndicator`); Ausblenden versteckt
  nur (`setIndicatorHidden`), das Kästchen oben links bleibt, ein Klick holt den Indikator zurück.
- **Leuchten**: `GlowLayer` hält die Hervorhebungen eines Charts. Eine Hervorhebung nennt Musterarten, nicht
  einzelne Funde: `HistoricalChartView.recomputeGlow` sucht sie mit jeder neuen Kerze selbst in den Kerzen, also
  unabhängig davon, welche Muster der Chart zeigt oder ob der Nutzer sie ausgeblendet hat. Formationen leuchten
  entlang ihrer Linien, Kerzenmuster als Rahmen um ihre Kerzen; gezeichnet wird in mehreren Strichen vom
  breiten, blassen Hof zum hellen Kern (kein Effekt-Filter), und eine neue Hervorhebung blendet in 0,6 s auf.
  Jede Hervorhebung bekommt die nächste freie Farbe aus `GlowLayer.NEON` (Türkis, Pink, Gelb, Violett, Orange,
  Blau, Limette, Weiß; kein Grün und kein Rot, die gehören den Kerzen), oder die, die der Berater nennt. Das
  Werkzeug nennt dem Berater die Farbe, damit er „die türkisen“ sagen kann. Hervorhebungen werden nicht
  gespeichert und enden mit dem Wechsel des Werts.
- **Wegnehmen**: der Berater mit `chart_highlight_end`, der Nutzer per Rechtsklick auf ein leuchtendes Muster
  (`HistoricalChartView.glowMenu`): nur dieses, die ganze Hervorhebung, oder alle.

### Stufen

Zeigen ist frei: zeichnen, hervorheben, Hervorhebungen wegnehmen, Indikatoren ein- und ausblenden und eigene
Zeichnungen löschen braucht keine Rückfrage. Etwas wegnehmen, das der Nutzer gemacht hat, ist eine Stufe
darüber (`AdvisorRights`): Für seine Zeichnungen wählt der Nutzer unter Einstellungen, Reiter „Berater“,
zwischen „Nie“, „Nach Rückfrage“ (Standard) und „Immer“. Bei „Nach Rückfrage“ erscheint ein Dialog; ohne
Antwort binnen 90 Sekunden bleibt alles stehen. Das Werkzeug sagt dem Berater, was gelöscht wurde und was nicht.

## Der Rahmen

`Spotlight` zeichnet überall denselben bernsteinfarbenen Rahmen, immer nur einen. Er folgt seinem Ziel nach
jedem Layout, endet an der Kante des Fensters, und er verschwindet, wenn der Berater auf etwas anderes zeigt
oder der Nutzer in dem Fenster eine Maustaste drückt. Während eines Ablaufs in Schritten bleibt er dabei stehen.
Das Fenster bleibt dabei an seinem Platz; nur eines, das über den Rand des Schreibtischs hinausragt, rückt so weit herein.
Liegt ein anderes Fenster über dem Ziel, ist der Rahmen nicht zu sehen, bis das Ziel wieder vorn liegt.

Liegt das Ziel in einem `ScrollPane` außerhalb des sichtbaren Teils, rollt das Fenster von selbst dorthin (`InView`), auch durch
ineinander liegende. Was ganz zu sehen ist, bleibt, wo es ist; was außerhalb lag, kommt auf ein Viertel der Höhe, damit auch zu
sehen ist, was darunter steht, und nie hinter Knöpfe, die über der Unterkante liegen wie der Orderknopf. Sobald der Nutzer selbst
rollt, klickt oder tippt, bleibt das Fenster, wo er es haben will. Ein Fenster muss dafür nichts tun. `view_point` sagt dem Berater,
ob die Stelle weiter oben oder unten stand, und auch, wenn sie trotz allem nicht zu sehen ist und was dagegen hilft.

## Grenzen, mit Absicht

- Ein Berater drückt nur Knöpfe, die ein Fenster freigegeben hat. Jeden anderen zeigt er, und der Nutzer drückt.
- Aus einem Menü wählt er nie etwas aus, er zeigt nur den Weg.
- Das Orderfenster und das Beraterfenster werden gezeigt und gelesen, aber nicht bedient
  (`Stagehand.operable`), was immer darin freigegeben wäre. Damit kann kein Werkzeug hier eine Order aufgeben, ändern
  oder streichen.
- Im Hauptfenster (`programm`) drückt er keinen Knopf.

## Was noch fehlt

`AdvisorPresentationTest` öffnet jede Fensterart im Demo-Modus und liest sie. Ein Fenster, das ein Bild malt
und kein `Presentable` hat, meldet `view_read` ehrlich („malt außerdem ein Bild“). Die Liste `PICTURE_NOT_READ`
im Test ist leer: Ein neues Fenster mit Bild lässt den Test scheitern, bis es `Presentable` hat.

Was die malenden Fenster nennen und zeigen:

| Fenster | Elemente | Zeigen |
|---|---|---|
| Chart | erkannte Muster | Linien des Musters, Rahmen um seine Fläche |
| Marktkarte (`MapPanel`) | Branchen, Teilbranchen, die 150 größten Kacheln mit ihrer Veränderung | Rahmen um die Kachel oder das Feld |
| Branchen (`SectorsPanel`) | Verlauf der ausgewählten Branche neben dem Markt | Rahmen um den Verlauf |
| Unternehmen (`CompanyPresentation`) | jede Zeile aller sechs Reiter, im Reiter Kennzahlen auch die Geschäftsjahre des Charts | Reiter kommt nach vorn, Rahmen um die aufgeklappte Zeile oder die Spalte des Jahres |
| Multi-Timeframe (`MultiTimeframeView.presentation`) | Zeiträume mit ihrer Veränderung | Linie des Zeitraums kräftiger, Rahmen um seinen Eintrag in der Legende |
| Handelstagebuch (`TradeChart.presentation`) | Käufe und Verkäufe des gezeigten Trades mit Tag und Kurs, Stopp, Ziel | Rahmen um die Marke im Chart oder das Schild der Linie |
| Weltlage (`GlobeView.presentation`) | Handelsplätze mit ihrer Sitzung | dreht zum Ort, öffnet die Karte des Landes und rahmt sie; danach gilt wieder die vorige Auswahl |

Offen:

- Hängt ein schwebendes Fenster der Mitte über den Rand der Arbeitsfläche, rückt `view_point` es so weit herein,
  dass das Gezeigte zu sehen ist (`Stagehand`, Größe bleibt). Ein maximiertes Fenster und die
  Werkzeugfenster am Rand bleiben, wo sie sind; was in einem Fenster selbst abgeschnitten ist, wird nur so weit
  gerahmt, wie es zu sehen ist.
- Mit einem echten Modell und mit Live-Daten ist das Zeigen noch nicht durchgespielt.

## Anhänge und Vorschläge an der Eingabe

Der umgekehrte Weg: Der Nutzer gibt dem Berater etwas aus dem Programm mit, wie einen Dateianhang.

- `AdvisorAttachment` (Kern): Art, Name, Einzelheiten. Ein Anhang reist als Block im Text der Nachricht
  (`⟦Anhang · Art: Name⟧ … ⟦/Anhang⟧`), damit Speicherung, Modell und MCP unverändert bleiben; das Fenster zeigt
  den Block als Tag. `AdvisorBrief` erklärt dem Berater die Anhänge.
- `demo.ui.fx.assistant.AdvisorComposer`: die eine Stelle im Programm. `attach(...)` legt etwas an die nächste
  Frage und holt das Beraterfenster auf den Schirm; `worksIn(...)` merkt das Fenster, in dem zuletzt gearbeitet
  wurde (nie das Beraterfenster selbst; gemeldet von `PanelRegistry`).
- `Suggestions`: die kurzen Fragen im leeren Eingabefeld, je Art des Anhangs und je Fensterart. Der Anhang geht
  vor. Eine neue Art von Anhang braucht: eine Konstante mit ihren Fragen dort und einen Aufruf von
  `AdvisorComposer.get().attach(...)` im Fenster (Beispiele: `ChartPanel.askAdvisor`, `NewsPanel.askAdvisor`, `LabPage.attachment`).
- Hängen die Fragen am einzelnen Ding statt an seiner Art, bringt es sie mit: `attach(anhang, fragen)`. Ein Fenster nennt sie
  in `AdvisorComposer.View` (`AskAboutInstrument.view`), zum Beispiel die Fragen zu einem Schein (`ProductQuestions`). Wird
  etwas anderes ausgewählt, ziehen die Vorschläge nach (`AdvisorComposer.refresh`). Neben dem Porträt in der Seitenspalte ist
  Platz für zwei kurze Fragen; die wichtigsten stehen vorn und heißen wie ein Stichwort.
- Im Chart: Rechtsklick auf ein Mustersymbol, `CandleChart.setOnPatternMenu`, Menü in
  `HistoricalChartView.patternMenu`.
