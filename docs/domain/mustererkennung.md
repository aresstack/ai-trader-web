# Automatische Chart- und Kerzenmuster-Erkennung (Issue #32)

Stand: 2026-12-30. Code: `ai-trader-analysis`, Paket `com.aresstack.aitrader.analysis.pattern`.
Anzeige: `ai-trader-desktop`, `demo.ui.fx.chart.PatternLayer` und `PatternPopup`.

Die Einordnung bullisch, bärisch oder neutral ist die herkömmliche Lesart der Form in der
Charttechnik. Sie beschreibt das Muster und ist keine Vorhersage. Es wird keine Wahrscheinlichkeit
ausgegeben, und die Erkennung löst nie eine Handelsoperation aus. Wie oft ein Muster in der Vergangenheit
recht hatte, misst ein eigener Dienst: [Trefferquoten](trefferquoten.md).

## 1. Bibliotheksentscheidung

Entscheidung: **eigene Regeln für den ganzen Katalog, keine neue Abhängigkeit.** Die Erkennung
liegt hinter der Schnittstelle `PatternDetector`; ein Adapter um eine Bibliothek kann später
über `PatternRegistry.register` dazukommen, ohne dass Chart, Screener oder Backtest etwas merken.

| Kandidat | Geprüft | Abdeckung | Urteil |
|---|---|---|---|
| Ta4j 0.18 (schon eingebunden, MIT) | Klassen im Paket `org.ta4j.core.indicators.candles` des Jars gelistet | 11 von 44 Kerzenvarianten: Engulfing (2), Harami (2), Doji, Hammer, Hanging Man, Inverted Hammer, Shooting Star, Three Black Crows, Three White Soldiers. Keine Chartformation, keine Trendlinien. | Nicht genutzt. Zu wenig, und die Schwellen sind je Klasse fest verdrahtet und untereinander nicht einheitlich. |
| TA-Lib Java `io.github.ta-lib:ta-lib` 0.8.4 | Auf Maven Central vorhanden (0.8.1, 0.8.3, 0.8.4, zuletzt 2026-12-04), POM: BSD-3-Clause, Quelle github.com/TA-Lib/ta-lib, Jar 1,6 MB. Abdeckung, Java-17-Ziel, reines Java und Laufzeiten stammen aus dem Kommentar des Betreuers am Issue und sind **nicht nachgemessen**. | Laut Betreuer 38 von 44 Kerzenvarianten; es fehlen Rising/Falling Window, Long Lower/Upper Shadow, Tweezer Top/Bottom. Keine der 17 Chartformationen, keine Trendlinien. | Nicht genutzt, als späterer Adapter möglich. Gründe unten. |
| Eigene Regeln | – | 17 Formationen, 44 Kerzenvarianten, Trendkanal | Gewählt. |

Gründe gegen TA-Lib zum jetzigen Zeitpunkt:

- Die Chartformationen, die Trenderkennung und sechs Kerzenmuster müssten ohnehin selbst gebaut
  werden. Zwei Regelwerke mit verschiedenen Toleranzbegriffen nebeneinander wären schwerer zu
  erklären als eines.
- Die TA-Lib-Funktionen prüfen laut Betreuer den Trend vor dem Muster nicht. Hammer und Hanging
  Man sind aber dieselbe Kerze und unterscheiden sich nur durch den Trend davor; diese Bedingung
  läge also auch dort bei uns.
- Das Java-Artefakt ist wenige Wochen alt. Für eine Anwendung, die Zugangsdaten und Depotdaten
  verarbeitet, nehmen wir eine neue Laufzeit-Abhängigkeit erst auf, wenn sie einen Nutzen bringt,
  den wir nicht selbst liefern können.
- Rechenaufwand ist kein Argument: unsere Kerzenregeln sind je Kerze konstant, die Formationen
  laufen einmal über die Schwungpunkte.

Was für TA-Lib spräche und deshalb als Folgeaufgabe offen bleibt: Ergebnisse, die mit der
verbreiteten Referenz übereinstimmen, und deren veröffentlichte Testdaten. Ein Adapter für die
38 Funktionen wäre ein überschaubares Paket (siehe Abschnitt 8).

Quellen der Definitionen: S. Nison, „Japanese Candlestick Charting Techniques“; T. Bulkowski,
„Encyclopedia of Chart Patterns“ und „Encyclopedia of Candlestick Charts“; R. Edwards / J. Magee,
„Technical Analysis of Stock Trends“. Es wurden nur die fachlichen Definitionen verwendet, kein
fremder Code, keine fremden Oberflächen. Der Katalog selbst (Namen der Muster) folgt dem Issue.

## 2. Aufbau

| Klasse | Aufgabe |
|---|---|
| `PatternKind` | Katalog: 17 Formationen, 44 Kerzenmuster (jede Richtung eigene Art), `AUTO_TREND`. Stabile `id` für Einstellungen. |
| `PatternMatch` | Ergebnis: Art, Richtung, Beginn, Ende, `knownIndex` (Kerze, mit deren Schluss das Muster bekannt war), Status, `resolvedIndex`, Referenzpunkte, Linien, Notiz. |
| `PatternSeries` | Die geschlossenen Kerzen als Felder; markiert unbrauchbare Kerzen. |
| `PatternTolerance` | Katalog der 36 Toleranzen: Name, Einheit, Grenzen, Erklärung und je ein Wert für jede Strenge. |
| `PatternStrictness` | Locker, Normal, Streng. |
| `PatternSettings` | Ein Wert je Toleranz, unveränderlich: `of(strictness)`, `with(tolerance, value)`. |
| `PatternRules` | Die Werte, die in der ganzen Anwendung gelten: `inForce()`, `use(…)`, `observe(…)`. |
| `PatternDetector` / `PatternRegistry` | Erweiterungspunkt und Einstieg. `PatternRegistry.standard().detect(series, kinds)` verwendet `PatternRules.inForce()`, mit einem dritten Argument andere Werte. |
| `CandlePatterns` | Die 44 Kerzenregeln. |
| `ChartFormations` | Die 17 Formationen auf Schwungpunkten. |
| `TrendChannels` | Trendphasen und Trendkanal. |
| `Pivots` | Schwungpunkte, die bei gleichen Kursen nicht verloren gehen. |

