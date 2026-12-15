# Folgeanalyse: Depot und Arbeitsbereiche

Stand: 2026-12-15. WebTrader im Argos-Tab t1 erreichbar (PT - Mein Depot). Nutzer hat den Arbeitsbereich manuell gewählt. Rein statische Untersuchung von main.db9aada47c70ba74.js und 9554.473c7c04fb5f3e56.js, Abgleich mit Portfolio.java, Account.java und DepotHeaderQuery.java auf dev.

- [Depot, Konten und Bewertung](../domain/portfolio.md): Legacy-Bestände/Kostenmodell, Web-Positionen, Bewertungsplatz, Cash-Währungsumrechnung und Partial-Kennzeichnung.
- [Arbeitsbereiche](../architecture/workspaces.md): drei statische Standardlayouts, wiederverwendbare Widgets, gruppenbasierte Instrumentauswahl.

Keine Ordermaske geöffnet, keine Order platziert, keine Einstellungen geändert, keine individuellen Depotpositionen oder Kontowerte erhoben. Handel und Orderzustände zunächst nur aus Quellcode bzw. in einer geeigneten offiziell unterstützten Testumgebung untersuchen. Ein geschlossener Handelsplatz garantiert nicht, dass eine eingereichte Order folgenlos bleibt.

Offen: weitere Legacy-Bewertungslogik, tatsächliche Antwortschemata, Orderhistorie und Benachrichtigungsmodell; unterstützter API-Zugang und Datenrechte. Kein Anwendungscode geändert und keine Laufzeittests vorgenommen.
