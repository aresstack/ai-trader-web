# P3 Derivate: Stammdaten, Bewertung, Währung, Szenarien, Laufzeitenvergleich

Stand: 2026-12-22. Modellversion `derivative-1.1.0` (seit 1.1.0 mit Zinsen und Dividenden) (`DerivativeAnalysis.modelVersion()`).

## Was es gibt

`DerivativeModule.create(environment, costs)` liefert die Implementierung von
`DerivativeAnalysis`. Alles liegt in `ai-trader-analysis`, Paket `analysis.derivative`, ohne
JavaFX, ohne Ta4j und ohne Brokerzugriff.

| Klasse | Aufgabe |
|---|---|
| `TermsReader`, `GermanCells` | Stammdatenseite (`ProductSheet`) oder Finderzeile (`DerivativeHit`) zu `DerivativeTerms` deuten; deutsche Zahlen, Daten, „100 : 1“ |
| `PricingModel` | Auszahlung am Bewertungstag, Modellwert davor, höchste Auszahlung, Break-even, Modell-Lücken |
| `BlackScholes` | Europäische Option ohne Dividenden |
| `Valuer` | Modellkennzahlen neben dem beobachteten Kurs, Anpassung der Volatilität an den Mittelkurs, Modellgüte |
| `ScenarioEngine` | Standardszenarien, Tagespfad je Stück, Anwendung von Stückzahl und Gebühren |
| `ProductComparer` | Laufzeitgruppen, Mengenermittlung, Ablehnungsgründe, Vergleichbarkeit, Vorzug |
| `DerivativeCodes` | Befundcodes des Pakets (`DERIV_…`) |

Fixtures: `adapter.demo.trading.derivative.DerivativeFixtures` (Laufzeitleiter mit sechs
Discount-Calls, klassischer Call, tief im Geld liegender Discount-Call, Turbo, Stammdatenseite,
Finderzeile, Profil, Pfad unter die Barriere).

## Modelle

| Produktart | Modell | Braucht |
|---|---|---|
| Call, Put | Black-Scholes | Basispreis, Bezugsverhältnis, Bewertungstag, Volatilität |
| Discount-Call, Discount-Put | Differenz zweier Black-Scholes-Optionen (Basispreis und Cap) | zusätzlich Cap |
| Turbo Long, Turbo Short | innerer Wert, endet an der Barriere | Basispreis, Barriere, Bezugsverhältnis |
| Basiswert | Kurs mal Bezugsverhältnis (ohne Angabe 1) | nichts |
| Zertifikat, unbekannt | kein Modell | |

Kein Modell und damit keine Zahl gibt es bei Quanto, angepassten Bedingungen
(Kapitalmaßnahme, geänderte Barriere), unbekannter Produktart und fehlenden Pflichtangaben.
`modelGaps` nennt den Grund.

**Auszahlung.** Discount-Call: (min(Basiswert, Cap) − Basispreis) × Bezugsverhältnis. Ein Betrag
in der Basiswertwährung wird durch den Wechselkurs geteilt (Einheiten Basiswertwährung je Einheit
Auszahlungswährung). Der vertragliche Mindestbetrag steht schon in der Auszahlungswährung und
wird nicht umgerechnet; er ist die Untergrenze. Fehlt ein nötiger Wechselkurs, gibt es keinen
Betrag.

**Bewertung.** Liegen Geld und Brief vor, sucht `Valuer` die niedrigste Volatilität zwischen 1 %
und 300 %, die den Mittelkurs nachbildet. Ein gedeckeltes Produkt ist in der Volatilität nicht
monoton, deshalb wird abgetastet statt eine einzige Lösung anzunehmen. Liegt sie zwischen 3 % und
150 %, gilt das Modell als kalibriert und rechnet damit weiter. Sonst: gelieferte Volatilität mit
Kennzeichnung „unplausibel“, oder ohne Volatilität nur die Kennzahlen, die keine brauchen
(innerer Wert, höchste Auszahlung, Break-even). Ohne Zins wird mit 0 % gerechnet und das gemeldet.
Delta entsteht aus einer Kursänderung von 0,1 %; Omega gilt nur an diesem Punkt und wird nirgends
hochgerechnet: Szenarien bewerten jeden Tag neu.

**Szenarien.** `standardScenarios` liefert zum Profil:

