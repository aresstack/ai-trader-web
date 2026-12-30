# Screener

Der Screener durchsucht ganze Märkte. Er rechnet selbst, aus den Tageskursen, die das Programm im Hintergrund sammelt,
und zeigt beim Öffnen sofort Treffer.

- [Suchen](#suchen)
- [Listen aus Finviz](#listen-aus-finviz)
- [Zugriff auf Finviz](#zugriff-auf-finviz)
- [Datenfelder Finviz und comdirect im Vergleich](datenfelder.md)
- [Aufbau im Code](#aufbau-im-code) und [Ganze Märkte](../architecture/ganze-maerkte.md)

## Suchen

![Screener](../screenshots/screener-suchen-dark.png)

Das Bild stammt aus dem Demo-Modus mit erfundenen Unternehmen und Kursen.

- **Markt:** S&P 500, Nasdaq 100, Dow, DAX, MDAX, SDAX, TecDAX, Euro Stoxx 50 oder eine eigene Watchlist. Vorgewählt ist
  der zuletzt benutzte, beim ersten Mal der, zu dem das Wertpapier im Fokus gehört.
- **Fertige Suchen:** Rücksetzer im Aufwärtstrend, Stark gefallen, Überverkauft, Nahe am Jahrestief, Neues Jahreshoch,
  Ungewöhnlich viel Umsatz, Muster erkannt, Quartalszahlen diese Woche, Hohe Dividende. Neben jeder steht, wie viele
  Treffer sie hat und wie viele davon gestern noch keine waren.
- **Treffer:** Name mit einem Satz, warum die Aktie gefunden wurde, die Kurslinie der letzten drei Monate, Kurs und
  Veränderung. Weitere Spalten stehen unter ⋯ → Spalten. Ohne Treffer zeigt die Liste, wer am nächsten dran ist.
- **Rechts der Chart** des gewählten Treffers mit jeder Bedingung und ihrem Wert. Ein erkanntes Muster ist eingezeichnet.
  Andere Fenster folgen erst, wenn ein Treffer angeklickt wird.
- **Eigene Suche:** ＋ und eine Bedingung nach der anderen auswählen: Kurs, Umsatz, Kennzahlen, Branche, Muster und alle
  Indikatoren des Charts. Neben jeder steht, wie viele Aktien sie allein erfüllen. Eine fertige Suche wird mit dem Regler
  angepasst und als eigene gespeichert.
- **Glocke:** meldet neue Treffer, auch bei geschlossenem Fenster. Jede eigene Suche hat sie von Anfang an. Sie ist ein
  Alarm wie jeder andere und steht auch in der Liste der Alarme.
- **Schmales Fenster** und Reiter in der Marktübersicht: Die Suchen werden zur Liste zum Aufklappen, der Chart steht
  unter den Treffern.

**Noch nicht mit einer echten Anmeldung geprüft:** wie lange es beim ersten Mal dauert, bis ein großer Index vollständig
ist, und ob comdirect für jede Aktie den Heimatmarkt liefert (sonst fehlt der Umsatz).

## Listen aus Finviz

Unter ⋯ → „Listen aus Finviz“ stehen weiter die gespeicherten Profile. Ein Profil übernimmt die Trefferliste eines
gespeicherten Finviz-Screeners von Hand oder rechnet dieselben Filter selbst. Die Filter stehen im Tooltip der Auswahl.

### Eigene Berechnung ohne Finviz

![Selbst berechneter Screener](../screenshots/screener-local-dark.png)

Das Bild stammt aus dem Oberflächentest mit erfundenen Unternehmen und Kursen.

**Bedienung:** Broker anmelden, im Screener das Profil **„S&P 500 · Rücksetzer (eigene
Berechnung)“** wählen, **Aktualisieren**. Mehr ist nicht nötig; es gibt keinen Browser-Schritt und
kein Einfügen. Die Statuszeile zeigt beim Lesen der Kurshistorien den Fortschritt und danach
Trefferzahl, „selbst berechnet“ und den Kurstag („Datenstand Tagesschluss …“).

Das Profil trägt dieselben fünf Filter wie das Finviz-Profil:

| Filtercode | Bedeutung | Berechnung |
|---|---|---|
| `idx_sp500` | S&P 500 | gesammelte Indexmitglieder der Marktübersicht |
| `ta_sma200_pa` | Kurs über SMA 200 | Schlusskurs über dem Mittel der letzten 200 Schlusskurse |
| `ta_rsi_os40` | RSI (14) unter 40 | RSI nach Wilder über 14 Tage (Ta4j) |
| `ta_change_d2` | Tagesverlust über 2 % | letzter Schlusskurs gegen den Schlusskurs davor |
| `sh_avgvol_o2000` | Ø Tagesvolumen über 2 Mio. Aktien | Mittel der letzten 63 Handelstage (3 Monate) an der Heimatbörse |

**Dauer:** Der erste Lauf liest für jedes Indexmitglied etwa 13 Monate Tageskurse (S&P 500: rund
500 Abrufe, einige Minuten). Die Kurse werden unter `~/.ai-trader/research/history/` abgelegt;
spätere Läufe lesen je Mitglied nur die letzten Tage nach. Innerhalb von 20 Minuten wird gar nicht
neu gelesen. Weichen nachgelesene ältere Tage von den gespeicherten ab (bereinigte Kurse nach
einem Split), wird die Historie dieses Werts vollständig neu geholt.

**Welcher Handelsplatz:** Gelesen wird der Handelsplatz der Heimatbörse, für US-Indizes also ein
Handelsplatz in USD (NYSE, Nasdaq). Das Volumen eines deutschen Handelsplatzes sagt für den
Volumenfilter nichts aus; bietet die Brokerverbindung für einen Wert nur solche Plätze, gilt der
Volumenfilter für ihn als nicht prüfbar.

**Was „nicht bewertbar“ heißt:** Ein Mitglied ist nur Treffer, wenn alle Filter mit vorhandenen
Zahlen erfüllt sind. Fehlen Kurse, ist die Historie für den SMA 200 zu kurz, enden die Kurse
Tage vor denen der übrigen Mitglieder oder fehlt das Heimatvolumen, wird das Mitglied in der
Statuszeile als nicht bewertbar genannt und weder als Treffer gezeigt noch stillschweigend
verworfen. Lassen sich weniger als 80 % der Mitglieder bewerten, schlägt der Lauf mit Begründung
fehl und der letzte gültige Stand bleibt stehen. Ohne Brokerverbindung wird aus den gespeicherten
Kursen gerechnet und das dazugesagt.

**Spalten:** Kurs, Veränderung, RSI (14), Abstand SMA 200 und Ø Volumen stehen direkt hinter dem
Unternehmen. Über **Spalten** kommen dazu: Abstand SMA 50 und SMA 20, SMA 200 gegenüber einem
Monat zuvor, Volumen, relatives Volumen, Verlust in ATR, Währung, Handelsplatz, Kursdatum, ISIN.
Die Reihenfolge ist „größter Tagesverlust zuerst“; nach Earnings lässt sich in der Liste per
Klick sortieren. comdirect liefert keinen US-Ticker: Kennt der Broker kein Symbol, steht in der
Spalte „Ticker“ die ISIN. Die Zuordnung zum comdirect-Instrument geschieht über die ISIN von selbst.

**Eigene Profile:** Profil → „Profil kopieren und Filter ändern …“ (zum Beispiel `ta_rsi_os30`)
oder, von einem Finviz-Profil aus, Profil → „Profil selbst berechnen (Kopie ohne Finviz)“.
Berechenbar sind:

| Code | Bedeutung |
|---|---|
| `idx_sp500`, `idx_ndx`, `idx_dji`, `idx_sp100`, `idx_dax`, `idx_mdax`, `idx_sdax`, `idx_tecdax`, `idx_estoxx50` | Index (genau einer ist nötig) |
| `ta_sma20_pa`, `ta_sma50_pb`, `ta_sma200_pa10` | Kurs über (`pa`) oder unter (`pb`) dem SMA 20/50/200, optional um mindestens n % |
| `ta_rsi_os40`, `ta_rsi_ob70` | RSI (14) unter oder über n |
| `ta_change_d2`, `ta_change_u3` | Tagesverlust oder Tagesgewinn über n % |
| `sh_avgvol_o2000`, `sh_curvol_o5000` | Ø Volumen (3 Monate) oder Tagesvolumen über (`o`) oder unter (`u`) n Tausend Aktien |
| `sh_relvol_o1.5` | relatives Volumen über oder unter n |
| `sh_price_o10` | Kurs über oder unter n |
| `x_sma200_up` | nur hier: SMA 200 liegt höher als einen Monat (21 Handelstage) zuvor |
| `x_atrloss_o2` | nur hier: Tagesverlust größer als n durchschnittliche Tagesspannen (ATR 14) |

Ein Profil mit einem anderen Filter (zum Beispiel Kennzahlen wie KGV) wird mit Nennung des Filters
abgelehnt; solche Filter gehen weiter nur über Finviz. Sortierungen: `change`, `-change`, `rsi`,
`-rsi`, `-volume`, `company`.

**Noch nicht am echten Zugang geprüft** (aus der Entwicklungsumgebung ist comdirect nicht
erreichbar; der erste Lauf in deiner angemeldeten Sitzung zeigt es):

- ob die Brokerverbindung für die S&P-500-Werte einen Handelsplatz in USD mit Volumen anbietet.
  Wenn nicht, meldet der Lauf genau das und übernimmt nichts;
- ob die Tageskerzen den laufenden Tag enthalten. Maßgeblich ist immer der letzte gelieferte
  Tag, der in der Statuszeile steht; nach US-Börsenschluss ist das der Schlusskurs;
- ob comdirect die Historie um Splits und Dividenden bereinigt;
- die Dauer des ersten Laufs mit rund 500 Abrufen.

### Bedienung mit Finviz

![Screener](../screenshots/screener-hits-dark.png)

Das Bild stammt aus dem Oberflächentest mit erfundenen Symbolen und Zahlen.

**Öffnen:** im Screener ⋯ → „Listen aus Finviz“, zurück ebenso.

**Nach Börsenschluss aktualisieren**

1. Oben das Profil wählen. Vorhanden ist „S&P 500 · Rücksetzer“. Der Tooltip nennt die aktiven
   Filter, die Ansicht und die Sortierung.
2. **Aktualisieren** drücken.
   - Ohne Finviz-Abonnement: Der Browser öffnet
     das Profil bei Finviz, im Trader erscheint „Tabelle einfügen“. Im Browser die Ergebnistabelle
     von der Kopfzeile bis zur letzten Zeile markieren und kopieren, im Trader „Aus Zwischenablage
     einfügen“ und „Übernehmen“. Bei mehreren Ergebnisseiten jede Seite nacheinander einfügen.
     Zeigt Finviz keine Treffer, das Häkchen „Der Screener zeigt aktuell keine Treffer“ setzen.
   - Mit Finviz Elite: einmalig unter Profil → „Finviz-Exportzugang …“ das Token eintragen. Es wird
     als Passwort eines KeePass-Eintrags gespeichert (Vorgabe „Finviz Elite“), nie in einer Datei;
     KeePass muss dafür unter Einstellungen → „Zugänge“ gekoppelt sein. Danach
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
[Zugangsdaten](../zugangsdaten.md)); die Tageskurse der eigenen Berechnung unter
`~/.ai-trader/research/history/<Markt>/<ISIN>.json`.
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
| `ai-trader-core` · `application/research/history` | `DailyHistory` (Tageskurse mit Volumen je ISIN, für alle Recherchefenster), `CachedDailyHistory` (einmal vollständig lesen, danach nachführen), `HomeMarket` (Heimatbörse) |
| `ai-trader-core` · `application/research/screener` · `IndexUniverses` | Indexcode eines Filters → gesammelte Indexmitglieder |
| `ai-trader-analysis` · `research/screener` | `LocalScreener` (die eigene Berechnung als zweiter `ScreenerPort`), `LocalFilter` (Filtercodes), `StockMetrics` (Kennzahlen über `IndicatorEngine`/Ta4j) |
| `ai-trader-adapter-finviz` · `screener` | `FinvizScreener` (Link, Filtertexte, Export), Leser für Tabelle und Earnings-Zelle |
| `ai-trader-adapter-finviz` · `shared` | für alle Finviz-Leser: `FinvizHttp` (einzige Netzstelle, mit Abrufbudget), `FinvizAccess`, `CopiedTable` (Tabelle nach Spaltenüberschrift), `FinvizNumbers` |
| `ai-trader-desktop` · `demo.ui.fx.research.screener` | `ScreenerFeature` (Einstieg), `ScreenerView`, `ScreenerDesk`, `JsonScreenerStore`, `FinvizAccessSettings`, `BrokerDailySource` und `JsonDailyHistoryStore` (Tageskurse über den Broker, Ablage) |

Andere Pakete erreichen die Profile und Läufe über `context.research().find(Screeners.class)`;
`Screeners.symbolOf(instrumentId, isin)` liefert den Ticker eines zugeordneten Instruments.
Tageskurse für viele Werte holt man über `context.research().find(DailyHistory.class)`, damit jede
Historie nur einmal beim Broker gelesen wird. `Screeners` führt mehrere Anbieter; welcher ein
Profil ausführt, sagt `Screeners.port(profile)`.

Regeln, die der Code durchsetzt:

- Ein Profil besteht aus Filtern, Ansicht und Sortierung. Die persönliche Preset-Nummer eines
  Finviz-Links wird nicht gespeichert.
- Bei einem Finviz-Profil stammen Treffermenge und Reihenfolge von Finviz; lokal wird nichts
  nachgefiltert. Bei der eigenen Berechnung ist ein Mitglied nur mit vollständig vorhandenen
  Zahlen ein Treffer; zu wenige bewertbare Mitglieder sind ein fehlgeschlagener Lauf.
- Nur vollständige Läufe werden neuer Stand. Gemeldete Treffer bei leerer Tabelle, fehlende Seiten
  oder „x von y“ lassen den letzten gültigen Stand stehen. Null Treffer gelten nur, wenn sie
  bestätigt sind.
- Jeder übernommene Lauf wird mit Rang und Zeitpunkt abgelegt und später nicht verändert.
- Berichtstermine: Originaltext bleibt erhalten, keine erfundene Uhrzeit, Zeitzone
  America/New_York. Ein Termin ohne eindeutig bestimmbares Jahr bleibt Rohtext ohne Countdown. Ein
  vergangener Termin wird nie als nächster Bericht ausgegeben.
