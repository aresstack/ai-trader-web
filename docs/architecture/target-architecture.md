# Zielarchitektur AiTrader

Stand: 2026-12-15. Architekturvorschlag aus der gemeinsamen Diskussion; keine Moduländerung vorgenommen.

## Struktur

- aitrader-core: eigenständige Java-Bibliothek; Domain, Use Cases und Provider-Ports, keine Swing/JavaFX/MCP-Abhängigkeiten.
- aitrader-comdirect: Brokeradapter und Mapping; Legacy-Adapter erhalten, unterstützten Web/API-Adapter separat evaluieren.
- aitrader-desktop: bestehende JavaFX-/Swing-Oberfläche als separates Gradle-Subprojekt.
- aitrader-mcp: MCP-Tools, abgesicherte Backend-API, Nutzer- und UI-Kontext.
- aitrader-web: React-Oberfläche, über Backend mit Core verbunden; eigenständig oder eingebettet je nach Client.
- Bestehende Module jfreechart-extended, jfreechart-patched, tbmxclient-slim zunächst erhalten.
- Optional später Consorsbank-Adapter, nach gesonderter Analyse des Protobuf-Projekts.

Abhängigkeitsrichtung: UI/MCP und Infrastruktur implementieren bzw. verwenden die Ports der Application-/Domain-Schicht. Composition Root verdrahtet Adapter; Domain kennt keine konkreten Anbieter. Java-8-Kompatibilität für eigene Java-Bibliotheken anstreben; tatsächliche Build-/Framework-Anforderungen vor Umsetzung prüfen.

## Bedienung nach Maestro-Vorbild

React als primäre immersive UI; Chat als zusätzlicher Bedienkanal. Beide verwenden dieselben Use Cases und einen konsistenten, pro Nutzer/Sitzung getrennten Ansichtszustand. Chat kann etwa ausgewähltes Instrument, Nachrichtenansicht oder Chartintervall abfragen bzw. ändern. Datenabfragen von UI-Öffnung trennen. Fullscreen und Chat-Overlay sind Fähigkeiten des jeweiligen MCP-Hosts.

Live-Marktdaten über geeignete abgesicherte Backend-Datenströme zur UI; KI erhält nur gezielt notwendige Daten. Keine Bankzugangsdaten, Sessiongeheimnisse oder unnötigen Finanzdaten an KI-Dienste übertragen. Rechte zur Weitergabe von Marktdaten und Nachrichten prüfen.

## Auslieferungsreihenfolge

Erster vertikaler Schnitt: lesende Nachrichtenfunktion über eine unterstützte Datenquelle, danach Instrumentensuche, Chart/Historie und Live-Daten. Depot nur mit klarer Autorisierung. Kein automatisierter Live-Handel als Teil der ersten Version; Handelsfunktionen getrennt und mit expliziter Nutzerfreigabe und geeigneter Testumgebung konzipieren.

## Architekturfragen

Maestro-Implementierung und aktuelle Gradle-Abhängigkeiten separat prüfen. Modulnamen sind Vorschläge, keine bereits erfolgte Migration. Kein Nachbau fremder UI oder ungeprüfte Wiederverwendung dekompilierten Herstellercodes.
