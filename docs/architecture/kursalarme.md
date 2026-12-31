# Kursalarme

Das Programm beobachtet für den Benutzer Kurse und Ereignisse und sagt Bescheid. Es gibt genau einen Ort
dafür: `AlertDesk` (Kern, `application.alerts`). Wer einen Alarm setzen, zeigen oder ändern will, fragt ihn;
niemand baut eine eigene Überwachung.

## Einen Alarm setzen

```java
AlertDesk alarme = context.research().find(AlertDesk.class).orElse(null);   // leer: Eintrag ausgrauen

alarme.add(AlertRequest.below(wert, handelsplatz, new BigDecimal("48.20")).note("Dann nachkaufen."));
alarme.addAll(List.of(                                                       // ein Schritt, eine Meldung
        AlertRequest.below(wert, null, stopp).by("Handelsideen"),
        AlertRequest.above(wert, null, ziel).by("Handelsideen").atClose()));
alarme.add(AlertRequest.at(zeitpunkt).title("Demo US legt Zahlen vor").key("event:4711").until(termin));
```

- `handelsplatz` darf `null` sein. Dann gilt der, den das Programm für den Wert öffnen würde.
- `note` steht in der Meldung, `by` sagt, wer den Alarm wollte. Leer heißt: der Benutzer selbst.
- `key` ist ein eigener Name, unter dem man den Alarm wiederfindet (`find`, `remove`). Ein zweiter Alarm mit
  demselben Schlüssel ersetzt den ersten.
- `propose` statt `add`: ein Vorschlag, der erst nach dem Klick des Benutzers zählt. Wer von sich aus eine Idee hat, nimmt diesen Weg.
- `addUnasked` statt `addAll`: Alarme, die zum Bestand gehören und nach denen gerade niemand gefragt hat, wie die für
  Knock-out-Scheine. Sie zählen sofort und stehen in der Liste, aber keine Karte meldet, dass es sie gibt.
- Kein Aufruf blockiert, alle dürfen aus dem Oberflächen-Thread kommen.

`change` beginnt die Beobachtung neu, außer wenn sich nur Notiz, Ende oder „jedes Mal“ ändern. `preview` sagt, was ein Alarm
täte, ohne ihn zu setzen; es blockiert, die Eingabe nimmt deshalb `outlook`.

`alerts(wert)` liefert die offenen Alarme eines Werts, `views()` alle mit Stand, Kurs und Abstand, der nächste
zuerst. `onChange` meldet jede Änderung, `onHit` jeden ausgelösten Alarm, `onAdded` jeden neuen.

## Arten

Jede Art ist eine kleine Klasse, die `AlertCondition` erfüllt (`domain.alerts.conditions`, alles am Chart in
`analysis.alerts`), und ihr `Kind`, das sagt, wie sie heißt und welche Angaben sie braucht. Eingabe, Fenster, Speicher und Werkzeuge der Berater
lesen nur das `Kind`. Eine neue Art braucht deshalb nur eine Zeile: `desk.kinds().register(new …Kind())`.

Eine Bedingung hält nur ihre Einstellungen. Was sie sich zwischen zwei Blicken merken muss (auf welcher Seite
der Kurs war, das Hoch seit dem Setzen), gibt sie als `AlertMemory` zurück. So übersteht es den Neustart.

| Art | wartet auf |
| --- | --- |
| `price` | Kurs über, unter, erreicht; sofort oder zum Tagesschluss |
| `change` | Prozent heute oder seit dem Setzen |
| `trailing` | Rückgang vom Hoch, das mitläuft |
| `entry` | Abstand zum Einstandskurs |
| `extreme` | neues 52-Wochen-Hoch oder -Tief |
| `volume` | ein Vielfaches des üblichen Handels |
| `average` | Kurs über, unter oder an einem gleitenden Durchschnitt; sofort oder zum Kerzenschluss |
| `rsi` | RSI über oder unter einem Wert |
| `signal` | ein Signal eines Indikators, zum Beispiel Goldenes Kreuz oder MACD über seiner Signallinie |
| `drawing` | Kurs an, über oder unter einer Linie, die der Benutzer gezeichnet hat |
| `pattern` | ein Muster im Tageschart: irgendein Kaufmuster, irgendein Verkaufsmuster oder ein bestimmtes |
| `knock_out` | Abstand des Basiswerts zur Schwelle eines Knock-out-Produkts |
| `order_near`, `order_done` | Kurs nahe an einer offenen Order, Order ausgeführt |
| `news`, `insider`, `analysts`, `screener` | etwas, das einmal geschieht, siehe `AlertSource` |
| `date`, `time` | ein Termin rückt näher, eine Uhrzeit ist da |

