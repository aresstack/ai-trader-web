# AiTrader Web

Eigenständige, brokerunabhängige Trading- und Analyseplattform mit Java 21, Gradle-Monorepo und Clean Architecture.

## Aktueller Stand

JavaFX-Arbeitsplatz mit eigener Fensterhülle und Docking. Über eine reguläre comdirect-Anmeldung
laufen Nachrichten, Instrumentensuche, Kurse, Charts, Markttiefe, Depot und eigene Orders live;
ohne Anmeldung bleiben diese Fenster leer. Dazu kommen das Handelssystem (Handelsplan, Kosten- und
Ausstiegsplanung, Derivatebewertung, Strategien, Positionsüberwachung, Historie und
Wiederholungslauf) und die Marktrecherche (Screener, Branchen, Marktkarte, Ereigniskalender,
Nachrichten, Insidergeschäfte, ETF-Screener, Kursquellen).

Keine echte Orderübermittlung: Das Aufgeben, Ändern und Stornieren verbindlicher Orders ist
gesperrt. Das Handelssystem erzeugt nur Entwürfe und simulierte Ausführungen.

Mit `--demo` (oder `-Daitrader.demo=true`) läuft die ganze Anwendung ohne Anmeldung auf frei
erfundenen Daten: Suche, Chart, Depot, Nachrichten, Informer-Fenster und Handelssystem. Details
und Einschränkungen stehen in [docs/demo-modus.md](docs/demo-modus.md). Der ältere Schalter
`-Daitrader.trading=demo` stellt weiterhin nur das Handelssystem um.

### Start

Voraussetzung: JDK 21 (genau 21: die native Windows-Anbindung nutzt Preview-Funktionen dieser
Version). Gradle 8.14 wird über den Wrapper bereitgestellt.

Windows: gradlew.bat :ai-trader-desktop:run

Linux/macOS: bash gradlew :ai-trader-desktop:run

Tests: gradlew.bat build (bzw. bash gradlew build).

JavaFX-Smoke-Test: gradlew.bat :ai-trader-desktop:run --args=--smoke-test

Ausführbares JAR: gradlew.bat :ai-trader-desktop:appJar erzeugt
`ai-trader-desktop/build/libs/AiTrader.jar`. Es startet per Doppelklick oder `java -jar`
mit jedem Java: der eingebaute Java-8-Launcher sucht ein Java 21 (JAVA_HOME, PATH,
übliche Installationsordner, `~/.gradle/jdks`, oder `AI_TRADER_JAVA`), startet damit neu und
setzt `--enable-preview --enable-native-access=ALL-UNNAMED --add-modules=jdk.incubator.vector --add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED`. Das JAR enthält die JavaFX-
Bibliotheken der Plattform, auf der es gebaut wurde.

IDE: Die geteilte Startkonfiguration `.run/AiTrader.run.xml` (IntelliJ) setzt dieselben
VM-Optionen; damit laufen Start und Debugger mit der nativen Windows-Fensterverwaltung. Wird die
Hauptklasse ohne die Optionen gestartet, startet sie die JVM selbst damit neu (nicht unter dem
Debugger; dann bleibt nur die native Fensterverwaltung aus und stderr nennt den Grund).

Der Smoke-Test startet das JavaFX-Hauptfenster, öffnet Nachrichten, Chart und Ordermaske und beendet die Anwendung. Er testet nicht alle Interaktionen oder die reale Brokerverbindung.

## Module