| Kennung | Pfad |
|---|---|
| `base-<n>d` | linear zum Kursziel in n Tagen |
| `dip-3pct-14d-delay` | bis Tag 14 um 3 % tiefer, Ziel 14 Tage später |
| `dip-vol-minus5` | derselbe Pfad, Volatilität 5 Punkte niedriger |
| `dip-fx-plus5` | derselbe Pfad, Wechselkurs 5 % höher (nur wenn ein Wechselkurs vorliegt) |
| `dip-vol-fx` | beide Schocks zusammen |

`run` rechnet einen Wert je Kalendertag. Kauf zum beobachteten Brief zuzüglich Kaufgebühr;
Verkaufswert ist Modellwert minus halbe beobachtete Spanne, abzüglich Verkaufsgebühr. Berichtet
werden Wert am Tief, größter Zwischenverlust, Tag der Erholung (Verkaufswert nach Kosten wieder
über dem Einstand), Verlust ohne Erholung (Basiswert bleibt bis zum letzten Tag am Tief) und
Ergebnis am Ziel. Erreicht der Pfad den Bewertungstag, gilt ab da die Auszahlung ohne
Verkaufsgebühr. Berührt er die Barriere eines Turbos, endet das Produkt; eine spätere Erholung
zählt nicht. Gebühren kommen aus `CostPlanning.fee`; sind sie unbekannt, sind die Ergebnisse
Bruttowerte und tragen `DERIV_GROSS_ONLY`. Jedes Ergebnis ist eine bedingte Rechnung, keine
Prognose und keine Wahrscheinlichkeit.

**Laufzeitenvergleich.** `compare` ordnet jeden Kandidaten der nächsten Gruppe aus 30, 90, 180,
365, 540 und 730 Tagen zu und nennt die Abweichung zum Zielzeitraum. Je Produkt:

- kleinste Zielmenge: kleinste handelbare Stückzahl, deren Nettoergebnis am Ziel den Mindestgewinn
  erreicht; jede Größe wird mit ihren eigenen Gebühren neu gerechnet, weil diese an Volumengrenzen
  springen;
- größte Menge: was Budget samt Kaufgebühr, gestelltes Geld- und Briefvolumen und die Verlustgrenze
  im ungünstigsten Szenario zulassen;
- gerechnet wird mit der kleinsten Zielmenge, damit alle Produkte für dasselbe Ziel verglichen
  werden; reicht das Budget dafür nicht, mit der größten Menge, und der fehlende Betrag steht in
  Euro in der Ablehnung. Es wird nichts aufgestockt.

Vergleichsmaßstab ist die kürzeste Laufzeit, die Ziel und Zeitpuffer abdeckt. Ein Kandidat gilt
als vergleichbar, wenn er sich nur in der Laufzeit unterscheidet: gleiche Produktart, gleicher
Basiswert, gleiche Währung, Basispreis und Cap-Breite relativ zum Basiswert höchstens 2,5
Prozentpunkte entfernt. Sonst steht im Hinweis, worin er abweicht und dass kein isolierter
Laufzeiteffekt ablesbar ist. Bevorzugt wird unter den zugelassenen Kandidaten der mit dem
kleinsten Verlust im ungünstigsten Szenario. „Kein Treffer“ ist ein gültiges Ergebnis
(`DERIV_NO_MATCH`).

Ablehnungen: `DERIV_TYPE_NOT_ALLOWED`, `DERIV_TERM_TOO_SHORT`, `DERIV_BUDGET_TOO_SMALL`,
`DERIV_STRESS_LIMIT`, `DERIV_TARGET_NOT_REACHED`, `DERIV_TARGET_NEEDS_MORE`, dazu `DATA_MISSING`,
`DATA_STALE`, `FX_MISSING`, `NO_VERIFIED_MODEL` und die Modell-Lücken.

## Zinsen und Dividenden

Liefert der Aufrufer keinen Zins in `MarketInputs`, fragt die Bewertung die Quellen aus
`CarrySupply` (core, `application.trading.derivative`). `TradingDeskAssembly` baut sie je
Handelstisch; ohne angebundene Quelle rechnet das Modell wie bisher mit 0 % und ohne Dividenden und
sagt das im Befund (`DERIV_RATE_ASSUMED_ZERO`, `DERIV_DIVIDENDS_UNKNOWN`).

**Zinsen** (`InterestRateSource`, Implementierung `adapter.local.derivative.ReferenceRates`):

| Währung | Veröffentlichung | Laufzeiten |
|---|---|---|
| EUR | Europäische Zentralbank, Datenportal: Euro-Zinsstrukturkurve (AAA-Staatsanleihen, Kassazinsen) und €STR | 1 Tag, 3 und 6 Monate, 1, 2, 3 Jahre |
| USD | US-Schatzamt: Daily Treasury Par Yield Curve | 1 Monat bis 30 Jahre |

