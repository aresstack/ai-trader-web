# Handelsplatzvergleich (Alle Börsenplätze)

Fachliche Entsprechung der `AllExchangesView` des alten ProTraders (Ansicht „Alle Börsenplätze“):
alle Listings eines Instruments gleichzeitig, je Handelsplatz eine Zeile. Im alten Client
abonnierte die Ansicht `TickerEntryLookup(instrumentId, "*")`; eine Auswahl in der Tabelle setzte
die Instrument-Börse der Farbgruppe, sodass verknüpfte Charts folgten.

## Umsetzung

| Baustein | Ort | Aufgabe |
|---|---|---|
| `ExchangeComparison` | `ai-trader-core`, `application.exchanges` | Listings über `ListingPort` auflösen, je Listing ein Kursabonnement öffnen, Zeilen zuordnen, Lebenszyklus |
| `VenueQuote` | dto. | Zeile: Listing, letzter Snapshot, Spread, relativer Spread, Kurszeit, Aktualität, Fehler |
| `ExchangeBoard` | dto. | unveränderlicher Stand, Filter, Sortierung, beste Kurse je Währung |
| `VenueOffers`, `VenueAnswer` | dto. | Rangliste der Plätze für eine Order und die Antwort in Worten |
| `ExchangesPanel` | `ai-trader-desktop`, `PanelKind.EXCHANGES` („Börsenplätze“) | Frage, Antwort, Tabelle, Übernahme in Chart und Order |

Die Kursabonnements laufen über `MarketOverview.subscribeMarketData` und damit über die
geteilten Ticker-Streams des TBMX-Adapters (`TbmxSharedSubscriptions`): Ein Listing, das
zugleich in Watchlist, Kursfenster oder Ordermaske offen ist, belegt nur einen Stream.

## Regeln

- **Keine erfundenen Daten.** Ein Handelsplatz ohne Lieferung bleibt leer („wartet“). Ein
  Snapshot wird ausschließlich dem abonnierten Listing zugeordnet; ein Snapshot mit fremder
  Listing-ID wird verworfen.
- **Aktualität.** Maßgeblich ist die jüngste Börsenzeit aus Letzter/Geld/Brief, ohne Zeiten
  der Empfangszeitpunkt. Älter als 15 Minuten → „veraltet“; Qualität `delayed`/`DLY` →
  „verzögert“, und dort „veraltet“ erst nach 30 Minuten, weil die Kurse von Haus aus eine Viertelstunde zu spät
  kommen; fehlgeschlagenes Abonnement → „nicht erreichbar“ (die übrigen Plätze laufen weiter, ein
  neuer Snapshot hebt den Fehler auf). Ein 5-s-Takt bewertet die Aktualität neu, ohne Daten
  zu verändern.
- **Rangliste.** Was die Order an jedem Platz insgesamt kostet oder bringt, mit Gebühr und umgerechnet, beschreibt
  [Kurse und Börsenplätze](../oberflaeche/kurse-und-boersenplaetze.md). Dort steht auch, was ein Klick, ein Doppelklick und
  der Knopf „Order“ tun.
- **Lebenszyklus.** Instrumentwechsel, Verbindungswechsel und Schließen beenden alle
  Abonnements der Sitzung; ein fehlschlagendes Abmelden hält die übrigen nicht offen;
  späte Rückmeldungen nach dem Schließen werden ignoriert.

## Nachweis

`VenueOffersTest`, `VenueAnswerTest` und `VenueTextTest` (Rangliste und Worte), `ExchangesPanelTest` (Fenster mit
erfundenem Markt), `VenuesInTheProgramTest` (Bedienung im laufenden Programm bis zur ausgefüllten Order),
`ExchangeComparisonTest` und `ExchangeBoardTest` (unterschiedliche Währungen, verzögerte und
veraltete Daten, Fehler je Platz, Abonnement-Lebenszyklus); `PerspectiveShellTest` öffnet das
Panel mit zwei Listings (EUR realtime, USD delayed), prüft den Doppelklick auf den Chart und
schreibt `build/ui-preview/app-metal-exchanges.png`.

## Offen

- Live-Abgleich mit realen Börsenplätzen (Anzahl Listings, Qualitätswerte des Anbieters außer
  `realtime`).
