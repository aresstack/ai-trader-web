# AiTrader Web

Eigenständige, brokerunabhängige Trading- und Analyseplattform mit Java 21, Gradle-Monorepo und Clean Architecture.

## Aktueller Stand: JavaFX mit Live-Nachrichten

Die eigene Fensterhülle, Docking-Widgets, Suchleiste und das Stylesheet aus dem bisherigen AiTrader wurden gezielt übernommen und vom Legacy-Broker entkoppelt. Nachrichten können über eine reguläre comdirect-Anmeldung live geladen werden. Instrumentensuche, Candlesticks und Ordermaske nutzen weiterhin synthetische Demodaten. Keine echte Orderübermittlung.

### Start

Voraussetzung: JDK 21. Gradle 8.14 wird über den Wrapper bereitgestellt.

Windows: gradlew.bat :ai-trader-desktop:run

Linux/macOS: bash gradlew :ai-trader-desktop:run

Tests: gradlew.bat build (bzw. bash gradlew build).

JavaFX-Smoke-Test: gradlew.bat :ai-trader-desktop:run --args=--smoke-test

Der Smoke-Test startet das JavaFX-Hauptfenster, öffnet Nachrichten, Chart und Ordermaske und beendet die Anwendung. Er testet nicht alle Interaktionen oder die reale Brokerverbindung.

## Module

| Modul | Verantwortung |
|---|---|
| ai-trader-core | Broker- und UI-unabhängige Domain, Use Cases und Ports |
| ai-trader-adapter-demo | Deterministische synthetische Daten für UI-Entwicklung und Tests |
| ai-trader-desktop | JavaFX-Oberfläche und Composition Root |

Weitere Adapter und Frontends erst nach erfolgreicher JavaFX-Validierung ergänzen.

## Anmeldung und KeePass

Die Anmeldung funktioniert weiterhin manuell. Optional unter Hamburger-Menü > Einstellungen KeePass koppeln, den eindeutigen comdirect-Eintrag im editierbaren Dropdown auswählen und die automatische Anmeldung aktivieren. Das Formular wird nach Prüfung der Eingabewerte einmal automatisch abgesendet; photoTAN bleibt manuell. Siehe [optionale KeePass-Anmeldung](docs/architecture/optional-keepass-login.md). Cookie-Dialog und Vorausfüllen sind live bestätigt; das automatische Absenden ist im isolierten Browsertest geprüft.

## Dokumentation

- [Entwicklungs- und Analyseübersicht](docs/README.md)
- [Migrationsstrategie und Architekturgrenzen](docs/architecture/migration-strategy.md)
- [JavaFX-Klickdummy und Abnahmestufen](docs/architecture/desktop-first.md)
- [Fachdomäne](docs/domain/domain-mapping.md)
- [Technische WebSocket-Referenz](docs/analysis/tbmx-websocket-implementation.md)
- [Sitzungsstabilität und Wiederverbindung](docs/architecture/session-recovery.md)

## Entwicklungsgrundsätze

Der Fachkern kennt weder Broker, Netzwerkprotokolle, UI-Frameworks noch MCP. Datenquellen werden durch austauschbare Adapter angebunden. Ein nativer Laufzeitnachweis belegt technische Machbarkeit, nicht die Freigabe einer externen API. Anbieterberechtigungen und Datenrechte sind vor produktiver Nutzung zu klären. Keine Zugangsdaten, Sitzungsdaten, proprietären Herstellerquellen, Bankdaten oder echten Orderpayloads in dieses öffentliche Repository übernehmen.