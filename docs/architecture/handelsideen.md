# Handelsideen

Das Fenster „Handelsideen“ beantwortet die Frage „Was könnte ich gerade kaufen oder verkaufen?“. Eine Idee ist ein
Vorschlag mit Gründen und Gegenargumenten, keine Anweisung: **Sie löst nie selbst eine Order aus.** Regeln und
gemessene Zahlen wählen aus und rechnen, ein Sprachmodell formuliert und wägt höchstens ab. Drängt sich nichts auf,
steht genau das da.

## Was das Fenster zeigt

| Ansicht | Inhalt |
| --- | --- |
| Ideen | „Kaufen“ (höchstens fünf, höchstens zwei je Branche), „Halten oder Verkaufen“ für alles im Depot und im Übungskonto, „Beobachten“ für Aktien, denen noch ein Schritt fehlt |
| Bilanz | das Ideenbuch: was aus jeder früheren Idee wurde, welche Quelle, welcher Berater und welcher Schein recht hatte |
| Beraterdepots | was die drei Berater mit je 10.000 € Spielgeld aus den Ideen gemacht haben |

- **Üben** kauft im Übungskonto, **Order** füllt ein gesperrtes Orderformular, **Alarm** setzt Stopp und Ziel als
  Kursalarme, **Abwägen** lässt einen Berater dafür und einen dagegen sprechen, **Ausblenden** macht Platz für die
  nächstbeste Idee.
- Gerechnet wird an der Aktie. Daneben steht das bevorzugte Papier aus „Mein Handel“, mit echten Scheinen aus
  `FittingProducts` und der Stückzahl aus `PositionSize`.
- Einstieg, Stopp und Ziel der gewählten Zeile stehen in jedem Chart der Aktie (`IdeaPriceLines`), solange das Fenster
  sichtbar ist. Verschieben lassen sich diese Linien nicht.
- Ein Klick wählt, ein Doppelklick übergibt den Wert an gekoppelte Fenster, Rechtsklick und Ziehen gehen wie in jeder
  Liste. Bei einer gehaltenen Position ist damit das Papier im Depot gemeint, also der Schein.

## Wie eine Idee entsteht

`TradeIdeas` (`application/ideas`) rechnet im Hintergrund, vor und nach dem Handel in Frankfurt und New York
(`IdeaSchedule`), beim Start, wenn einer dieser Zeitpunkte verpasst wurde, und auf Knopfdruck.

1. **Quellen** (`IdeaSource`) sehen jede Aktie der gewählten Märkte und melden Kandidaten. Quellen mit einer eigenen
   Abfrage je Aktie kommen erst bei den 30 auffälligsten dran (`Stage.NARROW`).
2. **Ausschlüsse** (`IdeaSelection`): die Regel hat bisher klar Geld verloren, unter 2 Mio. Umsatz am Tag, Pennystock,
   Quartalszahlen in den nächsten zwei Handelstagen, zu große Spanne, Stopp enger als eine übliche Tagesschwankung,
   Chance kleiner als das doppelte Risiko.
3. **Punkte**: Gründe verschiedener Herkunft zählen voll, jeder weitere derselben Herkunft nur halb so viel wie der
   davor. Fünf Zeichen in einem Chart sind keine fünf unabhängigen Gründe. Gegenargumente ziehen ab. Es reicht ab 40
   Punkten und, wenn die Regel keinen messbaren Vorteil hat, mit Gründen aus mindestens zwei Richtungen.
4. **Auswahl**: höchstens fünf, höchstens zwei je Branche. Was schon dasteht, weicht nur einer deutlich besseren Idee.

Jeder Schritt hinterlässt seine Zahl. Deshalb kann das Fenster sagen, warum etwas da ist (`TradeIdea`), warum etwas
fehlt (`absence`, `noticed`) und was gut genug war, aber keinen Platz fand (`outdone`).

| Quelle | Was sie beiträgt | Kann eine Idee anführen |
| --- | --- | --- |
| Rücksetzer im Aufwärtstrend, Ausbruch | Kursregeln, an alten Kursen nachgerechnet (`RuleReplay`) | ja |
| Gemessene Signale | Muster, Indikatoren und Strategien aus den [Trefferquoten](../domain/trefferquoten.md) | nur mit messbarem Vorteil |
| Quartalszahlen | besser als erwartet, und der Kurs sprang darauf an | ja |
| Thesen | offene Thesen des Nutzers und der Berater | ja, wenn die These die Aktie selbst nennt |
| Weltlage | wem ein Vorgang hilft oder schadet | nur belegt und solange der Kurs nicht reagiert hat |
| Branche, Unternehmen, Insiderkäufe, Nachrichten, Grund des Rückgangs, Eigene Screener | sprechen für oder gegen eine Idee | nein |
| Berater | schlagen über `ideas_record` vor, durch dieselbe Prüfung | mit zwei Gründen verschiedener Herkunft |

