# P1 · Kosten, Teilverkäufe, Bestand und Limits

Stand: 2026-12-30. Vertragsversion 1.0.0, keine Vertragsdatei geändert. Was comdirect wirklich nimmt, mit Beispielen und
Quellen, steht in [Gebühren](../../domain/gebuehren.md).

## Was es gibt

| Baustein | Ort | Aufgabe |
|---|---|---|
| `TariffCostPlanning` | core `application/trading/cost` | Implementierung von `CostPlanning`; `CostModule.create` liefert sie |
| `TariffFees` | core, ebenda | Regelauswahl und Gebühr einer Order, Schwelle einer Orderart |
| `ExitPlanner` | core, ebenda | Ausstiegsvorschau, Zweiteilung, Gewinnschwelle, Limitprüfung am Preisraster |
| `EntrySizer` | core, ebenda | größte finanzierbare Stückzahl, Ausstiege für genau diese Menge |
| `AccountChecks` | core, ebenda | freie und reservierte Stücke, Einsatz je Basiswert |
| `CostCodes` | core, ebenda | eigene Befundcodes (`COST_…`) |
| `VenueComparison`, `VenueProceeds` | core `application/trading/cost`, `domain/trading/cost` | Handelsplätze nach verfügbarem Nettoerlös vergleichen |
| `ModeAwareTariffSource` | core, ebenda | trennt die erfundene Liste des Demo-Modus von der echten |
| `JsonFeeTariffSource`, `FeeTariffJson` | adapter-local `adapter/local/cost` | Preisliste der Bank, Rabatt und eigene Regeln lesen, prüfen, schreiben; `CostStorage.tariffs` liefert sie |
| `fees/comdirect-tariff.json`, `fees/demo-tariff.json` | adapter-local, Ressourcen | die Preisliste von comdirect, der synthetische Demo-Tarif |
| `DemoCostCase` | adapter-demo `adapter/demo/trading/cost` | der durchgängige Gebührenfall als fertige Anfragen und Kontostände |

## Regeln, die der Code festlegt

**Tarifauswahl.** Eine Gebühr gibt es nur, wenn genau eine Antwort möglich ist. Unbekannt
(`FeeStatus.UNKNOWN`, nie „kostenlos“) ist sie bei leerem oder ungeprüftem Tarif, wenn am Tag der
Order keine Regel gilt, wenn gleichrangige Regeln sich widersprechen, wenn der Wechselkurs fehlt und wenn
eine Angabe fehlt, von der die Antwort abhängt (z. B. Emittent unbekannt, eine Regel gilt aber nur
für einen Emittenten). Gültigkeitstage zählen in der Zeitzone des Tarifs, beide Grenztage
inklusive. Unter mehreren passenden Regeln gewinnt die mit mehr Kriterien, dann die mit
Volumenschwelle, dann die höhere Schwelle. Kriterien dürfen Alternativen nennen
(`"STU|EUWAX|Stuttgart"`); verglichen wird ohne Groß-/Kleinschreibung und Satzzeichen, ein
längerer Name der Order darf den Regelwert enthalten. Broker und Depotmodell gelten als erfüllt,
wenn die Order keine nennt, weil der Tarif der eigene ist.

**Andere Währung.** Steht der Kurs in Dollar oder Pence und der Tarif in Euro, werden alle Beträge der
Regel (fester Teil, Mindest- und Höchstgebühr, Schwelle, Fremdkosten) zum Kurs des Ordertags in die
Währung der Order umgerechnet; die Schwelle wird dabei auf den nächsten Cent aufgerundet. Eine Regel in
der Währung der Order geht vor, dann wird nichts umgerechnet. Die Gebühr steht in der Währung der
Order, der Hinweis `CURRENCY_CONVERTED` nennt Kurs und Quelle und dass ein Aufschlag der Bank fehlt.
Ohne Kurs ist die Gebühr unbekannt, der Befund `FX_MISSING` sagt warum. Eine Rechnung benutzt
durchgehend denselben Kurs, auch wenn der Markt sich inzwischen bewegt. Kurse kommen aus
`CurrencyRates` (siehe `docs/domain/waehrungen.md`).

