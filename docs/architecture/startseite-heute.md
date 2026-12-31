# Startseite „Heute“

Die erste Perspektive beim Start. Ohne einen Klick sieht man, wie der Markt steht, was das Depot macht, welche Termine
anstehen und welcher Wert einen zweiten Blick verdient. Jede Zeile führt in das passende Fenster.

## Bedienung

- **Klick auf eine Zeile** öffnet, worum es geht: den Chart des Wertes, die Meldung, den Termin, die Order. Der nächste
  Klick benutzt dasselbe Chartfenster. **Klick auf den Titel einer Karte** öffnet das Fenster mit dem ganzen Thema.
- **Rechtsklick auf einen Wert** zeigt das gemeinsame Menü für Wertpapiere (Kaufen, Alarm, passender Schein …).
- **Verschieben:** eine Karte am Titel ziehen, oder „…“ in der Karte > „Nach vorn“, „Nach hinten“. Danach gilt diese
  Reihenfolge. Zurück zur Tageszeit: „…“ oben im Fenster > „Reihenfolge nach Tageszeit“.
- **Ausblenden:** „…“ in der Karte. Zurück kommt sie über „…“ oben im Fenster > „Karten“.
- **Märkte wählen und ordnen:** „…“ in der Karte „Märkte“, oder einen Markt mit der Maus an eine andere Stelle ziehen.
- Beim nächsten Start öffnet sich wieder, was zuletzt offen war. Wer „Heute“ schließt, bekommt es nicht aufgedrängt.

## Was auf der Seite steht

| Karte | Woher | Platz |
|---|---|---|
| Märkte | Kurse und Tagesverlauf der Indizes, Euro/Dollar, Öl, Gold, Zinsen | immer oben |
| Tagesbericht | `ReportCard`: den [Bericht der Tageszeit](../research/tagesberichte.md) mit einem Klick anhören; darunter, worauf er zu achten rät, abends zuerst, was davon eingetreten ist, am Wochenende die Bilanz der Woche | morgens und am Wochenende gleich hinter den Märkten, abends hinter Depot und Terminen, während des Handels hinter allem mit Kursen |
| Heute wichtig | Ereigniskalender: wichtige Termine und die eigener Werte; an ruhigen Tagen auch die nächsten sieben Tage | morgens vorn, sonst in der ersten Reihe |
| Nachrichten für mich | `NewsDesk`, deutsche Schlagzeilen, eigene Werte zuerst; auch ohne Anmeldung | in der Mitte |
| Mein Depot | Depot der Bank: Wert, heute, gesamt, stärkster und schwächster Wert, nah an Stopp oder Knock-out, offene Orders. Kurse in fremder Währung sind umgerechnet; in „heute“ zählt die Bewegung der Währung mit | während des Handels vorn, abends an zweiter Stelle |
| Übungskonto | das Übungskonto, sobald es benutzt wurde; nie mit dem Depot verrechnet | hinter dem, was das echte Geld betrifft |
| Meine Werte in Bewegung | Depot, Übungskonto und Watchlists, mit dem Grund, wenn einer bekannt ist | abends und am Wochenende vorn |
| Stark gefallen | `PullbackRadar`, höchstens fünf ab 2 % Minus, mit Grund; an einem ruhigen Tag fehlt sie | in der Mitte |
| Ideen | `IdeasDesk`, höchstens drei, oder „Heute nichts, was sich aufdrängt“; mit Chance und Risiko des Produkts, das der Nutzer meistens kauft, dazu eigene Positionen, bei denen dieselben Regeln zum Ausstieg raten | morgens weit vorn |
| Alarme | `AlertDesk`: ausgelöste und die nächsten | hinten |

Regeln, die für alle gelten:

- Höchstens fünf Zeilen je Karte. Auf einem großen Bildschirm werden es bis zu 16 (`PageFit.lines`); jede Karte erfährt
  in `TodayMoment.lines()`, wie viele Platz haben. Erst danach werden die Zeilen höher. Eine Karte, deren Dienst fehlt oder die nichts zu sagen hat, erscheint nicht.
- Zu einem Schein steht in der zweiten Zeile, was die Aktie dahinter heute macht, und wann er verfällt, wenn das in den
  nächsten 30 Tagen ist. Die Aktien hinter gehaltenen Scheinen zählen bei Terminen und Nachrichten als eigene Werte.
- „Im Depot“ heißt immer das Depot der Bank. Ein Wert, der nur im Übungskonto liegt, heißt auch so, egal welches
  Konto gerade gewählt ist. Bei den Terminen kommt das Depot vor allem anderen, und die Zahlen eines Werts aus
  Übungskonto oder Watchlist weichen keinem Bericht, den niemand beobachtet.
