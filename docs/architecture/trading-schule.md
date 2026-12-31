# Trading-Schule

Stand: 2026-12-30. Ein Berater erklärt eine Sache, führt sie in den echten Fenstern vor und lässt den Nutzer sie selbst
machen. Alles, was gelehrt wird, steht in Dateien; das Programm spielt sie ab und braucht dafür kein Sprachmodell.

## Aufbau

| Teil | Ort | Aufgabe |
|---|---|---|
| Fachkern | `domain.school` | Kurs, Lektion mit ihren Schritten, Handgriffe (`Act`), Bedingungen (`Goal`), Begriff, Anleitung, Hilfe je Fenster |
| Anwendung | `application.school` | Bibliothek mit Suche (`SchoolLibrary`, `SchoolSearch`), Prüfung der Inhalte (`SchoolContentCheck`), Regeln für Vorgelesenes (`SpokenText`), der eigene Lernweg (`Schooling`) |
| Desktop | `demo.ui.fx.research.school` | Lader (`SchoolFiles`), Fenster, Ablauf einer Lektion, Hilfe |
| Inhalte | `ai-trader-desktop/src/main/resources/school/` | Kurse, Lektionen, Lexikon, Anleitungen, Bilder |

Anschlüsse für andere Teile des Programms, die ersten beiden als Dienst in `context.research()`:

- `SchoolDesk`: die Schule öffnen, eine Lektion starten, einen Begriff oder die Hilfe zu einem Fenster zeigen.
- `SchoolReplay`: Übungen an alten Kursverläufen. Das Paket „Zeitreise“ setzt es um; ohne diesen Dienst fehlt der Eintrag
  unter den Kursen, und eine Lektion überspringt den Schritt.
- `Terms.explain(feld, "Omega")`: das Feld erklärt den Begriff, sobald die Maus darauf ruht, und „Mehr“ öffnet den Eintrag.
  Spaltentitel, die das Lexikon kennt, machen das von selbst. Im Chart erklären sich so die Muster und Indikatoren in ihren
  Listen; an ihren Zeichen steht „Was ist das?“ im Rechtsklick-Menü. Jedes neue Muster und jeder neue Indikator braucht deshalb
  einen Begriff mit seinem Namen, `SchoolFilesTest` achtet darauf.

## Das Fenster

- **Lernen**: oben die nächste passende Lektion, beim ersten Mal drei kurze Fragen nach Erfahrung, Produkten und Ziel, nach
  einigen Tagen „Auffrischen“. Darunter die Kurse in der eigenen Reihenfolge. Ein Klick auf eine Lektion öffnet sie zum
  Lesen, ihr Pfeil startet sie.
- **Nachschlagen**: vier Rechner, alle Begriffe, jedes Fenster, eine Suche für alles.
- **Wie mache ich …?**: Frage tippen, Anleitung lesen, vorführen lassen.

F1 öffnet die Hilfe zu dem Fenster, in dem man arbeitet; „Hilfe“ steht außerdem im Menü „…“ jedes Fensters. Ein neues
Fenster bekommt beides von selbst und braucht nur seinen Eintrag in `windows.json`.

Fortschritt und Antworten liegen in `~/.ai-trader/school/progress.json`, was das Fenster sich merkt (Reiter, Breiten,
Zahlen in den Rechnern) in `window.json` daneben.

## So läuft eine Lektion

Eine Lektion läuft in einer eigenen Perspektive „Trading-Schule“; die Fenster des Nutzers bleiben, wie sie sind. Eine
Anleitung („Zeig es mir“) und der Ort eines Begriffs werden dagegen in seinen eigenen Fenstern gezeigt. In beiden Fällen
stellt `LessonStage` am Ende zurück, was verändert wurde, nimmt weg, was gezeichnet wurde, und geht dorthin zurück, wo der
Nutzer war. Stürzt das Programm mittendrin ab, räumt der nächste Start die Perspektive auf. Das Wertpapier einer Lektion
kommt nicht mit in die Fenster des Nutzers: Ihre Perspektive ist abgetrennt (`CreatePerspective(…, apart)`), und Strg+Z
holt sie nicht zurück.

