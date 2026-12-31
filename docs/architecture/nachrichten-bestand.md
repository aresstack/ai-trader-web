# Ein Bestand für alle Nachrichten

Stand: 2026-12-31, Tickets 634 und 635. Was das Fenster „Nachrichten“ zeigt, steht in
[Nachrichten](../oberflaeche/nachrichten.md). Hier geht es darum, woher jeder Teil des Programms seine Meldungen hat.

## Die Regeln

- **Eine Frage lädt nichts.** Wer wissen will, was es Neues gibt, liest den Bestand in `NewsDesk`. Ob eine Quelle gerade
  antwortet, spielt dafür keine Rolle.
- **Die Quellen fragt nur `NewsDesk`:** in seinem Takt (alle drei Minuten, solange jemand Nachrichten vor sich hat, sonst alle
  zehn), weil der Nutzer „Aktualisieren“ wählt, oder weil jemand etwas über ein bestimmtes Wertpapier wissen will (höchstens
  alle zehn Minuten je Wert, egal wie viele danach fragen). `NewsPathsTest` liest die übersetzten Klassen aller Module und wird
  rot, sobald eine andere Klasse eine Nachrichtenquelle selbst fragt.
- **Ein Ausfall nimmt nichts weg.** Zuerst kommen die Meldungen. Darunter steht, welche Quelle zuletzt nicht geantwortet hat,
  warum und von wann ihr Stand ist (`NewsFreshness`).

## Was vorher war

Im Fenster standen Meldungen, und der Politikberater sagte auf „Kannst du die Nachrichten lesen?“, es gebe keine oder ein
Anbieter melde zu viele Anfragen. Es gab nicht einen Bestand, sondern fast jeder Teil des Programms hatte seinen eigenen:

| Wer fragte | Weg | Folge |
| --- | --- | --- |
| Fenster „Nachrichten“ | `NewsDesk`: Verbindung zu comdirect, Zusatzquellen, comdirects Nachrichtenseiten, Abos, 90 Tage auf der Platte | vollständig, auch bei einem Ausfall |
| `data_news` der Berater | `MarketContext` fragte GDELT, Marketaux, Finnhub und die Abos bei jeder Frage selbst | kannte weder comdirect noch das Fenster; lehnten die Anbieter ab (HTTP 429), blieb die Antwort leer |
| `world_news` und die Kugel | `WorldSituation` fragte Verbindung und Zusatzquellen alle fünf Minuten selbst | ein zweiter Stand neben dem Fenster |
| Aktienüberblick, Handelsideen | `BriefingSources` rief `CombinedNews` mit einer eigenen Liste der Verbindung und legte die Überschriften in einer eigenen Datei ab | die Karte „Nachrichten“ kannte andere Meldungen als das Fenster daneben |
| Handelspläne, Alarme auf Meldungen | `CombinedNews.load` je Wert, alle drei Minuten | ohne comdirects Nachrichtenseiten |
| Rücksetzer | `CauseSources` fragte Verbindung und Anbieter getrennt | dieselbe Meldung zweimal, einmal je Quelle |
| Tagesberichte | `CauseReader` mit einer weiteren Liste der Verbindung | wie beim Aktienüberblick |
| Watchlist | `WatchNews` fragte alle vier Minuten nur die Verbindung | vor der Anmeldung kein Hinweis auf Meldungen, bei einem Schein nie |

Der Berater gab also die Antwort eines Anbieters als Stand aller Nachrichten weiter. Dazu kam, dass mehrere Teile des Programms
dieselbe Quelle gleichzeitig oder kurz nacheinander fragten. GDELT erlaubt eine Abfrage alle fünf Sekunden, Marketaux kostenlos
25 am Tag. So entstanden die Ablehnungen, von denen der Berater dann erzählte.

## Wer heute wo liest

