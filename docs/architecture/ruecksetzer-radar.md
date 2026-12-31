# Rücksetzer-Radar

Das Fenster „Rücksetzer“ zeigt gefallene Aktien und beantwortet zu jeder drei Fragen: Warum ist sie gefallen? Was
wurde früher aus solchen Fällen? Lohnt sich ein genauer Blick? Dahinter steht ein Dienst, den jedes andere Fenster und
jeder Berater nutzen kann, auch wenn das Fenster zu ist: `PullbackRadar` (`application/pullback`).

## Für andere Fenster

```java
PullbackRadar radar = context.research().find(PullbackRadar.class).orElse(null);   // kann fehlen

// Die Liste steht sofort, Gründe und Vergleichsfälle kommen nach.
Subscription running = radar.follow(PullbackUniverse.byClock(clock.instant()), PullbackSpan.TODAY, 40,
        list -> Platform.runLater(() -> show(list.interesting(5))));
running.close();                                        // sonst rechnet er für niemanden weiter

row.stock().name();                                     // „Salubrix Devices“
row.drop().percent();                                   // −8,1
row.finding().brief();                                  // der Grund in einem Halbsatz, leer ohne Beleg
row.verdict().text();                                   // „abwarten: fällt noch“

// Das Fenster mit dieser Aktie öffnen. Bei einem Schein ist die Aktie dahinter gemeint.
context.research().find(PullbackDesk.class).ifPresent(desk -> desk.show(workspace, instrument));
```

- `interesting(5)` sind die Fälle, die zuerst einen Blick verdienen: ein echter Verlust einer einzelnen Firma, Grund
  bekannt, fällt nicht mehr, ähnliche Fälle liefen besser als üblich. Verworfenes und bloßes Auf und Ab fehlen darin, und
  ein kleiner Rückgang (heute unter 2 %) steht hinter jedem deutlichen.
- `explain(aktie, zeitraum)` sagt alles über einen Wert und wartet darauf, nie auf dem JavaFX-Thread aufrufen.
- `changes(aktie)` sagt nur, wie weit sie über jeden Zeitraum gefallen ist; `PullbackSpan.notable(…)` nimmt daraus den
  kürzesten, über den sie auffällig verlor.
- Jede Meldung kommt auf irgendeinem Thread.

„Warum gefallen?“ steht im Rechtsklick-Menü jedes Wertpapiers, dafür muss kein Fenster etwas tun.

Wer eine Liste mit `follow` verfolgt, bekommt dafür laufende Kurse und Gründe, und der Markt wird vom Sammler der Tageskurse
bevorzugt. Wer nicht zu sehen ist, schließt deshalb die Verfolgung. Das Fenster tut das, sobald es zehn Sekunden im Hintergrund
steht. Kommt es zurück, bleiben die alten Zeilen stehen, bis die neue Liste vollständig ist.

**Was rechts steht, bevor jemand etwas wählt,** ist der erste dieser Fälle, und zwar aus der fertigen Liste (`FirstLook`). Dauert
das Lesen länger als zwei Sekunden, wird aus den vorhandenen Zeilen gewählt und am Ende noch einmal nachgesehen. Mit einem anderen
Markt oder Zeitraum wechselt es mit. Sobald der Nutzer eine Zeile anklickt oder rechts zu lesen beginnt, bleibt es stehen.

**Vor der Anmeldung** zeigt das Fenster, was gespeichert ist, und nennt den Tag dieser Kurse. Wo etwas fehlt, steht der Knopf
„Anmelden“ (`BankLogin`), und danach geht es ohne weiteren Klick weiter. Der Dienst merkt spätestens nach einer halben Minute,
dass jemand angemeldet ist oder dass in Watchlist und Depot andere Werte liegen. Sofort merkt er es mit `lookAgain()`, das
übernimmt `DeskMarkets.follow`.

## Was gerechnet wird

**Rückgang.** Schlusskurs vor dem Zeitraum gegen den letzten Kurs, in heutigen Aktien (Splits sind herausgerechnet).
Alle Zeilen einer Liste gelten für denselben Tag. Während des Handels zählt der laufende Kurs, aber nur, wenn zwischen ihm
und dem gespeicherten Verlauf kein Handelstag fehlt.