Zurückgestellt wird nur, was die Lektion selbst stellt: jede Einstellung, die in einem `set`, in einer Aufgabe (`until`) oder
in ihrem „Zeig es mir“ (`show`) steht. Was ein Fenster beim Aufbauen von selbst einstellt, bleibt unberührt, und ein
geschlossenes Fenster wird dafür nicht aufgebaut. Deshalb beginnt und endet eine Lektion sofort.

| Klasse | Aufgabe |
|---|---|
| `LessonPlayer` | eine Lektion nach der anderen; Stimme an und aus; „Fragen“ |
| `LessonScript` | macht aus Lektion, Anleitung oder Begriff die Schritte eines `Walkthrough` (`demo.ui.fx.present`) |
| `LessonRun` | der Ablauf: anhalten, vor, zurück, Hilfe in Stufen, Fragen, Ende |
| `LessonStage` | die Fenster: betreten, Handgriffe ausführen, zeichnen, vor einer Aufgabe wegräumen, zurückstellen |
| `LessonGoals` | merkt, dass der Nutzer die Aufgabe geschafft hat; es zählt nur, was er nach Beginn der Aufgabe tut |
| `LessonDepot` | das Übungskonto für Lektionen über Orders |
| `LessonCard`, `LessonBar` | die Karte neben dem gezeigten Ort und die Leiste am unteren Rand des Hauptfensters |

- Gesprochen wird mit der Stimme des Beraters. Ohne Stimme steht der Text nur auf der Karte und wartet die Lesezeit ab.
- Solange auf dem Schreibtisch der Lektion kein Fenster offen ist, steht der Berater groß in der Mitte, und was er sagt, daneben
  in einer Sprechblase, samt Bild, Frage oder Aufgabe. Sobald ein Fenster aufgeht, ist die Karte wieder klein und steht daneben.
- Der Rahmen gehört dem Schritt, der ihn setzt, und geht mit ihm. Ein Schritt ohne eigenen Handgriff zeigt also auf nichts; die
  Karte bleibt dann stehen, wo sie stand. Soll ein Rahmen über zwei Schritte bleiben, braucht auch der zweite sein `point`.
- Ein Fenster, das in einem Schritt nur geöffnet und gezeigt wird, muss noch nicht alles geladen haben, bevor der Berater
  spricht. Auf ein Fenster, in dem im selben Schritt etwas gestellt, gewählt oder gedrückt wird, wartet er.
- Bei einer Aufgabe kommt nach 20 Sekunden der Hinweis, nach 40 der Rahmen um die Stelle; „Zeig es mir“ macht es
  vor. Wer früher Hilfe will, bekommt sie mit dem Knopf auf der Karte.
- Ein Fenster oder eine Einstellung, die es nicht mehr gibt, wird übersprungen; der Satz wird trotzdem gesprochen.
- Hat ein schmales Fenster keinen Platz für die Spalte, auf die gezeigt wird, nimmt sie den Platz weniger wichtiger ein,
  solange der Rahmen da ist.
- „Fragen“ hält an und öffnet die Berater mit dem Berater der Lektion. Er bekommt Lektion und Schritt mit. Nur diese Frage
  geht an ein Sprachmodell, die Lektion selbst nie.

### Orders nur im Übungskonto

Öffnet eine Lektion die Ordermaske oder die Orderliste, zeigt sie nur darauf, weil „Üben“ in der Suche die Maske ausgefüllt
hat, oder verlangt sie eine Übungsorder, wählt `LessonDepot` für ihre Dauer das Übungskonto. Geht der Nutzer zwischendurch in seine eigenen Fenster, gilt dort wieder sein Depot, ebenso am Ende
und nach einem Absturz beim nächsten Start. Von einem Depot der Bank merkt sich die Schule dabei nur, dass es eines war,
nie die Nummer. „Zeig es mir“ füllt bei `practiceOrder` die Ordermaske aus und umrandet „Übungsorder senden“; senden muss
der Nutzer selbst. Gibt es kein Übungskonto, erklärt der Berater den Schritt nur.

