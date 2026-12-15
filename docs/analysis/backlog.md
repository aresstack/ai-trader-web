# Fortsetzung der Analyse

Stand: 2026-12-15. Reihenfolge ist ein Vorschlag.

| Priorität | Aufgabe | Ergebnis / Abnahmekriterium |
|---|---|---|
| 1 | Bestehendes AiTrader-Domänenmodell und Bootstrap inventarisieren | Klassen, Beziehungen, Use Cases, UI-Abhängigkeiten und Quellen verlinkt |
| 1 | Unterstützte Comdirect-/tick-TS-Schnittstellen und Datenlizenzen klären | Dokumentierter zulässiger Zugangsweg, Marktdaten-/News-Rechte und Limits |
| 1 | News-Domäne vertiefen | Metadaten, Text, Filter, Zeitgrenzen, Fehler-/Ladezustände dokumentiert; synthetische Fixtures |
| 2 | Instrumente und Handelsplätze untersuchen | ID-Semantik, Suche, Typen, Mapping nachvollziehbar |
| 2 | Chart/Historie untersuchen | Tick vs. Aggregat, Zeitraum, Granularität, OHLCV, Einheiten |
| 2 | Marktdaten und Markttiefe untersuchen | Snapshot/Update, L1/L2, Abonnement-Lebenszyklus, Wiederverbindung |
| 3 | Depot, Orders, Alerts fachlich modellieren | Zustände, Berechtigungen, Ereignisse; keine Live-Ordertests |
| 3 | Maestro-MCP-Architektur prüfen | Wiederverwendbare Komponenten und tatsächliche Host-Fähigkeiten dokumentiert |
| 3 | Core und Adaptergrenzen planen | Abhängigkeiten und Tests; keine UI im Core |

## Dokumentationsvorlage je Use Case

- Fachliche Absicht und Nutzeraktion
- Quellen (Datei/Bundle, Version, Datum)
- Eingabe- und Ausgabekonzepte
- Domainobjekte und Invarianten
- Lifecycle, Ereignisse und Fehler
- Legacy/Web-Mapping
- Evidenzstufe und offene Fragen
- Berechtigungen, Datenrechte, Teststrategie

Nächster sinnvoller fachlicher Schwerpunkt: Nachrichten inklusive Zeitfilter, anschließend Instrumentensuche und Chart-Historie. Die bisherige Untersuchung hat keine vollständigen Web-Payloads oder unterstützte Drittclient-Anmeldung nachgewiesen. Keine Rohlogs mit persönlichen Finanzdaten, Zugangsdaten oder Sitzungstoken archivieren.
