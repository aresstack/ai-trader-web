# Automatische Chart- und Kerzenmuster-Erkennung (Issue #32)

Stand: 2026-12-28. Code: `ai-trader-analysis`, Paket `com.aresstack.aitrader.analysis.pattern`.
Anzeige: `ai-trader-desktop`, `demo.ui.fx.chart.PatternLayer` und `PatternPopup`.

Die Einordnung bullisch, bärisch oder neutral ist die herkömmliche Lesart der Form in der
Charttechnik. Sie beschreibt das Muster und ist keine Vorhersage. Es wird keine Wahrscheinlichkeit
ausgegeben, und die Erkennung löst nie eine Handelsoperation aus.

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
| `PatternSettings` | Alle Toleranzen an einer Stelle. |
| `PatternDetector` / `PatternRegistry` | Erweiterungspunkt und Einstieg (`PatternRegistry.standard().detect(series, kinds)`). |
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

## 4. Toleranzen (`PatternSettings.defaults()`)

| Name | Wert | Bedeutung |
|---|---|---|
| `averagePeriod` | 10 | Kerzen vor dem Muster, aus denen Durchschnittskörper und Durchschnittsspanne kommen |
| `longBody` | 1,0 | langer Körper: mehr als dieses Vielfache des Durchschnittskörpers |
| `shortBody` | 0,5 | kurzer Körper: höchstens dieses Vielfache |
| `dojiBody` | 0,1 | Doji: Körper höchstens dieser Anteil der Durchschnittsspanne |
| `shortShadow` | 0,1 | Schatten vernachlässigbar: höchstens dieser Anteil der eigenen Spanne (Marubozu: die Hälfte davon) |
| `longShadowShare` | 0,7 | langer oberer/unterer Schatten: mindestens dieser Anteil der eigenen Spanne |
| `equalRange` | 0,05 | zwei Kurse gelten als gleich innerhalb dieses Anteils der Durchschnittsspanne |
| `trendPeriod` / `trendMove` | 5 / 1,0 | Trend vor einem Umkehrmuster: Schluss der Kerze davor gegen den Schluss fünf Kerzen früher, Unterschied mehr als eine Durchschnittsspanne |
| `swingStrength` | 3 | Kerzen links und rechts eines Schwungpunkts; Formationen werden zusätzlich mit 6 gesucht |
| `atrPeriod` | 14 | Kerzen der Durchschnittsspanne, in der Formationshöhen gemessen werden |
| `minHeightAtr` | 2,0 | Mindesthöhe einer Formation in Durchschnittsspannen |
| `levelTolerance` | 0,2 | zwei Hochs/Tiefs liegen auf einer Höhe innerhalb dieses Anteils der Formationshöhe |
| `flatSlope` | 0,15 | eine Begrenzung ist waagerecht, wenn sie sich über die Formation weniger als diesen Anteil der Höhe bewegt |
| `maxFormationBars` | 150 | größte Breite einer Formation |
| `followBars` | 30 | Mindestlänge des Beobachtungsfensters |
| `poleAtr` / `poleMaxBars` | 4,0 / 20 | Fahnenmast: mindestens vier Durchschnittsspannen in höchstens 20 Kerzen |
| `flagRetrace` | 0,5 | Flagge/Wimpel gibt höchstens die Hälfte des Masts zurück |
| `cupMinBars` | 20 | schmalste Tasse |
| `handleRetrace` | 0,5 | Henkel gibt höchstens die Hälfte der Tassentiefe zurück |
| `trendStrength` | 5 | Schwungpunktstärke der Trenderkennung |

Die Werte sind eigene Festlegungen und für alle Nutzer gleich. In der Oberfläche sind sie noch
nicht einstellbar (Folgeaufgabe).

## 5. Abdeckungsmatrix Kerzenmuster (44)