### Die Suche nach Produkten ist geliehen

Was der Nutzer in „Optionsscheine“ und „Zertifikate“ erwartet und sucht, gilt im ganzen Programm (`FinderDesk`). Eine
Lektion beginnt dort deshalb ganz neu und lässt das Eigene in Ruhe: `FinderDesk.rehearse(true)` tauscht alles Gesagte und
Gewählte aus, und der zurückgegebene Schritt schaltet hin und her. So gilt in den eigenen Fenstern sofort wieder das
Eigene, sobald der Nutzer dorthin wechselt, und in der Lektion wieder das Gezeigte. Aufgeschrieben wird davon nichts.
Anleitungen laufen in den Fenstern des Nutzers und beginnen mit dem, was dort steht (`rehearse(false)`); danach steht es
wieder da.

### Werkzeuge der Berater

`SchoolTools` meldet fünf Werkzeuge an: `school_list` (Lektionen zu einem Thema, mit dem Stand des Nutzers), `school_start`,
`school_control` (weiter, zurück, anhalten, fortsetzen, hilfe, beenden), `school_term` und `school_howto`. Fragt jemand „Wie
wähle ich einen Optionsschein aus?“, findet der Berater so die passende Lektion und führt sie vor. Beginnt er eine, wartet
sie, bis er ausgeredet hat.

## Neben den Lektionen

**Angebote.** `SchoolOffers` bietet eine Lektion an, wenn sie gerade hilft: beim ersten Öffnen der Optionsschein-Suche „Den
richtigen Optionsschein finden“ (außer der Nutzer kennt sie schon) und nach dem ersten Verlust im eigenen Übungskonto „Was
ist hier passiert?“. Welche Lektion zum Verlust passt, entscheidet `LossReview`: Barriere gerissen, Gebühren größer als der
Verlust, Faktorprodukt, Spanne, Zeitwert, erwartete Schwankung oder schlicht die falsche Richtung. Ein Angebot ist eine
gewöhnliche Meldung (`Notifications`), geht von selbst wieder und kommt jedes genau einmal. Abschalten: Menü „…“ der
Trading-Schule, „Passende Lektionen anbieten“. Ein neuer Anlass ruft `Schooling.offer("name")` und zeigt nur dann etwas,
wenn das `true` ergibt.

**Was der Nutzer schon kann.** `SchoolHabits` schaut drei Sekunden nach einem Klick oder Tastendruck nach, ob etwas Neues da
ist, das eine Lektion als Aufgabe stellt (Fenster offen, Indikator im Chart, Zeichnung, Wert auf der Watchlist, Alarm,
Übungsorder), und merkt es mit `Schooling.did`. Lektionen, deren Aufgaben man alle schon beherrscht, überspringt der Lernweg.
Was ein Berater tut, zählt nicht, und ohne Klick läuft nichts.

## Passt noch alles zum Programm?

Die Lektionen nennen Fenster, Einstellungen, Knöpfe und Spalten beim Namen. Ändert sich ein Name, merkt das nicht erst der
Nutzer: `LessonsFitTheProgramTest` öffnet das Programm im Demo-Modus, spielt ohne Stimme alle Lektionen und Anleitungen durch
und sucht den Ort jedes Begriffs. Eine Aufgabe ist bestanden, wenn „Zeig es mir“ sie löst. Was fehlt, steht mit Titel und
Schritt in der Fehlermeldung und in `ai-trader-desktop/build/school-check/`:

    Den richtigen Optionsschein finden, Schritt 3: „Kursziel“ im Fenster Optionsscheine: …

    AITRADER_FX_TEST=1 bash gradlew :ai-trader-desktop:test --tests demo.ui.fx.research.school.LessonsFitTheProgramTest

