# Nachrichten: in zwei Minuten wissen, was über Nacht wichtig war

Eine Zeile ist eine Geschichte, nicht eine Meldung: Schreiben fünf Agenturen über dasselbe, steht es einmal da, mit
„5 Quellen“. Wer eine Zeile anklickt, liest daneben. Das Fenster zeigt, was `NewsDesk` gesammelt hat, mit oder ohne
Anmeldung bei comdirect, und was schon da steht, bleibt stehen, bis etwas Neueres da ist.

## Was das Fenster zeigt

| Teil | Inhalt |
| --- | --- |
| „Welche Nachrichten“ | Wichtiges, Alles, Meine Werte, Dieser Wert; darunter „Alle Abos“ und jedes Thema, das du oder ein Berater verfolgt, mit der Zahl der neuen Meldungen |
| Themen, Regionen, Zeitraum | kein Haken heißt „alles“; im schmalen Fenster hinter dem Trichter, der leuchtet, solange etwas gefiltert ist |
| Suchfeld | sucht beim Tippen in allen gespeicherten Nachrichten, siehe [Suchen](#suchen) |
| Liste | Überschrift, Uhrzeit, Quelle oder „3 Quellen“, die betroffenen Werte und wie weit ihr Kurs nach der Meldung gelaufen ist; ein blauer Punkt steht vor allem, was seit dem letzten Hinsehen dazukam; „Ad hoc“ kennzeichnet Pflichtmitteilungen |
| Artikel | was der Kurs daraus gemacht hat, Text und Bild, wenn die Quelle beides hergibt, alle Quellen untereinander mit ihrem Weg ins Netz, „Original“ bei übersetzten Überschriften und der Grund, warum etwas wichtig ist |
| Fußzeile | Anzahl, bei einem Wert und bei einer Suche auch seit wann, Stand der Daten, fehlende Quellen; der Tooltip nennt jede Quelle einzeln und sagt, wie weit zurück gesucht wurde |

- **Dieser Wert:** Das Fenster folgt dem Wertpapier im Fokus. Zuerst kommt, was direkt von ihm handelt, darunter unter
  „Erwähnt …“, was ihn nur nennt. Weggelassen wird nichts. Bei einem Optionsschein oder Zertifikat gelten die Meldungen des
  Basiswerts (`NewsFocus`).
- **Land, Region, Index und Branche** teilt das Fenster mit den verknüpften Fenstern, siehe
  [Zweite Stufe: Ort und Branche](../architecture/workspace-and-commands.md#verknüpfung-der-fenster). Wer in der Marktübersicht
  „Japan“ wählt, sieht hier, was es zu Japan gibt, und die Regionen dieses Fensters gelten auch dort. Unter „Wichtiges“ folgt
  dann alles Übrige zu dem Ort, denn von den meisten Ländern ist wenig wichtig. Ein Index steht für seine Unternehmen und die
  Meldungen seines Markts, eine Branche für ihre Unternehmen und Überschriften, die sie nennen (`MarketPart`).
- **Die letzte Wahl gilt.** Steht das Fenster auf „Dieser Wert“, macht der Wert Platz, sobald irgendwo ein Land oder eine Branche
  gewählt wird, und ist mit dem nächsten Wert wieder da. Dieselbe Aktie noch einmal zu wählen genügt, ebenso „Dieser Wert“ in
  der Auswahl oder ein Klick auf den Ort im Titel. Die Meldungen eines Werts richten sich nie nach einem Ort. Sind zwei
  verknüpfte Nachrichtenfenster zu sehen, behält das mit dem Wert ihn, und das andere zeigt den Ort.
- **Der Titel sagt, wovon die Liste handelt.** Den Wert nennt er nur, solange dessen Meldungen zu sehen sind, bei „Wichtiges“,
  „Alles“, einem Thema oder einem Ort nicht (`WorkspacePanel.aboutInstrument`). Dasselbe erfahren die Berater
  (`WorkspaceState.subjectOf`). Ein Wert, der in dieses Fenster gezogen oder für es genannt wird, stellt es auf „Dieser Wert“
  (`PanelSettings.turnedToInstrument`), ein in einer Liste für alle gewählter nicht.
- **Ein Klick auf einen Firmennamen** geht an die Fenster mit derselben Kette. Eine Liste zu einem Ort bleibt dabei stehen.
- **Themen verfolgen:** Das Feed-Zeichen neben der Suche, das im Artikel und „Thema verfolgen …“ im Menü einer Meldung oder
  eines Wertpapiers öffnen denselben Streifen (`FollowInput`). Vorgeschlagen ist, was gerade gesucht wird, sonst der Wert,
  bei einem Optionsschein der Name des Basiswerts, bei einer Meldung ihre wichtigsten Wörter (`StoryTopic`). Suchwörter oder
  Adresse genügen, danach steht das Thema auf dem Bildschirm. Abbestellt wird am Ende derselben Liste.
- **Ältere Meldungen** kommen von selbst dazu, sobald man das Ende der Liste erreicht: zu einem Wert erst alles, was über ihn
  gespeichert ist, dann die nächste Seite bei comdirect, sonst die nächsten 14 Tage aus dem eigenen Bestand.
- **Wo der Artikel steht:** ab 860 Pixeln Breite rechts neben der Liste, im hohen schmalen Fenster darunter, sonst an ihrer
  Stelle. Unter „…“ → „Artikel lesen“ lässt es sich festlegen. Die Trennlinie behält ihren Platz.
- **Tasten:** Pfeile blättern, die Leertaste scrollt den Artikel und geht an seinem Ende zum nächsten, `Esc` führt zurück,
  `Eingabe` öffnet.
- Auswahl und Filter gehören zum Fenster und werden mit der Perspektive gespeichert (`PanelSettings.NewsSettings`), Ort und
  Branche zur Kette (`WorkspaceState.scopeOf`); Lesebereich und Schriftgröße gelten für alle (`NewsWindowMemory`).

## Suchen

Gesucht wird in allem, was das Programm in den letzten 90 Tagen gesammelt hat: in der Überschrift auf Deutsch und im
Original, in den Namen der Werte, der Quelle und dem Thema. Treffer aus der gewählten Liste kommen zuerst, etwa „Wichtige
Treffer“. Darunter folgen unter „Weitere Treffer“ alle anderen, denn wer etwas sucht, weiß meistens nicht, unter welcher
Auswahl es steht. Beide stehen nach dem Datum, das neueste oben. Themen, Quellen und Zeitraum gelten auch für die Suche; ist
ein Ort oder eine Branche gewählt, kommen die Treffer dazu zuerst. Bleibt sie leer, nennt der Tooltip, wie weit zurück gesucht
wurde.

| Eingabe | findet |
| --- | --- |
| `zoll stahl` | Meldungen, in denen beides vorkommt, die Reihenfolge ist egal |
| `"genaue worte"` | nur diesen Wortlaut |
| `zoll` | auch „Zölle“; mit Umlaut getippt zählt der Umlaut, `öl` findet nicht „Olympia“ |
| `VW` | auch, was über Volkswagen geschrieben wird: Eine Firma hat mehrere Namen, und ihre ISIN geht auch |
| `sap` | „SAP“ und „SAPs“, nicht „disappointing“: Bis zu drei Buchstaben zählen nur am Anfang eines Worts |
| `KI` | „KI-Boom“, nicht „Kirche“: Bis zu drei Großbuchstaben sind eine Abkürzung und stehen für sich |
| `eon` | auch „E.ON“ |
| `Muster AG` | auch „Muster“ allein, denn keine Überschrift nennt die Rechtsform |

Die letzten zwei Wochen stehen ohnehin im Speicher und antworten sofort. Die Tage davor liest `NewsDesk.search` in einem
eigenen Thread von der Platte: 90 Tage mit 63.000 Meldungen dauern etwa eine halbe Sekunde. Aus den Treffern werden
Geschichten, der Rest bleibt auf der Platte (`ArchiveSearch`).

## Was der Kurs daraus gemacht hat

An jeder Meldung steht, ob der Markt sie ernst genommen hat. Die Zeile nennt eine Zahl: die Veränderung am ersten Handelstag
nach der Meldung, bei einer Meldung von heute die Veränderung seitdem. Der Artikel zeigt „1. Stunde“, „1. Tag“ und „Seitdem“
und eine kleine Kurslinie, in der ein feiner Strich den Zeitpunkt der Meldung markiert. Der Tooltip nennt Börsenplatz und
Uhrzeit des letzten Kurses. Hat seitdem niemand gehandelt, steht dort „Handel ab 15:30“.

- **Vergleichskurs** ist der letzte Kurs vor der Meldung. Kommt sie nach Börsenschluss, beginnen Stunde und Tag mit dem
  nächsten Handelstag.
- **Börsenplatz:** eine Aktie an ihrer Heimatbörse (Xetra oder New York). Ist die noch zu, antwortet ein deutscher Platz, der
  schon handelt, etwa Tradegate für eine US-Aktie am Morgen. Für einen Schein gilt der Platz, der auch sonst für ihn gewählt ist.
- **Optionsschein:** Der Schein hat eine eigene Zeile „Dieser Schein“, darunter steht sein Basiswert.
- **Meldung ohne Unternehmen** (Zinsen, Zölle, Politik): Es antwortet der Leitindex des Landes, das sie betrifft
  (`StoryMarkets`), bei mehreren Ländern der wichtigste Markt. In der Liste steht er nur bei wichtigen Meldungen. Außerhalb der
  Handelszeit helfen die Indikationen der Société Générale auf DAX, S&P 500 und Dow Jones.
- **Gewicht:** Hat eine Meldung ihre Aktie um mehr als zwei Prozent bewegt, zählt sie mehr, ab zwölf Prozent vier Punkte. Der
  Grund steht im Artikel („Kurs −7,4 % danach“). So kommt auch eine unscheinbare Überschrift unter „Wichtiges“.

`NewsReactions` misst das im Hintergrund: eine Frage nach der anderen, zuerst für das, was gerade auf dem Bildschirm steht,
und eine Antwort gilt für alle Meldungen zu einem Wert aus denselben Tagen. Ein Fenster sagt nur, was es zeigt:

```java
NewsReactions reactions = context.research().findOr(NewsReactions.class, NewsReactions.none());
reactions.show(this, List.of(Question.of(story, isin)));   // eine leere Liste beendet das Nachfragen
reactions.answer(Question.of(story, isin));                // sofort, was bekannt ist
reactions.onChange(() -> Platform.runLater(this::render));
```

## Woher die Meldungen kommen

| Quelle | Was sie bringt |
| --- | --- |
| comdirect über die Verbindung | die Schlagzeilen etwa der letzten zehn Tage mit Text; nach Rubriken geordnet sind sie nicht |
| öffentliche Nachrichtenseiten der comdirect | Rubriken (Top News, Ad hoc, USA …) und die Liste zu einem Wert, zum Weiterblättern; ohne Anmeldung |
| Feeds, Börsenaufsicht, Finviz-Export | siehe [Nachrichten und Insidergeschäfte](../research/nachrichten-insider.md) |
| Abos | siehe [Nachrichten-Abos](../research/nachrichten-abos.md) |

Die Liste der Verbindung reicht nur etwa zehn Tage zurück. Deshalb standen zu einer Aktie früher viel weniger Meldungen im
Programm als auf ihrer Seite bei comdirect. `ComdirectNews` liest diese Seiten jetzt mit, sparsam und nur Überschrift, Zeit
und Link: die Liste aller Meldungen alle zehn Minuten, Top News und Ad hoc alle zwanzig, die übrigen Rubriken alle drei
Stunden, die Liste eines Werts, wenn ihn jemand ansieht. Es geht über den gemeinsamen Abruf `InformerPages`, mit zwei
Sekunden Abstand und einer halben Stunde Ruhe, falls die Seite ablehnt.

Die Rubrik wird an jeder Meldung gespeichert. In der Liste „Alle Themen“ stehen unter „Rubriken der comdirect“ alle, die
vorkommen. Neue Rubriken der Seite erscheinen dort von selbst.

Behalten werden 90 Tage unter `news/cache/archive`, gezeigt werden zuerst 14. Gespeichert werden Überschrift, Zeit, Quelle
und Link, dazu Rubrik und Werte, keine Artikeltexte.

## Die Berater lesen mit

„Was steht da in den Nachrichten?“ beantwortet jeder Berater mit dem, was gerade im Fenster steht, samt Auswahl, Filter und der
offenen Meldung. Er fragt dafür keine Quelle, und eine Quelle, die gerade ablehnt, nimmt ihm nichts weg. Gibt es zu einer Meldung
nur die Überschrift, sagt er das. Wie das zusammenhängt, steht in
[Ein Bestand für alle Nachrichten](../architecture/nachrichten-bestand.md#was-ein-berater-liest).

## Was wichtig ist

`StoryWeight` rechnet nach festen Regeln, ohne Sprachmodell: worum es geht (Zahlen, Übernahme, Zinsen …), wie viele Quellen
es melden, ob der Wert im Depot oder auf einer Watchlist steht, ob es eine Pflichtmitteilung ist, ob comdirect es unter „Top
News“ führt, wie stark der Kurs danach lief. Überblicke, Werbung und Gerüchte verlieren. Der Artikel nennt die Gründe unter „Wichtig:“. „Wichtiges“ zeigt
alles ab `StoryWeight.IMPORTANT`.

## Für andere Fenster: `NewsDesk`

Alle Nachrichten des Programms kommen an einer Stelle zusammen. Wer Meldungen braucht, fragt dort und lädt nicht selbst, siehe
[Ein Bestand für alle Nachrichten](../architecture/nachrichten-bestand.md):

```java
NewsDesk desk = context.research().find(NewsDesk.class).orElse(null);
desk.board().stories();                  // alle Geschichten, die neueste zuerst
desk.about(instrument);                  // zusätzlich die Liste zu diesem Wert lesen, im Hintergrund
desk.reachBack(focus, day);              // was über diesen Wert seit diesem Tag gespeichert ist
Subscription search = desk.search("zoll stahl", null, found -> …);   // ältere Tage, auf dem Thread der Suche
Subscription open = desk.onChange(() -> Platform.runLater(this::render));
story.about(instrument.id(), isin);      // handelt sie direkt von diesem Wert?
```

`board()` enthält die letzten zwei Wochen vollständig (`recent(zone)`) und von den Tagen davor nur, wonach jemand gefragt
hat. Das hat einen Grund: Alle 90 Tage auf einmal kosten 86 MB und bei jeder neuen Meldung mehrere Sekunden Rechenzeit.
`reachBack(day)` holt ganze Tage und ist für das Blättern gedacht; wer nur einen Wert braucht, nennt ihn dazu. Wer ältere Tage
nur einmal lesen will, nimmt `past`: Das liest von der Platte und bringt nichts in die Fenster.

Eine einzelne Meldung öffnet `WorkspaceCommand.OpenNewsArticle` mit `story.id()`, bestimmte Nachrichten `ShowNews` mit den
gewünschten `NewsSettings`, etwa `NewsSettings.following("")` für alle Abos. Überschriften zeigt jedes Fenster auf
Deutsch über `NewsInGerman`, siehe [Nachrichten auf Deutsch](../architecture/nachrichten-auf-deutsch.md).

## Dateien

| Ort | Inhalt |
| --- | --- |
| core `application/news/story` | `NewsDesk` (sammeln), `StoryBundler` (bündeln), `StoryFilter`, `StoryWeight`, `StoryPage` (was ein Fenster zeigt), `ArchiveSearch`, `SearchWords` und `StoryText` (suchen), `StoryTexts` (Artikeltexte), `NewsViews` (was die Fenster zeigen), `DeskHeadlines` (einzelne Überschriften) |
| core `application/news/tools` | `NewsTools`: `data_news` und `data_article` für die Berater |
| core `application/news/reaction` | `NewsReactions` (Kurse zu Meldungen, mit Zwischenspeicher), `PriceCourse` (Rechnung), `StoryMarkets` (Leitindex), `ReactionText` |
| core `application/news/PublicNews` | Anschluss für Listen, die jeder lesen kann |
| `ai-trader-adapter-comdirect` `news/ComdirectNews` | die Nachrichtenseiten der comdirect |
| desktop `research/news` | `StoriesView` (Fenster), `OlderHits` (Treffer aus älteren Tagen), `StoryScopes` (Auswahl oben links), `FollowInput` und `FollowActions` (Thema verfolgen), `StoryList`, `StoryRow`, `StoryReader`, `ValueTag` und `ReactionTable` (Kurs nach der Meldung), `ReactionPrices` (Börsenplatz), `NewsDeskSetup`, `NewsArchiveFiles`, `PublisherPages` (Seiten der Herausgeber lesen) |
| `research-news.css` | Aussehen |

## Offen bis zur ersten echten Anmeldung

- Ob die Verbindung `newsItems` nach einem einzelnen Wert fragen lässt. Das Programm versucht es einmal und schreibt das
  Ergebnis ins Protokoll („Meldungen zu einem einzelnen Wert: …“).
- Ob die öffentlichen Seiten dem Programm antworten und wie sie genau aufgebaut sind („comdirect-Nachrichtenseiten: …“).
  Antworten sie nicht, steht in der Fußzeile, welche Quelle fehlt, und alles andere läuft weiter.
- Ob die Kerzen von 5, 15 und 60 Minuten so weit zurückreichen, wie das Programm annimmt, und ob die aus New York auch den
  Handel vor 15:30 und nach 22:00 enthalten. Sonst fehlt an älteren Meldungen „1. Stunde“, die übrigen Zahlen stimmen trotzdem.
- Ob die Indikationen der Société Générale Kerzen liefern. Sonst steht bei einer Meldung vom Abend „Handel ab …“.
