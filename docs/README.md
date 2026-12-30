# AiTrader – Entwicklungs- und Analysedokumentation

Stand der Analyse: 2026-12-15; Einstiegslinks zuletzt ergänzt am 2026-12-22. Ausgangsbasis: Entwicklungsbranch dev, letzter vor der Analyse bekannter Commit de5b12e07fa846ea95650afc1395264994e6c3ac (2026-04-18).

## Ziel

AiTrader als eigenständige, brokerunabhängige Java-Bibliothek mit Desktop-Client und neuer React/MCP-Oberfläche nach dem Vorbild von Maestro weiterentwickeln. Der Chat ist ein zusätzlicher Bedien- und Analysekanal, nicht die primäre UI.

## Einstieg für die Implementierung

- [Aktuelle Entscheidung: JavaFX-Klickdummy und Java 21](architecture/desktop-first.md)
- [Comdirect Informer in AiTrader: Indizes, Unternehmen, Analysten, Derivate-Finder (Bedienung mit Bildern)](informer-guide.md)
- [Screener: selbst berechnen oder Finviz-Treffer übernehmen, mit Berichtsterminen (Bedienung, Zugriff, Datenfelder)](screener/README.md)
- [Einrichtung: die vier Schritte nach der Installation](einrichtung.md)
- [Zugänge und Schlüssel: alle auf einer Seite, alles in KeePass](zugangsdaten.md)
- [Handelssystem: Verträge, Zuständigkeiten, Pakete und Abnahmenachweis](trading-system/README.md)
- [Strategien und Handelsplan in Klartext: was die Fenster zeigen, woher die Zahlen kommen](trading-system/strategien-und-handelsplan.md)
- [Zeiträume nach Börsentagen: was 1T, 5T und 1M zeigen, wann ein Tag beginnt, wie Fenster Kurse lesen](domain/boersentage.md)
- [Indexbeiträge unter dem Chart: wer hat den Index bewegt (Bedienung, Rechnung, Datenlage)](indexbeitraege.md)
- [Chart- und Kerzenmuster automatisch erkennen: Abdeckungsmatrix, Regeln, Strenge und Toleranzen, Grenzen](domain/mustererkennung.md)
- [Trefferquoten: wie oft Muster, Signale und Rücksetzer recht hatten, wie gemessen wird, Grenzen](domain/trefferquoten.md)
- [Börsenmusik: der laufende Kurs als Musik, Regeln, Klang ändern, Klangbank](domain/boersenmusik.md)
- [Bausteine der Oberfläche: lesbare Tabellen (`TableColumns`) und leere Fenster (`EmptyState`)](oberflaeche/bausteine.md)
- [Kurse und Börsenplätze: wo der Kauf am wenigsten kostet, was die Fenster zeigen, wie sie rechnen](oberflaeche/kurse-und-boersenplaetze.md)
- [Wo Fenster stehen: freier Platz, Anteile statt Pixel, Größen je Fensterart](oberflaeche/fensterplaetze.md)
- [Aktienüberblick: ein Wert auf einen Blick, Karten, Laden, eine Karte ergänzen](oberflaeche/aktienueberblick.md)
- [Watchlist: ein Hinweis je Wert, Ansichten, einen Hinweis oder eine Spalte beisteuern](oberflaeche/watchlist.md)
- [Rücksetzer-Radar: warum eine Aktie gefallen ist und was aus solchen Fällen wurde, als Dienst für alle Fenster](architecture/ruecksetzer-radar.md)
- [Optionsscheine und Zertifikate finden: Suche nach der Erwartung, das Fenster von anderswo öffnen](oberflaeche/derivate-finden.md)
- [Ereigniskalender: welche Termine zählen, Warnung vor Quartalszahlen, Sprung in den Kalender](oberflaeche/ereigniskalender.md)
- [Ein neues Fenster einhängen: Steckplätze, Rechtsklick-Menü, Suche, Meldungen, Preislinien, Begriffe](architecture/neue-fenster.md)
- [Übungskonto: handeln ohne echtes Geld, Regeln der Ausführung, Trennung von der Bank](architecture/uebungskonto.md)
- [Kursalarme: setzen, eigene Arten, Regeln der Überwachung](architecture/kursalarme.md)
- [Einstellungsfenster: eine Einstellung oder Seite ergänzen, was wo steht](architecture/settings-window.md)
- [KI im Hintergrund: wie das Programm von selbst ein Sprachmodell fragt, Tagesgrenze und Kosten](architecture/ki-im-hintergrund.md)
- [Nachrichten auf Deutsch: der Dienst, der fremde Überschriften für alle Fenster übersetzt](architecture/nachrichten-auf-deutsch.md)
- [Sicherung, Zurückholen, Umzug: was gesichert wird und wie ein Stand zurückkommt](architecture/sicherung.md)
- [Trading-Schule: Aufbau, Dateiformat der Lektionen, des Lexikons und der Anleitungen](architecture/trading-schule.md)
- [Trading-Schule: was gelehrt wird, Rechenbeispiele, Quellen, etwas ändern](domain/trading-schule-inhalte.md)
- [Zeitreise: üben an alten Kursen, Übungen, Regeln gegen den Blick in die Zukunft, neue Reihen](architecture/zeitreise.md)
- [Tageskurse ganzer Märkte: ein Bestand, ein Abruf im Hintergrund](architecture/tageskurse.md)
- [Forschungslabor: Berater rechnen mit Python, Abschottung, Daten für Skripte ergänzen](architecture/forschungslabor.md)
- [Von der Weltlage zur Aktie: Vorgänge, Wirkungskette, Kurse seit dem Ereignis](architecture/wirkungskette.md)
- [Ganze Märkte: ein Datenstand für Screener, Branchen und Marktkarte, Suchen und ihre Kurzform](architecture/ganze-maerkte.md)
- [Schwankung, Beta und Branchenverlauf je Aktie: ein Dienst für alle Fenster](architecture/statistik-je-aktie.md)
- [Stimmt das? 78 Rechenfälle mit bekanntem Ergebnis, die jeder Build prüft](architecture/stimmt-das.md)
- [Demo-Modus für die ganze Anwendung: Start ohne Anmeldung, Demo-Daten, Einschränkungen](demo-modus.md)
- [Internationale Nachrichten und Insidergeschäfte](research/nachrichten-insider.md)
- [Nachrichten-Abos](research/nachrichten-abos.md)
- [US-Marktdaten für die Berater](research/us-marktdaten.md): Anbieter, Kosten, Werkzeuge `data_*`, Artikel lesen über Argos, Anbieter tauschen
- [Unternehmensdaten](research/unternehmensdaten.md): Geschäftszahlen und Analystenbewertungen jeder Aktie, Quellen, Zusammenführung, Werkzeuge `data_company` und `data_analysts`
- [Investmentanalyse: Hypothesen, Teilberichte, Synthese, Berichtsspeicher (Issue 50)](research/investmentanalyse.md)

