# Trading-Schule: Inhalte, Rechenbeispiele, Quellen

Stand: 2026-12-30. Wie die Schule gebaut ist und welches Dateiformat sie liest, steht in
[architecture/trading-schule.md](../architecture/trading-schule.md). Hier steht, was gelehrt wird, woher die Zahlen kommen und
was man beachtet, wenn man etwas ändert.

## Was da ist

| Teil | Umfang |
|---|---|
| Kurse und Lektionen | 11 Kurse, 84 Lektionen, je drei bis sechs Minuten |
| Lexikon | 579 Begriffe in elf Dateien, mit anderen Namen, Beispiel und Warnung |
| Anleitungen „Wie mache ich …?“ | 256 in sechs Dateien, 254 davon mit „Zeig es mir“ |
| Hilfe je Fenster | alle 45 Fensterarten |
| Bilder | 58 |

Eine Lektion erklärt höchstens einen Gedanken, zeigt ihn im echten Fenster, fragt zwei- bis dreimal nach und endet mit
einer Aufgabe zum Selbermachen. Nach dem Kurs „Derivate“ kann ein Einsteiger einen Optionsschein begründet auswählen: Laufzeit,
Basispreis, erwartete Schwankung, Spanne, Größe.

## Ton

- Gesprochene Sprache, du, höchstens zwei Sätze je Schritt. Freundlich, trocken, ohne Zeigefinger.
- In vorgelesenen Feldern Zahlen in Worten, keine Klammern, Zeichen und Abkürzungen. `SpokenText` prüft das.
- Beispiele sind erfunden und haben runde Zahlen. Kein echtes Wertpapier wird empfohlen oder auch nur genannt.
- Faustregeln heißen Faustregeln. Was das Programm selbst misst, steht nie als Zahl im Text: **Trefferquoten** zeigt das
  Programm bei jedem Nutzer aus seinen eigenen Daten, siehe [trefferquoten.md](trefferquoten.md). Im Lexikon stehen sie unter
  „Gemessen“; welche Signale zu einem Begriff gehören, nennt sein Feld `evidence`.
- Was sich ändert, etwa der heutige Leitzins, steht gar nicht im Text. Es steht im Kalender oder im Markt.
- Falsche Antworten sind verbreitete Irrtümer. Ein Bild oder ein früherer Satz verrät die Antwort nicht.

## Das durchgehende Rechenbeispiel

Alle Zahlen zu Optionsscheinen gehören zu einer einzigen gedachten Aktie: Kurs 100 Euro, erwartete Schwankung 30 Prozent, Zins
2 Prozent, keine Dividende, zehn Scheine je Aktie. Gerechnet ist nach Black und Scholes, wie im Produktvergleich des Programms.

| Call, Basispreis 100 | Restlaufzeit | Preis |
|---|---|---|
| | 12 Monate | 1,28 € |
| | 6 Monate | 0,89 € |
| | 3 Monate | 0,62 € |
| | 2 Monate | 0,50 € |
| | 1 Monat | 0,35 € |

| Restlaufzeit 6 Monate, Basispreis | 80 | 90 | 100 | 110 | 120 |
|---|---|---|---|---|---|
| Preis | 2,21 € | 1,46 € | 0,89 € | 0,51 € | 0,27 € |

| Nach einem Monat, Aktie bei | 90 | 100 | 110 |
|---|---|---|---|
| Der Schein zu 0,89 € kostet | 0,36 € | 0,81 € | 1,46 € |

Der Schein mit sechs Monaten hat ein Delta von 0,56 und ein Omega von 6,3. Vor Quartalszahlen rechnet die Schule mit 50, danach
mit 35 Prozent Schwankung: Aus 1,02 Euro werden bei einer zwei Prozent höheren Aktie 0,83 Euro.

Wer ein Beispiel ändert, ändert es überall: in der Lektion, im Lexikon und im Bild.

## Bilder

