# AiTrader Web

Eigenständige, brokerunabhängige Trading- und Analyseplattform auf Basis von Java 8 und Clean Architecture.

Dieses Repository ist ein Neustart und kein Fork des bisherigen AiTrader. Es enthält zunächst ausgewählte Analysedokumente. Die Implementierung entsteht schrittweise.

## Dokumentation

- [Entwicklungs- und Analyseübersicht](docs/README.md)
- [Migrationsstrategie und Architekturgrenzen](docs/architecture/migration-strategy.md)
- [Fachdomäne](docs/domain/domain-mapping.md)
- [Technische WebSocket-Referenz](docs/analysis/tbmx-websocket-implementation.md)

## Entwicklungsgrundsätze

Der Fachkern kennt weder Broker, Netzwerkprotokolle, UI-Frameworks noch MCP. Datenquellen werden durch austauschbare Adapter angebunden. Zuerst werden lesende Anwendungsfälle mit synthetischen Testdaten implementiert.

Der vorhandene native Laufzeitnachweis belegt technische Machbarkeit, nicht die Freigabe einer externen API. Anbieterberechtigungen und Datenrechte sind vor produktiver Nutzung zu klären. Keine Zugangsdaten, Sitzungsdaten, proprietären Herstellerquellen, Bankdaten oder echten Orderpayloads in dieses öffentliche Repository übernehmen.

Noch keine ausführbare Anwendung und kein Gradle-Build vorhanden.