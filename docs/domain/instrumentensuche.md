# Instrumentensuche

Stand: 2026-12-30. Anlass: Die Suche nach „dax“ zeigte Cabka N.V., Daxor und Prime-Indizes, aber keinen DAX.

## Warum die falschen Treffer oben standen

Die Suche des Brokers (`simpleSearch`) antwortet mit einer nackten Liste von Kennungen. Zu jeder fragt die App die Angaben
(`instrument`) einzeln ab. Die Liste sagt nicht, wie gut ein Treffer passt; die App zeigte sie genau in dieser Reihenfolge
und zählte Treffer ohne Angaben nur in der Fußzeile.

Vergleich zweier Bildschirmfotos vom 2026-12-30: Der neue ProTrader im Web nennt zu „dax“ 21 Treffer, zuerst „GERMANY
DAX(TR)“. Die App nannte 20 und „4 Treffer ohne verfügbare Instrumentdetails“; alle sieben sichtbaren standen beim
ProTrader in derselben Reihenfolge hinter dem DAX. Der DAX stand also sehr wahrscheinlich in der Liste, nur kamen seine
Angaben nicht an. Warum, ist offen (siehe unten). Mit „846900“ öffnete die App ihn in derselben Nacht sofort.

## Was die App jetzt tut

`RankedInstrumentSearch` (Core, `application.search`) liegt vor der Brokersuche; jede Suche der App läuft darüber,
auch die der Berater, des Screeners und der Watchlist.

1. **Bekannte Werte direkt abrufen.** `InstrumentDirectory` kennt 5.869 Indizes, Aktien, Fonds, Rohstoffe und Währungen
   mit Kurznamen („DAX 40“, „VW“, „Telekom“, „AAPL“). Was gemeint sein kann (höchstens 8 Werte), wird gleichzeitig mit der
   Suche über die ISIN beim Broker abgerufen. Gezeigt wird nur, was der Broker kennt; erfunden wird nichts.
2. **Ordnen.** `InstrumentRanking` sortiert alle Treffer nach Übereinstimmung (`SearchFit`): Nummer, voller Name oder
   Kurzname, Name ohne Rechtsform, ganze Wörter, Wortanfänge, Text im Namen, Tippfehler. Bei gleicher Güte steht der
   bekanntere Wert vorn. Optionsscheine und Zertifikate stehen hinter dem Wert, nach dem sie heißen.
3. **Schreibweisen angleichen.** `SearchText`: Umlaute, Akzente, „E.ON“ und „eon“, Rechtsformen, „WKN 846900“,
   ISIN mit Leerzeichen.
4. **Treffer ohne Angaben ein zweites Mal abfragen.** Der Broker hat sie selbst genannt; eine leere oder abgelehnte erste
   Antwort gilt deshalb nicht als endgültig (`TbmxInstrumentSearchPort`).

Ein bekannter Wert, der langsam antwortet, hält die übrigen Treffer höchstens 2 Sekunden auf, ein einzelner Treffer ohne
Antwort höchstens 5 Sekunden. Laufende Abrufe werden nie abgebrochen, weil das die Verbindung kosten kann.

Im Demo-Modus ist das Verzeichnis leer: Dort sind alle Werte erfunden.

## Trefferliste

`InstrumentFinder` (Desktop, `demo.ui.fx.search`) ist die Suche hinter dem Feld in der Titelleiste und den Feldern in den
Fenstern. Beide verhalten sich gleich. Sie unterscheiden sich darin, was mit dem gewählten Treffer geschieht, und darin,
dass die Titelleiste auch das Programm selbst durchsucht (nächster Abschnitt).

- Gesucht wird nach einer kurzen Pause beim Tippen, ab zwei Zeichen. Enter sucht sofort.
- Über den Treffern stehen die Arten mit ihrer Anzahl (`HitTabs`, `HitKind`): Alle, Aktien, Indizes, Scheine, Fonds,
  Anleihen, Weitere, wie beim neuen ProTrader im Web. „Scheine“ sind Optionsscheine, Knock-outs und Zertifikate; beim
  ProTrader stecken sie unter „Weitere“. Eine Art ohne Treffer bleibt an ihrem Platz, ist aber grau. Die gewählte Art
  bleibt, während man weitertippt, und gilt bis zum Ende der Suche; gibt es gerade nichts davon, stehen alle da.
  ETFs stehen bei den Fonds; die App unterscheidet beide noch nicht.
- Bei jedem Treffer steht oben der Name, unter dem man den Wert kennt (`MarketOverview.commonName`), darunter Art, WKN und
  der Name beim Broker, falls er anders lautet. Ein Index heißt überall wie in der [Marktübersicht](../oberflaeche/marktuebersicht.md),
  und was der Broker in Großbuchstaben mit Kürzeln schreibt, wird lesbar (`PlainName`).
- Pfeiltasten wählen, Enter nimmt den markierten Treffer. Einen Treffer zu einem anderen Text als dem im Feld nimmt Enter
  nie.