Der ganze Lauf dauert einige Minuten. **Wer ein Fenster umgebaut hat**, spielt nur, was dieses Fenster betrifft; das dauert
meist keine Minute. Mehrere stehen mit Komma nebeneinander, die Kennungen sind die aus `PanelKind`:

    AITRADER_SCHOOL_WINDOW=quote AITRADER_FX_TEST=1 bash gradlew :ai-trader-desktop:test --tests demo.ui.fx.research.school.LessonsFitTheProgramTest

`AITRADER_SCHOOL_ONLY=derivate/optionsschein-auswaehlen` (auch mehrere, mit Komma; bei Begriffen das Wort) spielt nur diese,
und zwar so, wie der Nutzer sie bekommt, in frischen Fenstern; der Bericht nennt dann auch, was bei welchem Satz umrandet
war. Ein Fenster, das es noch nicht gibt, ist kein Fehler; es zählt, sobald es da ist.

**Wer etwas umbenennt**, ändert den Namen in den JSON-Dateien mit; meistens ist es ein Wort in `do`, `until` oder `show`.
Stimmt danach auch der Satz nicht mehr, gehört er mit angepasst.

## Dateiformat

Was hier steht, liest der Lader genau so. Geprüft wird es mit

    bash gradlew :ai-trader-desktop:test --tests demo.ui.fx.research.school.SchoolFilesTest

Die Meldungen nennen Datei, Schritt und was zu ändern ist. Auch ein Verweis auf eine Lektion, einen Begriff oder eine
Anleitung, die es nicht gibt, ist ein Fehler. Was gelehrt wird, welche Zahlen zusammengehören und woher sie kommen, steht in
[domain/trading-schule-inhalte.md](../domain/trading-schule-inhalte.md).

Unbekannte Felder sind ein Fehler, damit Tippfehler auffallen. Alles UTF-8, unter
`ai-trader-desktop/src/main/resources/school/`.

