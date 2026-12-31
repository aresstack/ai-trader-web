# Handelsstile: was für wen taugt, was das Programm dafür kann

Stand: 2026-12-30. Antwort auf die Tickets #51 bis #66. Gefragt war für 16 Handelsstile: Was ist die Idee, welche Daten braucht
sie, was leisten Regeln und Berater, was zeigt die Oberfläche, lässt sie sich mit echten Kosten prüfen, taugt sie für jemanden
mit einem Depot bei comdirect, und wo liegen die Risiken?

Maßstab ist der Nutzer, für den das Programm gebaut wird: Er handelt nach Feierabend, meistens Optionsscheine, mit einigen
hundert bis einigen tausend Euro je Handel.

## Die Antwort in Kürze

| Stil | Ticket | Haltedauer | Taugt er dafür? | Wo im Programm |
|---|---|---|---|---|
| [Swing-Trading](#swing-trading-53) | #53 | Tage bis Wochen | **ja, der Normalfall** | Handelsideen, Handelsplan, Optionsscheine, Positionsüberwachung |
| [Rücksetzer kaufen](#rückkehr-zum-mittelwert-57) (Mean Reversion) | #57 | Tage bis Wochen | **ja**, nicht direkt nach dem Sturz | Rücksetzer, Volatilität |
| [Ausbruch](#ausbruch-58) | #58 | Tage bis Wochen | **ja**, mit bestätigtem Schlusskurs | Chart (Muster), Kursalarme, Strategien |
| [Nachrichten](#nachrichten-60) | #60 | Tage | **ja, am Tag danach**, nicht in der ersten Minute | Nachrichten, Ereigniskalender, Rücksetzer |
| [Trendfolge](#trendfolge-56) | #56 | Wochen bis Monate | **als Filter**, allein mit Scheinen teuer | Strategien, Chart, Screener |
| [Relative Stärke](#relative-stärke-59) (Momentum) | #59 | Wochen bis Monate | **als Filter** | Screener, Branchen, Marktkarte |
| [Position halten](#position-halten-54) | #54 | Monate bis Jahre | **ja**, mit Aktie, ETF oder Discount | Unternehmen, Aktienüberblick, Weltlage |
| [Schwankung handeln](#schwankung-handeln-66) | #66 | Wochen | **bei Scheinen immer dabei** | Volatilität, Produktvergleich |
| [Daytrading](#daytrading-52) | #52 | Stunden | eher nein, fast alle verlieren | Chart, Time & Sales, Übungskonto |
| [Orderbuch lesen](#orderbuch-lesen-65) | #65 | Sekunden | nur für ein besseres Limit | Markttiefe |
| [Paare handeln](#paare-handeln-62) | #62 | Wochen | als Prüfung ja, als Handel nein | Forschungslabor, Rücksetzer |
| [Netz aus Orders](#netz-aus-orders-61) (Grid) | #61 | offen | nein, mit Scheinen gefährlich | – |
| [Scalping](#scalping-51) | #51 | Sekunden bis Minuten | nein | – |
| [Arbitrage](#arbitrage-64) | #64 | Sekunden | nein, aber beim Kaufen hilft der Vergleich | Börsenplätze |
| [Market Making](#market-making-63) | #63 | Sekunden | nein, das ist der Emittent | – |
| [Hochfrequenzhandel](#hochfrequenzhandel-55) | #55 | Millionstelsekunden | nein | – |

Die ersten acht unterstützt das Programm heute vom Finden bis zum Auswerten. Zu bauen ist dafür wenig, siehe
[Vorschläge](#was-sich-noch-lohnt).

**Welcher Stil liegt dir?** Das sagen nach ein paar Wochen deine eigenen Geschäfte: Das [Handelstagebuch](handelstagebuch.md)
vergleicht sie nach dem Grund (Rücksetzer, Ausbruch, Quartalszahlen, Nachricht, Trend …) und nach der Haltedauer (am selben Tag,
bis eine Woche, bis einen Monat, länger), das Übungskonto und echtes Geld getrennt. In der Trading-Schule erklärt es die Lektion
„Welcher Stil passt zu dir?“, und die Stile stehen im Lexikon.

## Zuerst die Kosten

Fast jedes Urteil oben folgt aus dieser Rechnung. Ein Handel heißt hier kaufen und wieder verkaufen, für 2.000 €, nach der
[Preisliste von comdirect](gebuehren.md):

| | Gebühren | Spanne | zusammen | So weit muss die Aktie dafür laufen |
|---|---|---|---|---|
| Optionsschein von BNP Paribas, Morgan Stanley oder Société Générale | 0,00 € | 1,5 % = 30 € | 30 € (1,5 %) | 0,3 % bei Hebel 5 |
| Optionsschein von einer anderen Bank | 19,80 € | 1,5 % = 30 € | 49,80 € (2,5 %) | 0,5 % bei Hebel 5 |
| Aktie, direkt gehandelt | 19,80 € | 0,1 % = 2 € | 21,80 € (1,1 %) | 1,1 % |

Die Spannen sind Annahmen, mit denen auch die [Trefferquoten](trefferquoten.md) rechnen. Beim Schein kommt der Zeitwert dazu:
Läuft die Aktie seitwärts, kostet ein üblicher Schein in zehn Handelstagen rund 3 % (Spanne eingerechnet).

Wie oft man handelt, entscheidet dann alles. Dieselben 2.000 €, im Jahr:

| Wie oft | Optionsschein ohne Ordergebühr | Aktie |
|---|---|---|
| viermal im Jahr | 120 € (6 % des Einsatzes) | 87 € (4 %) |
| zweimal im Monat | 720 € (36 %) | 523 € (26 %) |
| einmal am Tag | 7.500 € (375 %) | 5.450 € (273 %) |
| zehnmal am Tag | 75.000 € | 54.500 € |

Wer zweimal im Monat handelt, muss also im Schnitt je Handel 1,5 % besser sein als der Zufall, nur um bei null zu stehen. Wer
jeden Tag handelt, muss das jeden Tag schaffen.

## Was sich dafür eignet

### Swing-Trading (#53)

**Idee.** Eine Bewegung von einigen Tagen bis wenigen Wochen mitnehmen: nach einem Rücksetzer, einem Ausbruch oder einer
Nachricht. Tageskerzen reichen, entscheiden kann man abends.

**Im Programm.** Der ganze Weg ist da:

1. **Finden:** „Handelsideen“ sammelt, was Rücksetzer, Muster, Nachrichten, Weltlage und Strategien hergeben, jede mit Gründen
   und Einwänden. Der Screener sucht nach eigenen Bedingungen.
2. **Prüfen:** „Strategien“ rechnet jede Regel an den alten Kursen dieser Aktie durch und stellt „Einfach halten“ daneben. Die
   Trefferquote sagt, was dasselbe Signal bei allen Aktien brachte, auch mit einem Schein.
3. **Planen:** „Handelsplan“ mit Stopp, Ziel, Haltedauer und einer Stückzahl aus dem Verlust, den man höchstens will.
4. **Produkt:** Die Suche nach der Erwartung („bis dann bei so viel“) ordnet Scheine danach, was übrig bleibt.
5. **Begleiten:** „Positionsüberwachung“ und Kursalarme melden Stopp, Ziel, Frist und nahe Quartalszahlen.
6. **Lernen:** Das Handelstagebuch zeigt, was die eigenen Käufe gebracht haben, die
   [„Auswertung“](../trading-system/auswertung.md), was ein anderer Stopp, ein anderes Ziel oder längeres Halten geändert hätte.

**Berater.** Sie lesen alle diese Fenster, zeigen Stellen darin, wägen eine Idee mit zwei Stimmen ab und füllen die Order im
Übungskonto aus. Kaufen und Senden bleibt beim Nutzer.

**Prüfen.** Rücktest mit Gebühren und Spanne, Zeitreise in der Trading-Schule zum Üben ohne Wartezeit, Übungskonto mit laufenden
Kursen.

**Risiken.** Kurslücken über Nacht: Der Stopp verkauft erst zum nächsten Kurs. Zahlen mitten in der Haltezeit: Der Kalender
warnt davor. Ein Schein, dessen Zeit knapp wird: Seine Karte („Lage des
Scheins …“ im Rechtsklick) nennt dann Nachfolger.

### Rückkehr zum Mittelwert (#57)

**Idee.** Was ohne guten Grund stark gefallen ist, erholt sich oft ein Stück. Die Betonung liegt auf „ohne guten Grund“.

**Was dafür spricht.** Kurzfristige Umkehr ist gut belegt. Eine Untersuchung fand nach Kosten 30 bis 50 Basispunkte je Woche,
aber nur mit großen Aktien und wenig Umschichten; in kleinen Werten fraßen die Kosten alles auf [1].

**Im Programm.** Das Fenster „Rücksetzer“ ist genau dafür gebaut: Es trennt, wie viel vom Rückgang auf Markt, Branche und Firma
geht, sucht den Grund und zeigt, was aus ähnlichen Fällen wurde. Dazu 15 gemessene Rücksetzer in den Trefferquoten und die
Strategien „Zurück in die übliche Spanne“, „Stark gefallen und wieder gefragt“ (RSI) und „Dreht am unteren Rand“ (Stochastik).

**Besonders bei Scheinen.** Nach einem Sturz erwartet der Markt viel Schwankung, und die bezahlt man mit. Beruhigt sich die
Aktie, verliert der Schein, obwohl der Kurs steigt. Das Programm rechnet das beim passenden Schein aus und sagt es dazu.
Knock-outs hängen kaum daran, dafür droht dort die Schwelle.

**Risiko.** Das fallende Messer. Deshalb heißt die Einschätzung „abwarten“, solange die Aktie noch neue Tiefs macht, und
Verbilligen ist kein Vorschlag des Programms.

### Ausbruch (#58)

**Idee.** Verlässt der Kurs eine lange Spanne, laufen andere hinterher.

**Im Programm.** Der Chart erkennt 17 Formationen und 44 Kerzenmuster und trennt „erkannt“ von „bestätigt“: Es zählt der
Schlusskurs außerhalb, nicht der Ausflug am Mittag. Alarme gibt es für ein Muster, für eine selbst gezeichnete Linie, für ein neues Jahreshoch und
für ungewöhnlichen Umsatz. „Ausbruch mit zweitem Anlauf“ kauft erst, wenn das alte Niveau gehalten hat. Für jede Formation
sind erkannt, bestätigt und gescheitert einzeln gemessen. In der Trading-Schule gibt es dazu die Übung „Ausbruch echt oder
falsch?“ mit alten Kursen.

**Risiko.** Viele Ausbrüche scheitern. Der gescheiterte ist selbst ein Zeichen, und das Programm kennt ihn
(„Zweiter Anlauf gescheitert“).

### Nachrichten (#60)

**Idee.** Neues bewegt Kurse.

**Was dagegen spricht.** Wer die Meldung liest, liest sie nach den Maschinen. Auch der alte Klassiker, nach guten Zahlen
hinterherzukaufen, trägt bei großen Aktien seit etwa 2006 nicht mehr [2].

**Was bleibt.** Übertreibungen am Tag danach, also ein Rücksetzer mit bekanntem Grund. Und Termine, die man vorher kennt: nicht
versehentlich mit einem Schein in Quartalszahlen hineinlaufen. Vor den Zahlen sind Scheine teuer, danach fällt die erwartete
Schwankung.

**Im Programm.** Nachrichten mit einer Zeile je Geschichte, Abos zu Themen, Meldungen an Aufsicht und Insiderkäufe,
Ereigniskalender mit Warnung, Alarme für Nachrichten und Bewertungen, die Strategie „Erholung nach einer Nachricht“, und die
„Weltlage“, die von einem Ereignis zu betroffenen Aktien führt.

**Berater.** Sie fassen zusammen, übersetzen und sagen, woher eine Aussage stammt. Einen Grund für einen Kurssturz nennen sie nur
aus einer veröffentlichten Meldung.

### Position halten (#54)

**Idee.** Eine Firma oder ein Land für Monate bis Jahre, wegen Gewinn, Bewertung oder Politik.

**Im Programm.** „Unternehmen“ und „Aktienüberblick“ mit Bilanz, Prognosen, Kurszielen und deren Trefferquote, „Weltlage“,
eigene Vermutungen mit Prüfung an Daten in der „Investmentanalyse“, Depot mit dem Anteil des Dollars am Gewinn.

**Produkt.** Der Zeitwert spricht gegen Scheine. Passend sind Aktie und ETF, bei hoher Schwankung ein Discount-Zertifikat. Wer
trotzdem einen Schein will, nimmt einen weit laufenden; die Suche lässt mindestens 90 Tage Reserve über das Ziel hinaus.

**Kosten.** Hier spielen sie fast keine Rolle.

### Trendfolge (#56)

**Idee.** Was steigt, steigt eher weiter. Kaufen, wenn der Trend steht, verkaufen, wenn er bricht, nie vorhersagen.

**Was dafür spricht.** Bei 58 Terminmärkten sagte die Rendite der letzten zwölf Monate die der folgenden ein bis zwölf Monate
voraus; danach kehrte es sich teilweise um [3]. Getragen wird das Ergebnis von vielen Märkten zugleich und von wenigen großen
Gewinnern.

**Im Programm.** Sieben Trendregeln in „Strategien“: „Kurs über seinem Durchschnitt“, „Kurzer Schnitt über langem“, „Schwung
dreht nach oben“ (MACD), „Trend dreht nach oben“ (Supertrend), „Mitlaufende Linie überholt“ (Parabolic SAR), „Über die übliche
Spanne hinaus“ (Keltner) und „Neues Hoch der letzten Wochen“ (Preiskanal). Dazu der mitwandernde Stopp nach Schwankung. Der Chart
sagt den [Trend in Worten](trend-in-worten.md): kurz-, mittel- und langfristig.

**Für wen.** Mit einem Schein auf eine einzelne Aktie trägt der Ansatz schlecht: lange Haltezeiten kosten Zeitwert, und die
wenigen großen Gewinner erwischt nur, wer viele Werte zugleich hält. Als Filter ist er wertvoll: Rücksetzer und Ausbrüche nur
in Richtung des Trends kaufen. Genau das tut die Strategie „Rücksetzer im Aufwärtstrend“, und die Trefferquoten lassen sich nach
Trend getrennt ablesen.

**Was fehlt.** Eine Regel über viele Werte zugleich prüfen, siehe [Vorschläge](#was-sich-noch-lohnt).

### Relative Stärke (#59)

**Idee.** Nicht der Trend eines Werts zählt, sondern wer stärker ist als der Rest.

**Im Programm.** Der Screener vergleicht mit Markt und Branche über Tag, Woche und Monat und kennt die Bewegung über ein Jahr;
fertig dabei ist „Neues Jahreshoch“. „Branchen“ und „Marktkarte“ zeigen, wo das Geld gerade hingeht. „Rücksetzer“ sagt, ob eine
Aktie schlechter lief als ihre Branche.

**Für wen.** Wie die Trendfolge ein Filter: unter mehreren Kandidaten den stärkeren nehmen.

**Risiko.** Die stärksten Werte fallen in einem Ausverkauf am tiefsten.

### Schwankung handeln (#66)

**Idee.** Nicht die Richtung zählt, sondern wie stark der Kurs schwankt, und ob der Markt zu viel oder zu wenig davon erwartet.

**Das betrifft jeden Schein.** Wer einen Optionsschein kauft, kauft erwartete Schwankung. Fällt sie, verliert er, auch wenn die
Richtung stimmt.

**Im Programm.** Das Fenster „Volatilität“ stellt die tatsächliche neben die erwartete Schwankung und sagt in einem Satz, ob
Scheine gerade teuer sind. Im Auszahlungsbild der Suche und des Produktvergleichs lässt sich eine ruhigere oder unruhigere Aktie
einstellen; dann steht da, was die Papiere noch bringen. Handelsideen weisen darauf hin.

**Die andere Seite.** Discount- und Bonus-Zertifikate verdienen an hoher Schwankung. Eine reine Wette auf mehr oder weniger
Schwankung, unabhängig von der Richtung, braucht Optionen an einer Terminbörse; dafür hat das Programm keinen Zugang.

## Was sich nicht eignet

### Daytrading (#52)

**Idee.** Am selben Tag kaufen und verkaufen, nichts über Nacht halten.

**Was dagegen spricht.** Von allen Daytradern in Taiwan verdiente von 1992 bis 2006 weniger als eines von hundert nach Kosten
verlässlich Geld [4]. Für Deutschland hat die BaFin Turbo-Zertifikate untersucht: Fast drei Viertel der Anleger verloren,
im Schnitt 6.358 € in fünf Jahren [5].

**Was das Programm trotzdem kann.** Minutenkerzen, Durchschnittskurs nach Umsatz, Time & Sales, Pivotpunkte, einen Ausstieg
einige Minuten vor Handelsschluss, Strategien auch mit Kerzen von 5 Minuten bis zu einer Stunde. Nach Feierabend läuft die Börse in New York noch
bis 22 Uhr; danach werden die Spannen von Scheinen auf US-Werte größer, und das Programm sagt, wenn die Heimatbörse zu ist.

**Wer es ausprobieren will,** nimmt das Übungskonto und vergleicht nach 50 Geschäften im Handelstagebuch nach der Haltedauer.
Kostet „am selben Tag“ unterm Strich Geld, sagt das Tagebuch es von selbst.

### Orderbuch lesen (#65)

**Idee.** Aus wartenden Kauf- und Verkaufsaufträgen auf die nächste Bewegung schließen.

**Was dran ist.** Bei zehn großen Nasdaq-Aktien sagte das Übergewicht einer Seite tatsächlich die nächste kleinste Kursänderung
voraus [6]. Das hilft über Bruchteile von Sekunden, nicht über Stunden, und viele Aufträge verschwinden, bevor sie ausgeführt
werden.

**Im Programm.** „Markttiefe“ zeigt, wer überwiegt, große Aufträge, und was die eigene Order dort im Schnitt kosten würde. „Time
& Sales“ zeigt, wer es eilig hatte. Der Nutzen ist ein gutes Limit. Optionsscheine haben kein Orderbuch, dort zählt das der
Aktie dahinter.

**Prüfen** lässt sich das nicht: Alte Orderbücher liefert niemand, und das Programm zeichnet keine auf.

### Paare handeln (#62)

**Idee.** Zwei Werte laufen gewöhnlich im Gleichschritt. Gehen sie auseinander, den schwachen kaufen und auf den Fall des starken
setzen.

**Was dagegen spricht.** In den USA brachte das von 1962 bis 2002 bis zu 11 % im Jahr [7]. Danach schrumpfte es von 0,86 % über
0,37 % auf 0,24 % im Monat [8]. Bei comdirect geht das nur mit zwei Scheinen, einem auf steigende und einem auf fallende Kurse:
zweimal Spanne, zweimal Zeitwert.

**Was bleibt.** Der Gedanke als Prüfung: Fällt eine Aktie allein oder mit ihrer Branche? Das beantworten „Rücksetzer“ und die
fertigen Fragen im Forschungslabor („Kommt die Bewegung vom Markt oder von der Aktie selbst?“, „Laufen die Werte im
Gleichschritt?“). Letztere zeigt auch, ob mehrere Scheine im Depot in Wahrheit dieselbe Wette sind.

### Netz aus Orders (#61)

**Idee.** Alle paar Prozent tiefer kaufen und jedes Stück etwas höher wieder verkaufen.

**Warum nicht.** Viele kleine Gewinne, bis der Kurs einmal weiterfällt; dann liegt alles im Depot. Mit Scheinen kommt hinzu, dass
sie verfallen: Warten hilft nicht. Das Programm bietet deshalb kein Netz an. Wer gestaffelt kaufen will, findet die Regeln
dafür in den Lektionen „In Stufen kaufen“ und „Wann Nachkaufen den Fehler vergrößert“ der Trading-Schule: vorher festgelegt,
begrenzt, mit einem Stopp für alles.

### Scalping (#51)

**Idee.** Viele Male am Tag wenige Hundertstel mitnehmen.

**Warum nicht.** Zehn Geschäfte am Tag kosten nach der Rechnung oben 200 bis 300 € täglich bei 2.000 € Einsatz. Dazu kommen
Sekunden, die eine Order über die Bank braucht. Scheine helfen nicht: Die Spanne des Emittenten ist größer als der Gewinn, um den
es geht.

### Arbitrage (#64)

**Idee.** Dasselbe Papier hier billig kaufen und dort teuer verkaufen.

**Warum nicht.** Die Unterschiede zwischen deutschen Handelsplätzen sind kleiner als zwei Ordergebühren, und wer sie schließt,
sitzt mit seinem Rechner neben der Börse. Für den Kauf selbst zählt der Vergleich aber: „Börsenplätze“ rechnet Kurs, Spanne und
Gebühr für die eigene Stückzahl aus und nennt den günstigsten Platz.

### Market Making (#63)

**Idee.** Ständig Geld- und Briefkurse stellen und an der Spanne verdienen.

**Warum nicht.** Das dürfen und können nur zugelassene Händler. Bei Scheinen ist es der Emittent, und der Käufer zahlt ihn. Was man
sich abschauen kann: mit einem Limit in der Mitte der Spanne warten, statt sofort den Briefkurs zu nehmen. An einer Börse geht
das, im Direkthandel mit der Bank nicht.

### Hochfrequenzhandel (#55)

**Idee.** Schneller sein als alle anderen.

**Warum nicht.** Bei den großen Aktien der Londoner Börse gibt es je Aktie etwa ein Wettrennen pro Minute, entschieden in 5 bis
10 Millionstelsekunden, und über 80 % der Siege und Niederlagen entfallen auf sechs Firmen [9]. Die Lehre für alle anderen:
keine Market-Order in dünnen Märkten, lieber ein Limit.

## Was sich noch lohnt

Nach Nutzen geordnet, jedes ein eigenes Ticket:

1. **Eine Regel über viele Werte zugleich prüfen.** Heute rechnet „Strategien“ eine Aktie durch, und die Trefferquoten messen feste
   Haltezeiten über alle. Dazwischen fehlt: „Was hätte diese Regel mit meiner Watchlist oder dem DAX gebracht, mit einem festen
   Betrag und höchstens fünf Positionen zugleich?“ Erst das beantwortet die Frage nach Trendfolge und relativer Stärke.
2. **Bei teuren Scheinen das Gegenstück anbieten.** Das Programm sagt schon, dass Scheine gerade teuer sind. Daneben gehört ein
   Discount-Zertifikat auf dasselbe Ziel, fertig gerechnet.

Bewusst nicht vorgeschlagen sind Netz-Orders, schnelle Tasten zum sofortigen Handeln und alles, was von selbst Orders sendet.
Orderbücher mitzuschreiben lohnt sich nicht: große Datenmengen für eine Aussage über Bruchteile von Sekunden.

## Quellen

1. de Groot, Huij, Zhou: [Another look at trading costs and short-term reversal profits](https://ideas.repec.org/a/eee/jbfina/v36y2012i2p371-382.html), 2012
2. Martineau: [Rest in Peace Post-Earnings Announcement Drift](https://ideas.repec.org/a/now/jnlcfr/104.00000122.html), 2022
3. Moskowitz, Ooi, Pedersen: [Time series momentum](https://econpapers.repec.org/RePEc:eee:jfinec:v:104:y:2012:i:2:p:228-250), 2012
4. Barber, Lee, Liu, Odean: [The cross-section of speculator skill: Evidence from day trading](https://ideas.repec.org/a/eee/finmar/v18y2014icp1-24.html), 2014
5. BaFin-Studie zu Turbo-Zertifikaten, [berichtet von Börse Online](https://www.boerse-online.de/nachrichten/aktien/im-schnitt-6358-euro-verlust-bei-privatanlegern-bafin-greift-ein-20402916.html)
6. Gould, Bonart: [Queue imbalance as a one-tick-ahead price predictor](https://ideas.repec.org/p/arx/papers/1512.03492.html), 2015
7. Gatev, Goetzmann, Rouwenhorst: [Pairs trading](https://econpapers.repec.org/RePEc:oup:rfinst:v:19:y:2006:i:3:p:797-827), 2006
8. Do, Faff: [Does simple pairs trading still work?](https://econpapers.repec.org/RePEc:taf:ufajxx:v:66:y:2010:i:4:p:83-95), 2010
9. Aquilina, Budish, O'Neill: [Quantifying the high-frequency trading arms race](https://www.nber.org/papers/w29011), 2021