- Der Satz über den Markt entsteht aus den Zahlen (`MarketSentence`), nicht aus einem Sprachmodell.
- Abends stehen die US-Märkte vorn, am Wochenende heißen die Karten „Die Woche an den Märkten“ und „Nächste Woche“.
- Die kleinen Tageslinien zeigen den Handelstag nach der Regel aller Charts (`docs/domain/boersentage.md`): der letzte
  ganz, bis der neue Kurse hat, dann nur der neue. Linie und Veränderung daneben gehören immer zum selben Tag; bis zur
  ersten Kerze eines neuen Tages gibt es keine Linie. Rechnet die Bank nachts schon mit dem neuen Vortagesschluss,
  kommt der richtige aus den Tageskerzen (`DayCourses.settled`); bis sie da sind, steht keine Veränderung da statt
  einer falschen Null. Eine Linie, die weiter zurückreicht als die Veränderung daneben, ist grau. Hat ein Wert im
  Depot heute noch keinen Kurs, zählt er für „heute“ mit null, nicht mit dem Gewinn von gestern.
- Ohne Kurse behauptet keine Karte etwas: „Heute nichts, was sich aufdrängt“ steht erst da, wenn gesucht wurde.
  Solange noch Kurse geladen oder ausgewertet werden oder eine Rechnung läuft, heißt es „Noch nichts, was sich
  aufdrängt“, mit dem Grund daneben.
- „Xetra öffnet in 2 Stunden“ und „Heute Feiertag in den USA“ kommen aus `VenueCalendars` und `TradingCalendar`.

## Sofort da

Die Seite erscheint mit dem zuletzt gespeicherten Stand, die Karten füllen sich einzeln. Ohne Verbindung bleibt dieser
Stand stehen, mit seiner Uhrzeit und „Anmelden“.

Gibt es keinen Stand oder liegt Neueres auf der Platte, zeigt jede Karte, was sie ohne die Bank weiß (`TodayCard.offline`):

| Karte | ohne Anmeldung |
|---|---|
| Märkte | Schlusskurse der Indizes aus den gespeicherten Tageskerzen (`LastCloses`), Euro/Dollar als Referenzkurs der EZB, Zinsen |
| Meine Werte in Bewegung | dieselben Tageskerzen der eigenen Werte; bei einem Schein die Aktie dahinter |
| Stark gefallen | was `PullbackRadar` gespeichert hat |
| Übungskonto | seine Bücher liegen auf dem Computer; ohne Kurse steht keine Null für heute da |
| Nachrichten, Termine, Alarme, Ideen, Tagesbericht | wie sonst auch |
| Mein Depot | nur der letzte Stand |

Jeder Kurs sagt, von welchem Tag er ist („gestern“, „Fr 15:02“). Der Stand der letzten Anmeldung weicht nur einem Stand
von einem späteren Tag. Dieser Inhalt wird nicht gespeichert, sondern bei jedem Start neu ermittelt.

Gespeichert wird 30 Sekunden nach dem ersten Inhalt, dann bei
Änderungen und beim Beenden.

Beim allerersten Start hat der Ereigniskalender viele Wochen zu lesen. Die Tage, die auf der Seite stehen, liest er
zuerst (`CalendarReader.readFirst`); sie sind nach wenigen Sekunden da.

| Datei unter `<home>/research/today/` | Inhalt | in der Tagessicherung |
|---|---|---|
| `page.json` | ausgeblendete Karten, eigene Reihenfolge, gewählte Märkte, ob die Einladungen schon da waren | ja |
| `cache/contents.json` | der letzte Inhalt der Karten, ohne vollständige Depotnummern | nein |

Beim allerersten Start stehen dort drei Einladungen: Bei comdirect anmelden, Mit dem Übungskonto beginnen, Rundgang mit
dem Berater. Jede geht für sich weg, wenn sie angenommen oder geschlossen wird, die erste auch nach der Anmeldung. Beim
nächsten Start kommen sie nicht wieder, außer die Einrichtung (`docs/einrichtung.md`) wurde noch nicht zu Ende geführt.

## Eine Karte beisteuern

Jede Karte ist eine eigene Klasse und meldet sich an. Die Seite selbst kennt keine.

```java
services.find(TodayCards.class).ifPresent(cards -> cards.register(new NotesCard(notes)));
```