**Zerlegung.** Markt, Branche und Firma ergeben zusammen den Rückgang.
- Markt: wie stark die Aktie dem Index im Jahr davor gefolgt ist, mal dessen Bewegung. Hat der Index den Tag noch
  nicht, steht der Schnitt aller Werte für den Markt, damit ein alter Stand nicht wie „unverändert“ aussieht.
- Branche: was die vergleichbaren Aktien darüber hinaus verloren haben. Ohne bekannte Branche zählen die, die sich im Jahr
  davor am ähnlichsten bewegt haben.
- Firma: der Rest. `SameBetaTest` hält das Beta gleich mit [dem der anderen Fenster](statistik-je-aktie.md).

**Kein echter Verlust.** Ein Dividendenabschlag und ein Aktiensplit werden erkannt und so genannt. Eine solche Zeile
bekommt weder Vergleichsfälle noch eine Warnung.

**Ähnliche Fälle.** Rückgänge gleicher Größe über denselben Zeitraum, mit oder ohne den Markt, auf derselben Seite des
200-Tage-Schnitts, bei allen Aktien dieses Marktes. Eine Aktie zählt je Rückgang einmal, ein Tag, an dem alles fiel,
höchstens fünfmal. Gekauft wird zum ersten Kurs danach. Daneben steht immer, was dieselben Aktien sonst taten. Unter 20
Fällen heißt es „zu wenige Fälle“, ohne Prozentzahl. Verglichen wird neu, sobald alle Kurse gelesen sind oder weiter zurückreichen.

**Fällt noch, fängt sich, hat gedreht.** Gedreht hat sie mit dem ersten Schluss über dem Hoch des Vortags, solange kein
späterer mehr als die Hälfte dieses Tages wieder abgibt. Nach zwei Tagen ohne neues Tief fängt sie sich.

**Einschätzung.** „einen Blick wert“, „abwarten“ oder „Finger weg“, immer mit dem Hauptgrund dahinter und nie nur als
Farbe. Die Regeln stehen in `Judge.verdict`, die Argumente dafür und dagegen in `Judge.points`.

**Alles verloren?** Bei einer Insolvenz und bei Zweifeln an der Bilanz (`CauseFinding.grave()`) heißt es immer „Finger weg“,
gleich was der Chart zeigt. Vergleichsfälle, Einstieg, Stopp und Schein fehlen dann, und `interesting` lässt die Zeile aus.

## Der passende Schein

Gesucht wird nur für die geöffnete Aktie und nur in der Art, die der Nutzer bevorzugt. Rät die Einschätzung ab, erst auf
Klick.
- Ziel ist der Kurs vor dem Rückgang, sofern die Aktie ihn in dieser Zeit üblicherweise schafft. Die Zeit ist die, nach der
  die Hälfte ähnlicher Fälle den Rückgang aufgeholt hatte, mindestens aber die übliche Haltedauer (`RecoveryAim`).
- Schein, Stückzahl, Gewinn und Verlust kommen aus der gemeinsamen Suche (`FittingProducts`). Ein laufender Kurs löst keine
  neue Suche aus, bessere Vergleichsfälle und ein geändertes „Mein Handel“ schon.
- Nach einem Rückgang erwartet der Markt oft viel Schwankung, und die bezahlt man mit. Ob Scheine deshalb teuer sind, sagt
  [der Dienst für Schwankung](volatilitaet.md); was dann am Ziel übrig bleibt, wenn die Aktie wieder ruhiger ist, rechnet
  `Dearness` mit der gemeinsamen Bewertung aus.
- „Üben“ füllt die Ordermaske im Übungskonto aus (`PracticeDesk.prepare`). Gesendet wird erst dort und nur vom Nutzer.

## Der Grund

Gründe kommen nur aus dem, was jemand veröffentlicht hat, und nur, wenn es zeitlich zum Rückgang passt. Findet sich
nichts, steht dort „kein Grund gefunden“ und keine Vermutung. Ein kleines Auf und Ab heißt „übliche Schwankung“.