Beide Quellen sind öffentlich, kostenlos und ohne Anmeldung abrufbar. Gewählt wird die Währung
des Basiswerts und die Restlaufzeit bis zum Bewertungstag, zwischen den Laufzeiten linear
interpoliert; US-Renditen werden auf stetige Verzinsung umgerechnet. Die Kurven liegen in
`~/.ai-trader/trading/reference-rates.json` (drei Jahre Historie). Eine Bewertung wartet nie auf
das Netz: Sie antwortet aus der Datei und stößt im Hintergrund höchstens alle zwölf Stunden eine
Aktualisierung an, nach einem Fehlschlag frühestens nach 30 Minuten. Ob der letzte Abruf gelang, steht im
Fenster [„Datenquellen“](../../architecture/datenquellen.md) bei EZB und US-Finanzministerium. Ohne Netz bleiben die
gespeicherten Kurven in Gebrauch; nach mehr als zehn Tagen heißt der Zins „veraltet“
(`DERIV_RATE_STALE`). Ein Wiederholungslauf bekommt die Kurve, die an seinem Tag schon
veröffentlicht war. Andere Währungen haben keine Quelle. Im Demo-Modus gilt eine feste Kurve
(EUR 2 %, USD 4 %) ohne Netzzugriff.

**Dividenden** (`DividendSource`, Implementierung `KnownDividends`) aus dem, was die Anwendung
schon gespeichert hat, ohne eigenen Netzzugriff:

1. Ex-Tage mit Betrag aus dem Ereigniskalender innerhalb der Restlaufzeit, gesucht über die ISIN und über das Börsenkürzel, das der Screener dem Wert zugeordnet hat (Quellen wie Finviz nennen nur das Kürzel);
2. sonst die letzte datierte Dividende aus den gespeicherten comdirect-Unternehmensdaten, um ganze
   Jahre fortgeschrieben, als Schätzung gekennzeichnet (`DERIV_DIVIDENDS_ESTIMATED`);
3. sonst die zuletzt genannte Dividendenrendite als laufende Rendite, ebenfalls als Schätzung.

Zugeordnet wird über die ISIN des Basiswerts; ohne ISIN, in anderer Währung oder ohne Angaben
bleiben Dividenden unbekannt. Angaben, die erst nach dem Bewertungszeitpunkt erhoben wurden, zählen
nicht, damit ein Wiederholungslauf nicht in die Zukunft schaut. Im Modell wird der Basiswertkurs um
den Barwert der Dividenden bis zum Bewertungstag gekürzt (bzw. mit der Rendite abgezinst); im
Szenario fällt eine Dividende weg, sobald ihr Ex-Tag auf dem Pfad vorbei ist. Knock-Out-Produkte
und die Auszahlung am Bewertungstag bleiben unberührt. Unternehmensdaten entstehen, wenn das
Fenster „Unternehmen“ den Basiswert einmal gelesen hat.

## Stammdaten lesen

`terms(ProductSheet)` und `terms(FinderKind, DerivativeHit)` lesen nur, was in den Zellen steht.
Was abgeleitet statt gelesen wurde, steht in `DerivativeTerms.unverified`: Produktart aus dem
Namen, Bewertungstag gleich Fälligkeit, Basiswertwährung aus der Einheit des Basispreises,
Auszahlungswährung EUR als Annahme, Bezugsverhältnis über 1, Barriere eines Knock-Out-Produkts,
wenn die Zeile nur einen Basispreis nennt. Der Basiswert wird hier nie aufgelöst; das liefert die
Datenversorgung (`TradingData.underlying`). Nennt eine Zeile keine Produktart, gibt es keine
Bedingungen.

## Geänderte Module

- `ai-trader-analysis`: neues Paket `analysis.derivative` (Rumpf von `DerivativeModule.create`
  ersetzt, Signatur unverändert), Tests in `DerivativeAnalysisTest`.
- `ai-trader-adapter-demo`: `adapter.demo.trading.derivative.DerivativeFixtures`.
- `ai-trader-core`: neue Dateien `CarrySupply`, `InterestRateSource`, `DividendSource`, `RateTable`,
  `KnownDividends` (`application.trading.derivative`) und `DividendOutlook` (`domain.trading.derivative`).