- Enter vor den ersten Treffern sucht sofort und öffnet den Treffer von selbst, wenn kein Zweifel besteht
  (`MarketOverview.means`): bei einer WKN oder ISIN und bei einem Namen, unter dem alle dasselbe verstehen („dax“, „VW“,
  „Allianz“). „Porsche“ zeigt die Liste, weil zwei Aktien so heißen. Fehlt der DAX, wird seine gleichnamige Indikation
  (DE000GVEDAX4) nicht an seiner Stelle geöffnet.
- Ein Rechtsklick auf einen Treffer bietet in der Titelleiste das Menü, das ein Wert überall hat (`offerActions`): Alarm
  setzen, kaufen, auf die Watchlist, Berater fragen, ohne ihn erst zu öffnen. Escape schließt dann nur das Menü.
- Escape beendet die Suche.
- Unter der Liste steht nur etwas, wenn etwas fehlt: zu wie vielen Treffern der Broker keine Angaben liefert (welche,
  sagt der Tooltip) oder dass er mehr gefunden hat, als geladen wurden.

## Was das Programm selbst bietet

Die Suche in der Titelleiste findet außer Wertpapieren auch Fenster, Perspektiven, Befehle, die Seiten der Einstellungen
und aus der Trading-Schule Anleitungen, Lektionen und Begriffe. Niemand muss wissen, in welchem Menü etwas steht: „news“
öffnet die Nachrichten, „dunkel“ wechselt die Farben, „fenster nebeneinander“ ordnet die Fenster, „theta“ schlägt das
Lexikon auf, „wie kaufe ich“ zeigt die Anleitungen dazu.

- **Reihenfolge.** Heißt etwas genau so, wie getippt wurde, steht es ganz oben, höchstens drei Zeilen; ist ein Wertpapier
  zweifelsfrei gemeint („dax“), steht dieses noch davor. Alles Übrige aus dem Programm steht unter den Wertpapieren und
  gesammelt auf dem Reiter „Programm“. Was nur ähnlich klingt, erscheint erst, wenn es kein Wertpapier gibt.
- **Enter** nimmt wie immer die markierte Zeile. Vor den ersten Treffern gedrückt öffnet es ein Fenster oder einen Befehl
  nur, wenn der Name stimmt und kein Wertpapier gefunden wurde.
- **Langsamer Broker.** Nach 400 ms steht schon da, was im Programm genau so heißt, unmarkiert: Enter wartet weiter auf das
  Wertpapier, ein Klick oder die Pfeiltasten nehmen das Fenster. Alles andere wartet auf die Wertpapiere, damit keine
  Zeile unter der Maus wegrutscht.
- **Ohne Verbindung** findet die Suche weiterhin alles, was zum Programm gehört.

`ProgramSearch` (Core, `application.search`) fragt bei jedem Text alle angemeldeten `SearchProvider` und ordnet deren
`ProgramEntry`s: Titel, andere Wörter dafür, die Art („einstellungen“ zeigt alle Seiten) und zuletzt der beschreibende
Satz, dieser nur mit ganzen Wörtern. Verglichen wird mit `Words`, also ohne Endungen, mit ausgeschriebenen Umlauten und mit
Nachsicht bei Tippfehlern; so sucht auch die Trading-Schule.

| Einträge | Wer sie anmeldet |
|---|---|
| Fenster, Perspektiven, Befehle | `DeskEntries` aus `PanelAbout`, den offenen Perspektiven, `PerspectiveTemplates` und `DeskShortcuts` |
| Einstellungen | `SettingsPages.entries` aus `SettingsTopic` |
| Anleitungen, Lektionen, Begriffe | `SchoolEntries` aus der Bibliothek der Trading-Schule |

Ein neues Fenster und ein neuer Befehl sind damit von selbst zu finden, eine neue Seite der Einstellungen braucht ihre Zeile
in `SettingsTopic` (ein Test prüft das), und jedes Feature kann eigene Einträge anmelden, siehe
[Ein neues Fenster einhängen](../architecture/neue-fenster.md).

## Handelsplatz eines Treffers

Jeder Weg fragt dieselbe Regel (`Defaults`, `SelectionPolicy`, gespeichert in `defaults.json`):

1. der Platz, auf den man bei diesem Wertpapier schon von Hand gewechselt hat, auch im Chart,
2. der bevorzugte Handelsplatz aus Einstellungen › Handelsplatz,
3. „Automatisch“: der Vergleich der Plätze (unten),
4. wenn der nichts ergibt, die Regeln nach Art: bei einem Schein der Emittent, sonst Stuttgart, Aktie Frankfurt, Fonds Xetra,
5. der erste verfügbare Platz.

**Der Vergleich** (`application/venue`) kennt keinen Platz mit Namen. `VenueRanking` ist die Regel allein, ohne Fenster und ohne
Anbieter; `LiquidVenues` fragt dafür die Plätze:

