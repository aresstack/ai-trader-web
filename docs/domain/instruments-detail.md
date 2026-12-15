# Instrumente und Handelsplätze – vertiefter Modellabgleich

Stand: 2026-12-15. Ergänzung zu [Instrumente](instruments.md).

## Legacy-Codebefunde

Instrument.java unter de/xtpro/xtpclient/application/domain (Blob 65fdf92708b39b698269be1c3192c00eee96073d): Instrument enthält interne als isin bezeichnete ID, CFI, fachlichen Typ, Name, Symbolmap, priceFactor, Heimatbörse, Liste verfügbarer Börsen, letztes Tagesvolumen, letzten Tagesreferenzpreis und PRIIP-Status. Der Typ wird aus CFI abgeleitet und bei UNKNOWN anhand eines Legacy-Typzeichens bestimmt. Instrumente werden über eine statische Registry gefunden bzw. aktualisiert; das ist ein Implementierungsdetail.

InstrumentExchange.java unter de/xtpro/xtpclient/application/core (Blob 0a6654904382b3109f692ee72d06ce86729cc2b5): Verbindung zwischen Instrument und Exchange, eigenes Instrument-Symbol, Symbolmap, Währung, Preisstufe und Verzögerung. Legacy kombiniert Instrument- und Exchange-ID durch Punkt. Preisstufen können instrumentspezifisch sein; andernfalls werden börsenseitige gestaffelte Preisstufen genutzt. Falls Informationen fehlen, verwendet alter Code teilweise 0,01 als Fallback. Das darf nicht ungeprüft als allgemeine Handelsregel übernommen werden. Handelsplatzkalender ist getrennt, UTC als Fallback. L2-Fähigkeit wird abgefragt.

## Web-Codebefunde

main.db9aada47c70ba74.js: Instrumentdaten werden getrennt von InstrumentExchange und TradeExchange geladen. Auf Instrumentseite sind wkn, name, exchangeIds und priceFactor anhand UI-/Servicezugriffen nachweisbar. InstrumentExchange stellt u.a. currency.id bereit. Für Handelsplatzauswahl existiert ein fachlicher Zweck: trading oder marketData. Die beobachtete Servicefunktion nutzt für trading die handelbaren Börsen; für andere Zwecke kombiniert sie diese mit Instrument.exchangeIds, entfernt einen speziellen Platzhalter und prüft je nach Zweck Handelsfähigkeiten. Anzeige und Handel sind folglich verschiedene Capabilities.

2345.741a7f36b5bfe3ac.js: Ansicht aller Handelsplätze verwendet den Zweck marketData. 4472.b1fc9e86ba500ea2.js und 9554.473c7c04fb5f3e56.js kombinieren Instrument-/Exchange-ID beim Ticker-Abruf. Die exakte Web-ID-Kodierung wurde nicht festgestellt.

## Modellierung

InstrumentId als providerbezogene opaque Identität, separate optionale ISIN, WKN und Symbole. Listing als fachliche Zuordnung von Instrument zu Venue, mit Währung, Preis-/Mengenregeln und optionaler Verzögerungsinformation. MarketDataCapability und TradingCapability nicht gleichsetzen. Preisfaktor und Preisstufen sind eigenständige Konzepte. Listing-Identität von Formatierung und Anzeige-Symbolen trennen. Preisstufenregel als austauschbare Fachstrategie denkbar, allerdings noch keine produktive Ordervalidierung.

Offen: vollständige Web-Instrument- und Listing-Schemata, CFI-/Typ-Mapping, Preisfaktor-Semantik, verzögerte Daten, Heimatbörse, tatsächliche Trading-/MarketData-Berechtigungen und Suchresultate. Synthetische Testfälle: mehrere Listings, unterschiedliche Währungen, Symbolkollision, Preisstufenwechsel, Handelsplatz nur für Marktdaten, unbekannte Preisschrittregel.