| Teil des Programms | Liest |
| --- | --- |
| Fenster „Nachrichten“, Startseite, Meldungen im Chart, Hinweise zu Alarmen | `NewsDesk.board()` |
| alle Berater: `data_news`, `data_article` (`NewsTools`) | `NewsViews` (was das Fenster gerade zeigt), `NewsDesk`, `StoryTexts` |
| Weltlage: Kugel, Vorgänge, `world_news`, `world_overview` | `DeskHeadlines` über den Anschluss `WorldHeadlines` |
| Forschungslabor (`news` im Python-Raum), Hypothesen | `DeskHeadlines.since` |
| Aktienüberblick, Handelsideen, Handelspläne, Alarme auf Meldungen, Rücksetzer, Tagesberichte, Watchlist | `SecurityNews`, der Anschluss für „Was gibt es zu diesem Wert?“ |

## Was ein Berater liest

`data_news` ohne Angaben antwortet mit dem Fenster, das der Nutzer vor sich hat: dieselben Meldungen in derselben Reihenfolge,
dazu die Auswahl („Dieser Wert, …“, Themen, Regionen, Zeitraum, Suche), was davon auf dem Bildschirm steht und welche Meldung zum
Lesen offen ist. Sind mehrere Fenster offen, gilt das zuletzt benutzte, die anderen nennt die Antwort. Ist keines offen, kommt das
Wichtige aus dem Bestand. Mit `isin`, `search`, `from` und `to` geht die Frage durch alles, was in 90 Tagen gespeichert wurde.
Nur `refresh=true` fragt die Quellen nach einem Wert, und auch das nicht öfter als alle zehn Minuten.

`data_article` gibt den Text zu einer Meldung, ohne Angabe zu der, die der Nutzer offen hat. Gibt es keinen, sagt die Antwort
warum, etwa weil comdirect ihn erst nach der Anmeldung herausgibt, und dass nur Überschrift und Anriss bekannt sind. Ein Text wird
einmal geholt und gilt danach für Fenster und Berater (`StoryTexts`).

Das Fenster meldet seinen Stand an `NewsViews`, sobald sich etwas ändert. Der Berater greift nie in die Oberfläche.

```java
NewsViews.Place place = views.open();         // ein Fenster entsteht
place.show(new NewsViews.View(…));            // Auswahl, Meldungen, was auf dem Bildschirm steht, was offen ist
place.used();                                 // der Nutzer hat es benutzt
views.front();                                // das Fenster, das gemeint ist, wenn jemand „die Nachrichten“ sagt
```

Jede Meldung hat einen kurzen Namen aus sechs Zeichen (`NewsStory.code`), auch nach einem Neustart denselben. Damit verlangt ein
Berater den Artikel, auch zu einer Meldung aus `world_news`.

## Zu einem einzelnen Wert: `SecurityNews`

```java
SecurityNews news = services.findOr(SecurityNews.class, SecurityNews.none());
news.known(instrument, since);                        // was da ist, sofort, ohne jemanden zu fragen
news.read(instrument, since, Effort.FREE);            // dasselbe, nachdem die Quellen gefragt sind; dauert, also nie auf dem Thread der Oberfläche
news.latest(since, Duration.ofSeconds(30));           // jede einzelne Meldung, für jemanden, der auf eine neue wartet
Subscription open = news.onChange(this::lookAgain);   // es kann etwas Neues geben
```

Eine Antwort (`Found`) enthält die Meldungen, dazu je Quelle ohne Antwort einen Grund (`silent`) und ob überhaupt eine antwortet
(`reached`). Eine Quelle, die ablehnt, steht also neben den Meldungen und nie an ihrer Stelle. Ein Optionsschein oder Zertifikat
hat die Meldungen seines Basiswerts.

Wie viel eine Quelle gefragt werden darf, sagt `Effort`. Danach richtet sich auch, wer zuerst drankommt:

| Stufe | Gefragt wird | Für |
| --- | --- | --- |
| `NONE` | niemand | Rücksetzer beim ersten Durchgang durch alle Aktien |
| `FREE` | die Verbindung und alle Quellen, die beliebig viele Fragen beantworten | eine von vielen Aktien: Rücksetzer in Sicht, Handelsideen, Tagesberichte |
| `SCARCE` | auch Quellen mit kleinem Tagesvorrat oder langer Wartezeit (`ExternalNewsPort.scarce`: GDELT, Marketaux) | ein Wert, dem der Nutzer folgt: Alarme |
| `FULL` | alles, auch die Seite des Werts bei comdirect | der Wert, den der Nutzer gerade ansieht: Nachrichtenfenster, Aktienüberblick, Handelsplan, ein geöffneter Rücksetzer |