Die älteren Klassen `SwingPoints` und `DoubleTops` bleiben unverändert; die Strategien (P4)
nutzen sie mit eigenen Schwellen in ATR.

## 3. Grundsätze

- **Keine Zukunftsdaten.** Ein Treffer mit `knownIndex` k hängt nur von den Kerzen 0..k ab. Ein
  Lauf über die ersten k+1 Kerzen findet ihn genauso. Der Test
  `ChartFormationsTest.nothingDependsOnLaterCandles` prüft das für alle Arten auf einer
  Zufallsreihe. Ein Backtest darf frühestens ab Kerze k+1 handeln.
- **Laufende Kerze.** Der Chart übergibt nur geschlossene Kerzen (`PatternSeries.of(candles, closed)`);
  die Kerze, deren Intervall noch läuft, bleibt außen vor. Ein Muster erscheint also nicht mit
  einem Tick und verschwindet mit dem nächsten.
- **Fehlende Daten.** Eine Kerze ohne alle vier Kurse, mit nicht positivem Kurs oder mit Hoch unter
  Tief ist ungültig. Kein Kerzenmuster verwendet sie, auch nicht in den zehn Kerzen Vorlauf.
  Schwungpunkte entstehen nur, wo alle Nachbarn gültig sind.
- **Kerzen ohne Spanne** (Eröffnung = Hoch = Tief = Schluss, etwa eine Minute ohne Umsatz) tragen
  keine Information und gehören zu keinem Kerzenmuster. Sie zählen aber mit Spanne null in die
  Durchschnitte.
- **Bestätigt und unbestätigt.** Ein Kerzenmuster ist mit seiner letzten Kerze vollständig. Eine
  Formation ist zuerst **offen**; ein Schlusskurs jenseits ihrer Auslöselinie **bestätigt** sie,
  ein Schlusskurs jenseits der Gegenseite lässt sie **scheitern**, und nach dem Beobachtungsfenster
  (mindestens 30 Kerzen, sonst die Breite der Formation) ist sie **abgelaufen**. Im Chart sind
  offene Formationen gestrichelt, bestätigte durchgezogen, gescheiterte blass; abgelaufene werden
  nicht gezeichnet (Einzelheiten in Abschnitt 8).

## 4. Strenge und Toleranzen

Es gibt **einen** Satz von Toleranzen für die ganze Anwendung. Ein Muster im Chart, ein Treffer in der Suche,
ein Alarm, ein Kauf im Fenster „Strategien“ und die gemessene Trefferquote meinen damit dieselbe Form.

- Der Nutzer wählt eine von drei Stufen: **Locker**, **Normal** (Vorgabe) oder **Streng**. Das steht unter
  Einstellungen → Muster und als fertige Auswahl `StrictnessChoice.live()` für jedes Fenster bereit.
- Dahinter lässt sich jede Toleranz einzeln setzen. Was von der gewählten Stufe abweicht, wird aufgelistet und
  lässt sich einzeln zurücksetzen.
- Gespeichert wird in `patterns.json` die Stufe und nur, was davon abweicht (`PatternPreferences`). Verbessert eine
  spätere Fassung einen Wert, bekommt ihn jeder, der ihn nicht selbst geändert hat.
- Eine Änderung gilt sofort. `PatternRules.observe(…)` meldet sie; die Trefferquoten werden danach im Hintergrund neu
  gemessen, bis dahin bleiben die alten stehen.

**Locker** entspricht den Regeln bis zum 30.12.2026. Auf echten Tageskerzen hatten sie zu viel gemeldet: 60 % der
Kurslücken waren im Chart nicht zu sehen, viele Dreiecke und Keile waren eine große Bewegung mit einem Zucken am Ende,
und ein Doji kam 31 Mal im Jahr vor. **Normal** verlangt darum, dass man die Kerze oder Formation im Chart erkennt und
dass sie an der richtigen Stelle steht. **Streng** lässt nur Formen wie aus dem Lehrbuch zu.

Treffer je Wert und Jahr auf 22.216 echten Tageskerzen (fünf US-Aktien 2000 bis 2013, S&P 500 und Nasdaq 1999 bis 2018):

| Muster | Locker | Normal | Streng |
|---|---|---|---|
| Doji | 31,2 | 5,1 | 0,9 |
| Spinning Top | 19,0 | 5,5 | 1,8 |
| Langer unterer Schatten | 10,0 | 2,4 | 0,6 |
| Langer oberer Schatten | 10,0 | 2,5 | 0,4 |
| Rising Window | 11,6 | 4,3 | 2,3 |
| Falling Window | 7,7 | 3,4 | 1,8 |
| Engulfing | 5,4 | 3,4 | 1,8 |
| Marubozu | 4,9 | 2,5 | 1,3 |
| Hammer | 1,1 | 0,8 | 0,2 |
| Dreieck | 5,1 | 1,4 | 0,5 |
| Rechteck | 1,9 | 1,4 | 0,4 |
| Doppeltop | 2,1 | 0,35 | 0,04 |
| Doppelboden | 1,75 | 0,31 | 0,04 |
| Kopf-Schulter | 1,0 | 0,56 | 0,16 |
| Umgekehrte Kopf-Schulter | 1,0 | 0,47 | 0,27 |
| Steigender Keil | 2,5 | 0,58 | 0,04 |
| Fallender Keil | 1,7 | 0,33 | 0,06 |
| Tasse mit Henkel | 0,53 | 0,14 | 0,02 |

Elliott-Welle und Trendkanal ändern sich kaum. Beide Keile stehen in der Spalte Locker mit den alten Regeln: Dass ein
fallender Keil mit einem Hoch beginnt und ein steigender mit einem Tief, gilt seitdem in jeder Stufe.

Prozentangaben beziehen sich auf den Durchschnitt der Kerzen vor dem Muster („durchschnittliche Spanne“ ist Hoch minus
Tief) oder auf die Höhe der Formation. Ein Wert wie 1000 % schaltet die Prüfung aus.

