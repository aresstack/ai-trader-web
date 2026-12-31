# P6 · Oberfläche des Handelssystems

Stand: 2026-12-22. Keine Vertragsdatei geändert. Alle Fenster sprechen nur mit der Fassade
`TradingDesk`; fehlt ein Dienst, steht dessen Hinweis im Fenster und keine Zahl.

## Was es gibt

| Baustein | Ort (`ai-trader-desktop`, `demo/ui/fx/…`) | Aufgabe |
|---|---|---|
| `TradePlanView` | `trading` | These mit Pflichtbegründungen, Versionen nur mit Änderungsgrund, Produkt, Stand der These |
| `ExitPlanView`, `ExitPlanModel`, `ExitPlanStore` | `trading` | Ausstiegs- und Kostenvorschau: ausgeführte und geplante Verkäufe, Gebühr je Order, Rest, Gewinnschwelle des Rests, Zielkonflikt, Stresskurs; Eingaben überleben den Neustart |
| `PlanObservationsView`, `PlanObservationStore`, `PlanObservationSources` | `trading` | herangezogene Beobachtungen des Plans (Nachricht, Insidermeldung, Branchenabstand, Termin, Notiz) mit Quelle, Datenstand und damals bekanntem Termin; spätere Abweichungen werden daneben angehängt |
| `PositionsView` | `trading` | alle Positionen aus Depot und Übungskonto, auch ohne Plan, mit einem Satz und dem Knopf, der hilft ([positionsueberwachung.md](../positionsueberwachung.md)) |
| `StrategiesView` | `trading` | Katalog, Testparameter, Prüfung am Instrument im Fokus, Abdeckung |
| `EvaluationView` | `trading` | was eine Strategie in Euro gebracht hätte, mit eigenem Stopp, Ziel und eigener Haltedauer ([auswertung.md](../auswertung.md)) |
| `RecordsView` | `trading` | Import mit Vorschau, Handelsideen, Läufe, Vergleichsdepot; echt und simuliert getrennt; öffnet sich aus dem Menü der Auswertung |
| `TariffView` | `trading` | einzelne Regeln der Preisliste in einer Tabelle ändern; Einstieg über Einstellungen → Gebühren |
| `TradingActions`, `TradingWorkbench` | `trading` | Übergaben zwischen den Fenstern: Plan in Arbeit, Wunsch nach einer These |
| `OrderTicketNote` | `trading` | Tarifgebühr, freie Stücke und Rest für die Ordermaske in Worten |
| `TradingPanels`, `trading.css` | `trading`, Ressourcen | Anschlussstelle der vier Fenster und ihr Aussehen; der Produktvergleich gehört jetzt zur Suche ([derivate-finden.md](../../oberflaeche/derivate-finden.md)) |

Geänderte bestehende Dateien: `workspace/FxWorkspace` (`focusSelection()`),
`OrderPreparationView` und `panel/OrderPanel` (Kennzeichen Demo/Simulation/Live, Hinweis des
Handelssystems, Link zum Tarif), die Trefferliste der Finder (zwei Menüpunkte, heute `research/finder/CriteriaHits`),
`PortfolioView` und `panel/PortfolioPanel` („Handelsplan öffnen“), `panel/ChartPanel` („These
erstellen“), `LiveNewsView` und `panel/NewsPanel` („These aus der gewählten Meldung erstellen“).

## Regeln der Oberfläche

