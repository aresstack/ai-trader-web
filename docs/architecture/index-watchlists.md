# Index-Watchlists und Marktüberblick

Stand: 2026-12-19 (Ticket #10).

## Ziel

Der Marktüberblick ist ohne manuelles Eintippen von Werten nutzbar: DAX, MDAX, SDAX und TecDAX stehen als vorkonfigurierte Index-Watchlists bereit und folgen den vom Comdirect Informer erhobenen Mitgliederlisten.

## Fachlogik (ai-trader-core)

- `IndexPreset` kennt nur die Identität der Indizes (Name und ISIN). Aufgelöst wird gegen den gespeicherten Indexkatalog, zuerst per ISIN, sonst per Name ("DAX Performance-Index", "MDAX®" werden erkannt). Zusammensetzungen sind nicht einkompiliert.
- `IndexWatchlists` legt Index-Watchlists an und gleicht sie ab. Eine Index-Watchlist trägt einen `IndexWatchlistLink` (Index-ISIN, Name, Stand der Mitgliederliste, Zeitpunkt des Abgleichs); manuelle Watchlists haben keinen und werden nie verändert.
- Abgleich nach ISIN: neue Mitglieder werden über den Port `IndexMemberResolver` (Brokersuche plus Handelsplatzregeln) aufgelöst und angehängt, ausgeschiedene Mitglieder entfernt. Entfernt wird nur auf Basis vollständiger Schnappschüsse; Einträge ohne ISIN (vom Benutzer ergänzt) bleiben. Name und Reihenfolge der Liste bleiben erhalten. Nicht auflösbare Mitglieder werden gemeldet, nicht erfunden.
- Erstbelegung: Hat der Benutzer noch keine Index-Watchlist und keinen Eintrag in irgendeiner Liste (neue Installation), werden die Index-Watchlists aller Vorgaben mit erfassten Mitgliedern vor der leeren Standardliste angelegt. Danach nie wieder automatisch.

## Desktop

- Watchlist-Menü (…): "Index-Watchlist hinzufügen" mit DAX, MDAX, SDAX, TecDAX (erfasst die Mitglieder frisch beim Informer und legt die Liste an bzw. gleicht sie ab) und "Index-Watchlist aktualisieren" für die gewählte Index-Watchlist.
- Statuszeile einer Index-Watchlist: Index und Stand der Mitgliederliste. Tooltip je Zeile: Indexmitgliedschaften des Werts.
- Panel "Indizes": der Stern legt die Index-Watchlist an oder gleicht sie ab (gleiche Fachlogik).
- `IndexWatchlistSupport.follow` gleicht Index-Watchlists nach jedem neuen Schnappschuss automatisch ab und holt nach dem Verbinden nach, was offline erhoben wurde.
- Persistenz: `watchlists.xml` um optionale Schlüssel `list.N.index.*` und `list.N.entry.M.isin` erweitert; ältere Dateien werden unverändert gelesen.

## Perspektiven

Gilt nur für neue Profile; gespeicherte Perspektiven bleiben unverändert.

- Marktüberblick: Watchlist (links oben), Indizes (links unten), Nachrichten (rechts unten); Chart und Kurse im Zentrum, beide in Gruppe A.
- Handelsplatzvergleich (neu): Suche, Order (Handelsplatzwahl) und Nachrichten; Kurse und Chart im Zentrum. Sobald ein eigenes Handelsplatzvergleich-Panel existiert (Ticket #8), ersetzt es hier die Kurse.