**Kerzenmuster**

| Toleranz | Einheit | Locker | Normal | Streng | Bedeutung |
|---|---|---|---|---|---|
| Vergleichskerzen | Kerzen | 10 | 10 | 10 | So viele Kerzen vor dem Muster bestimmen, was ein durchschnittlicher Körper und eine durchschnittliche Spanne ist. |
| Langer Körper ab | % des durchschnittlichen Körpers | 100 | 100 | 130 | Ab diesem Vielfachen des durchschnittlichen Körpers gilt ein Körper als lang. |
| Kurzer Körper bis | % des durchschnittlichen Körpers | 50 | 50 | 40 | Bis zu diesem Vielfachen des durchschnittlichen Körpers gilt ein Körper als kurz. |
| Doji: Körper bis | % der durchschnittlichen Spanne | 10 | 10 | 6 | Bis zu diesem Anteil der durchschnittlichen Spanne gelten Eröffnung und Schluss als gleich. |
| Kein Schatten bis | % der Kerze | 10 | 10 | 7 | Ein Schatten bis zu diesem Anteil der eigenen Spanne zählt als nicht vorhanden. |
| Langer Schatten ab | % der Kerze | 70 | 70 | 75 | Ab diesem Anteil der eigenen Spanne gilt ein Schatten als lang. |
| Gleicher Kurs innerhalb | % der durchschnittlichen Spanne | 5 | 5 | 3 | Zwei Kurse gelten innerhalb dieses Anteils der durchschnittlichen Spanne als gleich, etwa die beiden Tiefs eines Tweezer Bottom. |
| Bewegung davor über | Kerzen | 5 | 5 | 5 | So weit wird zurückgesehen, ob es vor einem Umkehrmuster überhaupt eine Bewegung gab. |
| Bewegung davor ab | % der durchschnittlichen Spanne | 100 | 100 | 150 | So weit muss sich der Schlusskurs in dieser Zeit bewegt haben, damit es etwas umzukehren gibt. |
| Kerzengröße ab | % der durchschnittlichen Spanne | 0 | 75 | 100 | Kleinere Kerzen sagen nichts, auch wenn ihre Form passt. Gilt für Muster aus einer Kerze. |
| Abstand vom Hoch/Tief bis | % der durchschnittlichen Spanne | 1000 | 25 | 10 | Ein Umkehrmuster muss am Hoch oder Tief der Bewegung davor stehen und nicht mitten darin. |
| Häufige Kerzen nur am Ende einer Bewegung |  | aus | ein | ein | Doji, Spinning Top und lange Schatten kommen alle paar Kerzen vor. Etwas aussagen können sie nur am Hoch oder Tief einer Bewegung. |
| Kurslücke ab | % der durchschnittlichen Spanne | 0 | 25 | 50 | Kleinere Lücken zwischen zwei Kerzen sind im Chart kaum zu sehen. |
| Umschließende Kerze ab | % des durchschnittlichen Körpers | 0 | 100 | 150 | Umschließt eine kleine Kerze eine noch kleinere, ist das kein Umschwung. |
| Gehandelte Kerzen ab | % der Kerzen | 0 | 70 | 90 | Stand der Kurs in mehr Vergleichskerzen still, ist der Handel zu dünn für Kerzenmuster. |
| Preisstufen je Kerze ab |  | 0 | 4 | 6 | Eine Kerze aus zwei oder drei Preisstufen, etwa bei einem Schein für wenige Cent, hat keine Form. |

**Formationen**

| Toleranz | Einheit | Locker | Normal | Streng | Bedeutung |
|---|---|---|---|---|---|
| Wendepunkt: Kerzen je Seite | Kerzen | 3 | 3 | 3 | Ein Hoch zählt als Wendepunkt, wenn es über so vielen Kerzen davor und danach liegt. Gesucht wird zusätzlich mit dem Doppelten. |
| Vergleichskerzen | Kerzen | 14 | 14 | 14 | So viele Kerzen bestimmen die durchschnittliche Spanne, in der die Höhe einer Formation gemessen wird. |
| Höhe ab | % der durchschnittlichen Spanne | 200 | 200 | 300 | Eine flachere Formation ist im üblichen Auf und Ab nicht zu erkennen. |
| Breite ab | Kerzen | 3 | 10 | 15 | Eine schmalere Formation ist nur ein kurzes Zucken. Flaggen und Wimpel dürfen schmaler sein. |
| Breite bis | Kerzen | 150 | 150 | 150 | Breitere Formationen werden nicht gesucht. |
| Gleiche Höhe innerhalb | % der Höhe | 20 | 20 | 12 | So weit dürfen zwei Hochs oder zwei Tiefs auseinanderliegen, die auf einer Höhe sein sollen. |
| Waagerecht bis | % der Höhe | 15 | 15 | 10 | Eine Begrenzung gilt als waagerecht, wenn sie über die Formation um höchstens diesen Anteil der Höhe steigt oder fällt. |
| Schluss außerhalb bis | % der Höhe | 1000 | 10 | 5 | Schließt der Kurs innerhalb der Formation weiter außerhalb, hält die Begrenzung nicht. |
| Schwung ab | % des vorigen | 0 | 40 | 50 | Jeder Schwung muss mindestens diesen Anteil des vorigen erreichen. Sonst ist die Formation eine große Bewegung mit einem kleinen Zucken am Ende. |
| Dreieck: Berührungen ab |  | 4 | 5 | 5 | Vier Wendepunkte, deren Verbindungen zusammenlaufen, finden sich in fast jedem Auf und Ab. Mit dem fünften ist es ein Dreieck. |
| Zusammenlaufend bis | % des Anfangs | 75 | 65 | 50 | Dreieck und Keil: Am Ende dürfen die Begrenzungen höchstens diesen Anteil ihres anfänglichen Abstands haben. |
| Bewegung davor ab | % der Höhe | 0 | 50 | 100 | Eine Umkehrformation braucht eine Bewegung, die sie umkehren kann. So weit muss sie über die Formation hinausreichen. |
| Übereinstimmung ab | % | 0 | 50 | 70 | Formationen, die dem Lehrbuch weniger entsprechen, werden nicht gemeldet. |
| Warten auf den Ausbruch | Kerzen | 30 | 30 | 30 | So lange bleibt eine Formation mindestens offen, sonst so lange, wie sie breit ist. |
| Fahnenmast ab | % der durchschnittlichen Spanne | 400 | 400 | 500 | So weit muss der Kurs vor einer Flagge oder einem Wimpel gelaufen sein. |
| Fahnenmast bis | Kerzen | 20 | 20 | 15 | In so vielen Kerzen muss der Kurs den Mast gelaufen sein. |
| Flagge gibt zurück bis | % des Masts | 50 | 50 | 40 | Gibt die Pause mehr vom Mast zurück, ist sie keine Flagge. |
| Tasse ab | Kerzen | 20 | 20 | 25 | Eine schmalere Tasse ist eine gewöhnliche Delle. |
| Henkel gibt zurück bis | % der Tiefe | 50 | 50 | 40 | Fällt der Henkel tiefer, ist es keiner. |