58 Zeichnungen, 480 mal 270, mit dem SVG-Umfang des Whiteboards. Kurven sind gerechnet und nicht von Hand gemalt. Farben haben
immer dieselbe Bedeutung: Blau ist die Aktie oder ihr Kurs, Orange das Papier darauf oder die zweite Größe, Grün Gewinn, Rot
Verlust. Text steht immer in der Schriftfarbe, und keine Aussage hängt allein an der Farbe. Vor dem Einchecken in beiden
Farbschemata ansehen.

## Geprüfte Tatsachen

Rechnungen sind nachgerechnet, der Rest ist an diesen Stellen nachgelesen (30. Dezember 2026). Lektionen und Begriffe, deren
Inhalt sich ändern kann, tragen ihre Quelle in `sources` und den Tag in `asOf`; das Programm zeigt beides an.

| Thema | Was gelehrt wird | Quelle | Wann wieder nachsehen |
|---|---|---|---|
| Verluste aus Aktien | zählen nur gegen Gewinne aus Aktien; das Verfassungsgericht hat das beanstandet, es gilt aber bis zu einer neuen Regel weiter, längstens bis Ende 2027 | [Bundesverfassungsgericht, 2 BvL 3/21](https://www.bundesverfassungsgericht.de/SharedDocs/Pressemitteilungen/DE/2026/bvg26-080.html) | sobald der Bundestag neu regelt |
| Verluste aus Optionsscheinen und Zertifikaten | die Grenze von 20.000 Euro ist weg | [VLH](https://www.vlh.de/kaufen-investieren/geldanlage/verluste-aus-termingeschaeften-das-aendert-sich.html) | bei neuen Steuergesetzen |
| Verlusttöpfe, Verlustbescheinigung | zwei Töpfe; Bescheinigung bis 15. Dezember | [Finanzfluss](https://www.finanzfluss.de/geldanlage/verlusttoepfe/), [smartsteuer](https://www.smartsteuer.de/online/blog/verlustbescheinigung-2026-diese-frist-solltest-du-nicht-verpassen/) | jährlich |
| Freibetrag, Steuersatz | 1.000 und 2.000 Euro, 26,375 Prozent mit Zuschlag | [steuern.de](https://www.steuern.de/sparerpauschbetrag), [biallo](https://www.biallo.de/geldanlage/ratgeber/freistellungsauftrag-abgeltungsteuer/) | jährlich |
| US-Dividenden | 15 Prozent in den USA, hier angerechnet | [comdirect magazin](https://magazin.comdirect.de/finanzwissen/anlegen-und-investieren/quellensteuer) | bei neuen Steuergesetzen |
| Handelszeiten USA | Vorbörse ab 10, Haupthandel 15:30 bis 22, Nachbörse bis 2 Uhr; seit Dezember 2026 Nachtsitzung von 3 bis 10 Uhr | [Nasdaq](https://www.nasdaq.com/23-5-trading), [NYSE](https://www.nyse.com/trade/equities/extended-hours-trading) | halbjährlich |
| Handelsstopps USA | 7, 13 und 20 Prozent | [investor.gov](https://www.investor.gov/introduction-investing/investing-basics/glossary/stock-market-circuit-breakers) | selten |
| Handelszeiten Deutschland | Xetra 9 bis 17:30, andere Plätze länger | [Deutsche Börse](https://live.deutsche-boerse.com/handelszeiten), [deltavalue](https://www.deltavalue.de/handelszeiten/) | jährlich |
| Zeitumstellung | in einigen Wochen im März und im Herbst öffnet New York um 14:30 | [timeanddate](https://www.timeanddate.com/time/dst/2027a.html) | der Kalender rechnet selbst |
| Knock-outs | rund sieben von zehn Privatanlegern verlieren; vor dem ersten Kauf ein Wissenstest | [DKB](https://www.dkb.de/fragen-antworten/was-gilt-beim-kauf-von-turbo-zertifikaten), [CSSF](https://www.cssf.lu/de/2026/01/bafin-produktintervention-in-bezug-auf-turbo-zertifikate/) | jährlich |
| Einteilung der Zertifikate | mit und ohne Kapitalschutz, mit Hebel | [Bundesverband für strukturierte Wertpapiere](https://www.derbsw.de/static/c30a7862c1e493be34b39789823b76d0/24_07_11_BSW_Produktklassifizierung_Kurzversion_dt_5923f67334.pdf) | selten |
| Pleite des Emittenten | Zertifikate sind Schulden des Herausgebers, keine Einlagensicherung | [ING](https://www.ing.de/wissen/emittentenrisiko/), [Finanztip](https://www.finanztip.de/derivate/zertifikate/) | selten |
| Letzter Tag eines Optionsscheins | gehandelt wird oft nur bis mittags, das Geld kommt einige Tage später | [Vontobel, ein Produktblatt](https://markets.vontobel.com/de-de/produkte/hebel/optionsscheine/DE000VK1SKL6), [Gevestor](https://www.gevestor.de/finanzwissen/derivate/optionsscheine/optionsschein-bewertungstag-uhrzeit-zu-diesem-zeitpunkt-wird-abgerechnet-636557.html) | jährlich |
| Zinsentscheidungen | rund achtmal im Jahr, USA 20 Uhr, Europa 14:15 | [EZB](https://www.ecb.europa.eu/press/calendars/mgcgc/html/index.en.html), [Fed](https://www.federalreserve.gov/newsevents/pressreleases/monetary20261112a.htm) | jährlich |
| Insidergeschäfte | USA zwei, Europa drei Geschäftstage; in Deutschland ab 50.000 Euro im Jahr | [investor.gov](https://www.investor.gov/news-alerts/investor-bulletins/investor-bulletin-insider-transactions-forms-3-4-5), [PwC](https://blogs.pwc.de/de/steuern-und-recht/article/255367/neue-meldeschwelle-fuer-directors-dealings-art-19-mar/) | jährlich |
| Quartalsberichte USA | ein Vorschlag für halbjährliche Berichte ist nicht beschlossen | [Federal Register](https://www.federalregister.gov/documents/2026/05/07/2026-09095/semiannual-reporting) | halbjährlich |
| Dividende | der Kurs startet um die Dividende tiefer | [investor.gov](https://www.investor.gov/introduction-investing/investing-basics/glossary/ex-dividend-dates-when-are-you-entitled-stock-and) | selten |
| Viel handeln kostet | die eifrigsten Haushalte 11,4 Prozent im Jahr, der Markt 17,9 | [Barber und Odean](https://ideas.repec.org/a/bla/jfinan/v55y2000i2p773-806.html) | nie |
| Gewinner zu früh verkauft | Untersuchung von zehntausend Depots | [Odean](https://faculty.haas.berkeley.edu/odean/papers/disposition/disposition.html) | nie |
| Fast alle Daytrader verlieren | alle Daytrader Taiwans, 1992 bis 2006: unter 1 von 100 verdient nach Kosten verlässlich | [Barber, Lee, Liu, Odean](https://ideas.repec.org/a/eee/finmar/v18y2014icp1-24.html) | nie |
| Ein US-Index steigt an gut der Hälfte der Tage | 53,7 Prozent von 1951 bis 2025 | [Crestmont Research](https://www.crestmontresearch.com/docs/Stock-Yo-Yo.pdf) | selten |

## Etwas ändern

1. Die JSON-Datei bearbeiten. Titel, Reihenfolge und Voraussetzungen stehen in `courses.json` und in der Lektion.
2. Bei neuen Tatsachen `sources` und `asOf` setzen.
3. `SchoolFilesTest` laufen lassen. Er nennt Datei, Schritt und was nicht stimmt, auch Verweise ins Leere.
4. Heißt in einem Fenster etwas anders als vorher, die Handgriffe ansehen, die darauf zeigen: Sie nennen die sichtbare
   Beschriftung. `grep -rn '"Restlaufzeit"' school/` findet sie. `LessonsFitTheProgramTest` spielt alles im Demo-Programm
   durch und nennt jede Stelle, die es nicht mehr gibt; `build/school-check/` sagt, was umrandet war.
5. Kommt ein Fenster dazu, braucht es einen Eintrag in `windows.json` mit mindestens einer Anleitung.
