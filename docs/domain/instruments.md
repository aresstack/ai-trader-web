# Instrumente und Handelsplätze

Stand: 2026-12-15. Teilanalyse; keine produktive Schnittstelle implementiert.

## Beobachtungen aus dem Web-Client

main.db9aada47c70ba74.js enthält fachliche Services für einfache Suche, erweiterte Suche, Instrumentdetails und InstrumentExchange-Details. Die Suche wird im UI reaktiv an den Suchtext gebunden; undefined wird als fehlende Auswahl/Abfrage behandelt. Das erweiterte Suchmodell unterscheidet Filter, Provider und Paginierung. Die konkreten Filtertypen, IDs, Feldtypen und Antwortschemata sind nicht vollständig bestimmt.

Die Chart-Komponente 8741.e128ffb893535158.js hält instrumentId und exchangeId getrennt und kombiniert beide über einen gemeinsamen Helper zu instrumentExchangeId. Die genaue Kodierung der kombinierten ID ist nicht als fachliches Format vorauszusetzen.

Legacy-Referenzen: de/xtpro/xtpclient/application/domain/Instrument.java und de/xtpro/xtpclient/application/core/InstrumentExchange.java; QuoteNetHandler unterscheidet Instrument- und InstrumentExchange-Lookups. Vollständige Feldanalyse dieser Domänenklassen steht aus.

## AiTrader-Entwurf

- Instrument: eindeutige providerbezogene Referenz plus optionale ISIN, WKN, Name und Typ.
- TradingVenue: Handelsplatzidentität, Anzeigeinformationen, verfügbare Fähigkeiten.
- Listing: Beziehung zwischen Instrument und Handelsplatz, eigene Anbieteridentität, Handelswährung.
- SearchCriteria und SearchPage: Suchtext, Typfilter, optionale providerabhängige Filter, Seitennavigation.
- Use Cases: SearchInstruments, GetInstrument, ListListings, SelectListing.

Keine Gleichsetzung ISIN = interne Instrument-ID = Listing-ID. Keine Rekonstruktion einer ID aus Anzeigeinformationen ohne bestätigten Vertrag. Gültige Einheiten und Währungen getrennt behandeln.

Offen: tatsächliche Struktur von Suchergebnissen, Währung und Instrumenttypen, Paging-Grenzen, Mapping von Handelsplatzcodes, Rechte und Fehlermeldungen. Testfälle: mehrere Handelsplätze je Instrument, fehlende WKN, leeres Ergebnis, Filterwechsel und unbekannte ID.