**Trend**

| Toleranz | Einheit | Locker | Normal | Streng | Bedeutung |
|---|---|---|---|---|---|
| Wendepunkt: Kerzen je Seite | Kerzen | 5 | 5 | 5 | Je mehr, desto weniger und größere Trends werden erkannt. |

## 5. Abdeckungsmatrix Kerzenmuster (44)

Spalten: K = Kerzenzahl, T = Trend davor verlangt (↓ Abwärts, ↑ Aufwärts, – keiner), Ta4j 0.18 =
vorhandene Klasse, TA-Lib 0.8.4 = Funktion laut Betreuer (nicht nachgeprüft), dann unsere Regel.
Vorlauf für jedes Muster: 10 Kerzen vor der ersten Musterkerze. Bestätigung: Schluss der letzten
Musterkerze. Alle 44 sind in `CandlePatterns` umgesetzt und haben in `CandlePatternsTest` ein
Treffer- und ein Fehlbeispiel.

Die Spalte „Regel“ beschreibt die Form, wie sie in jeder Stufe gilt. Ab der Stufe Normal kommt hinzu, was die Form
erst aussagekräftig macht (Werte in Abschnitt 4):

- **Größe**: Ein Muster aus einer Kerze braucht mindestens drei Viertel der durchschnittlichen Spanne.
- **Ort**: Ein Umkehrmuster steht am Hoch oder Tief der Bewegung davor, höchstens ein Viertel einer Spanne davon
  entfernt. Doji, Spinning Top und lange Schatten zählen nur dort, ein Marubozu nur, wenn er ein neues Hoch oder Tief
  der letzten Kerzen erreicht.
- **Lücke**: Jede verlangte Kurslücke (Windows, Kicking, Abandoned Baby, Tasuki Gap) ist mindestens ein Viertel einer
  Spanne groß.
- **Umschließende Kerze**: beim Engulfing mindestens so groß wie ein durchschnittlicher Körper.
- **Handel**: Bei dünnem Handel oder nur zwei, drei Preisstufen je Kerze, etwa bei einem Optionsschein für wenige Cent,
  wird kein Kerzenmuster gemeldet.