| Wertpapier | Genommen wird |
|---|---|
| Optionsschein, Zertifikat | der Emittent: Er stellt den ganzen Tag Kurse, zählt aber keinen Handel. Stellt er gerade nichts und ein anderer Platz schon, dann der mit der engsten Spanne |
| alles andere | wo in den letzten 14 Kalendertagen ohne heute die meisten Stücke gehandelt wurden, für alle Plätze dieselben Tage |
| ohne gezählten Handel | wo Geld und Brief am engsten beieinander liegen |

- Alle Fenster vergleichen dieselben Plätze (`Defaults.chooseOpened`), eine US-Aktie öffnet sich also meist an Nasdaq oder NYSE.
  Nur eine Order beginnt an einem Platz in Euro (`Defaults.chooseForOrder`), denn dort kauft der Nutzer ohne Währungstausch.
- Verglichen wird nur, wenn der Nutzer ein Wertpapier öffnet. Das Ergebnis gilt für den Tag; laufende Kurse wechseln keinen Platz.
  Hat ein Platz nicht geantwortet, wird nach fünf Minuten beim nächsten Öffnen neu verglichen. Länger als 2,5 Sekunden wartet niemand.
- Ganze Listen (Screener, Depot) fragen nicht jeden Platz, für sie gelten Punkt 1, 2 und ab 4 (`Defaults.choose`).
- Was die Bank zu einem Platz nicht sagt, steht grau in der Liste („EMI: gerade keine Angaben“, „Emittent: Deine Bank liefert
  keinen Kurs“, `VenueGaps`). Plätze eines anderen Wertpapiers springen nie ein.
- Im Protokoll steht zu jedem Vergleich, was zur Wahl stand („Handelsplatz für …“), und zu jedem fehlenden Platz der Grund
  („Handelsplatz … fehlt: …“).

Hat der Nutzer den Platz ausdrücklich gewählt, etwa mit einem Doppelklick im Börsenplatz-Vergleich, gilt der, auch nach einem Neustart.

`TradingVenue` führt die Kennungen verschiedener Anbieter zusammen: Xetra heißt „ETR“ oder „XTR“, Stuttgart „STU“ oder
„STG“. Bis dahin passten die Regeln für Fonds und Optionsscheine nie auf die Kennungen von comdirect; diese Werte öffnen
jetzt an Xetra und in Stuttgart statt in Frankfurt. XTR, FRA, TDG und DUS sind bei comdirect gesehen, STG stammt aus der
Börsenliste des alten ProTrader.

## ISIN

Die Details des Brokers haben kein Feld für die ISIN. Bei Wertpapieren ist die Kennung die ISIN; der Adapter übernimmt sie,
wenn ihre Prüfziffer stimmt (`InstrumentMasterData.withIsinFromId`). Vorher waren die Spalte und der Filter „ISIN“ im
Suchfenster bei comdirect leer, und der ETF-Screener erkannte handelbare Fonds nicht wieder.

Im Titel eines Fensters steht nur ein kurzes Zeichen mit höchstens 6 Stellen (`InstrumentCode`): das Kürzel, sonst die WKN, sonst die ISIN
ohne Land, führende Nullen und Prüfziffer. Den DAX nennt das Programm „DAX“, die gleichnamige Indikation „GVEDAX“
(`InstrumentSearchPort.commonSign`). Intern und beim Kopieren gilt immer die volle ISIN.

## Verzeichnis ergänzen

`tools/known-instruments/curated.tsv` ist die von Hand geführte Liste (ISIN, Art, Bekanntheit, Name, Kurznamen).
`build_known_instruments.py` verbindet sie mit den mitgelieferten Indexmitgliedern und der Tickerliste von pytickersymbols
(MIT-Lizenz, liegt bei) zu `known-instruments.tsv` im Core. Die erzeugte Datei nicht von Hand ändern.
`InstrumentDirectoryTest` prüft, was bei rund 100 üblichen Suchtexten zuerst kommt; neue Fälle dort ergänzen.

## Nur mit echter Anmeldung prüfbar

- Öffnet „dax“ und Enter die 846900? Die Kennung hat comdirect schon beantwortet, zuletzt am 2026-12-30 bei „846900“.
- Warum liefert der Broker zu manchen Treffern keine Angaben? Jede Suche schreibt jetzt eine Zeile „Suche …“ ins Protokoll
  mit der Zahl der Treffer, der ergänzten Werte und dem Grund für jeden Treffer ohne Angaben: leere Antwort, abgelehnt
  (mit dem Text des Servers), Angaben zu einer anderen Kennung oder keine Antwort.
- Heißt Stuttgart bei comdirect wirklich „STG“?

## Tests

Core: `RankedInstrumentSearchTest`, `InstrumentDirectoryTest`, `SearchTextTest`, `HitKindTest`, `ProgramSearchTest`,
`SelectionPolicyTest`, `TradingVenueTest`.
Adapter: `TbmxInstrumentSearchPortTest`.
Desktop: `InstrumentFinderTest` (mit `AITRADER_FX_TEST=1`, echte Tastendrücke), `InstrumentTextTest`,
`JsonSelectionPolicyStoreTest`, `SettingsWindowTest`, `SettingsTopicTest`, `ProgramInTheSearchTest` (das ganze Programm).
