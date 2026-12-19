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
| `ExchangesPanel` | `ai-trader-desktop`, `PanelKind.EXCHANGES` („Börsenplätze“) | Tabelle, Filterleiste, Gruppenverknüpfung, Doppelklick |

Die Kursabonnements laufen über `MarketOverview.subscribeMarketData` und damit über die
geteilten Ticker-Streams des TBMX-Adapters (`TbmxSharedSubscriptions`): Ein Listing, das
zugleich in Watchlist, Kursfenster oder Ordermaske offen ist, belegt nur einen Stream.

## Regeln

- **Keine erfundenen Daten.** Ein Handelsplatz ohne Lieferung bleibt leer („wartet“). Ein
  Snapshot wird ausschließlich dem abonnierten Listing zugeordnet; ein Snapshot mit fremder
  Listing-ID wird verworfen.
- **Aktualität.** Maßgeblich ist die jüngste Börsenzeit aus Letzter/Geld/Brief, ohne Zeiten
  der Empfangszeitpunkt. Älter als 15 Minuten → „veraltet“; Qualität `delayed`/`DLY` →
  „verzögert“; fehlgeschlagenes Abonnement → „Fehler“ (die übrigen Plätze laufen weiter, ein
  neuer Snapshot hebt den Fehler auf). Ein 5-s-Takt bewertet die Aktualität neu, ohne Daten
  zu verändern.
- **Währungen.** Preisbezogene Sortierungen (Geld, Brief, Letzter, Spread) gruppieren zuerst
  nach Währung; es gibt keine Rangliste über Währungen ohne Umrechnung. Der relative Spread ist
  ein Verhältnis und darf währungsübergreifend sortiert werden. Bester Geld-/Briefkurs wird
  nur innerhalb einer Währung und nur bei mindestens zwei aktuellen oder verzögerten Plätzen
  hervorgehoben.
- **Filter.** Handelsplatz (Name oder Börsenkürzel), Währung, optional „Nur aktuelle Kurse“
  (blendet veraltete, wartende und fehlerhafte Plätze aus; verzögerte bleiben).
- **Verknüpfung.** Ist das Panel mit einer Gruppe verknüpft, setzt eine Zeilenauswahl per
  `SelectListing` das Listing der Gruppe; Chart, Kurse und Order folgen. Ein unverknüpftes
  Panel ändert nichts. Wechselt die Gruppe nur das Listing, wird lediglich die Zeile markiert;
  die Standardregeln (`SelectionPolicy`) für die Erstauswahl bleiben unverändert.
- **Doppelklick/Enter** wählt das Listing in der Gruppe (unverknüpft: Gruppe A) und öffnet oder
  fokussiert per `OpenPanel(CHART, gruppe, focusExisting = true)` den Chart dieser Gruppe.
- **Lebenszyklus.** Instrumentwechsel, Verbindungswechsel und Schließen beenden alle
  Abonnements der Sitzung; ein fehlschlagendes Abmelden hält die übrigen nicht offen;
  späte Rückmeldungen nach dem Schließen werden ignoriert.

## Nachweis

`ExchangeComparisonTest` und `ExchangeBoardTest` (unterschiedliche Währungen, verzögerte und
veraltete Daten, Fehler je Platz, Abonnement-Lebenszyklus); `PerspectiveShellTest` öffnet das
Panel mit zwei Listings (EUR realtime, USD delayed), prüft den Doppelklick auf den Chart und
schreibt `build/ui-preview/app-metal-exchanges.png`.

## Offen

- Live-Abgleich mit realen Börsenplätzen (Anzahl Listings, Qualitätswerte des Anbieters außer
  `realtime`).
- Umrechnung in eine Referenzwährung, falls ein Devisenkurs-Port entsteht.
- Ordermaske aus Geld-/Briefspalte vorbelegen (im alten Client per Klick), sobald
  Ordertypen je Handelsplatz bekannt sind.