| Muster | Lesart | K | T | Ta4j 0.18 | TA-Lib 0.8.4 | Regel |
|---|---|---|---|---|---|---|
| Abandoned Baby (bärisch) | bärisch | 3 | ↑ | – | `cdlabandonedbaby` | weiße Kerze; Doji, dessen Tief über ihrem Hoch liegt; schwarze Kerze, deren Hoch unter dem Tief des Doji liegt |
| Abandoned Baby (bullisch) | bullisch | 3 | ↓ | – | `cdlabandonedbaby` | Spiegelbild |
| Dark Cloud Cover | bärisch | 2 | ↑ | – | `cdldarkcloudcover` | lange weiße Kerze; schwarze Kerze eröffnet auf oder über deren Schluss und schließt unter der Körpermitte, aber über der Eröffnung |
| Doji | neutral | 1 | – | `DojiIndicator` | `cdldoji` | Körper höchstens 0,1 Durchschnittsspannen; kein Dragonfly, kein Gravestone |
| Doji Star (bärisch) | bärisch | 2 | ↑ | – | `cdldojistar` | lange weiße Kerze; Doji, dessen Körper über ihrem Schluss liegt |
| Doji Star (bullisch) | bullisch | 2 | ↓ | – | `cdldojistar` | Spiegelbild |
| Downside Tasuki Gap | bärisch | 3 | – | – | `cdltasukigap` | zwei schwarze Kerzen mit Kurslücke abwärts; weiße Kerze eröffnet im Körper der zweiten und schließt in der Lücke, ohne sie zu schließen |
| Dragonfly Doji | bullisch | 1 | – | – | `cdldragonflydoji` | Doji, oberer Schatten höchstens 10 % der Spanne, unterer mindestens 60 % |
| Engulfing (bärisch) | bärisch | 2 | ↑ | `BearishEngulfingIndicator` | `cdlengulfing` | weiße Kerze; schwarze Kerze, deren Körper den Körper davor umschließt und größer ist |
| Engulfing (bullisch) | bullisch | 2 | ↓ | `BullishEngulfingIndicator` | `cdlengulfing` | Spiegelbild |
| Evening Doji Star | bärisch | 3 | ↑ | – | `cdleveningdojistar` | wie Evening Star, mittlere Kerze ist ein Doji |
| Evening Star | bärisch | 3 | ↑ | – | `cdleveningstar` | lange weiße Kerze; kurzer Körper auf oder über ihrem Schluss; schwarze Kerze schließt unter der Körpermitte der ersten |
| Falling Three Methods | bärisch | 5 | – | – | `cdlrisefall3methods` | lange schwarze Kerze; drei kleine Kerzen (Körper unter 60 % der ersten) innerhalb ihrer Spanne, steigend; lange schwarze Kerze schließt unter dem Schluss der ersten |
| Falling Window | bärisch | 2 | – | – | fehlt | Hoch liegt unter dem Tief der Kerze davor |
| Gravestone Doji | bärisch | 1 | – | – | `cdlgravestonedoji` | Doji, unterer Schatten höchstens 10 % der Spanne, oberer mindestens 60 % |
| Hammer | bullisch | 1 | ↓ | `HammerIndicator` | `cdlhammer` | kein Doji, Körper höchstens ein Drittel der Spanne, unterer Schatten mindestens zweimal der Körper, oberer höchstens 10 % der Spanne |
| Hanging Man | bärisch | 1 | ↑ | `HangingManIndicator` | `cdlhangingman` | dieselbe Kerze wie der Hammer, nach einem Anstieg |
| Harami (bärisch) | bärisch | 2 | ↑ | `BearishHaramiIndicator` | `cdlharami` | lange weiße Kerze; schwarze Kerze (kein Doji), deren Körper im Körper davor liegt |
| Harami (bullisch) | bullisch | 2 | ↓ | `BullishHaramiIndicator` | `cdlharami` | Spiegelbild |
| Harami Cross (bärisch) | bärisch | 2 | ↑ | – | `cdlharamicross` | wie Harami, zweite Kerze ist ein Doji |
| Harami Cross (bullisch) | bullisch | 2 | ↓ | – | `cdlharamicross` | Spiegelbild |
| Inverted Hammer | bullisch | 1 | ↓ | `InvertedHammerIndicator` | `cdlinvertedhammer` | Hammer auf dem Kopf: langer oberer Schatten, kaum unterer |
| Kicking (bärisch) | bärisch | 2 | – | – | `cdlkicking` | weißer Marubozu; schwarzer Marubozu mit Kurslücke abwärts |
| Kicking (bullisch) | bullisch | 2 | – | – | `cdlkicking` | Spiegelbild |
| Langer unterer Schatten | bullisch | 1 | – | (`LowerShadowIndicator` liefert nur die Länge) | fehlt | unterer Schatten mindestens 70 % der Spanne |
| Langer oberer Schatten | bärisch | 1 | – | (`UpperShadowIndicator` liefert nur die Länge) | fehlt | oberer Schatten mindestens 70 % der Spanne |
| Marubozu (schwarz) | bärisch | 1 | – | – | `cdlmarubozu` | langer schwarzer Körper, beide Schatten höchstens 5 % der Spanne |
| Marubozu (weiß) | bullisch | 1 | – | – | `cdlmarubozu` | Spiegelbild |
| Morning Doji Star | bullisch | 3 | ↓ | – | `cdlmorningdojistar` | wie Morning Star, mittlere Kerze ist ein Doji |
| Morning Star | bullisch | 3 | ↓ | – | `cdlmorningstar` | lange schwarze Kerze; kurzer Körper auf oder unter ihrem Schluss; weiße Kerze schließt über der Körpermitte der ersten |
| On-Neck | bärisch | 2 | ↓ | – | `cdlonneck` | lange schwarze Kerze; weiße Kerze eröffnet unter deren Schluss und schließt auf deren Tief |
| Piercing | bullisch | 2 | ↓ | – | `cdlpiercing` | lange schwarze Kerze; weiße Kerze eröffnet auf oder unter deren Schluss und schließt über der Körpermitte, aber unter der Eröffnung |
| Rising Three Methods | bullisch | 5 | – | – | `cdlrisefall3methods` | Spiegelbild von Falling Three Methods |
| Rising Window | bullisch | 2 | – | – | fehlt | Tief liegt über dem Hoch der Kerze davor |
| Shooting Star | bärisch | 1 | ↑ | `ShootingStarIndicator` | `cdlshootingstar` | dieselbe Kerze wie der Inverted Hammer, nach einem Anstieg |
| Spinning Top (schwarz) | neutral | 1 | – | – | `cdlspinningtop` | kurzer schwarzer Körper (kein Doji), beide Schatten länger als der Körper |
| Spinning Top (weiß) | neutral | 1 | – | – | `cdlspinningtop` | Spiegelbild |
| Three Black Crows | bärisch | 3 | – | `ThreeBlackCrowsIndicator` | `cdl3blackcrows` | drei lange schwarze Kerzen, jede eröffnet im Körper davor, schließt tiefer und nahe am Tief; in einer längeren Serie nur die ersten drei |
| Three White Soldiers | bullisch | 3 | – | `ThreeWhiteSoldiersIndicator` | `cdl3whitesoldiers` | Spiegelbild |
| Tri-Star (bärisch) | bärisch | 3 | ↑ | – | `cdltristar` | drei Doji, der Körper des mittleren liegt über beiden anderen |
| Tri-Star (bullisch) | bullisch | 3 | ↓ | – | `cdltristar` | Spiegelbild |
| Tweezer Bottom | bullisch | 2 | ↓ | – | fehlt | schwarze, dann weiße Kerze mit gleichem Tief |
| Tweezer Top | bärisch | 2 | ↑ | – | fehlt | weiße, dann schwarze Kerze mit gleichem Hoch |
| Upside Tasuki Gap | bullisch | 3 | – | – | `cdltasukigap` | Spiegelbild von Downside Tasuki Gap |

Gewählte Festlegungen, wo die Literatur auseinandergeht:

- Piercing, Dark Cloud Cover, Morning/Evening Star und Doji Star verlangen bei Nison eine Kurslücke.
  Im Intraday-Handel eröffnet eine Kerze fast immer am Schluss der vorigen; wir lassen deshalb
  „auf dem Schluss“ zu. Abandoned Baby, Kicking, Tasuki Gap und die Windows verlangen echte Lücken
  und sind im Minutenchart entsprechend selten.
- Dragonfly und Gravestone werden nicht zusätzlich als einfacher Doji gemeldet.
- Doji, Dragonfly, Gravestone, die langen Schatten, Marubozu und Spinning Top treten auf einem
  großen Teil aller Kerzen auf (`PatternKind.frequent()`). Seit 2026-12-28 gehören auch sie zur
  Vorauswahl: ein neuer Chart zeigt den ganzen Katalog. Seit 2026-12-30 stehen sie nur noch dort, wo sie etwas
  aussagen können (siehe oben). Wer weniger sehen will, wählt in der
  Musterliste ab oder blendet alle Muster auf einmal aus (Rechtsklick auf den Muster-Knopf in der
  Kurszeile oder das Auge in der Liste); die Auswahl bleibt dabei erhalten.