```java
final class NotesCard implements TodayCard {
    @Override public String key() { return "notes"; }                     // bleibt für immer gleich
    @Override public String title() { return "Meine Notizen"; }
    @Override public TodayTarget target() { return TodayTarget.window(PanelKind.WHITEBOARD); }
    @Override public int rank(DayPhase phase) { return phase == DayPhase.EVENING ? 5 : 60; }

    @Override public TodayContent load(TodayMoment moment) {
        return notes.latest().map(note -> TodayContent.of(List.of(TodayLine.of("text", note.text()))))
                .orElse(TodayContent.NOTHING);                            // dann erscheint sie nicht
    }
}
```

Ein Beispiel aus dem Programm, mit großer Zeile und eigenem Ziel je Zeile: `application/daily/ReportCard`.

- `load` läuft im Hintergrund und antwortet sofort mit dem, was bekannt ist. Fehlt noch etwas, holt die Karte es selbst
  im Hintergrund und antwortet mit `pending(true)`; dann wird sie nach einer Sekunde wieder gefragt, nach
  acht Sekunden nur noch alle fünf.
- `NOTHING` heißt, dass es gerade nichts zu sagen gibt. Die Karte wird dann erst nach `every(…)` wieder gefragt, ohne
  eigene Angabe nach 30 Sekunden. Rechnet ihr Dienst nach dem Start noch, antwortet sie deshalb mit `PENDING`.
- Ein Fehler lässt den letzten Inhalt stehen.
- Die Zeit kommt aus `TodayMoment`, nie aus `Instant.now()`: Der Demo-Modus hält die Uhr an.
- Kleine Tageslinie: `TodayLine.course(…)`. Grün und Rot nur für Kursbewegungen (`Trend.of(prozent)`), sonst `Trend.NONE`.
- Lebt die Karte von Daten der Bank, gibt `needsBroker()` `true` zurück. Ohne Verbindung bleibt dann ihr letzter Inhalt;
  gab es keinen, antwortet `offline(…)`, wenn die Karte ohne die Bank etwas weiß.

## Aufbau

| Teil | Aufgabe |
|---|---|
| `TodayOverview` (Core) | fragt die Karten, ordnet sie, merkt sich Inhalte und Einstellungen; läuft auch ohne Fenster |
| `application/today/cards` | die Karten und was sie gemeinsam brauchen: `TodayQuotes` (Kurse), `DayCourses` (Tageslinien), `OwnValues` (eigene Werte), `Underlyings` (Aktie hinter einem Schein) |
| `TodayTools` | Beraterwerkzeug `today_read`: alles, was auf der Seite steht, auch ohne offenes Fenster |
| `TodayFeature` (Desktop) | hängt alles ein |
| `TodayPage`, `CardFrame`, `CardView`, `MarketsView` | die Seite; `PageFit` rechnet aus, wie die Karten ohne Scrollen passen |
| `BrokerDepot`, `PracticeDepot`, `Depots` | lesen Depot und Übungskonto getrennt und wählen beim Öffnen das richtige aus |
| `TodayNavigator` | führt eine Zeile in ihr Fenster. Handelsideen, Ereigniskalender und Tagesberichte bekommen gesagt, welche Idee, welcher Termin und welcher Satz gemeint ist (`tell`); in den anderen Fenstern wird die Zeile mit demselben Text gewählt. Zeigt das Nachrichtenfenster gerade ein anderes Wertpapier, wechselt es zu dem der Schlagzeile |
| `TodayPresentation` | Karten und Zeilen für den Berater: jede lässt sich zeigen, die Kennung ist der Schlüssel der Karte |

`BrokerDepot` liest das Depot der Bank auch dann, wenn gerade das Übungskonto gewählt ist. Beträge der beiden stehen nie
in einer Summe.

## Prüfen

- Fachlogik: `application/today/**` im Test des Cores, ohne Fenster.
- Bedienung im ganzen Programm: `TodayInProgramTest` (mit `AITRADER_FX_TEST=1` und Xvfb).
- Ohne Anmeldung und danach: `TodaySignedOutTest`; von Hand mit `-Daitrader.demo.login=later`.
- Demo-Modus: `--demo`, eine andere Uhrzeit mit `-Daitrader.demo.time=2026-12-29T19:30:00Z`.

Nur mit einer echten Anmeldung zu prüfen: ob die Suche der Bank Öl, Gold und die Indikationen findet, die Tageslinien
der Indizes, ab wann die Bank mit dem neuen Vortagesschluss rechnet, die Tagesveränderung des echten Depots, der Abstand
zu Stopp und Knock-out, die Aktie hinter echten Scheinen.