- `ai-trader-adapter-local`: `adapter.local.derivative` (`ReferenceRates`, `PublishedRates`, `CarryStorage`).
- `ai-trader-desktop`: `TradingDeskAssembly` reicht die Quellen durch (ein zusätzlicher Parameter in
  `AiTraderApplication`).
- Keine Änderung an bestehenden Verträgen oder Gradle-Dateien; `DerivativeModule.create` hat eine
  zweite Form mit `CarrySupply`.

## Ausgeführte Befehle und Ergebnisse

```
./gradlew :ai-trader-analysis:test --tests '*derivative*'
AITRADER_FX_TEST=1 xvfb-run -a --server-args="-screen 0 1920x1080x24" ./gradlew build
```

`DerivativeAnalysisTest` 42, `DerivativeCarryTest` 10, `CarrySourcesTest` 8 und
`ReferenceRatesTest` 5 Tests grün. Darin die Abnahmefälle B05 (synthetischer
USD-Discount-Call: Mindestbetrag, gedeckelte Differenz, Umrechnung) und B06 (Pfad unter die
Barriere: Turbo endet, Discount-Call bleibt bestehen). Ergebnis des vollen Builds: siehe
Pull Request.

## Demo-Klickpfad

Das Paket hat keine eigene Oberfläche. Die Fenster „Optionsscheine“, „Zertifikate“ und „Produktvergleich“
([derivate-finden.md](../../oberflaeche/derivate-finden.md)) rufen es über `FittingProducts` auf. `compare` und die
Szenarien mit Pfad nutzt derzeit kein Fenster; im Test: `DerivativeFixtures.ladder()` mit `DerivativeFixtures.profile()`
an `compare` geben.

## Datenpfade

| Datenpfad | Stand |
|---|---|
| Auszahlung, Bewertung, Szenarien, Vergleich mit synthetischen Bedingungen und Kursen | nur Fixture |
| Finderzeile des Informers zu Bedingungen | nur Fixture (Spaltennamen wie in den vorhandenen Finder-Fixtures) |
| Stammdatenseite des Informers zu Bedingungen | unverifiziert (Feldnamen der echten Seite nicht geprüft, mehrere Schreibweisen hinterlegt) |
| Volatilität des Basiswerts | fehlt als Quelle; sie wird aus Geld und Brief abgeleitet |
| Zinsen EUR (EZB) und USD (US-Schatzamt) | unverifiziert: Abruf und Spaltenlayout nur gegen nachgebildete Antworten geprüft, beide Adressen sind aus der Entwicklungsumgebung nicht erreichbar |
| Dividenden aus Ereigniskalender und Unternehmensdaten | nur Fixture |
| Wechselkurs | über `TradingData.fxRate`: laufender Kurs der Verbindung, sonst Referenzkurs der EZB |
| Gebühren im Szenario | über `CostPlanning.fee`; im Test mit dem Demo-Tarif |

## Einschränkungen

- Black-Scholes ohne Volatilitätsfläche; amerikanische Ausübung wird wie europäische behandelt.
- Dividenden: Das Datum der comdirect-Dividendenhistorie kann Ex-Tag oder Zahltag sein; es wird als
  geschätzter Ex-Tag benutzt. Indizes haben keine Dividendenangabe (bei einem Performance-Index
  wie dem DAX ist das richtig, bei Kursindizes fehlt sie). Sonderdividenden werden wie reguläre
  fortgeschrieben.
- Zinsen nur für EUR und USD. Die EZB-Kurve reicht hier bis drei Jahre; längere Laufzeiten
  bekommen den Dreijahreszins.
- Knock-Out-Produkte: innerer Wert ohne Aufgeld, Finanzierungskosten und Kurslücken; Basispreis
  und Barriere werden nicht fortgeschrieben. Die Barriere wird je Kalendertag des Pfads geprüft.
- Discount-Zertifikate, Bonus, Express und andere Zertifikate haben kein Modell und erscheinen im
  Vergleich nur mit Ablehnungsgrund.
- Die Spanne wird über den Pfad konstant gehalten.
- Die Gebührenanfrage nennt als Produktgruppe `WARRANT` für Optionsscheine, `CERTIFICATE` für
  Knock-Out-Produkte und `SHARE` für den Basiswert, als Handelsplatz die Börse des Listings und
  als Broker den des Tarifs, wenn dieser nur einen kennt.
- Das gestellte Volumen begrenzt die Menge nur, wenn der Kurs es mitliefert.
- Keine Trefferwahrscheinlichkeit: dafür fehlt eine unabhängige historische Kalibrierung.