## 6. Abdeckungsmatrix Chartformationen (17) und Trend

Weder Ta4j 0.18 noch TA-Lib 0.8.4 hat eine Funktion für eine dieser Formationen oder für
Trendlinien; alles ist eigene Umsetzung in `ChartFormations` und `TrendChannels`. Jede Formation
hat in `ChartFormationsTest` ein Treffer- und ein Fehlbeispiel. „Bekannt“ ist immer der Schluss,
der den letzten Schwungpunkt bestätigt (3 bzw. 6 Kerzen nach dem Punkt).

| Formation | Lesart | Schwungpunkte | Regel | Bestätigt durch Schluss | Scheitert durch Schluss |
|---|---|---|---|---|---|
| Doppeltop | bärisch | Tief, Hoch, Tief, Hoch | zwei Hochs auf einer Höhe, Höhe über dem Zwischentief mindestens 2 Spannen, Anlauf von unterhalb des Zwischentiefs | unter dem Zwischentief | über den Hochs plus Toleranz |
| Doppelboden | bullisch | Spiegelbild | | über dem Zwischenhoch | unter den Tiefs minus Toleranz |
| Dreifachtop | bärisch | sechs | drei Hochs auf einer Höhe; ein offenes Doppeltop endet, sobald das dritte Hoch bekannt ist | unter dem tieferen Zwischentief | über den Hochs plus Toleranz |
| Dreifachboden | bullisch | Spiegelbild | | | |
| Kopf-Schulter | bärisch | sechs | Kopf überragt beide Schultern um mehr als die Toleranz, Schultern höchstens 40 % der Höhe auseinander und über der Nackenlinie, Nackenlinie höchstens halbe Höhe geneigt | unter der verlängerten Nackenlinie | über der rechten Schulter plus Toleranz |
| Umgekehrte Kopf-Schulter | bullisch | Spiegelbild | | | |
| Rechteck | neutral | zwei Hochs, zwei Tiefs | beide Hochs und beide Tiefs je auf einer Höhe | Ausbruch nach oben (dann bullisch) oder unten (dann bärisch) | – |
| Dreieck | neutral | zwei Hochs, zwei Tiefs | Begrenzungen laufen zusammen (Abstand am Ende höchstens 75 %); symmetrisch, aufsteigend oder absteigend steht in der Notiz | Ausbruch aus einer Begrenzung, Richtung wie beim Rechteck | – |
| Steigender Keil | bärisch | vier, beginnt mit einem Tief | beide Begrenzungen steigen und laufen zusammen | unter der unteren Begrenzung | über der oberen |
| Fallender Keil | bullisch | Spiegelbild, beginnt mit einem Hoch | | | |
| Bullische Flagge | bullisch | Mastfuß, Mastspitze, drei weitere | Mast mindestens 4 Spannen in höchstens 20 Kerzen; Pause höchstens doppelt so lang (höchstens 20 Kerzen), gibt höchstens die Hälfte zurück, Begrenzungen etwa parallel | über der oberen Begrenzung | unter der Hälfte des Masts |
| Bärische Flagge | bärisch | Spiegelbild | | | |
| Bullischer Wimpel | bullisch | wie Flagge | wie Flagge, aber Begrenzungen laufen zusammen (Abstand am Ende höchstens 60 %) | wie Flagge | wie Flagge |
| Bärischer Wimpel | bärisch | Spiegelbild | | | |
| Tasse mit Henkel | bullisch | rechter Rand, Henkeltief | vom rechten Rand rückwärts bis zur ersten Kerze, die wieder Randhöhe erreicht; mindestens 20 Kerzen breit, mindestens 3 Spannen tief, Tiefpunkt im mittleren Teil, mindestens die Hälfte der Kerzen im untersten Drittel (rund, kein V); Henkel gibt höchstens die Hälfte der Tiefe zurück | über dem rechten Rand | unter der halben Tassentiefe |
| Umgekehrte Tasse mit Henkel | bärisch | Spiegelbild | | | |
| Elliott-Welle (Impuls) | Richtung des Impulses | sechs | Welle 2 unterschreitet den Beginn von Welle 1 nicht, Welle 3 ist nicht die kürzeste, Welle 4 läuft nicht in Welle 1 | keine Bestätigung definiert, bleibt offen | Schluss jenseits des Endes von Welle 4 |
| Trendkanal (automatische Trenderkennung) | Richtung des Trends | vier (Stärke 5) | höhere Hochs und höhere Tiefs = Aufwärtstrend, tiefere = Abwärtstrend, jeweils um mehr als ein Zehntel des letzten Schwungs; Kanal = Ausgleichsgerade der Schlusskurse der Phase mit Parallelen durch das fernste Hoch und Tief | – | Phase endet mit einem Schwung, der nicht mehr passt, oder sofort mit einem Schluss unter dem letzten Schwungtief (Aufwärtstrend) bzw. über dem letzten Schwunghoch |

Auch hier beschreibt die Tabelle die Form. Ab der Stufe Normal kommt hinzu:

- **Bewegung davor**: Doppel- und Dreifachtops, Kopf-Schulter und Tassen brauchen eine Bewegung, die sie umkehren
  oder fortsetzen können. Sie reicht in den 20 Kerzen davor mindestens um die halbe Formationshöhe über die Formation
  hinaus.
- **Breite** mindestens zehn Kerzen (Flaggen und Wimpel ausgenommen).
- **Begrenzungen halten**: Kein Schluss innerhalb der Formation liegt um mehr als ein Zehntel ihrer Höhe außerhalb.
- **Gleichmäßige Schwünge**: Jeder Schwung erreicht mindestens 40 % des vorigen.
- **Dreieck** mit mindestens fünf Berührungen, am Ende höchstens 65 % des anfänglichen Abstands.
- **Übereinstimmung** (Abschnitt 8) mindestens 50 %.