| Quelle | Aufwand | Gefragt wird |
|---|---|---|
| Ereigniskalender (Zahlen, Dividenden) | keiner | immer |
| Nachrichten, die das Programm schon hat | keiner | immer |
| Nachrichten zu dieser einen Aktie, SEC-Meldungen, Analysten, Insider | je Aktie | für die zwölf größten Rückgänge und die Zeilen, die man sieht |
| Nachrichtenquellen mit kleinem Tagesvorrat und die Seite der Aktie bei comdirect | knapp | nur für die Aktie im Detail |

Die Nachrichten kommen aus dem [gemeinsamen Bestand](nachrichten-bestand.md) (`SecurityNews`), also sind es dieselben wie im
Nachrichtenfenster. Gibt es zu einer Aktie mehr Meldungen, als behalten werden (`CauseResearch.MOST`), bleiben die, die einen
Rückgang am ehesten erklären.

`HeadlineRules` ordnet eine Überschrift einer Art von Grund zu (Gewinnwarnung, verlorener Auftrag, gekürzte Dividende, Klage,
Zölle, Kapitalerhöhung …), die Formulierungen dafür stehen in `HeadlineWords`. Was keine davon trifft, steht im Wortlaut da.
Eine Insolvenz und Zweifel an der Bilanz nennt sie nur, wenn die Überschrift eindeutig diese Firma meint; geht ein
Zulieferer pleite, bleibt es beim Wortlaut.

`CauseFinder` gewichtet nach Zeitpunkt und danach, wie viel vom Rückgang auf die Firma geht. Das Sprachmodell darf für die
geöffnete Aktie unter diesen Meldungen auswählen und daraus einen Satz bilden, mehr nicht ([KI im
Hintergrund](ki-im-hintergrund.md)). Ohne Modell steht die Überschrift selbst da, auf Deutsch, wenn
[die Übersetzung](nachrichten-auf-deutsch.md) sie kennt.

**Eine Quelle ergänzen:** `CauseSource` umsetzen (Name, Aufwand, Meldungen in einem Zeitraum) und in `CauseSources.of`
einreihen. Kann sie nicht antworten, sagt sie mit `Answer.silent(…)` in einem Satz, warum; das steht dann unter den Gründen.

**Eine Art von Grund ergänzen:** ein Wert in `CauseKind`, sein Muster in `HeadlineWords.KINDS` (das erste passende gewinnt), sein
Gewicht in `HeadlineRules` und, wenn etwas dabei zu bedenken ist, ein Satz in `Judge`. In `HeadlineRulesTest` gehören
erfundene Überschriften dazu, auch solche, die nur so klingen.

Fehlt einem Anbieter der Schlüssel, führt ein Klick unter den Gründen auf die Seite [„Zugänge“](../zugangsdaten.md). Sobald der
Nutzer dort oder im Fenster [„Datenquellen“](datenquellen.md) etwas geändert hat, sucht der Radar von selbst noch einmal
(`askAgain()`).

## Was gemerkt wird

`research/pullback` im Datenverzeichnis:
- `marks.json`: was angesehen, beobachtet oder verworfen wurde, mit Kurs, Grund und Einschätzung von damals. Verworfenes
  bleibt weg, bis die Aktie von neuem fällt.
- `reasons/`: gefundene Meldungen je Rückgang, 150 Tage lang.
- `window.json`: Auswahl und Aufteilung des Fensters.

Nach 20 Handelstagen zeigt der Rückblick (Uhr-Symbol oben rechts), was aus Beobachtetem und Verworfenem wurde, neben dem
Markt in derselben Zeit. So sieht man auch, ob das Verwerfen richtig war.

## Berater

`pullback_list`, `pullback_explain` und `pullback_review` gehen ohne offenes Fenster. Ein Schein wird für die Aktie
dahinter beantwortet, und wie lange er noch laufen sollte, folgt aus der Erholungszeit ähnlicher Fälle.

## Demo-Modus

Die US-Werte der Demo fallen aus neun wechselnden, erfundenen Gründen (`DemoSetbacks`, `DemoCases`), und manchmal findet
sich keiner, siehe [Demo-Modus](../demo-modus.md).
`PullbackWindowTest` bedient das Fenster wie ein Nutzer, `LocalPullbackRadarTest` rechnet mit erfundenen Märkten.