Jeder Grund nennt seine Quelle. Eine Quelle, deren Ideen Geld verlieren und schlechter laufen als der Markt, zählt
nach 15 abgeschlossenen Ideen halb und ist nach 30 aus (`SourceWeight`). In der Bilanz kann der Nutzer das selbst
anders einstellen.

**Ältere Ideen** werden bei jedem Durchlauf neu beurteilt (`StandingIdea`). Die Liste zeigt sie, wie sie heute
aussehen, das Ideenbuch behält den Wortlaut von damals. Eine Idee, deren Regel sich auf mehr Kursen nicht bestätigt,
verlässt die Liste und wird im Buch zu Ende verfolgt.

## Halten oder Verkaufen

`HoldingRules` urteilt allein nach dem Kurs, nie nach dem Kaufpreis: ein Stopp, der dem Hoch im Abstand von drei
üblichen Tagesschwankungen folgt, der lange Trend, und ob der Kurs heiß gelaufen ist. Eigener Stopp und eigenes Ziel
gehen vor. Bei einem Schein zählen dazu Restlaufzeit, nötige Bewegung und Abstand zur Knock-out-Schwelle. Nachrichten,
Zahlen und Weltlage stehen daneben (`HoldingVoices`), ändern den Rat aber nicht.

## Ideenbuch und Beraterdepots

Jede vorgeschlagene Idee wird aufgeschrieben (`IdeaStore`, Tabelle im Datenbestand auf der Platte) und bis zu Stopp,
Ziel oder Ablauf verfolgt (`IdeaFollower`), mit Kosten und mit dem Vergleich zum Index. Dazu kommt, was der
vorgeschlagene Schein und die anderen Papiere gebracht hätten. Das sind gerechnete Preise, keine gehandelten.

Die Beraterdepots (`depots/DepotReplay`) werden jedes Mal aus dem Ideenbuch gerechnet: Jeder Berater kauft, was zu
seinem Fach passt, höchstens zwei Werte am Tag und fünf zugleich, etwa 200 € Verlust am Stopp, mit den Gebühren des
Übungskontos.

## Für andere Fenster und für die Berater

```java
IdeasDesk desk = context.research().find(IdeasDesk.class).orElse(null);   // kann fehlen
IdeaBoard board = desk.ideas().board();             // steht sofort, rechnet nichts
Runnable end = desk.ideas().listen(() -> ...);      // jeder neue Stand, kommt nicht auf dem JavaFX-Thread
desk.show(workspace, idea.id());                    // öffnet das Fenster mit dieser Zeile, auch mit einer ISIN
```

Die Berater haben `ideas_today`, `ideas_explain`, `ideas_record`, `ideas_results` und `ideas_depots`. Mit „diese Idee“
ist gemeint, was im Fenster gerade gewählt ist (`InFront`).

**Eine Quelle ergänzen:** `IdeaSource` schreiben und in `IdeasFeature` in die Liste der Quellen eintragen. Die Kennung
(`id`) steht im Ideenbuch und wird nie umbenannt. Wer nur stützt, meldet `Candidate.support(...)`, wer eine Idee
tragen kann, `Candidate.lead(...)`.

## Tests

`IdeaSelectionTest`, `TradeIdeasTest` und die Tests je Quelle rechnen ohne Oberfläche. `IdeasInProgramTest`,
`IdeaBookInProgramTest`, `AdvisorDepotsInProgramTest` und `IdeaInOtherWindowsTest` bedienen das Fenster im
Demo-Programm. Sie warten mit `IdeasAtRest`, bis Trefferquoten und Ideen zur Ruhe gekommen sind; ein Vergleich mit
einem älteren Stand wird sonst zufällig rot.

## Was nur mit echtem Zugang zu prüfen ist

Die Demo rechnet mit erfundenen Kursen. Mit echter Anmeldung bei comdirect sind anzusehen: wie lange der erste
Durchlauf über ganze Märkte dauert, ob echte Scheine zu den Ideen gefunden werden und wie schnell ihre Preise kommen,
wie viele Ideen an einem gewöhnlichen Tag übrig bleiben, und ob die gehaltenen Scheine ihre Aktie finden.