## 7. Grenzen und gewählte Definitionen

- **Mehrdeutigkeit ist gewollt sichtbar.** Dieselben Schwungpunkte können ein Doppeltop und ein
  aufsteigendes Dreieck sein, ein Impuls und ein steigender Keil. Beide werden gemeldet; die
  Auswahl im Chart entscheidet, was man sehen will. Nur innerhalb einer Familie (Doppel-/Dreifachtop;
  Dreieck, Keile, Wimpel) bleibt bei Überschneidung von einem Drittel die zuerst bekannte Formation.
- **Formationen aus genau vier bis sechs Schwungpunkten.** Ein Dreieck wird mit der fünften Berührung
  erkannt (Locker: mit der vierten) und danach nicht erneut gemeldet. Sehr große Formationen (über 150
  Kerzen) und solche, deren Schwünge kleiner als zwei Durchschnittsspannen sind, fehlen.
- **Elliott-Welle** ist nur der Fünf-Wellen-Impuls nach den drei harten Regeln. Fibonacci-Verhältnisse,
  Alternation, Korrekturwellen (ABC), Wellengrade und alternative Zählungen sind nicht umgesetzt.
  Eine eindeutige Zählung gibt es fachlich nicht; das Ergebnis ist eine mögliche Zählung, kein
  Urteil. Folgeaufgabe unten.
- **Tasse mit Henkel**: „rund“ ist über den Anteil der Kerzen im untersten Drittel definiert, nicht
  über eine Kurvenanpassung. Eine breite flache Seitwärtsphase zwischen zwei Hochs gilt damit als
  Tasse.
- **Trendkanal**: Der laufende Kanal wird mit jeder neuen Kerze neu angepasst; fest ist nur, seit
  wann der Trend bekannt ist. Seitwärtsphasen ergeben keinen Kanal. Im Chart wird nur der laufende
  Trend gezeichnet.
- **Volumen** geht in keine Regel ein (bei Indizes fehlt es, und die Literatur ist uneinheitlich).
- **Intervall**: Die Regeln sind auf jedem Intervall dieselben. Auf Sekundenkerzen und in dünnem
  Handel sind Kerzenmuster wenig aussagekräftig; ab der Stufe Normal werden sie dort nicht gemeldet.

## 8. Anzeige und Bedienung

- Knopf „Muster“ im Fuß des Charts (neben den Indikatoren) öffnet die Auswahl: Suchfeld, drei
  Gruppen mit je einem Kästchen für die ganze Gruppe, darunter ein Kästchen je Muster. Keine
  zusätzliche Leiste, keine Erklärtexte; Erläuterungen stehen im Tooltip.
- Vorauswahl: der ganze Katalog.
- **Strenge** (Locker, Normal, Streng) steht unter dem Filter und gilt sofort in der ganzen Anwendung, nicht
  nur in diesem Chart. Das Zahnrad daneben öffnet die Seite „Muster“ der Einstellungen mit den einzelnen Toleranzen.
  Ändert jemand die Strenge, sucht jeder offene Chart neu (`PatternRules.observe`).
- Mehrere Kerzenmuster gleicher Lesart an einer Kerze teilen sich einen Marker; er zeigt das
  seltenere Muster, das Kästchen nennt alle.
- Formationen: Linien durch die tatsächlichen Referenzpunkte. An der Formation steht kein Name,
  sondern ein kleines Symbol ihrer Form auf ihrem höchsten Referenzpunkt; der Name steht im Kästchen
  an der Maus. Punktnamen (S, K, Rand, Henkel) werden nicht mehr gezeichnet.
- Lesart des Bildes: Die Farbe ist die erwartete Richtung (grün, rot, grau ohne Richtung). Die Linie
  ist der Zustand: gestrichelt offen, durchgezogen bestätigt, blass gescheitert; die Auslöselinie
  einer offenen Formation ist fein gepunktet.
  Abgelaufene Formationen werden nicht gezeichnet.
- Linien nur auf Abruf (Angelo, 2026-12-28: der Kursverlauf muss lesbar bleiben, ohne Muster
  abzuschalten): Im Ruhezustand ist eine Formation nur ihr Symbol; ihre Linien werden
  nicht gezeichnet (Vorgabe seit 2026-12-29, auch für schon gespeicherte Fenster). Der Regler in der
  Musterliste stellt die Sichtbarkeit in Ruhe von unsichtbar bis voll ein
  (`ChartSettings.patternLines`, 0 bis 100, gespeichert als `patternLines`, nur wenn über 0); die
  Auslöselinie und gescheiterte Formationen bleiben in Ruhe immer weg. Der Trend ist nur ein
  schwaches Band ohne Linien. Steht die Maus im Zeitraum einer Formation, werden deren Linien deutlich (80 %, Auslöser
  50 %) samt Referenzpunkten. Steht sie auf einem Symbol, gilt das nur für
  diese eine Formation, und die übrigen Symbole treten zurück. Ein Klick auf das Symbol hält die
  Linien fest (Strich unter dem Symbol), ein weiterer löst sie. Alle Musterlinien liegen hinter den
  Kerzen.
- Kästchen: Die Liste nach Zeitachse steht fest in der oberen Ecke gegenüber der Maus. Liegt die Maus auf
  einem Symbol (Formation oder rundes Kerzensymbol), steht das Kästchen dieses einen Musters direkt an der
  Maus, unter dem Symbol (ohne Platz darüber), immer ganz im Bild (Angelo, 2026-12-29). Nach Zeitachse je Zeile Symbol, Name,
  Zustand und „82% Übereinstimmung“, im Kästchen immer ohne Leerzeichen vor dem Prozentzeichen (Angelo,
  2026-12-28). Auf einem Symbol nur diese Formation, bei einer offenen dazu, was sie bestätigt, mit dem Kurs
  („Bestätigt bei Schluss unter 26.478,00“).