**Teilausführungen.** `FeeRequest.execution` größer 1 folgt der Regel: einmal je Order ergibt
0, je Ausführung die normale Gebühr, je Tag die normale Gebühr mit Hinweis, „nicht genannt“
ergibt unbekannt. Für die erste Ausführung übergibt der Aufrufer das Volumen, auf das sich die
Schwelle beziehen soll.

**Ausstiegsvorschau (`planExit`).** Legs sind die ausgeführten und geplanten Verkäufe in
Reihenfolge. Ist ein Stresskurs gesetzt und bleiben Stücke übrig, folgt ein Leg im Zustand
`STRESS`, das genau diese Stücke bewertet; `remainingQuantity` nennt weiterhin die Stücke ohne
geplanten Verkauf. Die Summen schließen das Stress-Leg ein und nennen damit das Ergebnis des
ganzen Ausstiegs in diesem Szenario. Realisiert ist nur, was ausgeführt ist. `remainderAtBid`
und `remainderAtStress` sind Marktwerte (Stück mal Kurs), der Geldkurs zählt nur, wenn er frisch
ist. Kosten je Leg nach FIFO. `netTarget` bezieht sich auf den ersten geplanten Verkauf, ohne
geplanten Verkauf auf den ganzen Ausstieg. Alle Beträge stehen in der Währung der Kurse, auch der
Einstand der Lots; ein Ziel in einer anderen Währung wird umgerechnet.

**Größte Stückzahl (`sizeEntry`).** Kaufvolumen und Kaufgebühr stehen in der Währung des Budgets, der
Briefkurs in der des Handelsplatzes. Ohne Wechselkurs ist die Stückzahl null mit dem Befund
`FX_MISSING`, nicht „Budget zu klein“. Die Ausstiege bleiben in der Währung ihrer Kurse, der Einstand
wird dorthin zurückgerechnet.

**Zweiteilung.** Geprüft wird, wenn ein geplanter Verkauf, ein Stresskurs und eine Schwelle
vorliegen (eigene Vorgabe, sonst die des Tarifs): Mindestmenge des ersten Verkaufs (für Volumen
und Ziel) plus Mindestmenge des Rests zum Stresskurs gegen die verfügbaren Stücke. Fehlen Stücke,
nennt `missingQuantity` die Zahl, der Befund `SPLIT_IMPOSSIBLE` den Konflikt in Euro in beiden
Richtungen, und `alternatives` enthält Gesamtverkauf und Behalten mit Kosten. Es wird nie
zugekauft und keine weitere Staffelung vorgeschlagen. Der Sicherheitspuffer ist ein eigener
Hinweis (`COST_SAFETY_BUFFER`) und verändert keine Mindestmenge.

**Risikoverkäufe.** Für `OrderIntent.riskReducing()` ist ein verfehltes Volumen nur eine
Information ohne Rat zu warten. `check` verweigert einen Verkauf ausschließlich bei Überverkauf
(mehr als die freien Stücke). Ohne verlässlichen Bestand gibt es eine Warnung mit Verweis auf den
Broker, keine Sperre.

**Gewinnschwelle (`breakEven`).** `openCost` ist der noch nicht gedeckte Einstand (Einstand
abzüglich bereits realisierter Ergebnisse). Kandidaten sind die Nullstellen je Regel und die
Schwellen, jeweils auf das Raster gehoben; jeder Kandidat wird mit dem Tarif neu bepreist, danach
wird abwärts geprüft, ob schon ein kleinerer Kurs deckt. Ohne Raster wird mit 0,001 gerechnet und
`gridVerified` ist falsch. Bei unbekannter Gebühr bleibt der Kurs leer; der Befund
`COST_BREAK_EVEN_GROSS` nennt den Wert vor Kosten.

**Preisraster (`checkLimit`).** Ein Limit neben dem Raster wird mit den beiden Nachbarpreisen
gemeldet und nie verändert. Ohne Raster: Hinweis „ungeprüft“.

**Bestand (`holdings`).** Frei ist Bestand minus Restmengen arbeitender Verkaufsorders, und nur
bei aktuellem Konto- und Orderstand. Eine Stornoanfrage gibt nichts frei, erst der Endstatus.
Unklare Order, Order ohne Wertpapier oder mehr reserviert als Bestand ergibt `CONFLICT` mit der
betroffenen Order im Hinweis. Fehlende Bestandsdaten sind `UNAVAILABLE`, kein Nullbestand.

