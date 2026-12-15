# Migrationsstrategie: fachliche Kontinuität, technische Neuimplementierung

Stand: 2026-12-16. Das bisherige AiTrader-Repository und dessen Historie bleiben unverändert und nicht Bestandteil dieses öffentlichen Projekts. Der frühere [Architekturentwurf](target-architecture.md) bleibt als historische Referenz erhalten; diese Entscheidung hat für den Neustart Vorrang.

## Bestandsaufnahme

- 13 Dateien unter de/xtpro/xtpclient/application/domain, davon 10 mit direkten Imports aus de.xtpro oder comdirect.
- Zwei Dateien unter demo/domain: BusinessException und ViewId. Kein eigenständiges vollständiges Wertpapier-/Trading-Modell in diesem Paket.
- 82 Dateien unter demo/ui, davon 39 mit direkten Imports aus de.xtpro oder comdirect. Fehlende direkte Imports garantieren keine Unabhängigkeit von Legacy-Code.
- Der bisherige app-Build verwendet Java 21, Spring Boot 3.2.2, JavaFX 21 und tbmxclient-slim; Java 21 bleibt die Basis; die alte Infrastruktur und Spring-Konfiguration werden nicht übernommen.

Die Paketnamen sind ausschließlich Referenzen für die Migration. Herstellerquellen, Herstellerbibliotheken, Ressourcen und unüberprüfte Altimplementierungen sind nicht Bestandteil dieses öffentlichen Repositorys.

## Wiederverwendung

| Bereich | Entscheidung |
|---|---|
| Fachkonzepte, Invarianten und Datenbeziehungen | Aus der Legacy-/Web-Analyse übernehmen, in eigenen Java-21-Typen ausdrücken |
| Eigene, unabhängige Java-Klassen | Herkunft, Abhängigkeiten und Java-21-Kompatibilität prüfen; einzeln übernehmen |
| Eigene JavaFX-/Swing-Oberfläche | Gestaltung, Interaktionen und eigene Widgets erhalten; Datenanbindung ersetzen |
| Hersteller-Domain und dekompilierte Klassen | Nicht kopieren; nur als fachliche Referenz |
| JFreeChart-Erweiterungen | Herkunft, Lizenz und Abhängigkeiten getrennt prüfen |
| Transport, Session, Bootstrap und Use Cases | Neu implementieren; keine Legacy-Infrastruktur übernehmen |
| Nativer Python-Testclient | Im nicht öffentlichen Forschungsrepository belassen; Ergebnisse dokumentieren |
| Analyse- und Architekturwissen | Ausgewählte Markdown-Dokumente importieren, private Repository-Verweise entfernen |

## Zielstruktur und Abhängigkeitsrichtung

Aktueller Umsetzungsstand und verbindliche Reihenfolge: [JavaFX zuerst, Java 21](desktop-first.md). Core und Application befinden sich zunächst im gemeinsamen Subprojekt ai-trader-core.

Ein Gradle-Monorepo ist vorgesehen. Module werden erst bei tatsächlichem Bedarf angelegt.

- ai-trader-domain: reine fachliche Java-21-Klassen, Value Objects und Regeln.
- ai-trader-application: Use Cases, Input Ports und Output Ports, fachliche Ereignisse; hängt von domain ab.
- ai-trader-adapter-tbmx: Transport, Protokoll und providerbezogenes Mapping; implementiert Output Ports.
- ai-trader-adapter-comdirect: brokerbezogene Authentifizierung und zugelassener Sitzungslebenszyklus.
- ai-trader-desktop: JavaFX-/Swing-Präsentation und Composition Root.
- ai-trader-server, ai-trader-mcp und ai-trader-web: spätere Backend-, MCP- und React-Eingangsadapter; verwenden dieselben Use Cases.

Die Domain hängt von keinem anderen Modul ab. Die Application-Schicht hängt nur von der Domain ab. Eingangs- und Ausgangsadapter hängen von den inneren Schichten ab. Die Composition Roots verbinden konkrete Adapter und Use Cases. Hersteller-DTOs, WebSocket-Frames, JSON und UI-Threading bleiben außerhalb der Domain.

## Frühere Planung (durch Desktop-first-Reihenfolge ersetzt)

1. Eigene Domain für Instrument, TradingVenue, Listing, Quote und Zeit-/Preiseinheiten modellieren.
2. InstrumentSearchPort und MarketDataPort definieren. Subscription-Handle, Fehler und initialen Snapshot ausdrücklich behandeln.
3. SearchInstruments und SubscribeQuotes als Anwendungsfälle implementieren.
4. Synthetischen MarketDataAdapter für Tests und UI-Entwicklung implementieren.
5. Vorhandene eigene Such-/Kurs-UI auf die Input Ports umstellen. Keine SessionContext- oder XTPEnvironment-Abhängigkeiten.
6. Einen Java-21-WebSocket-Adapter mit lokalen Protokolltests ergänzen. Produktive Anbindung erst nach geklärter Anbieterfreigabe und Datenberechtigung.
7. Historie, Chart, Time & Sales und Nachrichten als weitere vertikale Schnitte ergänzen.

## Konkrete UI-Migrationskandidaten

- demo/ui/swing/chart/AiTraderChartPanel.java: importiert XtProSessionContext, HistoryPeriod, HistoryRange, InstrumentExchange und XTPEnvironment. Eigenes Chart-Frontend behalten, Datenversorgung über einen Historien-Port ersetzen.
- demo/ui/fx/news/FxNewsWindow.java: importiert XtProSessionContext, XTPEnvironment, News, NewsBodyRecipient, NewsModel und NewsFilter. Layout und Bedienung erhalten; eigene Nachrichtenprojektion und News-Port verwenden.
- demo/ui/swing/timesales/AiTraderTimeSalesPanel.java: importiert XtProSessionContext, InstrumentExchange und TimeSalesModel. Tabellenprojektion aus eigenen Marktereignissen aufbauen.

Diese Klassen sind Kandidaten, keine bereits migrierten Implementierungen. Keine Klassen werden ohne Prüfung ihrer Herkunft und transitiven Abhängigkeiten veröffentlicht.

## Abnahmekriterien

- Domain- und Application-Tests laufen ohne Browser, Broker, Netzwerk und GUI.
- Austausch des Datenadapters erfordert keine Änderung der Domain und UI.
- Fachliche Modelle sind unabhängig von Anbieterdatenformaten.
- Alle eigenen Java-Module sind mit Java 21 kompatibel; konkrete Frameworkversionen werden vor Aufnahme geprüft.
- Keine produktiven Bankdaten oder Zugangsinformationen in öffentlichen Testfixtures.
- Kein Live-Handel im ersten Entwicklungsabschnitt.