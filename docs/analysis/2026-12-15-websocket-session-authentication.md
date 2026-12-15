# WebTrader: Authentifizierungsgrenze und Sitzungslebenszyklus

Stand 2026-12-15. Statische Analyse der in der regulär angemeldeten Browseranwendung geladenen Herstellerbundles main.db9aada47c70ba74.js (Module 6924, 73610, Session-Service um Offset 1118974) und 5189.5d5ac72a08e88650.js (LoginPageModule). Ergänzt 2026-12-15-shared-worker.md. Keine Cookies, Zugangsdaten, tatsächlichen Sitzungstoken oder personenbezogenen Daten ausgelesen. Kein zweiter WebSocket aufgebaut.

## Bestätigte Befunde

- Produktionskonfiguration: wss://protrader.comdirect.de/ptwss/api/websockets. URL wird anhand des aktuellen Hosts gebildet. Die optionale requiresKontaktId-Konfiguration ist im untersuchten Produktionsobjekt nicht deklariert.
- LoginPageModule initialisiert den Shared Worker mit dem konstanten Platzhalter "-" und der konfigurierten WebSocket-URL. Die eigentliche Banking-Anmeldung liegt außerhalb dieses Moduls.
- Session-Service entfernt zunächst den internen Token. Erst wenn der Connector den Zustand Connected erreicht, setzt der Service den Token auf "-" und wechselt zu loggedIn. Der Token ist in diesem Ablauf ein interner Zustandsmarker, kein nachgewiesener Banking-Zugangsschlüssel. Der Browser-Tokenservice verwendet sessionStorage als Fallback.
- Der WebSocket-Connector verwendet den gewöhnlichen WebSocket-Konstruktor mit URL und anschließend die separate TBMX-Protokollverhandlung. Optionale connectExtra stammen aus lokalen Verbindungseinstellungen. Ob sie in einer konkreten Sitzung gesetzt sind, wurde nicht geprüft.
- Die Produktionskonfiguration enthält zusätzlich einen HTTP-Sitzungslebenszyklus: GET auf /cp/clickalive im Abstand von 120 Sekunden nach loggedIn; /cp/logout für Abmeldung. Der Session-Service berücksichtigt Verbindungsabbrüche mit einer Recovery-Frist von zehn Sekunden, sofern die Verbindung nicht absichtlich pausiert wurde. Der Anwendungs-Inaktivitätstimer ist ein weiterer, separater Mechanismus.
- Der LoginPageModule navigiert bei disposed zum regulären Startpunkt /ptrstart/up.
- Der native Shared Worker ist für UI-übergreifende Koordination zuständig; das TBMX-Datenprotokoll selbst hat keine zwingende Abhängigkeit von Angular oder DOM.

## Schlussfolgerung und verbleibende Grenzen

Die Webanwendung erwartet eine bereits autorisierte Websitzung. Eine Authentifizierung über HTTP-Session-Cookies beim WebSocket-Upgrade ist plausibel, aber nicht bewiesen. Weitere serverseitige Bindungen, tatsächliche Cookie-Anforderungen und die Zulässigkeit der Sitzungshandoffs sind offen. Keine Sitzungsgeheimnisse in AiTrader, MCP, Logs oder Git übertragen. Nicht versuchen, serverseitige Ablauf- oder Zugriffsbeschränkungen zu umgehen.

Ein nativer Java-8-Transport lässt sich vom SessionProvider getrennt entwickeln und mit synthetischen Testdaten bzw. einem lokalen Mock-Server testen. Für die produktive Verbindung ist eine vom Betreiber unterstützte Authentifizierung oder ausdrücklich erlaubte Sessionübergabe Voraussetzung. Der Browser-Adapter bleibt als alternative Implementierung für die reguläre Benutzersitzung möglich. Der nächste Laufzeitnachweis betrifft ausschließlich eine autorisierte unabhängige Verbindung und deren Lebenszyklus; keine Handelsaktionen notwendig. Ein zweiter paralleler Client könnte eine bestehende Sitzung invalidieren und wurde daher in dieser Untersuchung nicht gestartet.