- Ein neues Fenster richtet sich nach der Kette in seinem Titel, wie jedes Fenster zu einem Wert
  ([Verknüpfung der Fenster](../../architecture/workspace-and-commands.md#verknüpfung-der-fenster)). Daten laden von
  selbst; Eingaben rechnen nach kurzer Pause neu, es gibt keinen „Laden“- oder „Rechnen“-Knopf.
- Während eine neue Antwort aussteht, ist das alte Ergebnis ausgeblendet.
- Unbekannt bleibt unbekannt: eine Gebühr, die die Preisliste nicht nennt, fehlende Kostenauskunft, veralteter Bestand
  stehen in Worten da, nie als 0.
- Mehr verkaufen als vorhanden wird vor jeder Rechnung abgelehnt („Es fehlen N Stück“).
- „In die Ordermaske“ füllt nur die Maske. Aus keinem dieser Fenster wird eine Order gesendet,
  geändert oder gestrichen; `TradingGate` und `TbmxReadOnlyGuard` sind unverändert.
- Beobachtungen eines Plans werden nur angehängt. Beim Anlegen des Plans wird ohne weiteren Klick
  festgehalten, was zu Terminen, Insidermeldungen und Branchenabstand bekannt ist, dazu die
  auslösende Meldung. Weicht dieselbe Sache später ab (Termin verschoben, Abstand um einen
  Prozentpunkt oder mehr anders, neue Insidermeldungen), steht das hervorgehoben mit dem Zeitpunkt
  des Bemerkens darunter. Der ursprüngliche Eintrag wird nie überschrieben.
- Beträge liest das Programm überall gleich: „1.000“ ist tausend, „9,90“ neun Euro neunzig.

## Demo-Klickpfad

Start mit `--demo` (ganze Anwendung, siehe [../../demo-modus.md](../../demo-modus.md)) oder mit
`-Daitrader.trading=demo` (nur das Handelssystem).

1. Menü → „Panel öffnen“ → „Handelsplan“. Oben links im Fenster die Planauswahl aufklappen und
   „Neuer Plan für Demo Industrie AG (Demo)“ wählen. (Mit `-Daitrader.trading=demo` kennt die Suche
   des Brokers die Demo-Instrumente nicht, deshalb stehen sie in dieser Auswahl; mit `--demo`
   findet sie auch die Suche.)
2. Ereignis, „Reaktion überzogen, weil“, „Bleibt bestehen“, „Widerlegt, wenn“, erwartete Bewegung
   und Frist ausfüllen, „Plan anlegen“. Ohne Begründung nennt die Statuszeile, was fehlt.
3. In derselben Planauswahl „Demo-Produkt in den Plan übernehmen (Demo Discount-Call 1)“ wählen.
   Mit echter Sitzung stattdessen im Optionsschein-Finder: Rechtsklick „Mit Handelsplan
   vergleichen“ oder „Als Produkt in den Handelsplan übernehmen“, oder ein Produkt in den Plan ziehen.
4. Unter „Ausstieg, Gebühren und Restbestand“ stehen Stück und Einstand aus dem Depot. Geplanten
   Verkauf 500 zu 2,12 eintragen, Stresskurs 1,92, eigene Grenze 1000: Gesamt nach Gebühren
   −3,90 €, Gewinnschwelle des Rests 1,93. Stresskurs 1,80: „es fehlen 28 Stück“.
   Hat das Produkt mehrere Handelsplätze, stehen sie darunter nach Nettoerlös gereiht.
5. Unter „Einstieg dimensionieren“ Kursziel 105, 15 Tage, Risikobudget 500 eintragen, „Als neue
   Planversion festhalten“, Budget 2000: größte Stückzahl zum Brief und „Stressverlust dieser
   Größe“ mit Betrag und Szenario, gemessen am Risikobudget.
6. „Gebühren ansehen“ öffnet die Einstellungen auf der Seite „Gebühren“. Sie zeigt auch im Demo-Modus, was comdirect nimmt.
7. Fenster schließen und neu öffnen: Plan, Produkt und Eingaben sind wieder da.

## Tests

| Befehl | Ergebnis |
|---|---|
| `AITRADER_FX_TEST=1 xvfb-run -a bash gradlew :ai-trader-desktop:test --tests 'demo.ui.fx.trading.*'` | 16 Tests grün |
| `… --tests 'demo.ui.fx.TradingDeskDemoRunTest'` | 3 Tests grün: alle Fenster auf dem zusammengebauten Demo-Tisch; Demo-Einträge der Planauswahl; durchgängiger Lauf von der These über Produkt, Vorschau, Positionsüberwachung und Strategiekatalog bis zum Neustart auf denselben Dateien |
| `AITRADER_FX_TEST=1 xvfb-run -a bash gradlew build` | grün |

`TradePlanFeeCaseTest` fährt den Gebührenfall einmal mit Test-Stellvertreter und einmal mit der
echten Kostenplanung (`CostModule`, Demo-Tarif). `TariffViewTest` ändert eine Regel der Preisliste in der
Tabelle und prüft, dass die Kostenplanung danach ohne Neustart damit rechnet.
`TradingHandOverTest` prüft Ordermasken-Hinweis und die Übergabe einer Meldung an eine neue These.
`PlanObservationsTest` prüft, dass ein festgehaltener Termin samt Quelle und Datenstand stehen
bleibt, wenn die Quelle ihn verschiebt, und dass die Verschiebung daneben erscheint.
Bilder der Fenster liegen nach dem Lauf in `ai-trader-desktop/build/ui-preview/`.

## Datenpfade

| Pfad | Stand |
|---|---|
| Handelsplan, Ausstiegsvorschau mit Demo-Tarif | nur Fixture (UI-Test mit echter Kostenplanung) |
| Preisliste ändern | mit der Preisliste von comdirect geprüft |
| Ordermaske: Tarifgebühr, freie Stücke | nur Fixture |
| Positionsüberwachung, Strategien | nur Fixture (Demo-Lauf mit den echten Modulen des Planpakets) |
| Handelsplatzvergleich nach Nettoerlös in der Vorschau | nur Fixture; erscheint ab zwei Handelsplätzen des Produkts |
| Import und Auswertung | nur Fixture; echte Exportdatei unverifiziert |
| Chartmarken für Bestätigung und Ausführung | nur Fixture; Raute = Signal bestätigt (Schluss der Bestätigungskerze), Punkt = ausgeführt (aus dem Konto) |
| Beobachtungen im Plan | nur Fixture; Termine aus dem Ereigniskalender, Insidermeldungen (90 Tage) und Branchenabstand aus den Recherchefenstern, mit echten Quellen unverifiziert |
| Einstiegsgröße und Stressverlust | nur Fixture; im Demo-Lauf mit berechnetem Betrag (Demo-Produkt mit Basispreis 78, Cap 110 ist bewertbar) |

## Einschränkungen und Entscheidungen

- Die Fenster teilen den Plan in Arbeit über `TradingWorkbench`, nicht über `DesktopContext`.
- Geplante Verkäufe der Vorschau liegen in einer eigenen lokalen Datei
  (`trading/desktop/exit-previews*.json`), weil der Planvertrag dafür kein Feld hat.
- Beobachtungen liegen ebenfalls in einer eigenen lokalen Datei
  (`trading/desktop/plan-observations*.json`). Nachrichten kommen über „These aus der gewählten
  Meldung erstellen“ oder als eigene Eingabe hinein; eine automatische Liste aller Meldungen zum
  Basiswert gibt es im Plan nicht. Der Branchenabstand setzt voraus, dass die Aktie im
  Branchenvergleich vorkommt und ein Symbol zugeordnet ist.
- Die Depotposition gilt bis zum Import der Historie als ein Los zum Durchschnittskurs.
- Die Produktgruppe für den Tarif wird aus Produktdaten bzw. Instrumenttyp abgeleitet.
- Die vier Fenster folgen der Gruppenauswahl nur, wenn sie ausdrücklich verknüpft sind.
- Kursziel, Zeitraum, Risikobudget und höchster Stressverlust werden unter „Einstieg
  dimensionieren“ eingetragen und als eigene Planversion festgehalten. Der Stressverlust rechnet
  immer mit der gespeicherten Version.
- Chartmarken der Signale kommen aus den Regeln des Plans für das gezeigte Instrument
  (`PlanSignalMarks`); ohne Regel im Plan gibt es keine.
- Die Positionsüberwachung fragt den Tarif mit Emittent und Produktgruppe aus den
  Produktbedingungen, sonst aus den Stammdaten (`ProductType.tariffGroup`), wie die Vorschau.