Spalten: K = Kerzenzahl, T = Trend davor verlangt (↓ Abwärts, ↑ Aufwärts, – keiner), Ta4j 0.18 =
vorhandene Klasse, TA-Lib 0.8.4 = Funktion laut Betreuer (nicht nachgeprüft), dann unsere Regel.
Vorlauf für jedes Muster: 10 Kerzen vor der ersten Musterkerze. Bestätigung: Schluss der letzten
Musterkerze. Alle 44 sind in `CandlePatterns` umgesetzt und haben in `CandlePatternsTest` ein
Treffer- und ein Fehlbeispiel.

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
  Vorauswahl: ein neuer Chart zeigt den ganzen Katalog. Wer weniger sehen will, wählt in der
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
| Steigender Keil | bärisch | wie Dreieck | beide Begrenzungen steigen und laufen zusammen | unter der unteren Begrenzung | über der oberen |
| Fallender Keil | bullisch | Spiegelbild | | | |
| Bullische Flagge | bullisch | Mastfuß, Mastspitze, drei weitere | Mast mindestens 4 Spannen in höchstens 20 Kerzen; Pause höchstens doppelt so lang (höchstens 20 Kerzen), gibt höchstens die Hälfte zurück, Begrenzungen etwa parallel | über der oberen Begrenzung | unter der Hälfte des Masts |
| Bärische Flagge | bärisch | Spiegelbild | | | |
| Bullischer Wimpel | bullisch | wie Flagge | wie Flagge, aber Begrenzungen laufen zusammen (Abstand am Ende höchstens 60 %) | wie Flagge | wie Flagge |
| Bärischer Wimpel | bärisch | Spiegelbild | | | |
| Tasse mit Henkel | bullisch | rechter Rand, Henkeltief | vom rechten Rand rückwärts bis zur ersten Kerze, die wieder Randhöhe erreicht; mindestens 20 Kerzen breit, mindestens 3 Spannen tief, Tiefpunkt im mittleren Teil, mindestens die Hälfte der Kerzen im untersten Drittel (rund, kein V); Henkel gibt höchstens die Hälfte der Tiefe zurück | über dem rechten Rand | unter der halben Tassentiefe |
| Umgekehrte Tasse mit Henkel | bärisch | Spiegelbild | | | |
| Elliott-Welle (Impuls) | Richtung des Impulses | sechs | Welle 2 unterschreitet den Beginn von Welle 1 nicht, Welle 3 ist nicht die kürzeste, Welle 4 läuft nicht in Welle 1 | keine Bestätigung definiert, bleibt offen | Schluss jenseits des Endes von Welle 4 |
| Trendkanal (automatische Trenderkennung) | Richtung des Trends | vier (Stärke 5) | höhere Hochs und höhere Tiefs = Aufwärtstrend, tiefere = Abwärtstrend, jeweils um mehr als ein Zehntel des letzten Schwungs; Kanal = Ausgleichsgerade der Schlusskurse der Phase mit Parallelen durch das fernste Hoch und Tief | – | Phase endet mit einem Schwung, der nicht mehr passt, oder sofort mit einem Schluss unter dem letzten Schwungtief (Aufwärtstrend) bzw. über dem letzten Schwunghoch |

## 7. Grenzen und gewählte Definitionen

- **Mehrdeutigkeit ist gewollt sichtbar.** Dieselben Schwungpunkte können ein Doppeltop und ein
  aufsteigendes Dreieck sein, ein Impuls und ein steigender Keil. Beide werden gemeldet; die
  Auswahl im Chart entscheidet, was man sehen will. Nur innerhalb einer Familie (Doppel-/Dreifachtop;
  Dreieck, Keile, Wimpel) bleibt bei Überschneidung von einem Drittel die zuerst bekannte Formation.
- **Formationen aus genau vier bis sechs Schwungpunkten.** Ein Dreieck mit fünf Berührungen wird
  beim vierten Punkt erkannt und danach nicht erneut gemeldet. Sehr große Formationen (über 150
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
  Handel mit vielen Kerzen ohne Spanne sind Kerzenmuster wenig aussagekräftig.

## 8. Anzeige und Bedienung

- Knopf „Muster“ im Fuß des Charts (neben den Indikatoren) öffnet die Auswahl: Suchfeld, drei
  Gruppen mit je einem Kästchen für die ganze Gruppe, darunter ein Kästchen je Muster. Keine
  zusätzliche Leiste, keine Erklärtexte; Erläuterungen stehen im Tooltip.
- Vorauswahl: der ganze Katalog.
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
  Zustand und „82% Übereinstimmung“. Auf einem Symbol nur diese Formation, bei einer offenen dazu,
  was sie bestätigt, mit dem Kurs („Bestätigt bei Schluss unter 26.478,00“).
- **Übereinstimmung** (`PatternQuality`): 0 bis 100 Prozent, wie genau die Referenzpunkte dem
  Lehrbuchmuster entsprechen (gleich hohe Hochs, gleich lange Schenkel, deutlich zusammenlaufende
  Grenzen, flache Pause nach dem Mast, mittige Tasse). Sie wird nur aus den Punkten und Linien des
  Treffers gerechnet, ist also ebenso kausal wie der Treffer. Sie ist keine Trefferquote; eine
  gemessene Quote wäre ein eigener Wert. Kerzenmuster und Trendkanal haben keine.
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
  die Indikatoren. Solange sich die geschlossenen Kerzen und die Auswahl nicht ändern, wird nicht
  neu gerechnet. Der Zeichenlauf geht nur über die sichtbaren Kerzen.

## 9. Folgeaufgaben

1. Toleranzen in der Oberfläche einstellbar machen und in den Indikator-Profilen mitführen.
2. Treffer im Screener, im Backtest (als Regelbaustein der Strategien), für den KI-Assistenten und
   über MCP anbieten; die Schnittstelle `PatternRegistry` steht dafür bereit.
3. Elliott: Korrekturwellen, Fibonacci-Prüfungen, alternative Zählungen.
4. Formationen mit mehr als zwei Berührungen je Begrenzung und mit Volumenbedingung.
5. Optionaler TA-Lib-Adapter für die 38 abgedeckten Kerzenmuster samt Abgleich mit dessen
   Testdaten, falls Übereinstimmung mit der Referenz gewünscht ist.
6. Live-Prüfung mit echten Daten am 1-Minuten-Chart (bisher nur synthetische Reihen und Demo-Daten).
7. Vergangene Trendphasen im Chart einblendbar machen.
