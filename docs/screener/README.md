# Screener (S6)

Der Screener übernimmt die Trefferliste eines gespeicherten Finviz-Aktien-Screeners in den Trader,
zeigt die Berichtstermine (Earnings) dazu und verbindet jeden Treffer mit dem passenden
comdirect-Instrument. Kurse, Charts, Nachrichten und Derivate kommen weiterhin ausschließlich von
comdirect.

- [Zugriff auf Finviz](#zugriff-auf-finviz)
- [Datenfelder Finviz und comdirect im Vergleich](datenfelder.md)
- [Aufbau im Code](#aufbau-im-code)

## Zugriff auf Finviz

Stand 22.12.2026. Geprüft wurden die öffentlichen Angaben von Finviz zu Export und API; ein
Probelauf gegen die Seite selbst war aus der Entwicklungsumgebung nicht möglich (siehe unten).

| Weg | Voraussetzung | Im Trader |
|---|---|---|
| Screener-Export (CSV) | Finviz Elite, persönliches Token unter „API and Exports“. Finviz nennt ein Limit von 10 Anfragen je 5 Sekunden für das ganze Konto. | Direkte Aktualisierung: genau eine Anfrage je Lauf, liefert alle Treffer. |
| Interaktive Seite im Browser | keine, kostenlos. Kurse laut Finviz 1 Minute verzögert (Aktien), Optionen und Futures 15 Minuten. | Manueller Modus: Profil im Browser öffnen, Tabelle mit Kopfzeile kopieren, im Trader einfügen. |
| Programmgesteuertes Auslesen der kostenlosen Webseite | von Finviz nicht als Schnittstelle angeboten; „Export to Excel, CSV“ ist im kostenlosen Tarif ausdrücklich nicht enthalten. | Nicht umgesetzt. Der Trader ruft die kostenlose Webseite nie selbst ab. |

Ohne Abonnement arbeitet der Screener also vollständig im manuellen Modus. Ein Abonnement ist für
die Tabellenübernahme nicht nötig.

Ein Screener-Lauf liest nur die Ergebnistabelle. Seiten einzelner Aktien, Derivate oder Kurse
werden bei Finviz nie abgerufen; ein Test stellt das sicher.

### Offene Prüfung am echten Zugang

Die Entwicklungsumgebung darf finviz.com nicht erreichen. Am echten Zugang zu bestätigen sind daher:

- Spaltenüberschriften der Ansicht „Financial“ beim Kopieren aus dem Browser. Der Leser sucht die
  Spalten nach Überschrift (`Ticker`, `Earnings` bzw. `Earnings Date`, optional `Company`,
  `Exchange`, `No.`) und kommt mit jeder Ansicht zurecht.
- Die Trefferzahl-Zeile (`#1 / 4 Total`). Fehlt sie im kopierten Text, gilt die Tabelle als
  vollständig, solange die Nummern in der Spalte `No.` lückenlos sind.
- Adresse und Spalten des Elite-Exports. Die Adresse ist einstellbar; Vorgabe ist
  `https://elite.finviz.com/export.ashx` mit den Parametern `v`, `f`, `o` und `auth`.

## Aufbau im Code

| Ort | Inhalt |
|---|---|
| `ai-trader-core` · `domain/screener` | Profil, Trefferzeile, Lauf, Berichtstermin, Zuordnung Symbol → Instrument |
| `ai-trader-core` · `application/screener` | `Screeners` (Profile, Abnahme eines Laufs, Zuordnungen), `EarningsMerge`, `SymbolMatcher`, `ScreenerRequests` |
| `ai-trader-core` · `application/port` | `ScreenerPort`, `ScreenerStore`, `EarningsCalendarPort` |
| `ai-trader-adapter-finviz` | `FinvizScreener` (Link, Filtertexte, Export, Tabellenleser), `FinvizHttp` als einzige Netzstelle |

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
