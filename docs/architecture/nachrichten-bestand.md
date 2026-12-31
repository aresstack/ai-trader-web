# Ein Bestand für alle Nachrichten

Stand: 2026-12-31, Tickets 634 und 635. Was das Fenster „Nachrichten“ zeigt, steht in
[Nachrichten](../oberflaeche/nachrichten.md). Hier geht es darum, woher jeder Teil des Programms seine Meldungen hat.

## Die Regeln

- **Eine Frage lädt nichts.** Wer wissen will, was es Neues gibt, liest den Bestand in `NewsDesk`. Ob eine Quelle gerade
  antwortet, spielt dafür keine Rolle.
- **Die Quellen fragt nur `NewsDesk`:** in seinem Takt (alle drei Minuten, solange jemand Nachrichten vor sich hat, sonst alle
  zehn), weil der Nutzer „Aktualisieren“ wählt, oder weil jemand ein bestimmtes Wertpapier ansieht (`about`, höchstens alle
  zehn Minuten je Wert, egal wie viele danach fragen).
- **Ein Ausfall nimmt nichts weg.** Zuerst kommen die Meldungen. Darunter steht, welche Quelle zuletzt nicht geantwortet hat,
  warum und von wann ihr Stand ist (`NewsFreshness`).

## Was vorher war

Im Fenster standen Meldungen, und der Politikberater sagte auf „Kannst du die Nachrichten lesen?“, es gebe keine oder ein
Anbieter melde zu viele Anfragen. Es gab nicht einen Bestand, sondern drei:

| Wer fragte | Weg | Folge |
| --- | --- | --- |
| Fenster „Nachrichten“ | `NewsDesk`: Verbindung zu comdirect, Zusatzquellen, comdirects Nachrichtenseiten, Abos, 90 Tage auf der Platte | vollständig, auch bei einem Ausfall |
| `data_news` der Berater | `MarketContext` fragte GDELT, Marketaux, Finnhub und die Abos bei jeder Frage selbst | kannte weder comdirect noch das Fenster; lehnten die Anbieter ab (HTTP 429), blieb die Antwort leer |
| `world_news` und die Kugel | `WorldSituation` fragte Verbindung und Zusatzquellen alle fünf Minuten selbst | ein zweiter Stand neben dem Fenster |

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
| Aktienüberblick, Handelspläne, Alarme auf Meldungen, Rücksetzer, Tagesberichte, Watchlist | werten noch selbst aus, teilen sich aber die Abrufe, siehe unten |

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

## Ein Abruf für alle

- `LiveNews`: Die Antwort der Verbindung gilt eine Minute für jeden, der `load()` ruft. Wer fragt, während eine Abfrage läuft,
  bekommt deren Antwort. Ein Fehler wird allen gesagt, die gewartet haben, und nicht behalten. `fresh()` fragt immer; das tut nur
  `NewsDesk`.
- `CombinedNews`: Jede Liste einer Zusatzquelle wird höchstens alle zehn Minuten und nie doppelt zur selben Zeit gelesen.
  `shared(quelle)` gibt dieselben Listen an jemanden, der eine Quelle einzeln braucht. So liest `MarketContext`, der für die
  Rücksetzer die Quellen vergleicht.
- Eine Quelle, die nur nach dem Firmennamen sucht (GDELT), markiert ihre Treffer. Das bleibt bis zum Berater erhalten: „Zuordnung
  unsicher“.

## Wer Meldungen braucht

```java
NewsDesk desk = context.research().find(NewsDesk.class).orElse(null);
desk.board().stories();                       // die letzten zwei Wochen, sofort
desk.past(focus, "zoll", from, to);           // ältere Tage von der Platte, ohne sie in die Fenster zu holen
desk.about(instrument);                       // die Quellen nach diesem Wert fragen; fertig, wenn der Bestand es hat
new DeskHeadlines(() -> desk).since(instant); // einzelne Überschriften statt Geschichten, zum Zählen
NewsFreshness.gaps(desk.board(), now, zone);  // was fehlen kann, in einem Satz; leer, wenn alle geantwortet haben
```

## Was noch offen ist

Aktienüberblick (`BriefingSources`), Handelspläne (`PlanIdeaSources`), Alarme (`AlertSupplies`), Rücksetzer (`CauseSources`),
Tagesberichte (`DailyDesks`, `CauseReader`) und Watchlist (`WatchDesk`) fragen nicht mehr doppelt, führen aber noch eigene Listen
und kennen deshalb weder comdirects Nachrichtenseiten noch die gespeicherten 90 Tage. Der nächste Schritt ist, sie auf `NewsDesk`
und `DeskHeadlines` umzustellen und mit einem Test zu sichern, dass niemand sonst eine Quelle fragt. Wie das geht, zeigt die
Startseite (`today/cards/Headlines`).