| Modul | Verantwortung |
|---|---|
| ai-trader-core | Broker- und UI-unabhängige Domain, Use Cases und Ports |
| ai-trader-analysis | Indikatoren (Ta4j gekapselt), Strategien, Muster, Derivatebewertung, Wiederholungslauf, Auswertungen der Marktrecherche |
| ai-trader-adapter-tbmx | Protokoll des Web-Traders: Suche, Kurse, Historie, Konto, Orders (nur lesend) |
| ai-trader-adapter-comdirect | Anmeldung und Sitzung, Informer, Datenversorgung des Handelssystems, Leser für Exporte |
| ai-trader-adapter-browser | Der gewählte Browser (Edge oder Chrome) hinter einem Interface, für Anmeldung, Informer und Python |
| ai-trader-adapter-python | Python für den Forschungsberater: Pyodide in einer abgeschotteten Seite des Browsers (Lizenzen siehe `ai-trader-adapter-python/UPSTREAM.md`) |
| ai-trader-adapter-demo | Deterministische synthetische Daten für UI-Entwicklung und Tests |
| ai-trader-adapter-local | Lokale JSON-Dateien mit Schema-Version: Tarife, Pläne, Historie, Läufe |
| ai-trader-adapter-finviz | Leser für Finviz-Tabellen (Screener, Gruppen, Insider) und die öffentlichen Kalenderseiten; Screener- und Exportadressen werden nicht automatisch abgerufen |
| ai-trader-adapter-sec | Insider- und Pflichtmeldungen aus SEC EDGAR |
| ai-trader-adapter-feeds | Nachrichten aus öffentlichen RSS- und Atom-Feeds |
| ai-trader-adapter-keepass | Optionale Zugangsdaten aus KeePass |
| ai-trader-adapter-hermes | Stimme und Gehör der Berater im Programm selbst, ohne Dienst und ohne Webserver |
| hermes-speech | Sprachbibliothek aus aresstack/hermes, unveränderte Kopie (siehe `hermes-speech/UPSTREAM.md`) |
| ai-trader-adapter-mcp | Werkzeuge des Arbeitsplatzes als lokaler MCP-Server für Assistenten |
| ai-trader-adapter-windows | Native Fensterverwaltung unter Windows |
| ai-trader-desktop | JavaFX-Oberfläche und Composition Root |
| ai-trader-launcher | Java-8-Starter im Jar, sucht Java 21 und startet damit neu |

## Anmeldung und KeePass

Die Anmeldung funktioniert weiterhin manuell. Optional unter Hamburger-Menü > Einstellungen > Zugänge KeePass koppeln, dann unter Anmeldung den eindeutigen comdirect-Eintrag im editierbaren Dropdown auswählen und die automatische Anmeldung aktivieren. Das Formular wird nach Prüfung der Eingabewerte einmal automatisch abgesendet; photoTAN bleibt manuell. Siehe [optionale KeePass-Anmeldung](docs/architecture/optional-keepass-login.md). Cookie-Dialog und Vorausfüllen sind live bestätigt; das automatische Absenden ist im isolierten Browsertest geprüft.

## Dokumentation

- [Entwicklungs- und Analyseübersicht](docs/README.md)
- [Handelssystem: Verträge, Pakete, Abnahme](docs/trading-system/README.md)
- [Migrationsstrategie und Architekturgrenzen](docs/architecture/migration-strategy.md)
- [JavaFX-Klickdummy und Abnahmestufen](docs/architecture/desktop-first.md)
- [Fachdomäne](docs/domain/domain-mapping.md)
- [Technische WebSocket-Referenz](docs/analysis/tbmx-websocket-implementation.md)
- [Sitzungsstabilität und Wiederverbindung](docs/architecture/session-recovery.md)
- [Weltlage: die Weltkugel als Mitte des Arbeitsplatzes](docs/architecture/weltlage.md)
- [Werkzeuge des Arbeitsplatzes und MCP-Server](docs/architecture/desk-tools.md)

## Entwicklungsgrundsätze

Der Fachkern kennt weder Broker, Netzwerkprotokolle, UI-Frameworks noch MCP. Datenquellen werden durch austauschbare Adapter angebunden. Ein nativer Laufzeitnachweis belegt technische Machbarkeit, nicht die Freigabe einer externen API. Anbieterberechtigungen und Datenrechte sind vor produktiver Nutzung zu klären. Keine Zugangsdaten, Sitzungsdaten, proprietären Herstellerquellen, Bankdaten oder echten Orderpayloads in dieses öffentliche Repository übernehmen.