### Ordner

    courses.json                      Kurse mit der Reihenfolge ihrer Lektionen
    path.json                         die Fragen für den eigenen Weg beim ersten Öffnen
    windows.json                      Hilfe je Fensterart
    lessons/<kurs>/<lektion>.json     eine Datei je Lektion; welche es gibt, steht allein in courses.json
    terms/index.json                  ["derivate.json", "chart.json", …]
    terms/<thema>.json                Liste von Begriffen
    howto/index.json, howto/<thema>.json
    pictures/index.json, pictures/<name>.svg
    replay/**                         Teil C

Eine Lektion, die in courses.json steht, muss es geben, und umgekehrt. Ein Kurs ohne Lektionen wird nicht angezeigt.
Dateinamen und Kennungen nur mit a–z, 0–9 und Bindestrich.

### courses.json

    [{"id":"derivate","title":"Optionsscheine, Knock-outs und Zertifikate","for":"Ein Satz, wem das hilft.",
      "lessons":["derivate/produkt-waehlen","derivate/optionsschein-auswaehlen"]}]

### path.json

    [{"about":"erfahrung","ask":"Wie gut kennst du dich an der Börse aus?",
      "choices":[{"text":"Ich fange gerade an","means":["BEGINNER"],"courses":["programm","chart"]}]}]

Höchstens eine Frage je Thema. `about` ist `erfahrung`, `produkte` oder `ziel`. Erfahrung und Produkte sind dieselben
Angaben wie in „Mein Handel“ (`TraderProfile`): `means` nennt sie (`BEGINNER`, `SOME`, `EXPERT` oder `SHARE`, `WARRANT`,
`KNOCK_OUT`, `CERTIFICATE`, `ETF`), und was dort schon steht, fragt die Schule nicht noch einmal. `courses` sind die Kurse,
die mit dieser Antwort nach vorn rücken; das Ziel zählt dreifach.

### Lektion

| Feld | Pflicht | Bedeutung |
|---|---|---|
| `id` | ja | `<kurs>/<lektion>`, wie der Pfad |
| `title` | ja | höchstens 60 Zeichen |
| `minutes` | ja | 1 bis 10 |
| `advisor` | nein | `handel` (Vorgabe), `politik` oder `forschung`; `market` aus dem ersten Beispiel wird als `handel` gelesen |
| `needs` | nein | Lektionen, die man vorher kennen sollte |
| `opening` | ja | ein Satz, worum es geht; der Berater spricht ihn zuerst |
| `steps` | ja | siehe unten |
| `remember` | ja | Merksatz, wird am Ende gesprochen und bleibt stehen |
| `next` | nein | Lektionen, die danach passen |
| `terms` | nein | Begriffe, die es im Lexikon gibt (`term` oder `also`) |
| `sources` | nein | `[{"title":"…","url":"https://…"}]`, für Fakten, die sich ändern (Steuern, Zeiten, Regeln) |
| `asOf` | ja | `2026-12-30` |

### Schritte

Ein Schritt hat genau eines der Felder `say`, `task`, `ask`, `replay`.

**Sagen und zeigen:** `{"say":"…","do":[…],"picture":"zeitwert.svg"}`; `do` und `picture` sind freiwillig. Die Handgriffe
laufen nacheinander, während gesprochen wird.

**Selbst machen:** `{"task":"…","until":{…},"hint":"…","show":[…]}`
- `until` fehlt: der Nutzer bestätigt selbst mit „Weiter“ (für Handgriffe, die das Programm nicht erkennen kann).
- `hint` ist Pflicht, sobald es `until` gibt.
- `show` sind die Handgriffe für „Zeig es mir“. Fehlt es, nimmt das Programm den passenden Handgriff zu `until` (Fenster
  öffnen, Einstellung setzen, Zeile wählen, Indikator einschalten, Übungsorder ausfüllen).
- War die Bedingung schon vorher erfüllt, räumt die Schule das vor der Aufgabe weg (schließt das Fenster, stellt die
  Einstellung zurück). Darum muss sich der Text nicht kümmern.

**Fragen:** `{"ask":"…","choices":["…","…","…"],"right":0,"because":"…"}`; zwei bis vier Antworten, `right` zählt ab 0.
`because` ist ein Satz für alle Antworten oder eine Liste mit einer Begründung je Antwort (schöner, wenn die falschen
Antworten verbreitete Irrtümer sind). Die Reihenfolge der Antworten mischt das Programm.

**Zeitreise:** `{"replay":"<übung>","cases":3,"say":"…"}`; `say` und `cases` sind freiwillig, ohne Angabe sind es drei Fälle.
Übungen: `fallendes-messer`, `stopp-setzen`, `trend-oder-seitwaerts`, `muster-erkennen`, `ausbruch`, `verkaufen-lernen`,
`schein-waehlen`.

### Handgriffe (`do`, `show`)

| Handgriff | Felder |
|---|---|
| `{"open":{"window":"chart","instrument":"aktie"}}` | `instrument` freiwillig: `aktie`, `us-aktie` oder `index`, nie ein Name. Ohne Angabe zeigt das Fenster das Wertpapier, mit dem der Nutzer zuletzt gearbeitet hat, sonst eine Aktie. Texte deshalb ohne Firmennamen. |
| `{"close":{"window":"warrants"}}` | |
| `{"set":{"window":"warrants","setting":"Restlaufzeit","value":"6 Monate"}}` | `setting` wie die sichtbare Beschriftung, `value` ein Eintrag der Liste, ein Text oder `an`/`aus`. Reiter gehen genauso. |
| `{"point":{"window":"warrants","target":"Restlaufzeit"}}` | Name einer Einstellung, eines Knopfs, einer Spalte oder ein Wort im Fenster; freiwillig `table`, wenn es mehrere Tabellen gibt |
| `{"select":{"window":"warrants","row":"1"}}` | Zeilennummer ab 1 oder Wörter aus der Zeile; freiwillig `table` |
| `{"press":{"window":"warrants","button":"Üben"}}` | nur Knöpfe, die das Fenster den Beratern freigibt (`AdvisorMay.press`), nie einer der Ordermaske |
| `{"search":{"instrument":"aktie","by":"wkn"}}` | Der Berater tippt oben in das Suchfeld, Buchstabe für Buchstabe, und die Treffer erscheinen. `instrument` wie bei `open`; `by` freiwillig: `name` (der Anfang davon, ohne Angabe), `symbol`, `wkn`, `isin`. Für etwas aus dem Programm selbst steht statt beidem `text`: `{"search":{"text":"Kalender"}}`. Das Feld ist dabei eingerahmt, ein `point` braucht es nicht. Text und Treffer gelten wie der Rahmen nur für ihren Schritt; sollen sie beim nächsten Satz noch da sein, bekommt er dasselbe `search`. |
| `{"draw":{"window":"chart","what":"unterstuetzung","text":"Hier kamen Käufer"}}` | `what`: `unterstuetzung`, `widerstand`, `trendlinie`, `letzter-kurs` (Linien), `letzte-kerze`, `groesste-kerze`, `hoechster-umsatz` (Rahmen um eine Kerze). Das Programm sucht die Stelle selbst, weil Kurse und Zeiten bei jedem anders sind. `text` freiwillig, höchstens 40 Zeichen. |
| `{"indicator":{"window":"chart","name":"rsi","show":true}}` | `name`: `sma`, `ema`, `bollinger`, `rsi`, `macd`, `volume`, `atr`, … (Kennungen aus `IndicatorType`); `show` freiwillig, sonst an |

`window` ist die Kennung aus `PanelKind`, klein geschrieben (`warrants`, `event_calendar`). `main` ist das Hauptfenster
selbst (Suchfeld, Menü, Reiter, Uhr).
Alles, was eine Lektion zeichnet, einstellt oder öffnet, räumt die Schule am Ende selbst auf.

### Bedingungen (`until`), genau eine

| Bedingung | Erfüllt, sobald |
|---|---|
| `{"opened":{"window":"warrants"}}` | das Fenster zu sehen ist |
| `{"setting":{"window":"warrants","setting":"Basispreis","value":"am Geld"}}` | die Einstellung so steht; ohne `value`: sobald der Nutzer sie geändert hat |
| `{"selected":{"window":"warrants","row":"…"}}` | der Nutzer eine Zeile gewählt hat; mit `row`: diese. In einer Liste, die andere Fenster steuert (Watchlist, Depot, Screener …), zählt erst der Doppelklick, denn der einfache Klick markiert nur |
| `{"indicator":{"name":"rsi"}}` | der Indikator im Chart zu sehen ist |
| `{"drawn":{"tool":"horizontal-line"}}` | der Nutzer etwas in den Chart gezeichnet hat; `tool` freiwillig (`horizontal-line`, `trend-line`, `rectangle`, `arrow`, `fibonacci-retracement`) |
| `{"watched":{}}` | ein Wert auf eine Watchlist gekommen ist |
| `{"alarm":{}}` | ein neuer Alarm da ist |
| `{"practiceOrder":{"side":"kauf","type":"limit"}}` | im Übungskonto eine neue Order liegt; beide Felder freiwillig: `kauf`/`verkauf`, `market`/`limit`/`stop`/`stop-limit`/`trailing` |

### Lexikon

    [{"term":"Omega","also":["Hebel, theoretisch"],"short":"…","example":"…","watch":"…",
      "show":{"window":"warrants","target":"Omega"},"related":["Delta"],"lesson":"derivate/omega-und-delta"}]

Pflicht sind `term`, `short` und `example`. `short` ist zugleich der Tooltip im Programm: ein bis zwei Sätze, höchstens 220
Zeichen, beginnt nicht mit dem Begriff. `also` enthält auch die Schreibweise, wie sie im Programm als Spalte oder Feld steht
(„Impl. Vola“, „Bid“), sonst findet das Programm die Erklärung dort nicht. Kein Name darf zweimal vorkommen, auch nicht in
`also`. `related` nennt vorhandene Begriffe. Freiwillig `sources` und `asOf`. Gibt es die Stelle nicht bei jedem Wert,
steht in `show` freiwillig `instrument` wie bei `open`: `{"window":"certificates","instrument":"us-aktie","target":"…"}`.
Hat ein Fenster mehrere Ansichten und nur eine zeigt die Stelle, steht in `show` freiwillig `set`:
`{"window":"ideas","set":{"setting":"Was das Fenster zeigt","value":"Ideen"},"target":"Kaufen"}`. Denn das Fenster öffnet sich so,
wie der Nutzer es verlassen hat; in Anleitungen und Lektionen sorgt dafür der Handgriff `set` nach `open`.

Steht der Begriff für ein Muster, ein Signal oder eine Strategie, nennt `evidence` die Kennungen der gemessenen
[Trefferquoten](../domain/trefferquoten.md): `"evidence":["pattern/double-bottom","pattern/double-bottom/breakout"]`. Die Seite
zeigt dann unter „Gemessen“ je Signal, wie oft es recht hatte und wie oft es ohne das Signal gekommen wäre; ein Klick darauf öffnet
die Karte mit allen Zahlen. `school_term` sagt den Beratern dasselbe. Eine Zahl gehört nie in den Text selbst. Welche Kennungen es
gibt, steht in `SignalCatalog`; der Test meldet eine falsche.

### Anleitungen

    [{"id":"stopp-setzen","question":"Wie setze ich einen Stopp?","also":["Stop-Loss","Verlust begrenzen"],"window":"order",
      "answer":"Zwei, drei Sätze oder kurze Schritte mit Zeilenumbruch.","steps":[…],"lesson":"order/stop-und-stop-limit"}]

Gefunden wird eine Anleitung über ihre Frage, die Liste `also` und ihre Id. Die Suche (`SchoolSearch`, `Words`) kennt Endungen,
zweiteilige Verben („Wie gebe ich … auf?“ ist „aufgeben“) und gängige Synonyme („einrichten“ für „setzen“, „stornieren“ für
„streichen“). Gleichlautende Umformulierungen müssen also nicht in `also`, andere Worte für die Sache schon. Welche Anleitung zu
einer Alltagsfrage zuerst kommen muss, prüft `SchoolQuestionsTest`.

`steps` wie in einer Lektion (nur `say` mit `do`); fehlt es, gibt es kein „Zeig es mir“. `window` und `lesson` freiwillig.

### windows.json

    [{"window":"warrants","purpose":"Ein Satz: Wozu ist das da?","howto":["optionsschein-finden","…","…"],
      "lesson":"derivate/optionsschein-auswaehlen","terms":["Omega","Restlaufzeit"]}]

`purpose` und mindestens eine Anleitung sind Pflicht, `terms` freiwillig (die wichtigsten Begriffe dieses Fensters).

### Bilder

SVG mit `viewBox`, empfohlen 480 × 270, nur `rect`, `circle`, `ellipse`, `line`, `polyline`, `polygon`, `path`, `text` und `g`.
Keine Verläufe, Stylesheets oder eingebetteten Bilder. **Linien und Texte ohne Farbangabe** bekommen die Schriftfarbe des
Farbschemas und stimmen so in Metallic und Dark. Farbe nur, wo sie etwas bedeutet; mittlere Töne, die auf hellem und dunklem
Grund lesbar sind (`#3f8fd2` Blau, `#d98a2b` Orange, `#2f9e6e` Grün für Gewinn, `#d0524f` Rot für Verlust). Keine Füllung im
Hintergrund. Schrift mindestens 14.

### Gesprochener Text

`opening`, `say`, `task`, `ask`, `hint` und `remember` liest eine Stimme vor. Der Test meldet Klammern, `%`, `€`, `$` und
Abkürzungen wie „z. B.“, „ca.“, „bzw.“, „d. h.“ in diesen Feldern. In `short`, `example`, `watch`, `answer`, `choices` und
`because` sind Zeichen erlaubt.
