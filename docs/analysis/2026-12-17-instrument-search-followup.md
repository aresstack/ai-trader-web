# Instrumentensuche – Folgearbeiten

Stand: 2026-12-17. Ergänzt `2026-12-16-implementation-status.md`.
Reihenfolge der Treffer, Trefferliste und Handelsplatz seit 2026-12-30: [Instrumentensuche](../domain/instrumentensuche.md).

## Umgesetzt

- `TbmxInstrumentSearchPort` löst Treffer parallel auf (höchstens acht gleichzeitige
  `instrument`-Abrufe, virtuelle Threads) und behält die Anbieterreihenfolge bei.
  Vorher wurden alle Treffer seriell abgefragt; bei allgemeinen Begriffen wie `DAX`
  summierten sich die Laufzeiten.
- Es werden höchstens 100 Treffer aufgelöst. Weitere Treffer werden nicht verworfen,
  sondern als `omittedHits` gemeldet und im Suchfenster angezeigt.
- Treffer ohne Instrumentdetails werden als `unresolvedIds` gemeldet. Das Suchfenster
  zeigt ihre Anzahl, der Tooltip der Statuszeile die Kennungen.
- Erfolgreich geladene Instrumentdetails und Listings werden pro Sitzung zwischengespeichert.
  Fehlende Details werden nicht zwischengespeichert, damit vorübergehende Fehler nicht haften.
- Listings werden parallel geladen; ein einzelner nicht beschreibbarer Handelsplatz verwirft
  nicht mehr alle übrigen.
- Neue Felder: Symbol aus `homeSymbol`, Typ aus `cfi` (siehe unten).
- Das Suchfenster folgt der ursprünglichen Oberfläche: Suchleiste in der Fenstertitelleiste,
  Aktionsspalten Chart/Order/Watchlist, Hervorhebungsleiste, Kontextmenü, Detail-Tooltip.
- Chart, Ordermaske und Watchlist verwenden dieselbe Komponente `InstrumentPicker`
  für Suche, Instrument- und Handelsplatzauswahl.

## Instrumenttyp

Der Typ wird ausschließlich aus dem ISO-10962-CFI-Code abgeleitet (`CfiCategory`).
Interpretiert werden nur veröffentlichte Kategorie- bzw. Gruppenbuchstaben; unbekannte oder
fehlerhafte Codes ergeben einen leeren Typ. `typeId` und `legacyTypeChar` werden nicht
gedeutet, da ihre Wertebereiche nicht belegt sind.

## ISIN

Die im Live-PoC (2026-12-15) beobachtete `instrument`-Antwort enthielt kein Feld `isin`.
Seit 2026-12-30 übernimmt der Adapter sie aus der Kennung, wenn deren Prüfziffer stimmt.

Nachtrag 2026-12-19 (Unternehmens- und Analystendaten): Unternehmen und Analysten brauchen
eine ISIN für den Informer. Die Stammdaten werden deshalb zentral beim Auswählen eines
Instruments vervollständigt (`application.InstrumentMasterData`, aufgerufen vom
`WorkspaceCommandBus`, gilt für alle Panels einer Gruppe):

- Fehlende WKN, Wertpapiertyp, Handelsplätze und Name kommen aus den Instrumentdetails des
  Brokers (`InstrumentSearchPort.resolve`, Broker-Instrument-ID). Bekannte Werte bleiben.
- Die ISIN wird aus der Instrumentkennung übernommen, **nur** wenn diese eine formal gültige
  ISIN mit passender Prüfziffer ist (`domain.Isin`). Beleg: Im alten ProTrader liefert
  `Instrument.getISIN()` die Instrumentkennung; beobachtete Kennungen wie `DE0005557508`
  sind ISINs. Andere Kennungen werden nicht umgedeutet; der Informer meldet ein unbekanntes
  Wertpapier selbst („Der Informer kennt dieses Wertpapier nicht.“).
- Ältere Watchlist-Einträge ohne ISIN/WKN erhalten die ermittelten Werte gespeichert
  (`Watchlists.completeMasterData`). Depotpositionen, Orders und wiederhergestellte
  Perspektiven wählen per Broker-ID und gehen zuerst über die Instrumentdetails, erst dann
  über die Suche.

## Fehlende Instrumentdetails

Ursache weiterhin unbestätigt. Mögliche Erklärungen (nicht verifiziert): abgelaufene oder
ausgeknockte Produkte, fehlende Berechtigungen, verzögert bereitgestellte Stammdaten.
Den Grund jedes fehlenden Treffers schreibt die App seit 2026-12-30 ins Protokoll; nach einer
Suche mit echter Anmeldung dort nachsehen. Keine Kennungen mit Kontobezug archivieren.

## Offen

- Live-Test mit `DAX` und weiteren allgemeinen Begriffen (erfordert Anmeldung mit photoTAN).
- Serverseitiger Typfilter (`simpleSearch` kennt laut statischer Analyse
  `instrumentTypeIds`; Werte unbekannt). Bis dahin filtert das Suchfenster lokal, siehe unten.
- Listing-Symbol (`instrumentSymbol`) in Auswahl und Chart übernehmen.

## Suchfilter (Ticket #20)

Stand: 2026-12-19.

- Das Suchfenster hat eine einblendbare Filterleiste (Trichter-Schalter neben der Suchleiste):
  Suchfeld (Alle Felder, Name, WKN, ISIN, Symbol), Wertpapiertyp und Handelsplatz. Ohne
  geöffnete Leiste bleiben direkte Eingabe, Vorauswahl des passenden Treffers und die Aktionen
  Chart, Order und Watchlist unverändert.
- Fachlogik: `application.search.InstrumentSearchFilter` (UI-unabhängig, synthetisch getestet).
  Der Port `InstrumentSearchPort` bleibt unverändert.
- **Filter wirken lokal** auf die bereits aufgelösten Treffer; die Brokersuche bleibt
  ungefiltert, weil der Wertebereich von `instrumentTypeIds` nicht belegt ist. Eine
  Filteränderung startet keine neue Anfrage. Treffer ohne Details oder jenseits der
  100er-Grenze kann der Filter nicht prüfen; die Statuszeile und ihr Tooltip nennen sie.
- Vorbild: alter ProTrader (`SearchFilter` mit `FilterInstrumentType` und `FilterExchange`).
  Dort wurde der Handelsplatzfilter ebenfalls clientseitig auf die Trefferliste angewendet,
  der Typfilter nur bei Serverunterstützung mitgesendet.
- Typ- und Handelsplatzauswahl bieten die Werte der aktuellen Treffer an. Eine gewählte
  Einschränkung bleibt bei einer neuen Suche erhalten, auch wenn kein Treffer sie trägt;
  der Leerzustand nennt dann die aktiven Filter und bietet „Filter zurücksetzen“.
- Jede Suche läuft in einem eigenen Worker, damit eine langsame, überholte Suche die neuere
  nicht aufhält. Überholte Anfragen werden nicht unterbrochen (ein unterbrochener
  TBMX-Snapshot kann beim `unsub` die gemeinsame Verbindung schließen), sondern laufen aus;
  ihre verspätete Antwort wird über eine Anfragenummer verworfen.
- Tests: `InstrumentSearchFilterTest` (Core) und `InstrumentSearchFilterInteractionTest`
  (JavaFX, `AITRADER_FX_TEST=1`).
