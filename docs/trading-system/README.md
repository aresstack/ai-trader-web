# Handelssystem: Arbeitsgrundlage

Stand: 2026-12-22. Vertragsversion `1.1.0` (`TradingContracts.VERSION`).

Das Handelssystem ergänzt AiTrader um Handelsplan, Kosten- und Ausstiegsplanung, Derivatebewertung,
Strategien, Positionsüberwachung, Handelshistorie, Backtesting und ein virtuelles Parallelportfolio.
Es erzeugt ausschließlich Entwürfe und simulierte Ausführungen. Kein Teil davon kann eine
verbindliche Order aufgeben, ändern oder stornieren.

| Dokument | Inhalt |
|---|---|
| [ownership.md](ownership.md) | Arbeitspakete, Dateizuständigkeit, Regeln für parallele Arbeit |
| [contracts.md](contracts.md) | Gemeinsame Typen und Schnittstellen, Einhängepunkte, Festlegungen |
| [inventory.md](inventory.md) | Bestand im Code: vorhanden, erweitern, neu, Daten fehlen |
| [issue-mapping.md](issue-mapping.md) | Zuordnung zu den GitHub-Issues |
| [build-baseline.md](build-baseline.md) | Build-Stand vor Beginn und Befehle |
| [abnahme.md](abnahme.md) | Abnahmenachweis: bestandene Fälle, nur mit Testdaten belegt, offen |

Alle Beispiele, Fixtures und Tests sind synthetisch. Persönliche Handelsdaten, Kontokennungen und
reale Exportdateien gehören nicht in dieses Repository.
