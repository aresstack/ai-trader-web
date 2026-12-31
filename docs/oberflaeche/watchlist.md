# Watchlist: welcher Wert braucht heute Aufmerksamkeit?

Wer auf die Watchlist schaut, soll in drei Sekunden wissen, welcher seiner Werte heute wichtig ist und warum. Dafür
steht in den zwei Zeilen unter dem Namen höchstens ein Grund, in der Tabelle ein kleines Kästchen davor, und was wichtig
ist, steht oben.

## Was das Fenster zeigt

| Teil | Inhalt |
| --- | --- |
| Leiste | Liste wählen, Lupe, Reihenfolge, Ansicht, Menü „…“; ab 700 Pixel Breite mit Worten |
| Zeilen (schmal) | zwei Zeilen je Wert: Name und Hinweis, rechts Kurs und Veränderung, dazwischen die kleine Linie |
| Tabelle (breit) | Name, Linie, Kurs, Prozent, dazu Wunschkurs und Notiz, sobald etwas darin steht; alles Weitere als Spalte zum Einschalten. Ein graues Kästchen am Anfang der Zeile sagt, dass es einen Grund zum Hinschauen gibt |
| Vorschau | Karte neben der Zeile, sobald die Maus darauf ruht: bei einem Schein, wie viel Zeit und Bewegung er noch braucht (`ProductView`), Gründe als ganze Sätze, Chart, Spannen, eigene Notiz und Wunschkurs, Termin, Meldung, seit wann beobachtet |
| Fußzeile | „12 steigen, 5 fallen, im Mittel +0,4 %“, dazu der stärkste und der schwächste Wert; ein Klick wählt ihn aus |

- **Ansicht:** „Automatisch“ nimmt unter 440 Pixeln die Zeilen, darüber die Tabelle. Beide zeigen dieselben Werte in
  derselben Reihenfolge, die Auswahl bleibt beim Wechsel erhalten.
- **Reihenfolge:** „Wichtiges zuerst“ ist die Vorgabe. Werte mit einem Hinweis ab `WatchHint.TODAY` stehen im Abschnitt
  „Heute wichtig“, alle anderen darunter in der eigenen Reihenfolge und in ihren Gruppen. „Größte Bewegung“, „Name“,
  „Nächster Termin“ und „Nächster Wunschkurs“ ändern nur den Blick; die eigene Reihenfolge wird nie überschrieben. In der
  Tabelle sortiert auch der Klick auf einen Spaltentitel. Solange kein Wert der Liste einen Termin oder einen Wunschkurs hat,
  ist die Reihenfolge danach grau, mit dem Grund als Tooltip.