- [Migrationsstrategie für dieses neue Repository](architecture/migration-strategy.md)
- [Wiederverwendbare Indikatorprofile](architecture/indicator-profiles.md)
- [Index-Watchlists und Marktüberblick](architecture/index-watchlists.md)

- [TBMX WebSocket – technische Implementierungsreferenz](analysis/tbmx-websocket-implementation.md)
- Der native Testclient bleibt im nicht öffentlichen Forschungsrepository; siehe Laufzeitnachweis.
- [Authentifizierung und Sitzung](analysis/2026-12-15-websocket-session-authentication.md)
- [Shared Worker und Wire-Protokoll](analysis/2026-12-15-shared-worker.md)
- [Raw-WebSocket-Test ohne Angular](analysis/2026-12-15-raw-websocket-proof-of-concept.md)
- [Nativer Test vor und nach Browserende](analysis/2026-12-15-native-websocket-proof-of-concept.md)
- [Laufzeittest Nachrichten](analysis/2026-12-15-live-news-proof-of-concept.md)
- [Laufzeittest Kurse](analysis/2026-12-15-live-market-data-proof-of-concept.md)
- [Laufzeittest Historie](analysis/2026-12-15-live-history-proof-of-concept.md)

## Dokumente

- [Analyseübersicht und Quellen](analysis/README.md)
- [Legacy-TBMX-Client](analysis/legacy-tbmx.md)
- [Web-TBMX-Client](analysis/web-tbmx.md)
- [Fachdomäne und Zuordnung](domain/domain-mapping.md)
- [Nachrichtendomäne – vertiefte Analyse](domain/news.md)
- [Suche: bekannte Werte zuerst, Trefferliste, Fenster und Befehle im Suchfeld, bevorzugter Handelsplatz](domain/instrumentensuche.md)
- [Instrumente und Handelsplätze](domain/instruments.md)
- [Instrumente – vertiefter Modellabgleich](domain/instruments-detail.md)
- [Historische Daten und Charts](domain/historical-data.md)
- [Echtzeitkurse und Marktdaten](domain/market-data.md)
- [Handelsplatzvergleich (Alle Börsenplätze)](domain/exchange-comparison.md)
- [Wechselkurse: woher sie kommen, Regeln, Kursgewinn und Währungsbewegung](domain/waehrungen.md)
- [Markttiefe und Marktorderbuch](domain/order-book.md)
- [Ordermanagement: Aufgeben, Ändern, Stornieren](domain/order-management.md)
- [Orderformen und Handelsplatz-Fähigkeiten](domain/order-forms.md)
- [Time & Sales und volumengestützte Analyse (Legacy)](domain/time-and-sales.md)
- [Time & Sales – Web-Abgleich](domain/time-and-sales-web.md)
- [Übergang von Historie zu Live-Daten (Legacy)](domain/history-live-integration.md)
- [Web-Historien-Subscriptions und Chartprojektion](domain/history-live-web.md)
- [Depot, Konten und Bewertung](domain/portfolio.md)
- [Eigene Orders, Positionen und Ausführungen im Chart](domain/trades-in-chart.md)
- [Erste Web-Inventur: Depot, Orders, Benachrichtigungen](analysis/web-account-order-notice-inventory.md)
- [Zielarchitektur](architecture/target-architecture.md)
- [Arbeitsbereiche und verknüpfte Widgets](architecture/workspaces.md)
- [Berater zeigen im Programm: Fenster lesen, bedienen, einrahmen](architecture/berater-praesentation.md)
- [Berater lesen Daten ohne Fenster: Kurse und Entwicklung, ein neues Datenwerkzeug](architecture/berater-daten.md)
- [Whiteboard: Berater und Nutzer zeichnen gemeinsam, alles ist SVG](architecture/whiteboard.md)
- [Chart-Zeichenwerkzeuge](architecture/chart-drawings.md)
- [Konfigurierbare Tastenkombinationen](architecture/keyboard-shortcuts.md)
- [CSV-Export und Druck](architecture/export-and-print.md)
- [Berater als 3D-Figur](architecture/advisor-figure.md)
- [Arbeitsplan und offene Fragen](analysis/backlog.md)
- [Analysefortschritt: Nachrichten, Instrumente, Historie](analysis/2026-12-15-use-case-analysis.md)
- [Analysefortschritt: Live-Kurse und Markttiefe](analysis/2026-12-15-market-data-analysis.md)
- [Analysefortschritt: Time & Sales, Historie/Live (Legacy)](analysis/2026-12-15-history-live-analysis.md)
- [Folgeanalyse nach erneuter WebTrader-Öffnung](analysis/2026-12-15-web-history-followup.md)
- [Folgeanalyse: Depot und Arbeitsbereiche](analysis/2026-12-15-portfolio-workspaces.md)
- [Orderformular und Kosten](analysis/2026-12-15-order-form-costs.md)
- [Orderprüfung](analysis/2026-12-15-order-review.md)
- [Orderzustände](analysis/2026-12-15-order-states.md)
- [LiveTrading: außerbörsliche Quote-Anfrage](domain/livetrading.md)

## Dokumentationsregeln

Befunde aus Quellcode, Laufzeitbeobachtungen, Hypothesen und Architekturvorschläge ausdrücklich unterscheiden. Jede neue Erkenntnis mit Datum, Quelldatei und möglichst Commit oder Bundle-Version versehen. Keine echten Konto-/Orderdaten, Zugangsdaten, Sitzungstoken, JNLP-Inhalte oder vollständigen Herstellerbundles ins Repository übernehmen. Beispiele synthetisch halten. Die interne Schnittstelle ist keine bestätigte öffentliche API; unterstützte Zugangsmöglichkeiten und Datenrechte sind vor einer produktiven Integration zu klären.
