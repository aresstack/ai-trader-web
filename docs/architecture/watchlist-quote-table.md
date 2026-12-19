# Watchlist als Kurstabelle

Stand: 2026-12-19. Ticket #9 „Watchlist und Kurstabellen erweitern“.

## Vorbild

Das Kursblatt des alten Pro-Traders (Legacy-Client) bot frei wählbare Spalten für Stammdaten (Name, WKN, ISIN, Börse, Währung), Kurse (Letzter, Geld, Brief mit Mengen und Zeiten, Hoch, Tief, Eröffnung, Vortag, Volumen, Veränderung) sowie Zellstile für steigende und fallende Kurse und ein kurzes Aufblitzen bei Kursänderungen. Diese Fachlichkeit wird übernommen, nicht der Code.

## Aufteilung

| Ebene | Inhalt |
|---|---|
| Domäne (`Watchlist`, `WatchlistEntry`) | Einträge mit optionaler Gruppe, ISIN und WKN; Gruppen in Reihenfolge ihres ersten Eintrags; Verschieben innerhalb einer Gruppe, Gruppen zuweisen, umbenennen, auflösen und verschieben |
| Anwendung (`QuoteColumn`) | UI-unabhängiger Spaltenkatalog: Bezeichnung, Beschreibung, Art (Text, Kurs, Menge, Veränderung, Prozent, Zeit), Standardbreite und Rohwert aus Eintrag und `MarketDataSnapshot`; fehlende Werte sind `null` und sortieren immer zuletzt |
| Workspace (`PanelSettings.WatchlistSettings`, `ConfigureWatchlist`) | Layout je Watchlist-Ansicht: gezeigte Liste, Spaltenreihenfolge, Sichtbarkeit, Breiten, Sortierung und eingeklappte Gruppen; wird mit der Perspektive gespeichert |
| JavaFX (`WatchlistExplorer`, `WatchlistPanel`, `QuoteFormat`) | Baumtabelle mit Gruppen, Mehrfachauswahl, Kontextmenüs, Tooltips, deutscher Zahlenformatierung und dezenter Hervorhebung |

Einträge und Gruppen gehören zur Watchlist und werden in `watchlists.xml` gespeichert. Das Tabellenlayout gehört zur Ansicht: Zwei Watchlist-Fenster können dieselbe Liste unterschiedlich zeigen.

## Verhalten

- Spalten über das Listensymbol der Werkzeugleiste oder das Fenstermenü ein- und ausblenden; Kopfzeilen ziehen ordnet um, Ränder ziehen ändert die Breite, Klick sortiert. „Standardlayout“ setzt Spalten und Sortierung zurück.
- Die Instrument-Spalte füllt die übrige Breite, damit Kurse in der schmalen Seitenleiste vollständig lesbar bleiben.
- Ohne Gruppen bleibt die Liste flach. Sobald eine Gruppe existiert, erscheinen Abschnitte; Einträge ohne Gruppe stehen unter „Ohne Gruppe“. Sortiert wird innerhalb der Gruppen, die Reihenfolge der Gruppen bleibt.
- Kursänderungen aktualisieren nur die betroffenen Zellen. Ist nach einer Kursspalte sortiert, wird gebündelt neu sortiert; Sortierung und Auswahl bleiben erhalten.
- Letzter, Geld und Brief hinterlegen eine Änderung kurz grün oder rot. Fehlende Werte erscheinen als „–“ in gedämpfter Farbe.
- Umgruppieren oder Umsortieren behält bestehende Abonnements; nur neue Einträge abonnieren, entfernte kündigen.

## Grenzen

ISIN und WKN werden beim Hinzufügen aus der Instrumentensuche übernommen. Ältere Einträge ohne diese Angaben zeigen „–“, bis sie neu hinzugefügt werden.