**Limit je Basiswert (`check`, Kauf).** Einsatz = Einstand aller Bestände auf denselben
Basiswert + offene Käufe + Entwurf. Über der harten Grenze: abgelehnt. Ebenfalls abgelehnt, wenn
die Grenze nicht prüfbar ist: Basiswert des Entwurfs unbekannt oder mehrdeutig, Kontostand nicht
aktuell, Entwurf ohne Limit, Bestand ohne Einstandskurs, offene Kauforder ohne bekannten Wert.
Ohne harte Grenze sind das Warnungen. Bestände ohne eindeutigen Basiswert werden nicht
mitgezählt und genannt. Der Richtwert je Plan warnt nur. Der Einsatz steht in der Währung der Grenze,
ohne Grenze in Euro. Einstände zählen als Euro, weil der Broker das Depot in Euro führt; der Entwurf
wird aus der Währung seines Handelsplatzes umgerechnet, ohne Kurs gilt die Grenze als nicht prüfbar.
Eine offene Kauforder nennt keine Währung (`BrokerOrderState`), ihr Limit zählt als Euro.

**Handelsplatzvergleich (`VenueComparison.forSale`).** Je Platz: Menge mal Geldkurs, Gebühr
dieses Platzes, Nettoerlös und ob das gezeigte Geldvolumen die Menge trägt. Der Spread steckt
schon im Geldkurs und wird nicht noch einmal abgezogen. Reihenfolge: Plätze, die die ganze Menge
belegt abnehmen, nach Nettoerlös; dann Plätze ohne bekanntes Geldvolumen; dann Plätze, die nur
einen Teil decken; dann Plätze mit unbekannter Gebühr; zuletzt Plätze ohne frischen Geldkurs.
Einen Rang bekommen nur die ersten beiden Gruppen. `VenueComparison.best` nennt nur einen Platz,
der die ganze Menge mit bekannter Gebühr abnimmt. Die Funktion arbeitet auf jedem `CostPlanning`
und den Kursen aus `TradingData.quote`. Das Fenster „Börsenplätze“ vergleicht mit `VenueComparison.value`
auch Käufe und rechnet Kurs und Gebühr in die Währung des Depots um, siehe
[Kurse und Börsenplätze](../../oberflaeche/kurse-und-boersenplaetze.md).

## Tarifdatei

Die mitgelieferte Preisliste (`fees/comdirect-tariff.json`) und eigene Regeln (`~/.ai-trader/trading/fees/tariff.json`) haben
denselben Aufbau `{"schema": 1, "contract": "1.0.0", "data": {…}}`:

```json
{
  "version": "2026-01", "zone": "Europe/Berlin", "source": "Preisliste vom …", "verified": true,
  "rules": [{
    "id": "partner-ab-schwelle", "broker": "…", "depotModel": "", "venue": "STU|Stuttgart", "issuer": "…",
    "productGroup": "", "side": "SELL", "orderType": "LIMIT", "validFrom": "2026-01-01", "validTo": "2026-12-31",
    "currency": "EUR", "minVolume": "1000", "operator": "GTE", "basis": "ORDER_VOLUME",
    "feeSchedule": {"fixed": "0", "percent": null, "minimum": null, "maximum": null},
    "thirdPartyCosts": "0", "partialFills": "ONCE_PER_ORDER", "source": "…", "checkedAt": "2026-01-02T08:00:00Z"
  }]
}
```

Gibt es keine eigenen Regeln, gilt die Preisliste, mit Rabatt und festem Preis aus `conditions.json` (`OwnConditions`).
Bestätigte eigene Regeln ersetzen sie. Eigene Regeln, bei denen `verified` falsch ist, zählen nicht: Frühere Fassungen des
Programms legten dort eine Vorlage ab. Was weggelassen wird, gilt als unbekannt (`thirdPartyCosts`) bzw.
als „für alle“ (Kriterien). Ein Fehler in einer Regel verwirft die eigenen Regeln, dann gilt die Preisliste; der Grund steht
im Log, in `JsonFeeTariffSource.problem()` und auf der Seite „Gebühren“. Änderungen an der Datei gelten ab dem nächsten
Aufruf, ohne Neustart. `JsonFeeTariffSource.save` schreibt mit Sicherungskopie, `discardOwn` kehrt zur Preisliste zurück.
Im Demo-Modus (`--demo` oder `-Daitrader.trading=demo`) gilt nur der mitgelieferte synthetische Tarif.