- **Trefferquote:** Auf einem Symbol steht darunter eine Zeile „Trefferquote 54% (sonst 52%)“, sobald genug Fälle
  gemessen sind ([Trefferquoten](trefferquoten.md)). Der Rechtsklick öffnet die Karte mit allen Zahlen. Gemessen wird
  an Tageskerzen von Aktien; in anderen Intervallen und bei Scheinen fehlt die Zeile, der Menüeintrag ist grau und nennt
  den Grund (`PatternRecords`).
- **Trefferquote in der Musterliste:** Hinter jedem Muster steht „54 % (52 %)“, in Klammern ohne das Muster, in der Lage der
  gezeigten Aktie. Fett heißt: messbar anders als üblich. Ein Strich heißt: zu wenige Fälle oder ein Muster ohne erwartete
  Richtung. Bei Formationen zählt, was nach der Bestätigung kam, bei Rechteck, Dreieck, Elliott-Welle und Trend der Fall, nach
  dem steigende Kurse erwartet werden (`PatternSubjects.acting`). Blass sind die Zahlen, wenn sie nicht ganz zum Chart passen: andere Kerzen als Tageskerzen, ein
  Schein, oder die Strenge wurde gerade geändert und wird noch gemessen; der Grund steht im Tooltip. Ein Klick auf die
  Überschrift „Trefferquote (sonst)“ stellt in jeder Gruppe die besten nach oben, noch einer stellt die übliche Reihenfolge
  wieder her (gemerkt als `bestFirst` in `patterns.json`). Ein Klick auf eine Zahl öffnet die Karte neben der Liste, der
  nächste tauscht sie aus.
- **Übereinstimmung** (`PatternQuality`): 0 bis 100 Prozent, wie genau die Referenzpunkte dem
  Lehrbuchmuster entsprechen (gleich hohe Hochs, gleich lange Schenkel, deutlich zusammenlaufende
  Grenzen, flache Pause nach dem Mast, mittige Tasse). Sie wird nur aus den Punkten und Linien des
  Treffers gerechnet, ist also ebenso kausal wie der Treffer. Sie ist keine Trefferquote, die steht als eigener
  Wert darunter. Kerzenmuster und Trendkanal haben keine.
- Filter in der Auswahl (`PatternLayer.Filter`, gespeichert als `patternFilter`): alle Formationen,
  nur bestätigte, nur offene. Kerzenmarken und Trendkanal bleiben immer.
- Symbole (`PatternIcons`): je Muster eine Datei `<id>.svg` unter
  `ai-trader-desktop/src/main/resources/demo/ui/fx/chart/patterns/` (62 Dateien, von Angelo über
  ChatGPT geliefert, 2026-12-28). Format: viewBox 0 0 24 24, nur `path`-Elemente, Attribute `fill`,
  `stroke`, `stroke-width`, `stroke-linecap`, `stroke-linejoin` am Pfad oder am Wurzelelement, Farbe
  `none`, `currentColor` (wird zur Richtungsfarbe) oder `#rrggbb`. Fehlt eine Datei, zeichnet der
  Chart eine einfache Linienform (Formationen) bzw. nur einen Punkt (Kerzenmuster).
- Kerzenmuster: runder Marker mit dem Symbol des Musters, unter der Kerze bullisch, darüber
  bärisch oder neutral; ein Dreieck gibt es dort nicht mehr. Formationen haben keinen Kreis. Bei
  schmalen Kerzen (unter 7 Pixel, etwa ein Tag in Minuten) bekommen nur die selteneren Muster einen
  Marker, und nur mit Abstand zueinander; wo kein Platz ist, bleibt ein kleiner Punkt an der Kerze, damit
  kein Muster verschwindet. Bei breiten Kerzen rückt ein Marker, dessen Platz belegt ist, eine Stelle
  weiter nach außen. Dreiecke und Pfeile gibt es im Bild nicht mehr (Angelo, 2026-12-29). Steht die
  Maus auf einem runden Marker, nennt das Kästchen nur dessen Muster; daneben wieder die ganze Liste. Beim Hineinzoomen kommen alle, der Marker wächst mit der Kerzenbreite. Der
  Tooltip nennt immer alle.
- Häufige Einzelkerzen (Doji, Spinning Top und ähnliche) sind kleiner und blasser markiert, damit
  die selteneren Muster auffallen. Im Linienchart sitzen die Marken am Schlusskurs.
- Die Auswahl gehört zu den Einstellungen des Chartfensters (`PanelSettings.ChartSettings.patterns`,
  in `perspectives.json` als `patterns`): fehlt der Eintrag, gilt die Vorauswahl; eine leere Liste
  schaltet die Erkennung aus.
- Berechnung: eigener Hintergrund-Thread `chart-patterns`, angestoßen zu denselben Zeitpunkten wie
  die Indikatoren. Solange sich die geschlossenen Kerzen, die Auswahl und die Strenge nicht ändern, wird nicht
  neu gerechnet. Der Zeichenlauf geht nur über die sichtbaren Kerzen.

## 9. Folgeaufgaben

1. Erledigt: Toleranzen in drei Stufen und einzeln einstellbar (Abschnitt 4).
2. Erledigt: Muster als Bedingung in der Suche, als Alarm („Muster erkannt“,
   [Kursalarme](../architecture/kursalarme.md)) und als Kauf- und Verkaufssignal der Strategien (K24 und K25,
   [Strategien](../trading-system/packages/p4-strategien.md)). Wie oft ein Muster recht hatte, sagt der Dienst
   `Evidence` ([Trefferquoten](trefferquoten.md)).
3. Elliott: Korrekturwellen, Fibonacci-Prüfungen, alternative Zählungen.
4. Formationen mit mehr als zwei Berührungen je Begrenzung und mit Volumenbedingung.
5. Optionaler TA-Lib-Adapter für die 38 abgedeckten Kerzenmuster samt Abgleich mit dessen
   Testdaten, falls Übereinstimmung mit der Referenz gewünscht ist.
6. Live-Prüfung mit echten Daten am 1-Minuten-Chart (bisher nur synthetische Reihen und Demo-Daten).
7. Vergangene Trendphasen im Chart einblendbar machen.
