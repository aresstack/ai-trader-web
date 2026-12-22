# Screener (S6)

Der Screener übernimmt die Trefferliste eines gespeicherten Finviz-Aktien-Screeners in den Trader,
zeigt die Berichtstermine (Earnings) dazu und verbindet jeden Treffer mit dem passenden
comdirect-Instrument. Kurse, Charts, Nachrichten und Derivate kommen weiterhin ausschließlich von
comdirect.

- [Bedienung](#bedienung)
- [Zugriff auf Finviz](#zugriff-auf-finviz)
- [Datenfelder Finviz und comdirect im Vergleich](datenfelder.md)
- [Aufbau im Code](#aufbau-im-code)

## Bedienung

![Screener](../screenshots/screener-hits-dark.png)

Das Bild stammt aus dem Oberflächentest mit erfundenen Symbolen und Zahlen.

**Öffnen:** Marktübersicht (linke Werkzeugleiste oder ☰ → Panel öffnen → Marktübersicht), dort der
Reiter **Screener** neben „Indizes“. Als eigenes Fenster: ☰ → Panel öffnen → Screener.

**Nach Börsenschluss aktualisieren**

1. Oben das Profil wählen. Vorhanden ist „S&P 500 · Rücksetzer“. Darunter stehen die aktiven
   Filter, die Ansicht und die Sortierung.
2. **Aktualisieren** drücken.
   - Ohne Finviz-Abonnement (manueller Modus, so steht es unter den Filtern): Der Browser öffnet
     das Profil bei Finviz, im Trader erscheint „Tabelle einfügen“. Im Browser die Ergebnistabelle
     von der Kopfzeile bis zur letzten Zeile markieren und kopieren, im Trader „Aus Zwischenablage
     einfügen“ und „Übernehmen“. Bei mehreren Ergebnisseiten jede Seite nacheinander einfügen.
     Zeigt Finviz keine Treffer, das Häkchen „Der Screener zeigt aktuell keine Treffer“ setzen.
   - Mit Finviz Elite: einmalig unter Profil → „Finviz-Exportzugang …“ das Token eintragen. Es wird
     als Passwort eines KeePass-Eintrags gespeichert (Vorgabe „Finviz Elite“), nie in einer Datei;
     KeePass muss dafür unter Einstellungen → „Anmeldung / KeePass“ gekoppelt sein. Danach
     holt „Aktualisieren“ die Treffer direkt.
3. Die Statuszeile unten nennt Trefferzahl, Zeitpunkt der Übernahme, den Weg (manuell eingefügt
   oder direkt abgerufen) und den Datenstand, soweit Finviz ihn angibt.

Schlägt eine Übernahme fehl (leere Tabelle trotz gemeldeter Treffer, fehlende Seite), erscheint
eine rote Meldung und die Liste bleibt beim letzten gültigen Stand.

**Treffer durchgehen**

- Die Liste steht in der Reihenfolge von Finviz (Spalte #). Ein Klick auf „Earnings“ sortiert
  lokal nach Datum.
- Earnings-Spalte: Datum, „vor US-Handelsbeginn“ oder „nach US-Handelsschluss“, dann heute, morgen,
  „in n Tagen“ oder „vergangen“, zuletzt die Quelle. „(Jahr unklar)“ heißt: Finviz nennt kein
  Jahr und es lässt sich nicht sicher bestimmen. Ein ⚠ markiert zwei widersprüchliche Angaben;
  der Tooltip zeigt beide.
- Ein Klick auf einen Treffer setzt das Instrument der verknüpften Fenster (Gruppe A): Chart,
  Nachrichten und die Finder folgen. Doppelklick öffnet einen eigenen Chart, Rechtsklick bietet
  „Chart öffnen“ und „Nachrichten öffnen“.
- „Kurs (comdirect)“ zeigt den letzten comdirect-Kurs mit Kurszeit; der Tooltip nennt Handelsplatz
  und Kursqualität. Dafür muss der Broker verbunden sein.

**Zuordnung zum comdirect-Instrument**

comdirect kennt keine US-Ticker. Der Trader sucht deshalb jeden Ticker bei comdirect und ordnet nur
zu, wenn genau ein Wertpapier passt (Symbol, Mitgliedschaft im Index des Profils oder Firmenname).
Steht in der Spalte „Unternehmen“ „bitte zuordnen“: Rechtsklick → „Instrument zuordnen …“, Name,
WKN oder ISIN suchen und auswählen. Die Zuordnung wird gespeichert und gilt für alle späteren Läufe.

**Vormerken**

Treffer markieren (mehrere mit Strg oder Umschalt), dann **Zur Watchlist** und die Liste wählen.
Es wird nur hinzugefügt. Ein späterer Lauf, in dem der Wert fehlt, entfernt nichts aus der
Watchlist.

**Weitere Profile**

- Profil → „Neues Profil aus Finviz-Link …“: Link aus dem Browser einfügen.
- Profil → „Profil kopieren und Filter ändern …“: zum Beispiel `ta_rsi_os40` durch `ta_rsi_os30`
  ersetzen. Jedes Profil behält seinen eigenen letzten Stand.
- **Spalten** blendet weitere Spalten des letzten Laufs ein (Marktkapitalisierung, Margen …).

**Wo die Daten liegen:** `~/.ai-trader/research/screener/` mit `profiles.json`, `symbols.json`
(Zuordnungen), `runs/<Profil>/` (ein Lauf je Datei) und `finviz-access.json` (Export-Adresse und Titel des KeePass-Eintrags, kein Token; siehe
[Zugangsdaten](../zugangsdaten.md)).
Die Watchlists in `watchlists.xml` werden vom Screener nur um Einträge ergänzt.

## Gemeinsame Ereignisse mit dem Ereigniskalender

Jeder übernommene Lauf meldet seine Berichtstermine an den Ereigniskalender (Quelle „Finviz“ mit
Abrufzeit); die aktuellen Treffer stehen dort als Gruppe „Screener-Treffer“. Die Spalte „Earnings“
zeigt danach den Termin so, wie ihn der Kalender über alle Quellen sieht: nächster Bericht, sonst
der letzte vergangene, sonst die Originalangabe ohne Countdown. Widersprüche zwischen Quellen
erscheinen mit ⚠. Kennt der Kalender einen kommenden Ex-Dividenden-Tag, steht er hinter dem
Berichtstermin („Ex-Dividende 14.03.2031 (Quelle)“). Ohne Kalender gilt die Angabe des Screeners.
Fiel der Handelstag des Laufs selbst auf den Ex-Tag, steht dort stattdessen „Rücksetzer am Ex-Tag
10.03.2031, Dividende 0,52 USD (Quelle)“: Der Tagesverlust enthält dann den Dividendenabschlag. Als
Handelstag gilt der Tag des Abrufs in New York, vor Handelsbeginn der Handelstag davor
(`ScreenerEvents.tradingDayOf`); Feiertage sind dabei nicht bekannt.

## Branche und Abstand zur Branche

Die Spalten „Branche“ und „Abstand zur Branche“ kommen aus dem Branchenvergleich (`SectorBoards`),
nicht aus den Spalten des Screeners: Tagesrendite der Aktie minus Tagesrendite ihrer Branche in
Prozentpunkten, mit dem Stand und der Quelle der Branchentafel im Tooltip. Führt keine geladene Tafel
die Aktie, bleiben beide Spalten leer; fehlt eine vergleichbare Rendite, steht „k. A.“ mit dem
Grund. Trifft eine Tafel später ein, füllen sich die Spalten von selbst.

Umgekehrt stellt der Screener die Treffer des zuletzt übernommenen Laufs als `ScreenerHits` bereit
(`ScreenerEvents.hits`); Branchenansicht und Marktkarte markieren sie.

## Zugriff auf Finviz

Stand 22.12.2026. Geprüft wurden die öffentlichen Angaben von Finviz zu Export und API; ein
Probelauf gegen die Seite selbst war aus der Entwicklungsumgebung nicht möglich (siehe unten).

| Weg | Voraussetzung | Im Trader |
|---|---|---|
| Screener-Export (CSV) | Finviz Elite, persönliches Token unter „API and Exports“. Finviz nennt ein Limit von 10 Anfragen je 5 Sekunden für das ganze Konto. | Direkte Aktualisierung: genau eine Anfrage je Lauf, liefert alle Treffer. |
| Interaktive Seite im Browser | keine, kostenlos. Kurse laut Finviz 1 Minute verzögert (Aktien), Optionen und Futures 15 Minuten. | Manueller Modus: Profil im Browser öffnen, Tabelle mit Kopfzeile kopieren, im Trader einfügen. |
| Programmgesteuertes Auslesen der kostenlosen Webseite | von Finviz nicht als Schnittstelle angeboten; „Export to Excel, CSV“ ist im kostenlosen Tarif ausdrücklich nicht enthalten. | Für Screener, Branchen, Nachrichten und Insider nicht umgesetzt. Einzige Ausnahme sind die drei öffentlichen Kalenderseiten, die der Ereigniskalender sparsam selbst liest (siehe `docs/trading-system/packages/s8-ereigniskalender.md`). |

Die Datei `robots.txt` von finviz.com (gelesen am 22.12.2026) schließt automatisierte Zugriffe auf
`/screener/stocks?*`, `/screener?*`, `/export` und `/api/v1/screener-export-csv` ausdrücklich aus.
Das bestätigt die Entscheidung: Die Filterseite eines Profils wird nur von dir im Browser geöffnet,
nie vom Trader und auch nicht testweise aus der Entwicklung.

### Was das kostenlose Angebot automatisch zulässt

Geprüft am 22.12.2026 an `robots.txt`, der Preisübersicht und der Seite „APIs“ von finviz.com:

- Eine Schnittstelle oder einen Export gibt es im kostenlosen Tarif nicht. Die Seite „APIs“ führt
  auf das Elite-Angebot; „Export to Excel, CSV“ und der „Automated Workflow“ stehen dort als
  Elite-Funktion, im kostenlosen Tarif als „Not Included“.
- Für automatische Zugriffe freigegeben sind in `robots.txt` nur feste Signal-Listen ohne eigene
  Filter (zum Beispiel `s=ta_oversold`, `s=n_earningsbefore`, `s=it_latestbuys`). Jede Abfrage mit
  eigenen Filtern (`f=…`), also jedes Screener-Profil, ist ausgeschlossen.
- Eine Seite mit Nutzungsbedingungen, die das automatische Auslesen ausdrücklich erlaubt, wurde
  nicht gefunden. Aus der Freigabe einzelner Seiten für Suchmaschinen folgt kein Recht, deren
  Inhalte in einer Anwendung weiterzuverwenden.
- Der kostenlose Tarif zeigt 20 Zeilen je Seite; mehr Treffer werden Seite für Seite eingefügt.

Ergebnis: Für ein Profil mit eigenen Filtern gibt es im kostenlosen Angebot keinen zulässigen
automatischen Weg. Automatisch geht es nur mit Elite oder ohne Finviz, über einen Screener, der
die Filter lokal aus comdirect-Kursen berechnet.

Ohne Abonnement arbeitet der Screener also vollständig im manuellen Modus. Ein Abonnement ist für
die Tabellenübernahme nicht nötig.

Ein Screener-Lauf liest nur die Ergebnistabelle. Seiten einzelner Aktien, Derivate oder Kurse
werden bei Finviz nie abgerufen; ein Test stellt das sicher.

### Offene Prüfung am echten Zugang

Weil die Filterseite nicht automatisiert abgerufen werden darf, gab es keinen Probelauf mit dem
Originallink aus der Entwicklung. Der Probelauf ist der erste echte Lauf im manuellen Modus:
Profil „S&P 500 · Rücksetzer“ wählen, „Aktualisieren“, Tabelle im Browser kopieren und einfügen.
Dabei zu bestätigen sind:

- Spaltenüberschriften der Ansicht „Financial“ beim Kopieren aus dem Browser. Der Leser sucht die
  Spalten nach Überschrift (`Ticker`, `Earnings` bzw. `Earnings Date`, optional `Company`,
  `Exchange`, `No.`) und kommt mit jeder Ansicht zurecht.
- Die Trefferzahl-Zeile (`#1 / 4 Total`). Fehlt sie im kopierten Text, gilt die Tabelle als
  vollständig, solange die Nummern in der Spalte `No.` lückenlos sind.
- Adresse und Spalten des Elite-Exports. Die Adresse ist einstellbar; Vorgabe ist
  `https://elite.finviz.com/export.ashx` mit den Parametern `v`, `f`, `o` und `auth`.

Meldet der Trader nach dem Einfügen „Keine Ergebnistabelle erkannt“ oder fehlt der
Berichtstermin, bitte die kopierte Kopfzeile melden; die Spaltennamen lassen sich dann ergänzen.

## Aufbau im Code

| Ort | Inhalt |
|---|---|
| `ai-trader-core` · `domain/research/screener` | Profil, Trefferzeile, Lauf, Berichtstermin, Zuordnung Symbol → Instrument |
| `ai-trader-core` · `application/research/screener` | `Screeners` (Profile, Abnahme eines Laufs, Zuordnungen), `EarningsMerge`, `SymbolMatcher`, `ScreenerRequests`, Ports `ScreenerPort`, `ScreenerStore`, `EarningsCalendarPort` |
| `ai-trader-adapter-finviz` · `screener` | `FinvizScreener` (Link, Filtertexte, Export), Leser für Tabelle und Earnings-Zelle |
| `ai-trader-adapter-finviz` · `shared` | für alle Finviz-Leser: `FinvizHttp` (einzige Netzstelle, mit Abrufbudget), `FinvizAccess`, `CopiedTable` (Tabelle nach Spaltenüberschrift), `FinvizNumbers` |
| `ai-trader-desktop` · `demo.ui.fx.research.screener` | `ScreenerFeature` (Einstieg), `ScreenerView`, `ScreenerDesk`, `JsonScreenerStore`, `FinvizAccessSettings` |

Andere Pakete erreichen die Profile und Läufe über `context.research().find(Screeners.class)`;
`Screeners.symbolOf(instrumentId, isin)` liefert den Ticker eines zugeordneten Instruments.

Regeln, die der Code durchsetzt:

- Ein Profil besteht aus Filtern, Ansicht und Sortierung. Die persönliche Preset-Nummer eines
  Finviz-Links wird nicht gespeichert.
- Treffermenge und Reihenfolge stammen vom Screener. Lokal wird nichts nachgefiltert.
- Nur vollständige Läufe werden neuer Stand. Gemeldete Treffer bei leerer Tabelle, fehlende Seiten
  oder „x von y“ lassen den letzten gültigen Stand stehen. Null Treffer gelten nur, wenn sie
  bestätigt sind.
- Jeder übernommene Lauf wird mit Rang und Zeitpunkt abgelegt und später nicht verändert.
- Berichtstermine: Originaltext bleibt erhalten, keine erfundene Uhrzeit, Zeitzone
  America/New_York. Ein Termin ohne eindeutig bestimmbares Jahr bleibt Rohtext ohne Countdown. Ein
  vergangener Termin wird nie als nächster Bericht ausgegeben.