Die Watchlist fragt gar nicht. Sie sieht in den Bestand, sobald `onChange` ruft.

`Inquiries` führt diese Fragen in getrennten Schlangen: Was der Nutzer ansieht, wartet nie auf eine Liste, und eine schnelle Quelle
nie auf eine langsame. Steht zu einem Wert schon eine Frage aus einer Liste an, rückt sie vor, sobald der Nutzer ihn öffnet. Nach
einer Antwort ist zehn Minuten Ruhe, auch wenn andere Teile dasselbe wissen wollen.

## Ein Abruf für alle

- `LiveNews` ist die Verbindung zu comdirect, `CombinedNews` sind die Zusatzquellen. Beide ruft nur `NewsDesk`. Jede Liste einer
  Zusatzquelle wird höchstens alle zehn Minuten gelesen und nie doppelt zur selben Zeit: Wer gleichzeitig fragt, bekommt dieselbe
  Antwort.
- Eine Quelle, die nur nach dem Firmennamen sucht (GDELT), markiert ihre Treffer. Das bleibt bis zum Berater erhalten: „Zuordnung
  unsicher“.
- Artikeltexte liest `StoryTexts`, einmal für alle: `read(story)` für eine Meldung, `article(id)`, wenn nur noch die Kennung des
  Artikels bei comdirect bekannt ist, etwa beim Grund eines Rücksetzers von letzter Woche.
- Die Pflichtmeldungen eines Unternehmens bei der SEC sind auch ein Werkzeug für sich (`data_filings`). `CombinedNews.shared`
  gibt dafür dieselbe Liste weiter, aus der die Nachrichten entstehen.

## Wer Meldungen braucht

```java
NewsDesk desk = context.research().find(NewsDesk.class).orElse(null);
desk.board().stories();                       // die letzten zwei Wochen, sofort
desk.past(focus, "zoll", from, to);           // ältere Tage von der Platte, ohne sie in die Fenster zu holen
desk.about(instrument);                       // die Quellen nach diesem Wert fragen, so wie das Fenster; fertig, wenn der Bestand es hat
new DeskHeadlines(() -> desk).since(instant); // einzelne Überschriften statt Geschichten, zum Zählen
NewsFreshness.gaps(desk.board(), now, zone);  // was fehlen kann, in einem Satz; leer, wenn alle geantwortet haben
```

Eine neue Quelle kommt an einer einzigen Stelle dazu, in `MarketIntel.install`, und steht damit in allen Fenstern und bei allen
Beratern. Hat sie einen kleinen Tagesvorrat, sagt sie das mit `scarce()`.

## Tests

| Was sicher sein soll | Test |
| --- | --- |
| Meldungen mehrerer erfundener Quellen stehen zusammen da, für jeden Fragenden dieselben, und jede Quelle wurde einmal gefragt | `DeskSecurityNewsTest` |
| Eine Quelle lehnt ab, alle lehnen ab, die Verbindung kommt später | `DeskSecurityNewsTest`, `NewsDeskTest` |
| Dieselbe Meldung aus zwei Quellen steht einmal da | `NewsMergerTest`, `NewsDeskTest` |
| Gleichzeitige Fragen ergeben eine Abfrage | `CombinedNewsTest`, `DeskSecurityNewsTest` |
| Die Berater antworten ohne Abfrage, auch wenn ein Anbieter ablehnt | `NewsToolsTest` |
| Niemand sonst fragt eine Quelle | `NewsPathsTest` |

## Nur mit echter Anmeldung zu sehen

- Ob comdirect die Verbindung nach einem einzelnen Wert fragen lässt. Lehnt sie ab, genügen die allgemeine Liste und die Seite des
  Werts.
- Wie schnell ein Alarm auf eine Meldung mit den echten Quellen kommt. Gelesen wird alle drei Minuten.