Was die Arten vom übrigen Programm wissen müssen, holen sie über `application.alerts.sources`: Schwelle und
Basiswert eines Knock-outs (`ProductBarriers`), Termine (`ComingDates`), offene und ausgeführte Orders
(`OwnOrders`), Nachrichten (`Headlines`), Insidergeschäfte (`InsiderReports`) und Bewertungen
(`AnalystRatings`). `AlertSupplies` verbindet sie mit den laufenden Diensten. Bei einem Schein zählen Nachrichten,
Termine und Zahlen des Basiswerts, denn die bewegen ihn. Nachrichten kommen aus dem
[gemeinsamen Bestand](nachrichten-bestand.md): Alle drei Minuten lässt `Headlines` die Quellen lesen, falls das nicht gerade
geschehen ist. Taucht eine schon gemeldete Meldung später bei einer weiteren Quelle auf, bleibt sie gemeldet (`Happening.ids`).

`pattern` wohnt bei der Mustererkennung (`analysis.evidence.PatternCondition`).
Sie sieht jeden fertigen Tag genau einmal an, mit denselben Regeln wie der Chart. Eine Kerzenform zählt mit ihrem
letzten Tag, eine Formation erst, wenn ein Schlusskurs sie bestätigt. Einzelne Kerzen, die alle paar Tage vorkommen
(Doji, lange Schatten), meldet sie nur, wenn man genau sie wählt. In der Meldung steht darunter, wie oft das Muster
bisher recht hatte, sobald es genug Fälle gibt.

Fehlt einer Bedingung etwas, sagt sie es mit `missing()` („Einstandskurs fehlt“, „noch kein Termin bekannt“);
im Fenster steht der Alarm dann auf „wartet“.

Beim ersten Start gibt es genau einen Alarm: „eine Order wird ausgeführt“. Er steht in der Liste und lässt sich
dort ausschalten wie jeder andere.

