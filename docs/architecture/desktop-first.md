# Architekturentscheidung: JavaFX zuerst, Java 21

Stand: 2026-12-16. Diese Entscheidung ersetzt die ältere Java-8-Vorgabe und die frühere Reihenfolge der Implementierung. Java 21 ist die festgelegte Basis des neuen Projekts; kein Upgrade über Java 21 ohne konkreten Bedarf.

## Stufe 1 – JavaFX-Klickdummy

Die bekannte Desktop-Oberfläche dient als erster ausführbarer Client und Integrationsprüfstand. Die ursprüngliche Fensterhülle, DockPane, DockWidget, Suchleiste, Uhr, Statusleiste und CSS wurden gezielt übernommen. WindowManager, Menü und Datenanbindung wurden ohne Legacy-Sitzung neu implementiert. Die ursprüngliche vollständige Chart-/News-/Order-Funktionalität ist nicht migriert; die Ansichten sind zunächst einfache, eigenständige Demoansichten.

Die tatsächlichen drei Gradle-Module sind ai-trader-core, ai-trader-adapter-demo und ai-trader-desktop. Die fachlichen Records und die drei Ausgabeports (InstrumentSearchPort, HistoryPort, NewsPort) sind bewusst minimale Startmodelle, kein endgültiges Domain-Modell. Instrument und Listing müssen im nächsten fachlichen Ausbau getrennt modelliert werden; auch Zeitbereiche, asynchroner Abruf und Subscription-Lifecycle sind noch nicht Bestandteil des minimalen Klickdummy-Vertrags.

Abnahmekriterien:
- Java-21-Build mit unabhängigen Core-Tests.
- JavaFX-Hauptfenster startet ohne Broker, Herstellerbibliotheken oder Login.
- Suchansicht zeigt synthetische Instrumente; Nachrichten zeigen synthetische Meldungen.
- Chart zeichnet synthetische OHLC-Kerzen und lässt eine Instrumentauswahl zu.
- Ordermaske kann geöffnet werden und zeigt eine unverbindliche Demo-Vorschau; keine echte Kostenberechnung oder Orderübermittlung.
- Andere Ansichten können vorerst Platzhalter bleiben.

Lokal überprüft: Gradle build erfolgreich; Core- und Demo-Adapter-Test bestanden. JavaFX-Smoke-Test öffnete Nachrichten-, Chart- und Orderwidget und beendete das Fenster erfolgreich. Der Test prüft die Existenz der drei Widgets, nicht die vollständige visuelle Darstellung, alle Klickpfade, Docking-Interaktionen oder Ordervalidierung.

## Stufe 2 – Web-Datenadapter und JavaFX-Integration

Den neuen WebSocket-Datenadapter unabhängig von der UI entwickeln und an die fachlichen Ports anschließen. Java 21 bietet java.net.http.WebSocket; eine externe Transportbibliothek ist nicht automatisch notwendig. Protokoll und providerbezogenes Mapping bleiben außerhalb des Core. Native Sessionintegration nur in einer autorisierten Umgebung und mit geklärter Anbieterfreigabe. Keine Bankzugangsdaten im öffentlichen Repository.

Praktische Mindestabnahme in JavaFX:
- Instrument suchen und auswählen.
- Tatsächliche Nachrichten abrufen.
- Tatsächliche historische Candlesticks abrufen und darstellen.
- Ordermaske öffnen und mit Instrument-/Handelsplatzinformationen befüllen, ohne eine echte Order aufzugeben.
- Fehler, fehlende Daten, Verbindungszustand und regulären Sitzungsablauf unterscheiden.

Nicht sämtliche Legacy-Funktionen nachbauen, bevor die grundlegenden Datenwege bestätigt sind. Asynchronen Datenabruf, Lifecycle und fachliche Abstraktionen vor der echten Netzwerkanbindung ergänzen.

## Stufe 3 – React und ChatGPT/MCP

Erst nach der funktionalen JavaFX-Integration separate Gradle-Subprojekte für Backend, MCP und React ergänzen. Die UI ist ein Eingangsadapter, nicht der Ort für Fachlogik oder Brokerkommunikation. Wie bei Maestro nutzen alle Oberflächen dieselben Use Cases und fachlichen Typen. React ersetzt nicht den JavaFX-Testclient; dieser kann als eigenständige Referenzanwendung bleiben.

## Abhängigkeitsrichtung

desktop -> core; demo-adapter -> core. Der Desktop-Composition-Root kennt den ausgewählten Adapter. Kein Core-Import aus JavaFX, React, MCP oder einem Brokeradapter. Später weitere Adapter und Composition Roots ergänzen, nicht die UI an ein Protokoll koppeln.