`productGroup` ist Text, den Regel und Anfrage gleich benennen müssen; mehrere trennt „|“. Benutzt werden
`WARRANT`, `KNOCK_OUT`, `CERTIFICATE`, `SHARE` und `ETF`. Eine Regel, die für alle Anbieter
gilt, lässt `issuer` leer. Nennt eine Regel einen Emittenten und die Anfrage keinen, bleibt die
Gebühr unbekannt, sobald diese Regel das Ergebnis ändern würde.

## Tests

| Befehl | Ergebnis |
|---|---|
| `./gradlew :ai-trader-adapter-demo:test --tests '*CostAcceptanceTest'` | 17 Tests grün: A01 bis A15 und B07 am synthetischen Fall |
| `./gradlew :ai-trader-core:test --tests '*TariffCostPlanningTest'` | 29 Tests grün: Tarifauswahl, Raster, Gewinnschwelle, Einstieg, Bestand, Limits |
| `./gradlew :ai-trader-adapter-demo:test --tests '*VenueComparisonTest'` | 4 Tests grün: Gebühr je Platz, Geldvolumen, unbekannte Gebühr, fehlender Kurs |
| `./gradlew :ai-trader-adapter-local:test` | 12 Tests grün, davon 7 zur Tarifdatei |

Der synthetische Fall rechnet mit halber Stückzahl und doppeltem Kurs gegenüber dem
Referenzfall der Abnahme; alle Eurobeträge sind gleich.

## Benutzung aus Oberfläche und anderen Paketen

```java
CostPlanning costs = desk.costs();
SalePlan plan = costs.planExit(DemoCostCase.referenceExit());      // 500 Stück zu 2,12, Rest zum Stresskurs 1,92
BreakEven rest = costs.breakEven(request, restStücke, offenerEinstand);
Holdings frei = costs.holdings(accountState, instrumentId);
Exposure urteil = costs.check(plannedOrder, accountState, links, limits);
```

Demo-Klickpfad: Die Vorschau in der Ordermaske baut das Desktop-Paket; `DemoCostCase` liefert
dafür Position, Anfragen und Kontostände.

## Datenpfade

| Pfad | Stand |
|---|---|
| Gebühr aus Tarifregeln | Preisliste von comdirect vom 15.07.2026, 16 von Hand gerechnete Beispiele; noch nicht mit einer echten Kostenauskunft verglichen |
| Gebühr aus der Kosteninformation des Brokers (`CONFIRMED`) | fehlt; der Datenvertrag der Kostenauskunft ist nicht belegt (Datenpaket) |
| Preisraster | nur Fixture; aus `OrderCapabilities` über `PriceGrid.of`, sobald der Handelsplatz eines liefert |
| Bestand und eigene Orders | nur Fixture; im Betrieb aus `AccountState` des Datenpakets |
| Basiswertzuordnung | nur Fixture; im Betrieb aus `TradingData.underlying` |

## Einschränkungen

- Offene Kauforders zählen mit Restmenge mal Limit (`BrokerOrderState.limit`, sonst Stop). Eine
  Kauforder ohne Preis (Market) hat keinen bekannten Wert; bei gesetzter harter Grenze wird ein
  weiterer Kauf auf denselben Basiswert dann abgelehnt.
- Mindesthandelsmenge und Stückelung kennt `SalePlanRequest` nicht; die Zweiteilung rechnet mit
  ganzen Stücken. `sizeEntry` beachtet beide.
- Stressverlust je Plan (`RiskLimits.maxStressLossPerPlan`) braucht Szenarien aus dem
  Derivatepaket und wird hier nicht geprüft.
- Einstandskurse aus dem Konto enthalten Kaufkosten nur, wenn der Broker sie einrechnet.