Jeder Knock-out-Schein im Depot oder Übungskonto bekommt von selbst einen Alarm (`by` = „Depot“, Schlüssel
`knockout:<Schein>`), so weit vor der Schwelle, wie es unter „Meldungen“ eingestellt ist. Wer ihn löscht, bekommt ihn nicht
wieder ([mehr](schein-und-basiswert.md#hinweise-zu-eigenen-scheinen)).

**Treffer einer gespeicherten Suche:** Wer Suchen ausführt, stellt `AlertSearches` bereit (Auswahl und Öffnen)
und reicht neue Treffer mit `desk.happened(…)` herein, `source` = `Happening.SCREENER`, die Suche im Detail
`profile`.

### Was gemeldet wird

Nachrichten, Insidergeschäfte und Bewertungen fragt der Dienst alle paar Minuten bei ihrer `AlertSource` ab und nach jeder
Anmeldung sofort. Wer selbst Bescheid gibt, ruft `desk.happened(…)` oder, wenn er alles nennt, was er bis jetzt weiß,
`desk.answered(quelle, …)`.

- **Neu** ist, was seit dem Setzen des Alarms geschah (`NewOnes`). Was schon da war, merkt sich der Alarm beim ersten Blick. Der
  zählt nur, wenn die Quelle geantwortet hat: Fehlt die Anmeldung oder gibt es einen Fehler, gilt nichts als gesehen.
- **Warum gerade nichts kommt**, sagt die Quelle mit `missing(alarm)` („Bewertungen erst nach der Anmeldung“, „Quelle antwortet
  nicht“). Dann steht der Alarm auf „wartet“.
- **Bewertungen** liest `AnalystRatings` werktags von 7 bis 21 Uhr stündlich, sonst einmal am Tag, aber nur für Aktien mit einem
  solchen Alarm und höchstens sechs auf einmal, denn dafür startet unsichtbar ein Browser. Gleiche Stände ersetzen sich
  (`JsonSecurityInfoStore`). Wie oft die Fenster lesen, ändert das nicht.
- **Insidergeschäfte** kommen von der amerikanischen Aufsicht. Bei allen anderen Aktien ist die Art deshalb grau.
- **Orders** werden gemeldet, sobald sie ausgeführt sind. Nach einer Anmeldung oder Unterbrechung vergleicht `AlertSupplies` die
  frisch geladene Liste mit dem Zeitpunkt, bis zu dem die Alarme Bescheid wussten (`answeredUntil`), und holt den Rest nach.
- **Termine**, die in die Abwesenheit fielen, kommen beim nächsten Start („am Dienstag Quartalszahlen“).

### Indikatoren

`average`, `rsi` und `signal` rechnen mit denselben Rechnern wie der Chart (`IndicatorEngine`, `IndicatorSignals`),
deshalb stimmt der Alarm mit der Linie im Chart überein.

- **Welche Kerzen:** Tage, Stunden, 15 oder 5 Minuten (`AlertBars`). Kerzen eines Tages hebt der Anbieter nur einige Tage
  auf. Ein Durchschnitt über 200 braucht deshalb Tageskerzen; die anderen stehen grau in der Liste, mit dem Grund dahinter.
- **Sofort** zählt die laufende Kerze mit, so wie der Chart sie zeichnet, und meldet höchstens einmal je Kerze. **Zum
  Kerzenschluss** wartet auf das fertige Ergebnis. Ein `signal` meldet immer erst zum Kerzenschluss, denn vorher kann es
  wieder verschwinden.
- **Die Marke** ist ein Kurs: der Durchschnitt von jetzt, beim RSI der Kurs, bei dem er den Wert erreichen würde. So hat
  auch ein solcher Alarm einen Abstand, eine Linie im Chart und einen Platz in der Reihenfolge.
- **Die Trefferquote** steht in der Meldung dabei, sobald sie für dieses Signal gemessen ist (`Evidence`, Tageschart).

### Gezeichnete Linien

`drawing` merkt sich nur, welche Linie gemeint ist (`DrawnLines.Line.reference()`), und liest sie bei jedem Blick neu aus
dem Speicher der Zeichnungen. Zieht der Benutzer die Linie weiter, wandert der Alarm mit, ohne auszulösen. Löscht er sie,
wartet der Alarm („Linie gelöscht“) und gilt wieder, sobald „Rückgängig“ sie zurückholt.

- Es gehen waagerechte Linien, Trendlinien, beide Linien eines Kanals, Ober- und Unterkante eines Rechtecks und jede
  Fibonacci-Linie. Notizen, Kreise und Pfeile kann kein Kurs berühren (`AlertActions.touchable`).
- Eine schräge Linie ist im Chart gerade zwischen Kerzen, nicht zwischen Uhrzeiten: Eine Nacht ist so lang wie eine Minute.
  Der Alarm rechnet genauso und nimmt die Kerzen des Charts, in den sie gezeichnet wurde.

Ein Chart öffnet die Eingabe für eine Zeichnung so:

```java
context.research().find(AlertActions.class).ifPresent(alarme ->
        alarme.onDrawing(chart, x, y, wert, handelsplatz, zeichnung, kursUnterDerMaus, kerzenlaenge));
```

## Ein Alarm für eine ganze Liste

„Wenn einer meiner Werte heute 5 % fällt“ ist ein einziger Alarm. Er gilt für das Depot, für die Basiswerte der eigenen Scheine
oder für eine Watchlist, und wer später dazukommt, zählt von selbst mit.

```java
AlertCondition minus5 = new ChangeCondition(Since.TODAY, Direction.DOWN, BigDecimal.valueOf(5));
alarme.add(AlertRequest.of(null, null, new ListCondition(OwnLists.DEPOT, "Mein Depot", minus5)).repeating());
context.research().find(AlertActions.class).ifPresent(eingabe -> eingabe.openList(knopf, x, y, liste));   // fragt den Benutzer
```

- **Die Listen** nennt `AlertLists` (`desk.lists()`), gefüllt von `OwnLists`: „Mein Depot“ und „Meine Basiswerte“ aus dem Depot der
  Bank und den Übungskonten zusammen, danach die Watchlists. Solange etwas nicht bekannt ist, etwa vor der Anmeldung, gilt nichts
  als weggefallen. Ein Alarm beobachtet höchstens 100 Werte (`AlertLists.MOST`).
- **Jeder Wert bekommt einen gewöhnlichen Alarm** (`Alert.partOf`), den `ListMembers` anlegt und wieder wegnimmt. Er wird beobachtet,
  gespeichert und nachgeholt wie jeder andere, steht aber nur in der Liste, solange er etwas zu sagen hat. `alerts(wert)` kennt ihn
  nicht, `covering(wert)` schon, `reported()` nennt alle, die sich gemeldet haben.
- **Ändern, ausschalten und löschen** lässt sich nur der ganze Alarm. Bei einem einzelnen Wert führen diese Einträge dorthin.
- **`AlertView.parts()`** sagt, wie es bei jedem steht, der nächste zuerst. Wer sich gerade gemeldet hat oder schon jenseits der Marke
  steht, kommt zum Schluss, denn dort passiert so bald nichts.
- **Arten:** alles, was bei jedem Wert dasselbe heißt (`AlertKind.takesList`). Ein bestimmter Kurs, eine gezeichnete Linie, Orders,
  Suchen und Uhrzeiten gehen nicht.

Geprüft mit `ListAlarmsTest` und `OwnListsTest`, im Programm mit `AlertsInTheProgramTest` und `AlertsWindowTest`.

## Eingabe, Linie, Spalte

Überall, wo ein Wert steht, setzt ein Rechtsklick den Alarm: `AlertActions` hängt „Alarm …“ in das gemeinsame Menü
der Werte (`InstrumentActions`), auch bei den Treffern der Suche in der Titelleiste. Zeigt der Mauszeiger im Chart auf
einen Kurs, steht darüber „Alarm bei 48,20 €“ und setzt ihn sofort. In einem Fenster, in dem es nur um eines geht, steht der
passende Alarm fertig daneben (`AlertOccasion`): „Alarm bei Insiderkauf“, „Alarm bei neuer Analystenbewertung“, mit Häkchen,
solange er gilt. Dafür reicht es, dass `Target.from` das Fenster nennt; einzeln liefert ihn `AlertActions.on(wert, anlass)`.
Wer aus einem eigenen Fenster heraus fragen will:

```java
context.research().find(AlertActions.class).ifPresent(alarme ->
        alarme.open(knopf, x, y, wert, handelsplatz, kurs));        // wert, handelsplatz, kurs dürfen null sein
```

- `AlertInput` ist die kleine Eingabe an Ort und Stelle. Was sie fragt, liest sie aus `AlertKind.fields()`; eine neue
  Art braucht keine eigene Oberfläche. Eine Art, die für den Wert nicht geht, steht grau in der Liste, mit dem Grund
  aus `unavailable()` in Klammern dahinter.
- `AlertPreset` nennt Kurse, auf die sich ein Alarm lohnt: Einstand, letztes Hoch und Tief, runde Marken, fünf Prozent.
  Der beste steht schon im Feld. `AlertOutlook` sagt vor dem Setzen, bei welchem Kurs der Alarm käme und wie weit es noch
  ist, und lädt dafür im Hintergrund die Kerzen, die die Art braucht.
- Der Hinweis unter der Eingabe sagt bei einem Schein auch, wo die Aktie dann steht, und bei einer Aktie, was die eigenen Scheine
  dann wert sind (`OtherSide`, siehe [In Kursen der Aktie denken](schein-und-basiswert.md#in-kursen-der-aktie-denken)).
- Steht der Kurs schon jenseits der Marke, stellt die Eingabe bei Kurs, Durchschnitt und gezeichneter Linie von selbst auf die
  andere Richtung um. Bei den übrigen Arten, und wenn der Benutzer die Richtung gewählt hat, bleibt sie, und ein Satz sagt, ab wann
  der Alarm zählt (`AlertCondition.already`).
- Oben in der Eingabe steht der Wert. Wer dort klickt, wählt stattdessen „Jeder in „Mein Depot““ oder eine andere Liste.
- Was in einer Liste gerade nicht geht, ist grau und nennt den Grund (`AlertKind.impossible`). Lange Listen wie die der
  Muster haben eine Suche (`SearchableChoice`).
- `AlertLines` zeichnet jeden Alarm, der an einem Kurs hängt, in alle Charts des Werts (`PriceLines`), auch den, der
  gerade eingegeben wird. Ziehen ändert ihn, ein Rechtsklick auf die Linie ändert oder löscht ihn. Ausgelöste bleiben
  zwölf Stunden stehen. Die Schwelle eines Knock-outs liegt im Chart des Basiswerts.
- `AlertColumn` füllt die Spalte „Alarm“ der Watchlist mit dem nächsten Alarm; ein Klick in die Zelle öffnet die Eingabe.

## Das Fenster „Kursalarme“

`AlertsPanel` zeigt jeden Alarm als eine Zeile: Ausgelöste oben mit Uhrzeit und Kurs, dann Vorschläge, dann die
beobachteten, der nächste zuerst. Sortiert wird nach `AlertView.NEAREST_FIRST`, solange niemand auf einen Spaltentitel
klickt. Die Zeilen folgen den Kursen jede Sekunde an Ort und Stelle; umgeordnet wird nur beim Wechsel des Zustands sofort,
sonst höchstens alle fünf Sekunden, damit unter der Maus nichts wegspringt.

- **Das Symbol** links sagt den Zustand und schaltet ihn um: ausgelöst → gesehen, beobachtet → aus, erledigt oder aus → an.
  Ein Vorschlag wird mit ✓ und ✕ in seiner Zeile beantwortet. Diese Knöpfe darf kein Berater drücken.
- **Schmal** steht der Alarm unter dem Namen, sobald für die Spalte „Alarm“ kein Platz mehr ist. Er nimmt dann die ganze Breite
  der Zeile, und der Stand rückt nach oben neben den Namen. Ein zu langer Name wird gekürzt wie in der Watchlist (`ShortName`).
  Breit hat der Alarm eine eigene Spalte, dazu kommen Kurs und die kleine Kurslinie (`AlertCourse`) der letzten 60 Tage mit
  der Marke darin.
- **Die Auswahl** über der Liste zeigt alle, nur überwachte, nur ausgelöste oder nur die des Werts im Fokus; ein Schein
  zählt dabei für seinen Basiswert. Sie bleibt über den Neustart (`alerts/window.json`).
- **Ein Alarm für eine Liste** ist eine Zeile und nennt, wer am nächsten dran ist: „−5 % heute · am nächsten: Demo Chemie AG“.
  Wer sich gemeldet hat, steht mit eigener Zeile darüber, bis der Benutzer es gesehen hat, und danach unter „Ausgelöst“.
- **Ein Doppelklick oder Enter** gibt den Wert wie in jeder Liste an die verknüpften Fenster weiter, „Zeigen“ im Menü der
  Zeile führt dorthin, wo der Alarm hingehört. Entf löscht, die Leertaste schaltet um. Gelöschtes holt „Rückgängig“ auf der
  Karte zurück.
- **Die Wörter** für den Stand („noch 1,2 %“, „11:32 zu 98,40 €“) kommen aus `AlertWords`. Liste und Berater sagen so dasselbe.

Im Demo-Modus legt `DemoAlerts` beim ersten Start von jeder Sorte einen Alarm an, nahe am Kurs des Augenblicks (Kennung
`demo-…`). „Jetzt auslösen (Demo)“ im Menü einer Zeile schickt den erfundenen Kurs für 25 Sekunden über die Marke
(`DemoMarket.quote`, danach `release`) oder erfindet eine passende Nachricht. So lässt sich der ganze Weg bis zu Karte,
Ton und Ansage ansehen. Geprüft wird das Fenster mit `AlertsWindowTest`.

## Stopp und Ziel nach einem Kauf

Fehlt einem Kauf der Stopp oder das Ziel, fragt eine Karte einmal „Stopp und Ziel als Alarm?“ und geht nach einigen
Sekunden von selbst. „Setzen“ legt beide an, danach lassen sich die Linien im Chart ziehen.

- **Wo sie liegen**, rechnet `PositionAlarms` mit den Regeln des Handelsplans (`PlanMarks`), passend zur üblichen Haltedauer
  aus dem Händlerprofil. Ein Schein wird an seinem Basiswert beobachtet, bis zu seinem letzten Tag. Bei einem Put liegt der
  Stopp oben. Bei einem Knock-out liegt er höchstens auf halbem Weg zur Barriere.
- **Gefragt wird nicht**, wenn schon ein Alarm auf dieser Seite wartet, wenn der Stopp als Order mitging, wenn der Basiswert
  unbekannt ist oder kein Kurs da ist. Nachkaufen fragt nicht noch einmal.
- **Beide Depots:** `PositionOffers` hört auf das Übungskonto (`PracticeBroker.onEvent`) und auf ausgeführte Orders der Bank.
  Die Nummer des Bankdepots steht nirgends. Schlüssel: `position:<UEBUNG-n oder depot>:<Wert>:stop` und `…:target`.
- **Verkauft** heißt: die beiden Alarme gehen mit. Ein ausgelöster bleibt in der Liste.
- **Löst einer aus**, bietet seine Karte im Übungskonto „Verkaufen“ an. Das füllt den Orderschein, gesendet wird nichts.
- Abschalten: Einstellungen, „Meldungen“, „Nach einem Kauf Stopp und Ziel anbieten“.

Geprüft mit `PositionAlarmsTest` und, vom Kauf bis zum Verkauf, mit `PositionOffersTest`.

## Alarme eines Handelsplans

„Alarme“ im Handelsplan setzt je einen an Einstieg, Stopp und Ziel (`PlanAlarms`, Schlüssel `plan:<Plan>:entry`, `:stop`,
`:target`). Sie gehören dem Plan: Wird dort oder im Chart ein Preis verschoben, zieht der Alarm mit, und ist der Plan
abgeschlossen oder widerlegt, sind sie weg. Im Chart steht dafür nur die Linie des Plans, solange sie zu sehen ist.
Löst einer aus, führt seine Karte zum Plan. Mehr in
[strategien-und-handelsplan.md](../trading-system/strategien-und-handelsplan.md).

## Werkzeuge der Berater

„Sag Bescheid, wenn SAP unter 200 fällt“ genügt. Das Thema `alarm` (`AlertTools`) öffnet sich bei Wörtern wie „Alarm“,
„Bescheid“ oder „erinner“.

| Werkzeug | Aufgabe |
| --- | --- |
| `alarm_list` | alle Alarme mit Kennung, Stand, Abstand und Kurs, oder nur die eines Werts |
| `alarm_kinds` | worauf ein Alarm warten kann, mit den Angaben jeder Art, und was für einen Wert nicht geht und warum |
| `alarm_create` | setzt einen Alarm oder schlägt ihn vor, mit `list` für jeden Wert einer Liste |
| `alarm_change` | ändert, schaltet, nimmt einen Vorschlag im Namen des Nutzers an, vermerkt „gesehen“ |
| `alarm_delete` | löscht oder zieht einen Vorschlag zurück |

- **`asked` entscheidet.** Hat der Nutzer den Alarm verlangt, gilt er sofort und gehört ihm; die Karte nimmt ihn mit „Rückgängig“
  zurück. Ohne `asked` ist er ein Vorschlag des Beraters mit eigener Karte und zählt erst nach „Setzen“. Seine eigenen Vorschläge
  ändert ein Berater frei, alles andere nur mit `asked`. Auch Ändern und Löschen lässt sich auf der Karte zurücknehmen (`AlertUndo`).
- **Ohne Wert** ist der gemeint, den der Nutzer vor sich hat, am Handelsplatz, den er sieht. `venue` nimmt einen Handelsplatz oder
  eine Währung.
- **`list`** nimmt den Namen einer Liste oder einen Teil davon („Depot“). Ohne weitere Angaben meldet sich jeder Wert, der heute 5 %
  fällt, und zwar jedes Mal. Welche Listen es gibt, sagt `alarm_kinds`.
- **Die Antwort** nennt, worauf der Alarm wartet, wie weit es noch ist und zu welchem Kurs. Sie warnt, wenn der Kurs schon jenseits
  steht oder die Marke so weit weg ist, dass Wert oder Währung verwechselt sein könnte. Denselben Alarm setzt sie nicht zweimal.
- **`settings`** liest `AlertSettings`, so wie Modelle schreiben: `percent=5; direction=down`, dasselbe als JSON, mit dem Wert oder
  mit den Worten der Liste. Ein Dezimalpunkt ist nie ein Tausenderpunkt. Was nicht passt, beantwortet der Fehler mit dem, was es gibt.
  Eine neue Art ist damit von selbst auch für die Berater da.

Geprüft mit `AlertToolsTest` im laufenden Programm und `AlertSettingsTest`.

## Regeln der Überwachung

- **Nur der Wechsel zählt.** Ein Alarm löst aus, wenn der Kurs die Marke von der anderen Seite erreicht oder
  überspringt. Steht er beim Setzen schon jenseits, muss er erst zurück. Als Anfang zählt der Kurs, der dort beim Setzen
  bekannt ist, auch wenn der Handelsplatz erst danach gefunden wird. Arten, die auf den Kursverlauf schauen, beginnen
  ebenso mit dem Kurs beim Setzen, auch wenn die Kerzen erst nach einem Sprung da sind; bis dahin sagt der Alarm
  „Kursverlauf wird geladen“.
- **Jedes Mal** heißt: nach dem Auslösen muss der Kurs die Marke um 0,2 % verlassen, ehe sie wieder zählt. Bei einer
  Veränderung in Prozent muss er ein Viertel davon aufgeholt haben: Wer den ganzen Tag um −5 % pendelt, meldet sich einmal.
  Bis dahin steht dort „schon gemeldet“ statt eines Abstands. Neue Hochs und ungewöhnlicher Handel kommen einmal am Tag.
- **Ein Abo je Handelsplatz**, egal wie viele Alarme darauf liegen (`AlertFeed`).
- **Nichts geht verloren.** Jeder Alarm weiß, bis wann er beobachtet wurde. Fehlen mehr als zwei Minuten
  (Programm aus, Rechner im Ruhezustand, Verbindung weg), geht `AlertReplay` die Zeit mit Kerzen durch und
  meldet, was dabei ausgelöst hätte, mit `missed()` und dem Zeitpunkt von damals. Innerhalb einer Kerze gilt
  die Reihenfolge Anfang, Ausschlag gegen die Richtung, Ausschlag in die Richtung, Ende. Gibt es keine Kerzen,
  zählt der nächste Kurs, ebenfalls als verpasst.
  Meldungen, Termine und Orders dieser Zeit kommen mit ihrem Tag nach, aber ohne den Kurs von heute.
- **Nie still tot.** `AlertView.waiting()` sagt, warum gerade nicht beobachtet werden kann: Verbindung
  getrennt, Handelsplatz geschlossen, kein Kurs, eine Quelle ohne Antwort. Steht ein offener Handelsplatz zwei Minuten still, fragt der
  Dienst die letzten Umsätze, weil der Anbieter manchmal mit alten Kursen antwortet.
- **Der Tag gehört dem Kurs, nicht der Uhr.** Morgens vor Handelsbeginn nennen Handelsplätze noch den Kurs von
  gestern; der löst keinen Alarm „heute −5 %“ aus.
- Gespeichert wird unter `alerts/`. Eine Art, die das Programm nicht kennt, bleibt unverändert erhalten.

Geprüft wird das ohne Oberfläche mit gestellter Uhr und gestellten Kursen: `AlertDeskTest`, `AlertReplayTest`,
`AlertConditionsTest`, für den Chart `IndicatorAlertsTest` und `DrawingAlertsTest`, im ganzen Programm `ChartAlertsTest`.
`EveryAlertKindTest` lässt jede Art im laufenden Programm auslösen und wird rot, wenn eine neue dort fehlt.

## Meldungen

Was das Programm von sich aus zu sagen hat, geht über einen Weg, egal ob Alarm, ausgeführte Order, fertiger
Bericht oder Störung:

```java
context.research().find(Notifications.class).ifPresent(meldungen -> meldungen.tell(
        new Notice("bericht:" + tag, Notice.Kind.REPORT, "Morgenbericht ist fertig", "Drei Werte brauchen Aufmerksamkeit.",
                wert, clock.instant(), () -> Stagehand.get().open(PanelKind.TODAY, null))
                .offering(Notice.Action.of("Vorlesen", this::vorlesen))));
```

- Dieselbe `id` ersetzt die frühere Karte. `settle(id)` räumt sie weg, wenn die Sache anderswo erledigt wurde.
- `amend(notice)` ergänzt, was inzwischen bekannt ist: Der Text ändert sich auf derselben Karte und im Verlauf, ohne Ton
  und ohne dass die Meldung wieder als neu gilt.
- Eine leere Zeile im Text beginnt einen Absatz. „−3,1 %“ und „+2,4 %“ stehen in Rot und Grün (`NoticeText`).
- `about(zeilen)` ist für eine Karte über mehrere Dinge: Jedes steht auf einer eigenen Zeile (`Notice.Line`), die dorthin führt.
  Wer die Karte schickt, nimmt eine erledigte Zeile mit `amend` heraus.
- `open` ist der Ort, zu dem ein Klick auf die Karte führt. Er darf Zeit brauchen, der Aufruf kommt nicht aus
  dem Oberflächen-Thread.
- `saying` nennt die Sätze, die ein Berater ansagt, `moving` die Richtung des Kurses für den Ton, `offering`
  kleine Knöpfe auf der Karte.

Gezeigt werden sie in `demo.ui.fx.notify`: `NoticeCenter` stapelt die Karten unten rechts und führt den
Verlauf hinter der Glocke in der Titelleiste. Alarme und Störungen bleiben stehen, bis sie jemand wegklickt,
der Rest geht nach einigen Sekunden von selbst und zählt weiter als ungelesen.

Die Karten nehmen höchstens gut ein Drittel der Höhe des Fensters ein, denn darunter liegt, womit der Benutzer arbeitet. Die neueste
ist immer zu sehen, die anderen warten hinter „2 weitere“ und rücken nach, zuerst die, die bestätigt werden wollen. Ihre Zeit läuft
erst, wenn man sie sieht. Geht derselbe Alarm wieder los, nachdem seine Meldung gelesen wurde, bekommt er im Verlauf einen neuen
Eintrag, und der alte bleibt.

Ton, Ansage, Meldung des Betriebssystems, Wiederholen bis zur Bestätigung und Ruhezeiten stehen in
`NoticeSettings` und auf der Seite „Meldungen“ in den Einstellungen. Ist der Ton des Programms aus
(`SoundSwitch`), bleibt es still. Windows zeigt eine Meldung nur, wenn das Programm nicht im Vordergrund ist
(`WindowsNotices`); geht das nicht, steht der Grund neben der Einstellung und die Karte bleibt.

`AlertNotices` macht aus Alarmen Meldungen: ausgelöst, verpasst („während du weg warst“, alle auf einer Karte),
gesetzt (mit „Rückgängig“), vorgeschlagen (mit „Setzen“ und „Ablehnen“). Karte und Alarm werden gemeinsam
bestätigt. `AlertPlaces` weiß, wohin ein Alarm führt: zum Chart, zu den Nachrichten, zum Ereigniskalender.

Fällt der Markt, melden sich die Werte einer Liste einer nach dem anderen. Der erste bekommt seine Karte wie jeder Alarm. Ab dem
zweiten spricht eine gemeinsame Karte für alle, solange niemand die erste gesehen hat: „3 Alarme aus „Mein Depot““, jeder auf einer
Zeile, die zu seinem Chart führt. Was binnen einer Minute dazukommt, steht nur dabei und macht keinen Ton mehr.

### Was auf der Karte eines Alarms steht

```text
Demo Chemie AG unter 69,35 €                    11:30
68,31 €, −6,0 % heute

06:35 gemeldet: Gewinnwarnung bei Demo Chemie AG

Deine Positionen seit dem Kauf:
Demo Chemie AG: −9,1 %
Call 70,00 €: 0,148 €, −83 %
```

Die Karte steht sofort da. Was erst gelesen werden muss, sucht `AlertBackground` danach und trägt es mit `amend` nach. Was
andere Teile des Programms wissen, ergänzt die Karte nur: Geht dort etwas schief, kommt sie trotzdem.

- **Der Grund** (`AlertReason`): „nach den Zahlen von heute Morgen“ steht neben dem Kurs, wenn es im Ereigniskalender steht.
  Darunter kommt die wichtigste Nachricht über den Wert selbst seit dem letzten Börsenschluss (`NewsDesk`). Dass sie der
  Grund ist, behauptet die Karte nicht, sie sagt nur, was wann gemeldet wurde. Eine fremdsprachige Schlagzeile wechselt auf
  Deutsch, sobald sie übersetzt ist.
- **„Grund: …“** gibt es nur vom Rücksetzer-Radar, und nur wenn ein Wert ohne solche Nachricht deutlich gefallen ist. So
  fragt nicht jeder Alarm die Quellen und das Sprachmodell.
- **Die eigenen Positionen** (`OwnPositions`): die Aktie selbst und jeder Schein darauf, im Depot der Bank und im
  Übungskonto. Scheine folgen ihrer Aktie erst einen Moment später, deshalb werden ihre Kurse nach zwei Sekunden gelesen.
- **Beim Alarm auf einen Schein** steht unter seinem Kurs, was die Aktie dahinter macht. Kommt ein Knock-out näher, steht dort
  die Aktie mit der Schwelle, und darunter, was der eigene Schein gerade bringt.
- Verpasste Alarme bekommen nichts davon: Was damals galt, weiß niemand mehr, und was jetzt gilt, passt nicht dazu.

Im ganzen Programm prüfen das `AlertsInTheProgramTest` und `AlertCardTest`, die Karten einzeln `NoticeCenterTest` und
`AlertNoticesTest`.
