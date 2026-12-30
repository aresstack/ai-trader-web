# Ereignisse im Chart

Unter dem Bild, direkt über den Zeiten, stehen kleine runde Marken: was mit dem Wert geschehen ist. So sieht man,
ob hinter einem Sprung Quartalszahlen, ein Analyst oder eine Notenbank steckt, und wo man selbst gekauft hat.

| Buchstabe | Was | Klick öffnet |
| --- | --- | --- |
| Q | Quartalszahlen mit Ergebnis gegen Erwartung | den Termin im Kalender, den Bericht oder das Unternehmen |
| K, V | eigener Kauf, eigener Verkauf im gewählten Konto | das Orderfenster |
| D | Dividende | den Termin im Kalender oder das Unternehmen |
| A | Analysten | das Fenster Unternehmen im Reiter Analysten |
| N | Nachrichten, die von dem Wert selbst handeln | die Nachricht |
| W | Wirtschaftsdaten und Notenbanken | den Termin im Kalender |

## Bedienung

- Mit der Maus auf eine Marke: ein Kästchen sagt, wann es war, was es war und was der Kurs daraus gemacht hat. Eine
  Linie führt zur Kerze.
- Klick öffnet, was dahintersteckt. Rechtsklick bietet dasselbe und „Berater fragen“.
- Gefüllt ist, was den Kurs meist bewegt oder bewegt hat. Ein zweiter Rand heißt: hier ist mehr als ein Ereignis. Das
  Kästchen nennt alle, der Klick lässt wählen.
- Der Knopf „Ereignisse an der Zeitachse“ oben rechts blendet jede Art ein und aus und zählt, wie viele im Chart sind.
  Die Wahl gilt für alle Charts und bleibt gespeichert. Was es für einen Wert nicht gibt, ist grau, der Grund steht im
  Hinweis am Eintrag.
- Im Chart eines Optionsscheins stehen die Ereignisse der Aktie dahinter, im Chart der Aktie auch die eigenen Käufe der
  Scheine auf sie.

## Wo eine Marke steht

An der ersten Kerze, deren Kurs das Ereignis kennen konnte (`EventPlaces`, Kern):

- während des Handels an der Kerze, in der es bekannt wurde;
- nach Börsenschluss oder am Wochenende am Anfang des nächsten Handelstags. Das Kästchen nennt trotzdem den Tag, an dem
  es bekannt wurde, und sagt „am nächsten Handelstag“;
- was erst kommt, hat keine Marke.

Welche Uhr zählt, sagt der Handelsplatz des gezeigten Werts (`VenueHours`, siehe [Zeiträume nach Börsentagen](../domain/boersentage.md)).

Was der Kurs daraus gemacht hat, liest das Kästchen aus den Kerzen des Charts: im Tageschart die Bewegung des Tages, sonst
die der ersten halben Stunde. „Weit mehr als üblich“ steht dort ab dem Dreifachen der mittleren Bewegung dieses Charts. Bei
eigenen Käufen zählt, was seitdem aus dem Kurs geworden ist.

Marken, die sich verdecken würden, werden eine. Den Buchstaben gibt das wichtigste Ereignis; die Reihenfolge steht in
`ChartEvents.Kind`.

## Woher die Ereignisse kommen

Der Chart kennt keine Quelle und keine Quelle den Chart. Dazwischen steht `ChartEvents` (Kern, `application.chart`):

```java
ChartEvents ereignisse = setup.services().find(ChartEvents.class).orElse(null);
ereignisse.register(new ChartEvents.Source() {
    public Set<Kind> kinds() { return Set.of(Kind.NEWS); }
    public List<Event> events(Query frage) { … }                    // Wert, Handelsplatz, ab wann, Tageskerzen oder kürzer
    public String missing(Kind art, Instrument wert) { … }          // warum es das für diesen Wert nie gibt; leer, wenn doch
    public void open(Event ereignis, Instrument wert, Listing platz) { … }
});
ereignisse.changed();                                               // es gibt etwas Neues
```

- Alle Charts fragen auf einem gemeinsamen Hintergrund-Thread. Eine Quelle antwortet deshalb aus dem Speicher, liest
  anderswo nach und ruft `changed()` nur, wenn wirklich etwas Neues da ist.
- `Event.at` ist der Zeitpunkt, ab dem ein Kurs antworten kann: die Eröffnung für alles davor, der Schluss für alles danach.
- Gefragt wird nur nach Arten, die gerade eingeblendet sind.
- Wer für einen Wert Seiten lesen muss, wartet, bis ein Chart eine Weile auf ihm steht (`ChartEvents.onScreen`, im Programm
  `Settled`). Beim Blättern durch eine Liste wird nichts gelesen.

- `looked(Event)` sagt einer Quelle, dass jemand das Kästchen liest. Die Nachrichten lassen erst dann eine fremde
  Überschrift übersetzen.

Die Quellen des Programms stehen in `demo.ui.fx.chart.events`: Kalender und frühere Berichte (`ReportEvents`), Dividenden,
Analysten, Nachrichten (`NewsEvents`), eigene Ausführungen (`TradeEvents`) und Wirtschaftsdaten (`EconomyEvents`). Ein Chart
über Monate zeigt von der Wirtschaft nur die Notenbanken, bei einer einzelnen Aktie auch die nicht.

Nachrichten kommen aus dem gemeinsamen `NewsDesk` ([Nachrichten](nachrichten.md)):

- bei einer Aktie alles, was von ihr selbst handelt, nicht, was sie nur erwähnt; ab vier Tagen nur noch Wichtiges;
- bei einem Index das Wichtige aus seinem Markt, bei Gold oder einer Währung, was ihren Namen in der Überschrift hat;
- reicht der Chart weiter zurück als die Meldungen, werden höchstens zwei ältere Seiten nachgelesen.

## Berater

`view_read` nennt die Marken eines Charts mit ihrem Text, `view_point` zeigt eine davon wie mit der Maus, `view_set` blendet
Arten ein und aus („Ereignisse: Analysten“).

## Nur mit echter Anmeldung zu prüfen

Berichtstage und Ergebnisse echter Werte, ob comdirect in der Dividendentabelle Ex-Tag oder Zahltag nennt, wie weit die
Ausführungen eines Kontos zurückreichen und in welcher Währung sie kommen.