- **Klick und Doppelklick:** Ein Klick und die Pfeiltasten markieren nur, die Liste lässt sich also in Ruhe pflegen. Ein Doppelklick
  oder Enter zeigt den Wert in allen verknüpften Fenstern; um seine Zeile steht dann ein gepunkteter Rahmen, siehe
  [Listen, die andere Fenster steuern](bausteine.md#listen-die-andere-fenster-steuern-listpick).
- **Suche:** `Strg+F` oder einfach tippen. Gesucht wird in Name, WKN, ISIN, Gruppe, Hinweis und in deiner Notiz.
- **Das graue Kästchen** (`HintBox`) steht nur vor Werten, zu denen es einen Hinweis gibt, und nur dort rückt der Text ein
  Stück nach rechts. So kostet der Hinweis keine Spalte. Sein Bild sagt, worum es geht, orange heißt: heute wichtig. Der
  Tooltip nennt die Gründe („Hinweis: Prognose gestern“), bis zu vier untereinander. Es steht immer in der ersten Spalte,
  die zu sehen ist, auch wenn das die WKN oder der Kurs ist. Export und Druck schreiben die Gründe in eine letzte Spalte aus.
- **Name, WKN, ISIN:** Jede lässt sich ausblenden, aber nie die letzte der drei, siehe
  [Tabellen](bausteine.md#tabellen-tablecolumns). Ohne die Spalte „Name“ klappen die Gruppen in der WKN auf und zu.
- **Klick auf den Hinweis oder das Kästchen:** führt in ein Fenster zu genau diesem Wert. Zeigt schon eins dieser Art den Wert, kommt es
  nach vorn, sonst öffnet sich ein neues (`HintOpening`). Ein Hinweis zu einer Handelsidee holt das Ideenfenster nach vorn
  und wählt dort genau diese Idee.
- **Entfernen, Liste löschen:** geht über `WorkspaceCommand`, damit bringt `Strg+Z` alles zurück, auch in sein Fenster.
- **Leere Zeile am Ende:** hineinklicken, tippen, Enter, siehe [Einen Wert eintippen](#einen-wert-eintippen). Eine ganze Liste kommt
  mit `Strg+V` hinein, siehe [Viele Werte auf einmal](#viele-werte-auf-einmal).
- Ansicht, Reihenfolge, Spalten, Breiten, eingeklappte Gruppen und die gezeigte Liste gehören zum Fenster und werden mit
  der Perspektive gespeichert (`PanelSettings.WatchlistSettings`). Zwei Watchlist-Fenster können verschiedene Listen
  verschieden zeigen. Werte und Gruppen gehören zur Liste und stehen in `watchlists.xml`.

## Einen Wert eintippen

Am Ende jeder eigenen Liste steht eine leere Zeile (`WatchAdder`). Ein Klick macht sie zum Suchfeld für Name, Kürzel, WKN und
ISIN, Enter nimmt den ersten Treffer, und das Feld ist gleich bereit für den nächsten Wert.

- **Immer zu sehen:** Sie steht direkt unter der letzten Zeile. Hat die Liste mehr Zeilen als Platz, bleibt sie am unteren Rand
  stehen, auch beim Sortieren und Suchen. In einer leeren Liste ist sie die einzige Zeile, und eine neu angelegte Liste wartet
  schon mit dem Schreibzeichen darin.
- **Wohin:** in genau diese Liste, ans Ende und ohne Gruppe, auf den bevorzugten Handelsplatz. Über den Rechtsklick auf den Titel
  einer Gruppe, „Wert hinzufügen …“, geht er gleich in diese Gruppe; ihr Name steht dann vor dem Feld.
- **Danach** ist die neue Zeile markiert und zu sehen. Steht der Wert woanders als am Ende, etwa oben bei „Heute wichtig“, sagt die
  Fußzeile, wo. War er schon da, sagt sie das und zeigt ihn. Eine Suche in der Liste, die ihn verbergen würde, endet.
- **Schnell hintereinander:** Mehrere Werte stehen in der Reihenfolge, in der sie eingetippt wurden, auch wenn comdirect für den einen
  länger braucht als für den anderen.
- **Tasten:** `Einfg` öffnet die Zeile von überall in der Liste, der Pfeil nach unten von der letzten Zeile aus. `Esc` und der Pfeil
  nach oben führen zurück.
- **Ziehen:** Was auf ihr losgelassen wird, kommt ans Ende, auch wenn das Ende der Liste gerade nicht zu sehen ist.
- Listen, die sich selbst füllen oder einem Index folgen, haben keine leere Zeile.

Wie ein Wert auf die Liste kommt, ob getippt, gezogen oder eingefügt, und was danach zu sehen ist, steht einmal in `WatchArrivals`.

## Viele Werte auf einmal

Eine kopierte Liste aus dem Browser, einer Mail oder einer Tabelle wird zu Zeilen der Watchlist. Vorher zeigt ein Fenster
(`ManyValuesDialog`), was das Programm darin erkannt hat.

| Weg | Was geschieht |
| --- | --- |
| `Strg+V` in der Liste oder in der leeren Zeile | mehrere Werte öffnen die Vorschau; ein einzelner geht den Weg eines getippten, ohne Vorschau |
| „⋯“, „Werte einfügen …“ | öffnet die Vorschau, mit dem kopierten Text, wenn mehrere Werte darin stehen |
| eine CSV- oder Textdatei oder markierten Text auf die Liste ziehen | dasselbe; eine Datei geht auch kopiert und über das Ordnerbild in der Vorschau |

- **Was erkannt wird** (`ValueText`): Namen, WKN und ISIN, je Zeile einer, oder mehrere durch Komma, Semikolon oder Tabulator getrennt.
  Nummern, Aufzählungszeichen, Kurse und Prozente zählen nicht mit. Bei einer Tabelle nennt die Kopfzeile die Spalten, auch eine für
  die Gruppe; was vor der Kopfzeile und als Summe darunter steht, fällt weg. In einer einfachen Liste nennt eine Zeile mit
  Doppelpunkt am Ende („Chips:“) die Gruppe der Zeilen darunter. Mehr als 200 auf einmal gehen nicht.
- **Was gefunden wird** (`ValueLookup`): zuerst über die Nummer, sonst über den Namen, mit derselben Suche wie überall. Passen mehrere,
  steht das orange Zeichen vor dem Namen; ein Klick auf den Namen zeigt die anderen Treffer und „Anderen Wert suchen …“. Wo nichts
  passt, steht gleich ein Suchfeld mit dem kopierten Text.
- **Was auf die Liste kommt:** alles mit Haken. Was schon darauf steht oder weiter oben im selben Text, hat keinen. Die Fußzeile sagt es
  vorher: „8 von 10 kommen auf die Liste, 2 davon bitte prüfen.“
- **Wohin:** in die Liste im Fenster, oder über die Auswahl in eine andere oder eine neue. Eine neue heißt wie die Datei. Nennt der Text
  Gruppen, bleiben sie, solange „wie im Text“ gewählt ist.
- **Danach** zeigt das Fenster die Liste, die neuen Zeilen sind markiert, und `Strg+Z` nimmt alle zusammen wieder herunter.
- **Ohne Anmeldung** steht dort, dass bei comdirect gesucht wird, mit dem Weg zur Anmeldung. Danach sucht das Fenster von selbst.
- `Strg+C` kopiert markierte Zeilen mit Name, WKN und ISIN: für eine andere Liste oder für eine Tabelle.

Die Vorschau lebt in `ManyValues` (Core, ohne Oberfläche getestet): höchstens drei Fragen gleichzeitig an die Suche, eine späte Antwort
auf eine alte Frage verfällt. Auf die Liste kommen sie mit einem Befehl, `WorkspaceCommand.AddManyToWatchlist`.

## Notiz und Wunschkurs

Zu jedem Wert passen ein Satz und ein Kurs, auf den man wartet. Beides steht auf einem Zettel (`NoteSlip`), der direkt an der
Zeile aufgeht:

| Weg | Was aufgeht |
| --- | --- |
| Rechtsklick, „Notiz und Wunschkurs …“, oder `F2` | der Zettel, das Schreibzeichen steht in der Notiz |
| Klick in die Spalte „Notiz“ oder „Wunschkurs“ | derselbe Zettel, das Schreibzeichen steht im angeklickten Feld |
| Klick auf die Notiz unter dem Namen, in den schmalen Zeilen | derselbe Zettel |

- **Schreiben:** `Enter` speichert, `Umschalt+Enter` beginnt eine neue Zeile, `Tab` führt zum Kurs, `Esc` verwirft. Ein Klick
  daneben speichert ebenfalls und tut zugleich, wofür er gedacht war. Lässt sich der Kurs nicht lesen, bleibt der alte stehen,
  die Notiz ist trotzdem gespeichert, und die Fußzeile sagt es.
- **Vorschläge** (`WishOffer`): höchstens drei Kurse unter dem jetzigen, die sich zu merken lohnen: das Tief der letzten vier Wochen
  oder des Jahres, die nächste runde Marke und ein Schritt, der mehr ist als das übliche Hin und Her des Wertes, bei einer Aktie
  5 %, bei einem Optionsschein bis zu 30 %. Ein Klick trägt den Kurs ein. Neben dem Feld steht, wie weit es noch ist („8,3 % tiefer“).
- **Die Glocke** neben dem Kurs, auf dem Zettel wie in der Spalte, setzt mit einem Klick einen Alarm darauf und nimmt ihn mit
  dem nächsten wieder weg. Es ist ein gewöhnlicher Kursalarm (`WishAlarms`), er steht auch im Fenster „Alarme“. Ändert sich der
  Wunschkurs, geht er mit; verschwindet der Wunschkurs, verschwindet auch er.
- **Spalten:** „Wunschkurs“ und „Notiz“ kommen von selbst, sobald in der Liste etwas darin steht, und gehen wieder, wenn nichts mehr
  da ist. Wer eine davon abwählt, bekommt sie nicht wieder; wer eine leere einschaltet, behält sie.
- **Schmale Zeilen:** Die Notiz steht unter dem Namen, wenn es keinen Hinweis gibt oder nur einen unter der Stufe `SOON`.
- **Hinweis** (`WishHints`): Ist der Kurs da oder so nah, dass er es heute schaffen kann, steht es in der Zeile („Wunschkurs erreicht“,
  „Wunschkurs nah, 1,2 %“), auch ohne Alarm.
- **Löschen:** Felder leeren und speichern. Eine Karte „Notiz gelöscht“ bringt mit „Rückgängig“ alles zurück, auch den Alarm.

Beides gehört zum Wertpapier, nicht zur Liste, und ist auf jeder Liste dasselbe. Die Notiz ist die neueste eigene aus dem
Aktienüberblick (`SecurityNotes`), es gibt sie also nur einmal. Der Wunschkurs merkt sich seine Währung: Rechnet ein anderer
Handelsplatz in Dollar, wird er damit nicht verglichen. `PersonalBook` ist der eine Weg zu beidem, auch für andere Teile des
Programms:

```java
PersonalBook book = WatchDesk.of(context).book();
Personal own = book.of(entry);                       // Notiz, Wunschkurs, Alarm
Runnable back = book.write(watched, note, wish, alarm); // back.run() nimmt alles zurück
```

`write` legt Dateien an und gehört nicht auf den Oberflächen-Thread. Gespeichert wird der Wunschkurs unter
`watchlist/wishes.json`.

## Mit einem Berater

„Was ist bei meinen Werten los?“ und „Welcher davon ist günstig geworden?“ stehen als Schnellfragen im Beraterfenster, wenn die
Watchlist vorn ist. „Leg eine Liste mit den zehn größten Chipherstellern an“, „Nimm SAP in meine Watchlist auf“ oder „Notier dir bei
SAP, dass ich die Zahlen abwarte“ kann man einfach sagen. Dahinter stehen vier Werkzeuge des Themas `watchlist` (`WatchTools`, siehe
[Werkzeuge des Arbeitsplatzes](../architecture/desk-tools.md)); sie gehen auch, wenn kein Watchlist-Fenster offen ist.

| Werkzeug | Was es tut |
| --- | --- |
| `watchlist_read` | liest eine Liste, alle zusammen oder einzelne Werte: Kurs, jeder Grund zum Hinschauen, die letzten vier Wochen, Jahreshoch und Jahrestief, nächster Termin, Notiz und Wunschkurs. Mit `order=cheap` steht vorn, was gemessen an seinem üblichen Hin und Her am meisten gefallen ist |
| `watchlist_add` | nimmt Werte nach ihrem Namen auf, auch in Gruppen. Gibt es die genannte Liste noch nicht, entsteht sie und kommt auf den Bildschirm |
| `watchlist_remove` | nimmt Werte von einer Liste |
| `watchlist_note` | schreibt Notiz und Wunschkurs auf, auf Wunsch mit Alarm |

- **Dasselbe wie auf dem Bildschirm:** Kurse, Gründe und Termine kommen aus `WatchDesk`, wie im Fenster. Was gerade erst geladen wird,
  darf bis zu acht Sekunden dauern; danach sagt das Werkzeug, was es weiß.
- **Alles lässt sich zurücknehmen:** Was auf eine Liste kommt oder sie verlässt, ist ein Schritt für „Rückgängig“ und `Strg+Z`. Notiz und
  Wunschkurs melden sich mit einer Karte, auf der „Rückgängig“ steht.
- **Nichts wird geraten:** Passt ein Name auf mehrere Wertpapiere oder gehört eine Nummer zu einem anderen als der Name daneben, kommt der Wert
  nicht auf die Liste. Die Antwort nennt die Kandidaten, und der Berater wählt mit der ISIN oder fragt nach.
- **Deine Worte bleiben deine:** Eine Notiz ersetzt nie eine andere. Was du diktierst, steht als deine da, ein Gedanke des Beraters unter
  seinem Namen und nicht in der Spalte „Notiz“.
- Listen, die sich selbst füllen oder einem Index folgen, kann ein Berater lesen, aber wie du nicht ändern.

## Mit der Maus ordnen

Eine Zeile lässt sich dorthin ziehen, wo sie stehen soll, in den Zeilen wie in der Tabelle. Mehrere markierte gehen zusammen.

| Losgelassen | Was geschieht |
| --- | --- |
| zwischen zwei Zeilen | genau dorthin, auch in eine andere Gruppe oder aus ihr heraus |
| auf dem Titel einer Gruppe | in diese Gruppe, an die erste Stelle; ist sie zugeklappt, ans Ende. Wer kurz auf ihr stehen bleibt, sieht sie aufgehen und kann die Stelle wählen |
| unter der letzten Zeile | ans Ende, ohne Gruppe |
| auf einem anderen Watchlist-Fenster | der Wert zieht dorthin um; mit gedrückter Strg-Taste steht er danach auf beiden Listen |

- **Vorher zu sehen:** Eine Linie zeigt die Stelle, ein Rahmen die Gruppe, zu der die Zeilen dazukommen. Geht es an einer Stelle
  nicht, sagt ein Satz über den Zeilen, warum. Am oberen und unteren Rand läuft die Liste von selbst weiter.
- **Das Plus an der Maus** heißt: Der Wert kommt dazu. Das gilt für alles aus der Suche, aus einem Chart, aus dem Depot oder aus einer Liste,
  die sich selbst füllt. Eigene Zeilen wandern nur, dort gibt es kein Plus.
- **Nach einer Spalte sortiert** liegt der Platz fest; dann wechselt nur die Gruppe. Bei „Wichtiges zuerst“ steht oben, was
  heute wichtig ist, darunter zählt der gezogene Platz.
- Eine Liste, die einem Index folgt, lässt sich ordnen, nimmt aber keine fremden Werte an. `Strg+Z` bringt alles zurück.

Was an einer Stelle geschieht, rechnet `WatchLanding` allein aus den Zeilen aus, die zu sehen sind. Linie, Rahmen und
Ablegen fragen dieselbe Rechnung und können sich deshalb nicht widersprechen.

## Der Stern: auf die Liste und wieder herunter

Ein Stern steht neben dem Namen im Chart, vor jeder Zeile einer Liste, die sich selbst füllt, in der Suche und bei den
Optionsscheinen und Zertifikaten. Er spricht überall von denselben Listen (`StarLists`):

| Lage | Welche Listen zählen | Klick |
| --- | --- | --- |
| Eine **Standardliste** ist festgelegt | nur sie, auch wenn sie in keinem Fenster offen ist | legt den Wert darauf oder nimmt ihn herunter |
| Keine Standardliste, **eine** eigene Liste ist offen | diese eine; dieselbe Liste in zwei Fenstern zählt einmal | ebenso |
| Keine Standardliste, **mehrere** eigene Listen sind offen | alle offenen | öffnet unter dem Stern ein Menü mit einem Haken je Liste |
| Keine eigene Liste ist offen | alle eigenen | bei einer direkt, bei mehreren das Menü |

- **Leer, schraffiert, gelb:** Der Wert steht auf keiner, auf einigen oder auf allen Listen, die zählen. Der Tooltip nennt sie
  beim Namen und sagt auch, auf welchen anderen Listen der Wert steht.
- Das Menü bleibt offen, solange man Haken setzt: oben die Listen, die zählen, darunter die übrigen. Ein **Rechtsklick** auf
  den Stern öffnet es immer, auch mit Standardliste.
- **Standardliste:** Liste wählen, dann im Menü „…“ auf „Als Standard festlegen“. Es gibt höchstens eine, am Anfang keine. „Nicht mehr
  Standard“ hebt sie auf, eine andere Liste löst sie ab. In der Auswahl trägt sie einen kleinen Stern. Gespeichert wird sie unter
  `watchlist/standard.json`.
- **Verschieben:** Rechtsklick auf eine Zeile, „Verschieben nach“, Liste wählen, oder [mit der Maus](#mit-der-maus-ordnen). Alle markierten Zeilen gehen mit einem Klick
  mit und behalten, seit wann und zu welchem Kurs sie beobachtet werden. Steht ein Wert dort schon, verschwindet er nur hier. `Strg+Z` bringt alles
  an seinen alten Platz zurück.

Wer selbst einen Wert anbietet, baut keinen eigenen Weg zur Watchlist, siehe
[Der Stern: `StarButton` und `Stars`](bausteine.md#der-stern-starbutton-und-stars).

## Listen, die sich selbst füllen

Unter den eigenen Listen stehen in der Auswahl fünf, die niemand pflegen muss. Sie tragen ein kleines Bild, damit man sie
unterscheiden kann:

| Liste | Inhalt | Reihenfolge |
| --- | --- | --- |
| Mein Depot | was im gerade gewählten Depot liegt, auch im Übungskonto | wie im Fenster gewählt |
| Zuletzt angesehen | die letzten 25 Werte, die mindestens vier Sekunden im Fokus standen, egal in welchem Fenster | der letzte zuerst |
| Größte Bewegung | die 20 stärksten Bewegungen über alle eigenen Listen, Index-Listen ausgenommen | nach der Bewegung |
| Zahlen diese Woche | eigene Werte und Depotwerte, die in sieben Tagen melden, darunter die der letzten vier Tage | nach dem Tag |
| Ideen und Rücksetzer | Kaufideen, Ideen, denen noch ein Schritt fehlt, und die acht auffälligsten Rücksetzer der Woche | nach dem Rang |

- Sie lassen sich nicht ändern und nicht löschen, im Menü „…“ aber ausblenden und unter „Automatische Listen“ zurückholen.
- **Der Stern vor einer Zeile** ist derselbe wie im Chart. Wo ohnehin nur eigene Werte stehen, gibt es keinen Stern.
- Der Hinweis nennt zuerst den Grund, warum der Wert auf dieser Liste steht („Kaufidee, Ziel +12 %“), außer etwas
  braucht heute dringender Aufmerksamkeit.
- Eine gewählte Liste beginnt immer mit ihrer ersten Zeile. Ist die Spalte zu schmal für ihren Namen, steht in der Auswahl
  eine kurze Form („Ideen“), der ganze Name kommt als Tooltip.
- Eine andere Reihenfolge gilt dort nur, solange die Liste zu sehen ist. Die nächste eigene Liste steht wieder so da, wie
  es für das Fenster gewählt wurde.
- Gearbeitet wird erst, wenn eine Liste zu sehen ist: Der Rücksetzer-Radar, die Termine aller Werte und die Suche nach
  Namen zu Depotpositionen (`EntryFinder`) ruhen sonst.

Eine weitere Liste ist eine Klasse, die `application.watchlist.smart.SmartList` umsetzt und sich mit einer Kennung
`auto:…` bei `SmartLists` anmeldet; `SharedList` nimmt ihr ab, mitzuzählen, wie viele Fenster sie gerade zeigen. Gespeichert
wird unter `watchlist/` nur, was die Listen sich merken müssen: ausgeblendete Listen (`lists.json`), zuletzt angesehene
Werte (`recent.json`) und die gefundenen Handelsplätze (`cache/found.json`).

## Einen Hinweis beisteuern

`application.watchlist.WatchHints` sammelt die Gründe. Wer etwas über einen Wert weiß, meldet sich einmal an, die Listen
zeigen je Wert den dringendsten Hinweis und in der Vorschau alle:

```java
setup.services().find(WatchHints.class).ifPresent(hints -> hints.register(new WatchHints.Source() {
    @Override public List<WatchHint> hints(Watched value) {
        return board.idea(value.key()).map(idea -> List.of(new WatchHint(WatchHint.LOOK, WatchHint.Symbol.IDEA,
                "Kaufidee", idea.sentence(), WorkspaceCommand.OpenPanel.of(PanelKind.IDEAS)))).orElse(List.of());
    }

    @Override public Subscription onChange(Runnable changed) {
        return board.onChange(changed);
    }
}));
```

- `hints` wird oft und auf dem Oberflächen-Thread gefragt: aus dem Gedächtnis antworten, nie warten. Was geholt werden
  muss, holt die Quelle nach `follow(…)`; dort stehen die Werte, die gerade in einer Liste zu sehen sind.
- Der Text steht in der Zeile und hat höchstens rund 26 Zeichen, der ganze Satz kommt in `detail`.
- Der Rang entscheidet. Bis zu neun Punkte über der Stufe ordnen Hinweise derselben Stufe:

| Stufe | Bedeutung | Beispiel |
| --- | --- | --- |
| `ACT` 90 | jetzt etwas tun | „Alarm ausgelöst“ |
| `TODAY` 70 | passiert heute | „Zahlen heute Abend“, „Meldung vor 20 Minuten“ |
| `LOOK` 50 | einen Blick wert | „neues Jahrestief“, „Muster erkannt“ |
| `SOON` 30 | in den nächsten Tagen | „Zahlen am Donnerstag“ |
| `KNOW` 10 | gut zu wissen | „im Depot“ |

Angemeldet sind bisher Termine (`WatchDates`), Meldungen (`WatchNews`), Kursbewegungen, Hoch und Tief, Volumen, Muster
und Rücksetzer (`PriceHints`), Kursalarme (`AlarmHints`), Handelsideen und der Rat zu gehaltenen Positionen (`IdeaHints`) und
das Depot (`HoldingHints`). Geht eine Quelle kaputt, fehlen nur ihre Hinweise.

Ein Rat zu einem Optionsschein steht an beiden Zeilen, am Schein („Aussteigen“) und an seiner Aktie („Schein verkaufen“).
Der Rat gilt für das Depot, das gerade gewählt ist: Wer mit echtem Geld handelt, sieht einen Rat aus dem Übungskonto nur
als „Übung: …“ und weiter unten.

## Woher die Zahlen kommen

- **Tagesstatistik** (`FiguresBook`): Hoch und Tief von 52 Wochen, übliches Volumen, übliche Bewegung, die letzten vier Wochen
  und erkannte Muster aus den Tageskerzen eines Jahres. Einmal am Tag je Wert, nacheinander mit einer kleinen Pause, und
  nur für Werte, die gerade zu sehen sind. Gespeichert unter `watchlist/cache/figures.json`: Vor der Anmeldung
  zeigt die Liste daraus den letzten bekannten Stand.
- **Linie des Tages** (`DayLines`): aus den Kerzen des Tages, danach verlängert jeder neue Kurs die Linie.
- **Alle Fenster teilen sich eine Quelle** (`WatchDesk`): Zehn Watchlists fragen den Broker nicht öfter als eine.
- **Abonnements:** Umgruppieren und Umsortieren behält sie; nur neue Werte abonnieren, entfernte kündigen.
- **Aufleuchten:** Kommt ein Kurs, leuchtet er eine Sekunde lang auf, so wie es unter „Einstellungen > Darstellung“ gewählt
  ist (`WatchRow.Light`, siehe [Farben und Aufleuchten](bausteine.md#farben-und-aufleuchten-der-kurse-pricemovement-und-priceglow)).

## Eine Spalte ergänzen

Der Katalog `QuoteColumn` nennt je Spalte Titel, Beschreibung, Art, Breite und den Rohwert aus einem `Watched`; fehlende
Werte sind `null` und sortieren immer zuletzt. Eine Spalte, deren Inhalt ein anderer Teil des Programms kennt, kommt über
`SuppliedColumn.offer(…)`; so stehen dort die Kursalarme. Eine Spalte, die der Nutzer selbst füllt, nennt
`QuoteColumn.personal()`: Sie nimmt erst Platz ein, wenn etwas darin steht.

## Aufbau

| Klasse | Aufgabe |
| --- | --- |
| `WatchWindow` | setzt das Fenster zusammen, wählt die Ansicht |
| `WatchModel` | die Werte einer Liste mit ihren Kursen, Linien und Hinweisen |
| `WatchSection` | Abschnitte und Reihenfolge, ohne Oberfläche getestet |
| `WatchLines`, `WatchTable`, `WatchCells` | die beiden Ansichten, die Zellen der Tabelle |
| `RowMark`, `HintBox`, `RowStar` | was am Anfang einer Zeile zum Anklicken steht: das Kästchen mit den Gründen und der Stern |
| `WatchPreview`, `WatchFooter`, `WatchBar`, `WatchMenus` | Vorschau, Fußzeile, Leiste, Menüs |
| `WatchAdder`, `WatchArrivals` | die leere Zeile am Ende; was mit Werten geschieht, die auf die Liste kommen |
| `WatchPaste`, `Pasted`, `ManyValuesDialog`, `PastedLine`, `BrokerValues` | viele Werte auf einmal: die Wege hinein, Text oder Datei, die Vorschau und eine Zeile darin, die Suche dahinter |
| `ValueText`, `ValueLine`, `ValueLookup`, `ManyValues` (Core) | einen Text lesen, den gemeinten Wert finden, die Vorschau ohne Oberfläche |
| `WatchNotes`, `NoteSlip`, `WishBell` | Notiz und Wunschkurs: der Zettel an der Zeile, was er enthält, die Glocke |
| `PersonalBook`, `WishPrices`, `WishPrice`, `WishWay`, `WishOffer`, `WishAlarms`, `WishHints` (Core) | was der Nutzer zu einem Wert aufgeschrieben hat, wie weit es zum Wunschkurs ist, Vorschläge, der Alarm darauf, der Hinweis in der Zeile |
| `WatchTools`, `NamedLists`, `ReadingOrder`, `WatchReport`, `Course` (Core), `ToolWorld` | die Werkzeuge der Berater: welche Liste und welcher Wert gemeint ist, was zuerst kommt, die Sätze dazu, der Anschluss an das Programm |
| `WatchDrop`, `WatchLanding`, `WatchMarks`, `WatchFlow` | Ziehen mit der Maus: das Ablegen, was wo geschieht (ohne Oberfläche getestet), Linie und Rahmen, die Zeilen auf dem Bildschirm |
| `WatchDesk`, `SmartDesk` | was sich alle Watchlist-Fenster teilen; die Listen, die sich selbst füllen |
| `ListChoice` | ein Eintrag der Listenauswahl |
| `StarLists` (Core), `Stars`, `StarButton` | welche Listen ein Stern meint, was ein Klick tut, der Stern als Knopf |

## Grenzen

ISIN und WKN kommen beim Hinzufügen aus der Instrumentensuche. Ältere Einträge ohne diese Angaben zeigen „–“ und bekommen
keine Termine und keine Meldungen, bis sie neu hinzugefügt werden. „seit 12. Dezember“ gibt es für Werte, die vor dieser
Version hinzugefügt wurden, erst ab dem ersten Kurs danach.
