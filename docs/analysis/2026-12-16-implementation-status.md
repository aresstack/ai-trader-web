# Implementierungsstand AiTrader Web

Stand: 2026-12-16. Abgelöst durch `2026-12-17-implementation-status.md`. Die Live-Nachweise unten beziehen sich ausschließlich auf
die bereits vorhandenen Analyseberichte; die hier implementierten Java-Adapter
wurden in diesem Durchgang nicht mit einer Bankverbindung getestet.

| Funktion | Stand und Quelle | Test und Einschränkung |
| --- | --- | --- |
| Anmeldung und Nachrichten | Vorhandene zentrale Verbindung und News-Adapter weiterverwendet | Bestehende automatisierte Tests und JavaFX-Starttest; keine neue Live-Anmeldung |
| Suche und Handelsplätze | TBMX `simpleSearch`, `instrument` und `instrumentExchange`; asynchrone Fenster | Mapping- und Verbindungstests mit synthetischen Daten; Java-Live-Abruf offen |
| Historie und Chart | `aggregateHistory`, Snapshot und Delta; Datum, Periode, Volumen, Fadenkreuz, Zoom und Verschieben | Synthetischer WebSocket-, Mapping- und JavaFX-Interaktionstest inklusive verspäteter Antwort; Live-Nachweis und visuelle Prüfung mit echten Kursen offen |
| Aktuelle Kurse | `ticker` mit Kurszeit, Empfangszeit und Qualitätskennzeichen | Mappingtest mit synthetischen Daten; Java-Live-Abruf offen |
| WebSocket | Parallele Requests, Routing, Abmeldung, Delta-Dekodierung und Fehler bei Trennung | Lokaler WebSocket-Test; gemeinsame Abonnements nach Topic fehlen; Chart, Watchlist und Ordervorbereitung abonnieren nach erneuter Anmeldung erneut |
| Watchlist | Lokale XML-Datei im Benutzerprofil; Instrument, Listing und laufende Kurse | Persistenztest, JavaFX-Starttest; Live-Kurse und vollständiger UI-Ablauf nicht nachgewiesen |
| Ordervorbereitung | Lokaler Entwurf mit Prüfung notwendiger Eingaben und Kursanzeige; Übergabe aus der Watchlist | Domänentest; handelbare Fähigkeiten und Kosten nicht verifiziert, keine Orderübermittlung |
| Eigene Orders | Getrennte Typen für Orderstatus, Aktionsstatus und Ausführungsbuchung | Kein Brokeradapter und keine fertige Ansicht: vollständige Antwortverträge fehlen |
| Depot | Lesende Kontenauswahl, Positionsliste, Positionswert und Guthaben pro Währung über `accountIds`, `portfolio` und `cash` | Grundstruktur live, Adapter und JavaFX mit synthetischen Daten getestet; Positionsdetails und vollständige Bewertung noch nicht live verifiziert |

## Rückmeldung aus der Anwendung

Der Nutzer hat im laufenden AiTrader einen DAX-Chart mit Volumen, eine
lokale Watchlist mit einem Eintrag sowie einen Kurs in der Ordervorbereitung
angezeigt. Das belegt die Darstellung in seinem Lauf; eine zweite
Kursaktualisierung und die Depot-/Orderdienste wurden dadurch nicht geprüft.

Depotansicht und Statusleiste verwenden dieselbe Kontenauswahl und dieselben
lesenden Datenabonnements. Die Statusleiste zeigt die gekürzte Kontokennung,
den Positionswert in EUR und Guthaben getrennt nach Währung. Fehlende
Währungsumrechnungen werden nicht als vollständiger Depotgesamtwert
ausgegeben.

Die Positionsbewertung rechnet unrealisierte Gewinne mit dem aktuellen
Umrechnungskurs um. Sie enthält keine Kontoguthaben, realisierten Gewinne
oder historischen Wechselkurse und ist daher kein vollständiger
Depotgesamtwert.

Offene Arbeiten: originalen Chart- und Orderoberflächenanteil weiter auf
wiederverwendbare eigene Komponenten untersuchen; Such-/Listingauswahl
vereinheitlichen; Abonnements nach Topic gemeinsam nutzen;
Orderfähigkeiten und Kostenvorschau verifizieren; Konten-,
Order- und nichtleere Positionsschemata unabhängig bestätigen; anschließend die fehlenden
lesenden Adapter und Ansichten vervollständigen. Keine echten Handelsaufträge
für Tests auslösen.
