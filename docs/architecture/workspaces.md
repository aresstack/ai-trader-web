# Arbeitsbereiche und verknüpfte Widgets

Stand: 2026-12-15. Statische Web-Clientanalyse und davon getrennte Architekturidee.

## Tatsächliche WebTrader-Konfiguration

Quelle: main.db9aada47c70ba74.js, worksheetIdToSettings, widgetIdToSettings, Widget-Registry und setInstrumentExchangeForGroup.

| Standard-Arbeitsbereich | Widgettypen im Bundle |
|---|---|
| Mein Depot | portfolio, orders, chart, news |
| Marktüberblick | watchlist, chart, news |
| Einzelwertfokus | watchlist, chart, allExchanges, timeAndSales, news |

Der vom Nutzer gezeigte Screenshot enthält sechs Widgets bei Mein Depot, drei bei Marktüberblick und fünf bei Einzelwertfokus. Die erste Anzahl unterscheidet sich von der statisch gefundenen Standardkonfiguration; die konkrete Ursache ist nicht ermittelt. Es handelt sich jedenfalls um konfigurierbare Zusammenstellungen wiederverwendbarer Widgets, nicht um drei eigenständige Backend-Anwendungen.

Die Konfiguration enthält worksheetName, widgetTypeId, gridArea (x, y, cols, rows), ausgewählte Instrument-/Handelsplatzreferenz, selectedColourGroupId und widgetabhängige Einstellungen (Zeitraum, Charttyp, Indikatoren, Sortierung). Die Registry beschreibt Widgettypen und ihre Rolle innerhalb einer Farbgruppe (sender, receiver, senderReceiver). Die beobachtete Gruppenfunktion veröffentlicht Instrument- und Exchange-Auswahl und iteriert über alle Arbeitsbereiche, um passende empfangende Widgets derselben Gruppe (außer dem Ursprung) zu aktualisieren. Die Logik ist somit nicht nur auf den sichtbaren Arbeitsbereich beschränkt. Keine Nutzereinstellungen ausgelesen oder geändert.

## Eigener AiTrader-Entwurf

WorkspaceDefinition mit ID, Name und Layout; WidgetInstance mit eigener ID, Typ, Position, typisierten Einstellungen und optionaler SelectionGroupId. WidgetRegistry definiert verfügbare Typen und UI-Capabilities. InstrumentSelectionService veröffentlicht fachliche Listing-/Instrumentauswahl; eine eigene Workspace-Projektion reagiert auf Ereignisse. UI und MCP bedienen dieselben Anwendungsfälle. Der Fachkern bleibt unabhängig von Widget-Lifecycle und React.

Gruppenverknüpfung explizit pro Nutzer bzw. Workspace definieren; ob sie über Arbeitsbereiche hinweg reicht, ist eine noch zu treffende AiTrader-Entscheidung. Ursprung eines SelectionChanged-Ereignisses berücksichtigen, um Rückkopplung zu vermeiden. Session-/Account-Grenzen müssen unabhängig von Gruppen eingehalten werden. Öffnen eines Widgets oder Wechsel einer Auswahl ist keine Handelsoperation.

Vorgeschlagene synthetische Tests: gleiche Gruppe synchronisiert, andere Gruppe unverändert, Sender empfängt keine eigene Rückkopplung, Wechsel der Instrumentauswahl aktualisiert Chart/News, fehlendes Listing, isolierte Nutzer, persistierte Layouts und Wiederherstellung.
