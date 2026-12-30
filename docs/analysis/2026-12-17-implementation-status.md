# Implementierungsstand AiTrader Web

Stand: 2026-12-17. Löst `2026-12-16-implementation-status.md` ab. Alle Änderungen dieses
Durchgangs sind mit synthetischen Daten getestet; ein Live-Test mit Bankverbindung steht aus
(Checkliste unten).

| Funktion | Stand | Test und Einschränkung |
| --- | --- | --- |
| Suche | Parallele, begrenzte Detailauflösung (max. 100 Treffer, 8 parallel), Cache, Meldung nicht auflösbarer Treffer, Symbol und CFI-Typ; Suchfenster nach Vorbild des Originals mit Chart-, Order- und Watchlist-Aktion, Hervorhebung, Kontextmenü | Adapter- und JavaFX-Navigationstest; Live-Test mit `DAX` offen. Details: `2026-12-17-instrument-search-followup.md` |
| Instrumentenauswahl | Gemeinsame Komponente `InstrumentPicker` in Chart, Order und Watchlist | JavaFX-Tests |
| Chart | Eigenes Paket `demo.ui.fx.chart`: Preis-/Zeitachse mit Sitzungstrennern, Kursmarke, Fadenkreuz mit Achsenlabels, OHLCV-Kopfzeile, Darstellungen Kerzen/OHLC-Balken/Linie/Stufen/Fläche/Punkte (wie Original), Preisachsen-Zoom, Shift-Zoom, vertikales Verschieben, Tastatur, Doppelklick-Reset; Optionsmenü (Darstellung, Volumen, Zeitraum, Intervall), Fenstertitel, gespeicherte Einstellungen, Zeitstempel der letzten Aktualisierung | Unit-Tests für Achsen/Viewport, Render-Test aller Darstellungen (PNG unter `ai-trader-desktop/build/chart-preview`); Live-Aktualisierung offen |
| Ordermaske | Orderticket: Geld/Brief übernehmen, Kauf/Verkauf, Kurswert ohne Kosten, verfügbares Guthaben, lokale Prüfung (`ReviewOrderDraft`) mit Hinweisen | Core- und JavaFX-Tests. Kosten und Orderaufgabe gesperrt (siehe Blocker) |
| Schutz | `TbmxReadOnlyGuard` blockiert `simpleCreateOrder`, `confirmOrder`, `changeOrder`, `cancelOrder` vor dem Senden | Unit-Test |
| Marktdaten | Gemeinsame Ticker-Abonnements je Topic (`TbmxSharedSubscriptions`) | Lokaler WebSocket-Test |
| Watchlist | Kontextmenü, Doppelklick/Enter öffnet Chart, Entf entfernt, farbige Veränderung, deutsche Zahlenformate; Hinzufügen aus der Suche; Datenverzeichnis per `-Daitrader.home` überschreibbar | JavaFX-Test (Suche → Watchlist) |
| Eigene Orders | Lesendes Panel „Orders“ mit Filtern, Ausführungsdetails und Live-Updates (2026-12-19, siehe `2026-12-19-own-orders.md`) | Synthetische Fixtures; Antwortschema vorläufig (Blocker 3) |
| Depot | Unverändert lesend | Positionsschema offen |

## Workspace-Umbau (Abend, Schritte 1–3 des Konzepts)

Umgesetzt nach `docs/architecture/workspace-and-commands.md`:

- Core-Paket `application.workspace`: `Workspace`/`WorkspaceState` (versioniert, thread-sicher),
  `WorkspaceConfiguration` (persistiert) getrennt vom Laufzeitzustand, `WorkspaceStore`-Port,
  Commands/Queries/Events, `WorkspaceCommandBus` auf eigenem Executor (nicht FX), Gruppen mit
  Echo-Unterdrückung, Verwerfen verspäteter Lookups, gemeinsame `Watchlists`.
- Desktop: `WorkspaceShell` (Explorer | Panel-Raster | Assistent/Order), `SidebarPane`
  (Breite, einklappbar, ausblendbar), `PanelHost`/`PanelFrame` (Abdocken in eigenes Fenster),
  `MarketExplorer` mit Rail (Watchlist, Suche, Depot; Branchen/Indizes/Screener/Verlauf
  deaktiviert bis Datenquelle), Panels Chart, Nachrichten (Instrumentfilter), Kurse, Depot,
  Orderticket rechts, Assistent-Platzhalter, `JsonWorkspaceStore` (Schema v1),
  Design-System (`aitrader.css` + `theme-metal.css`/`theme-dark.css`, Chart-Palette).
- Entfernt: `WindowManager`, `DesktopViews`, `DockPane`, `DockWidget`, `ViewId`, `WatchlistView`.
- Vorschau: `ai-trader-desktop/build/ui-preview/workspace-light.png` und `workspace-dark.png`
  (aus `WorkspaceShellTest`).

Offen aus dem Konzept: Schritt 4 (Hamburger-Menü ist umgestellt; Abdocken vorhanden;
Workspace-Speichern vorhanden), Schritt 5 `ToolCatalog`, Feinschliff Design-System,
Persistenz der Leistenbreiten beim Umschalten.

## Tool Windows, Perspektiven, Standardregeln (2026-12-18)

Der Workspace-Umbau vom Vorabend wurde durch das IntelliJ-Modell abgelöst; siehe
`docs/architecture/workspace-and-commands.md` §13. Umgesetzt: generisches Paket
`demo.ui.fx.toolwindow` (vier Slots, Drag-and-drop, Breiten/Anteile), Perspektiven als
Tabs mit Auto-Speichern (`perspectives.json`), globale Suche mit „Ergebnis zuerst“,
`SelectionPolicy` mit Typ-/Emittenten-/Perspektivenregeln und Chart-Standards
(`defaults.json`), Design-System mit Vektor-Icons und hell/dunkel, Textbereinigung.
Design-Vorschau: `gradlew :ai-trader-desktop:designPreview`. Screenshots der echten
Anwendung aus `PerspectiveShellTest`: `ai-trader-desktop/build/ui-preview/app-metal.png`,
`app-dark.png`.

Nachtrag (später am 2026-12-18): Das beim Umbau entfernte Fenstersystem der Mitte
(`DockWidget`/`DockPane` aus 38837b9: verschieben, einrasten, Größe ändern, abdocken,
maximieren, Fokus) ist wiederhergestellt und über `MovePanel`/`MaximizePanel`/
`FocusPanel`/`UndockPanel` steuerbar; Geometrie wird je Perspektive gespeichert. Das
Metalldesign ist Standardthema, die Uhr ist zurück. Neue Komponentenbibliothek
`demo.ui.fx.ui` mit einheitlichen Höhen und Icon-Buttons; `PanelFrame` ist in
`DockWidget` aufgegangen. Bestandsschutz-Prüfung: `WindowManager.openOrFocus` entspricht
`OpenPanel` (fokussiert Vorhandenes); die View-Liste des Hamburger-Menüs ist „Panel öffnen“.

Zweiter Nachtrag: Die doppelte Instanzverwaltung (Tool-Katalog mit String-Ids neben
`PanelFactory` mit `PanelKind`; `NewsTool`/`NewsPanel`, `PortfolioExplorer`/`PortfolioPanel`)
ist beseitigt. Es gibt ein Panelmodell mit Platzierung (vier Slots oder Mitte), eine
`PanelRegistry` je Perspektive, Umhängen derselben Instanz per `MoveTool` (Kopfzeilenknopf,
Menü „Anheften“, Rail-Drag auf die Mitte), Fokus statt Zweitinstanz für Einzelinstanz-Arten.
Nachweis: `PerspectiveShellTest` verschiebt das Nachrichten-Panel in die Mitte und zurück und
prüft die Node-Identität; Screenshot `build/ui-preview/app-metal-floating-news.png`.

Dritter Nachtrag: Theme-System. `ThemeManager` (Desktop) hält das aktive Thema, stylt jede
Scene (Hauptfenster, abgedockte Panels, Dialoge, Alerts) und schaltet zur Laufzeit ohne
Neuerzeugung der Views; Auswahl in den Einstellungen (Reiter „Darstellung“) und im Menü
„Darstellung“, gespeichert in den Benutzereinstellungen. Themes: **Metallic** (Standard,
unverändert) und **Dark** (modernisiertes Anthrazit nach der Palette aus dem Review:
Fläche #1B1E23, Fenster #252930, Kopfzeilen #30353D, Rahmen #3C424C, Schrift #E3E7ED/#989FAA,
Akzent #528BDB, Gewinn #35B88A, Verlust #E06464). Chart-Canvas und analoge Uhr folgen dem
Thema. Das helle „Web“-Thema ist entfernt. Screenshots: `build/ui-preview/app-metal.png`,
`app-dark.png`, `design-metal.png`, `design-dark.png`.

## Multi-Timeframe-Analyse und CI (2026-12-19)

Erste fachliche Erweiterung über klassische Trading-Desks hinaus: Modul `ai-trader-analysis`
mit `MultiTimeframeAnalysis` (siehe Architektur §13) und das Panel „Multi-Timeframe“ im
Desktop. Nachweis: `ai-trader-analysis` Unit-Tests, Render-Test
`MultiTimeframeChartRenderTest` (`build/ui-preview/timeframes-metal.png`, `-dark.png`),
`PerspectiveShellTest` mit der Vorlage „Analyse“ (`app-metal-analysis.png`,
`app-dark-analysis.png`). Der Vollbuild mit JavaFX-Tests und Smoke-Test läuft jetzt in
GitHub Actions bei jedem Push (`.github/workflows/build.yml`, Xvfb); lokal werden nur noch
gezielte Tests ausgeführt. Offen: Branchen- und Indexvergleich.

Nachtrag 2026-12-19: Die Zeiträume sind eine Zweierpotenz-Leiter 8J – 4J – 2J – 1J – 6M – 3M –
6W – 3W – 1½W – 1T. Die Zeitachse richtet sich am angeforderten Zeitraum aus, nicht an der
gelieferten Datenmenge: liefert der Anbieter nur fünf von acht Jahren, bleiben die linken
37,5 % leer, die fünf Jahre belegen die rechten 62,5 % (`TimeframeCoverage`). Der Tooltip
des Legendenknopfs nennt dann „Daten ab … · n % des Zeitraums“. Nachweis:
`MultiTimeframeAnalysisTest`, Bild `timeframes-hover-long-dark.png` (8J mit fünf Jahren Daten,
Achse 2019–2026).

Nachtrag 2026-12-22 (Kerzenraster): Wie der ProTrader zeichnet der Chart je Intervall eine Kerze;
Intervalle ohne Umsatz innerhalb eines Handelstages werden flach auf dem letzten Schlusskurs mit
Volumen 0 aufgefüllt (`CandleGrid`, Unit-Test), nie über Nacht und nie bei Tageskerzen. Ein
Umsatz in einer Füllkerze eröffnet sie neu mit seinem Kurs. Die indexbasierte Zeitachse läuft
damit gleichmäßig, Minutenkerzen stehen dicht an dicht.

Nachtrag 2026-12-22 (Handelsplatz-Vorwahl im Chart): Beim Öffnen eines Instruments wählt das
Handelsplatz-Dropdown des Charts sichtbar den ersten verfügbaren Platz der Liste XTR, TDG vor
(`SelectionPolicy.chartListing`, Einstellungen → Bevorzugter Handelsplatz → Chart, Checkbox und
Reihenfolge, `defaults.json`). Nur das Dropdown dieses Charts; die Gruppenauswahl, Orders und
andere Fenster behalten ihren Handelsplatz, eine Änderung von Hand bleibt bestehen, nichts wird
im Hintergrund umgeschaltet. Hintergrund: Auf FRA und DUS gibt es für viele Aktien nur wenige
Umsätze je Tag, durchgängige Kerzen mit Volumen liefern Xetra und Tradegate.

Nachtrag 2026-12-22, 23:20 Uhr (Messung mit echter Sitzung): Startargumente `--connect` und
`--select=<Suche>[:<Börse>,…]` (Börsenkennungen des Anbieters, z. B. FRA, XTR, TDG, DUS) öffnen nach
dem Verbinden je Handelsplatz ein Minutenchart des Tages, damit die Kursversorgung ohne Maus geprüft
werden kann. Beiersdorf 520000 auf FRA: der Server liefert für den ganzen Tag genau drei
Minuten-Aggregate (07:05Z, Vormittag, 19:15Z; lastAggregateEnd 19:15:59.999Z, expectedClose
19:10Z), der letzte Umsatz 75,96 um 19:15:41Z deckt sich damit. Die „einzelnen Kerzen“ auf FRA sind
also die Umsatzlage dieses Handelsplatzes, kein Verarbeitungsfehler; der Vergleich XTR/TDG/DUS steht
aus. Anbieterwerte wie 75,959999 sind binäre Artefakte; die OHLC-Zeile rundet auf höchstens vier
Nachkommastellen.

Nachtrag 2026-12-22 (Kursversorgung der Charts, P0): Befund im Code: Das TBMX-Abo
`aggregateHistory` ist ein Dauerabo mit Snapshot- und Delta-Frames, der Chart ersetzte bei jeder
Antwort die gesamte Kerzenliste; die Live-Kurse des Marktdatenstroms flossen nicht in die offene
Kerze; es gab keine Diagnose, ob und wie oft Aktualisierungen eintreffen; eine einzelne Kerze
füllte die ganze Plotbreite; die OHLC-Zeile rundete auf die Achsenschrittweite. Umsetzung:
`LiveCandles` (Analysis, rein, Unit-Test) faltet jeden Umsatz des Marktdatenstroms in die offene
Kerze (High/Low/Close, Volumen bleibt beim Server) oder eröffnet nach Intervallende die nächste
Kerze (Umsatzgröße als Volumen); die nächste Serverliste ersetzt alles, ältere oder zeitlose Kurse
ändern nichts (keine künstlichen Kerzen, kein doppeltes Volumen). `IntradayHistory` (Core,
Unit-Test) ergänzt für 1 s und 1 min die Serveraggregate um vollständige Umsatz-Buckets aus
`tickHistory` derselben Notierung und aktualisiert nur den letzten Bucket, wenn die Umsätze die
Server-OHLC bestätigen. Diagnose: Chart-Einstellungen → „Diagnose der Kursversorgung anzeigen“
zeigt Handelsplatz (Listing-Kennung), Kursart, Zeit des letzten Umsatzes und seinen Empfang,
Beginn der letzten Kerze und Ende des letzten Aggregats, Aggregatanzahl, Aktualisierungen der
Historie und der Kurse gesamt und je Minute; das Diagnoseprotokoll erhält je Abo die
Anfrageparameter (`aggregateHistory subscribed`, ohne Token) und je Antwort Anzahl, erste und
letzte Kerzenzeit (`aggregateHistory … update #n`, `History …`, `Quotes …`). Darstellung: Slot
höchstens 48 px, Körper höchstens 18 px, OHLC mit der Präzision der Kurse (mindestens zwei
Nachkommastellen), Sekunden auf Achse und Fadenkreuz bei 1 s. Offen (Abnahme mit echten
Daten): Vergleich mit dem Web-ProTrader bei Beiersdorf 520000 auf FRA, DUS, Xetra und Tradegate
anhand der Protokollzeilen; Umsatz-/Geld-/Brief-/Mittelkurs-Charts sind noch nicht vorgesehen.

Nachtrag 2026-12-22 (Durchsicht der Live-Kerzen, vier Befunde aus PR 137): `LiveSeries` (Analysis,
rein, Unit-Test) entscheidet jetzt, welcher der beiden Ströme neuer ist. Der gemerkte Umsatz wird
über eine neue Serverliste nur noch gelegt, soweit er sicher neuer ist: solange sich die offene
Kerze des Servers seit seinem Eintreffen nicht geändert hat, oder wenn er hinter dem letzten
Intervall oder außerhalb von High/Low der offenen Kerze liegt. Sonst gilt die Kerze des Servers;
ein Umsatz, der älter ist als der zuletzt gesehene, ändert nichts. `IntradayHistory` behält
Buckets, die eine frühere Antwort vollständig gezeigt hat, auch wenn das auf 2000 Umsätze begrenzte
Fenster weiterwandert; eine unbrauchbare Antwort verwirft sie wie bisher alle. Die Zeitstempel für
die Diagnosezeile werden auch bei ausgeblendeter Diagnose auf eine Minute begrenzt. Eröffnet ein
Umsatz eine Kerze, werden die Marker der eigenen Ausführungen neu gesetzt. Offen bleibt der
Live-Beleg, welcher Strom in einer angemeldeten Sitzung tatsächlich vorausläuft. Befund aus PR 142:
Eine Füllkerze wird nicht mehr an flachen Kursen ohne Volumen erraten, weil so auch echte Kerzen
aussehen (Index, Kurs ohne Stückzahl) und dann ihre Eröffnung verloren. Das Raster endet nie auf
einer Füllkerze; `LiveCandles.apply` behandelt die letzte Kerze nur auf ausdrückliche Angabe als
Füllkerze. Das Auffüllen liegt jetzt in `LiveSeries`.

Nachtrag 2026-12-28 (erster Lauf in der Handelszeit, DAX 1 s, Befund aus dem Diagnoseprotokoll):
Der Chart stand, weil drei Dinge zusammenkamen. (1) `aggregateHistory` mit 1 s ab Tagesbeginn
lieferte genau 4000 Aggregate, die ältesten des verfügbaren Bereichs (08:50:56Z bis 09:57:35Z bei
Abruf um 10:41:47Z), also nichts bis jetzt; die Lücke bis zu den Umsatz-Buckets füllte das Raster
flach. (2) Der Anbieter beantwortet einen für die Periode zu langen Zeitraum mit gröberen Kerzen
und sagt das nur über `lastAggregateEndTime` (Ende der letzten Kerze): belegt sind 5 min über
5,98 Tage als 15 min, 15 min über 10,02 Tage als 1 h, 1 min über 5,02 Tage als 15 min, 1 h über
21 Tage als 1 Tag. Der Zeitraum zählt vom Beginn bis jetzt, der bisherige Beginn um 0 Uhr lag
deshalb bei „5 Tage“ und „10 Tage“ über der Grenze. (3) Nach der ersten Antwort kam über Stunden
weder für `ticker` noch für `tickHistory` noch für `aggregateHistory` eine weitere; ob der Server
nicht schiebt oder ein Frame verworfen wird, zeigte das Protokoll nicht. Umsetzung:
`ChartRange.request(now, zone, period)` beginnt Sekundenkerzen 30 Minuten vor jetzt (Erneuerung
alle 20 Minuten) und mehrtägige Intraday-Zeiträume genau so viele Tage vor jetzt;
`TbmxHistoricalDataPort.delivered` erkennt die gelieferte Periode, das Chartfenster rechnet Raster,
Live-Kerze und Marker damit und nennt sie in der Statuszeile; `TbmxSharedSubscriptions` fragt einen
Strom, der nichts schiebt, abbricht oder vom Server beendet wird, erneut an (Kurse nach 10 s,
Umsätze nach 15 s, Kerzen nach 60 s, bei gleicher Antwort verdoppelt bis 1 bzw. 5 Minuten) und
gibt nur geänderte Antworten weiter. Diagnose ohne Nutzdaten: je Minute die Zahl der Datenframes
nach Art (`TBMX data frames in the last minute`), Ende eines Stroms durch den Server, Form eines
nicht anwendbaren Deltas. Offen: ob der Server schiebt (zeigt die Frame-Zeile im nächsten Lauf) und
die Grenzen der Zeiträume je Periode, die nur aus vier Beobachtungen stammen.

Nachtrag 2026-12-28 (letzter Stand ohne Verbindung): Ein Chartfenster, das nach dem Start auf die
Anmeldung wartet, zeigt statt „Wird geladen, sobald die Verbindung steht.“ die Kerzen, die es
zuletzt für dieses Instrument, diesen Zeitraum und diese Periode gezeigt hat. `ChartMemory` legt
sie je Chart als Datei unter `~/.ai-trader/chart-memory` ab (höchstens 5000 Kerzen, beim Trennen,
beim Schließen, beim Beenden und sonst höchstens alle 30 Sekunden; Dateien älter als 30 Tage
werden beim Start entfernt). Der alte Stand ist an der Statuszeile unten im Chart zu erkennen:
„Stand <Zeit der letzten Kerze> · nicht verbunden“, mit Datum, wenn die Kerze nicht von heute ist;
der Kopf nennt den Schluss der letzten Kerze ohne Veränderung zum Vortag. Nach dem Verbinden wird
der Zeitraum neu angefragt, die Kerzen bleiben bis zur Antwort stehen. Gibt es keinen gemerkten
Stand, bleibt der Wartetext. Eine Trennung im laufenden Betrieb führt nie zum Wartetext: das
Fenster behält sein Instrument und seine Kerzen. Der alte Java-ProTrader hält die Kerzen bei
einer Trennung ebenfalls im Speicher (`ChartManager` setzt die Historie nur bei neuem Instrument
oder neuer Periode zurück), legt aber nichts auf die Platte; nach einem Neustart begann er leer.

Nachtrag 2026-12-28 (Abend, nach Handelsschluss): Drei Anmeldungen im Abstand weniger Minuten
trafen abwechselnd zwei Server des Anbieters. Der eine liefert den aktuellen Ticker (DAX 26.454,58
vom 28.12. 17:50) und schiebt Änderungen, der andere hält den Ticker vom letzten Handelstag davor
(26.305,62 vom 23.12.) und schiebt nichts; das ist die „Sitzung ohne Push“. Ein paralleler
ProTrader ist dafür nicht nötig, eine neue Anmeldung kann den anderen Server treffen. Damit Kurse
auch auf dem alten Server stimmen, prüft `NewestTradeQuotes` (um die Kursquelle der ganzen
Oberfläche gelegt) einen Ticker, dessen letzter Umsatz älter als zwei Minuten ist, gegen den
neuesten Umsatz der Umsatzliste: ist der neuer, ist er der letzte Kurs; liegt er an einem späteren
Tag, gilt der alte Tickerkurs als Schluss davor, und Tageswerte sowie Geld und Brief des alten
Tages entfallen. Der Schlusskurs eines Index trägt als Größe das Volumen des ganzen Tages (DAX
11.025.045); die Volumenachse lässt eine Zahl aus, die mehr als das Hundertfache des 98. Perzentils
beträgt (`VolumeScale`), der Balken reicht bis oben und ist als abgeschnitten markiert, der Kopf
nennt den wahren Wert. Offen: den alten Server nach der Anmeldung erkennen und selbst neu verbinden.

Nachtrag 2026-12-28 (dritter Lauf, 1 Minute mit echten Daten): Das Kerzenbild bei 1 min stimmt.
Der Lauf traf aber wieder eine Sitzung, der der Anbieter nichts von selbst schickt (Protokoll: 18
Antworten, 0 Deltas je Minute; Ticker mit dem Schlusskurs vom 23.12., Minutenkerzen des Anbieters
endeten um 15:25, nur die Umsatzliste war aktuell). Daraus folgten drei Fehler im Chart, die jetzt
behoben sind. Erstens die Lücke zwischen dem Ende der Anbieterkerzen und dem Anfang des
Umsatzfensters (2000 Umsätze, beim DAX rund 33 Minuten): `IntradayHistory` fragt ein volles
Fenster, das nicht bis zur letzten Anbieterkerze zurückreicht, einmal je Chart breiter an (8000,
dann 32000 Umsätze), bis es anschließt oder der Anbieter nicht mehr liefert, und kehrt danach zum
üblichen Fenster zurück; die gezeigten Minuten bleiben. Ob der Anbieter mehr als 2000 Umsätze
liefert, ist ungeprüft; das Protokoll (`Trades ...: window of ...`) zeigt es beim nächsten Lauf.
Zweitens die stehende letzte Kerze: zusätzlich zum Fenster werden die neuesten 100 Umsätze als
eigene kleine Frage geführt, die ohne Push alle zwei bis drei Sekunden neu gestellt wird
(`TbmxTickHistoryPort`, kleine Fenster); was nach dem Fenster liegt, bewegt die laufende Kerze.
Der Kurs im Kopf nimmt den Schluss der letzten Kerze, wenn der Ticker dahinter zurückliegt.
Drittens die Trennung: ein Chart mit Kerzen bleibt stehen, ohne Meldung in der Fläche; seine
Statuszeile nennt „Nicht verbunden“ und den Stand. Nach der Wiederverbindung wird derselbe Zeitraum
neu angefragt, die Antwort bringt die fehlenden Kerzen. Offen: Ursache der Sitzung ohne Push (läuft
parallel ein ProTrader mit demselben Zugang?), Beleg der drei Punkte mit echten Daten.

Nachtrag 2026-12-28 (zweiter Lauf in der Handelszeit, Vergleich mit dem Web-ProTrader): In einer
frischen Sitzung schiebt der Server jede Sekunde eine neue Aggregatliste, auch für 5 min (Protokoll:
17 Antworten und 189 Deltas je Minute); das Schweigen vom Vormittag betraf eine Sitzung nach
automatischer Wiederverbindung, Ursache weiter offen, das Neuanfragen bleibt als Absicherung. Der
Web-ProTrader bietet je Zeitraum nur bestimmte Intervalle an und beginnt Tageszeiträume um 0 Uhr
des Tages: Heute 1 s bis 1 h, 3 Tage ab 5 min, 7 Tage ab 15 min, 14 Tage ab 1 h, 30 Tage und mehr
nur 1 Tag. `ChartRange` folgt dem jetzt (5 Tage ab 15 min, 10 Tage ab 1 h, Beginn wieder um 0 Uhr);
5 min über 4,99 Tage kamen als 15 min. In der Handelszeit ist `lastAggregateEndTime` schlicht
jetzt, die gelieferte Kerzenlänge wird deshalb zusätzlich am Raster der Kerzen erkannt (ab acht
Kerzen, alle auf dem gröberen Raster, keine zwei enger beieinander). 1 s zeigt beim DAX auch im
Web-ProTrader flache Striche, weil der Index höchstens einen Wert je Sekunde hat; flache Kerzen
nehmen ihre Farbe jetzt vom Schlusskurs davor. Vorgabe auf Wunsch von Angelo: jeder Chart beginnt
mit Heute und 1 Minute, auch ein wiederhergestellter; Zeitraum und Intervall werden weiter
gespeichert, aber vorerst nicht zurückgelesen. Offen: Beleg mit echten Daten bei 1 min, und warum
beim DAX (IX) benachbarte Sekunden gleiche Volumina tragen (kommt so vom Anbieter, ungeprüft).

Nachtrag 2026-12-20 (Zonenabstand): Der feste Abstand von 4 px beim Einrasten ist eine Einstellung
(Einstellungen → Fensterraster → „Abstand zwischen Fenstern“, 0 bis 32 px, `snap-layout.json`),
Standard 0 wie in FancyZones ohne Abstand; Overlay und `SnapPanel` nutzen denselben Wert.

Nachtrag 2026-12-20 (Fensterraster): Die zweite Maustaste ist beim Ziehen ein Umschalter wie bei
FancyZones (an, bleibt nach Loslassen, aus, wieder an), nicht mehr eine zu haltende Taste; ihr
Druck setzte zudem den Drag zurück und ihr Loslassen beendete ihn. Das Raster wuchs je
Layoutdurchlauf um die Strichbreite, weil die Zonenkästen als verwaltete Kinder auf ihre
bevorzugte Größe gebracht wurden; sie sind jetzt unverwaltet und allein aus der Fläche bemessen.
Zustandsautomat `SnapGesture` mit Unit-Test; Shell-Test prüft die Tastenfolge und die
Größenstabilität über mehrere Layoutdurchläufe.

Nachtrag 2026-12-20 (Chartfenster-Größe): Kopf- und Fußzeile des Charts (Zeitraum-Knöpfe,
Kerzenzähler, Pills, Perioden- und Handelsplatz-Chip, Werkzeuge) erzwangen eine Mindestbreite, die
den gesamten Chartinhalt breiter als seinen Fensterrahmen machte; der Inhalt stand links und rechts
über, nur die Titelleiste hatte die Rahmenbreite. Chart- und Multi-Timeframe-Ansicht haben jetzt
Mindestgröße 0, Kopf- und Fußzeile werden am Rand abgeschnitten (`Ui.clipToBounds`).

Nachtrag 2026-12-20 (Taskleiste): Die Mitte der Statusleiste zeigt jetzt alle frei beweglichen
Fenster der aktiven Perspektive dauerhaft (`WindowTaskbar`), nicht nur minimierte, mit vier dezent
markierten Zuständen aktiv/sichtbar/verdeckt/minimiert; Überdeckung ab 75 % aus Geometrie und
Z-Reihenfolge (`WindowOcclusion`, Unit-Test), Tooltip mit vollem Titel und Zustand, Klick fokussiert
oder stellt wieder her, stabile Reihenfolge. Shell-Test prüft Icons je Fenster, verdeckt/aktiv und
minimiert auf der CI.

Nachtrag 2026-12-20: Native Windows-Fensterverwaltung über FFM (Java 21 Preview) im neuen
Modul `ai-trader-adapter-windows`: Haupt- und abgedockte Fenster werden Standardfenster ohne
sichtbaren Rahmen und über die Verschiebeschleife von Windows bewegt, damit PowerToys
FancyZones und Windows Snap sie erkennen. Dazu das Modul `ai-trader-launcher` (Java 8) als
`Main-Class` von `AiTrader.jar`: findet Java 21, startet mit den Preview-Flags neu. Lokal
geprüft: Shell-Test auf Windows (Stage gebunden, Stile gesetzt, keine Größenänderung),
`AiTrader.jar --smoke-test` mit Java 8 als Start-JVM. Die FancyZones-Erkennung selbst
(Rechtsklick beim Ziehen) muss der Anwender mit seiner PowerToys-Installation bestätigen.

Nachtrag 2026-12-19: Fensterraster wie FancyZones: Titel ziehen plus zweite Maustaste zeigt
die Zonen, Loslassen rastet ein (`SnapPanel`); Vorlagen und eigenes Raster in den
Einstellungen, Wahl je Perspektive im Menü. Nachweis: `SnapLayoutTest`, `SnapSettingsTest`,
`PerspectiveShellTest` (synthetischer Drag mit zweiter Taste, `app-metal-snap-zones.png`).

Nachtrag 2026-12-19: Jede explizite Chart-Öffnung (Watchlist, Suche, globale Suche,
Index-Browser, Finder, Depot) öffnet ein eigenes, unabhängiges Chartfenster
(`OpenInstrumentPanel(CHART, …)`, eigenes Instrument je Fenster unter
`PanelState.selectionGroup()`, persistiert); offene Charts und Gruppe A bleiben unverändert.
Nachweis: `PanelInstrumentTest`, `PerspectiveShellTest`.

Nachtrag 2026-12-19: Schnellzugriffsleiste in der Mitte der Chartleiste: Indikator-Pillen im
Chartmodus (Klick aus/ein, Rechtsklick Farbe und Parameter, × entfernen; Zustand in den
Chart-Einstellungen), Ebenen-Pillen im Analysemodus. Nachweis: `IndicatorQuickBarTest`
(`chart-quick-bar-dark.png`), `JsonWorkspaceStoreTest`, `MultiTimeframeLegendTest`.

Nachtrag 2026-12-19: Der Analysemodus blendet Referenzwerte ein (SMA 50/200, optional
20/38/100, Golden/Death Cross, 52-Wochen-Marken, Höchstkurs der Historie, YTD, RSI, ATR, ADX,
relatives Volumen, Unterstützungs- und Widerstandszonen), berechnet UI-unabhängig in
`ReferenceAnalysis` (Architektur §13). Nachweis: `ReferenceAnalysisTest` (Durchschnitte,
Cross-Erkennung, Zonen, kurze Historien), `MultiTimeframeChartRenderTest`
(`timeframes-dark.png`, `timeframes-reference-relative-dark.png`), Shell-Test (Kennzahlenzeile).
Offen: relative Stärke gegen Index oder Branche.

Nachtrag 2026-12-19: Die Multi-Timeframe-Analyse ist jetzt ein Modus jedes Chartfensters:
Umschalter „Analyse“ rechts in der Titelleiste (`ToggleSwitch`), Zustand je Fenster in den
Chart-Einstellungen gespeichert, Chart-Einstellungen bleiben beim Zurückschalten erhalten. Der
eigene Paneltyp wird nicht mehr angeboten, gespeicherte Panels dieser Art öffnen weiterhin.
Nachweis: `WorkspaceCommandBusTest`, `JsonWorkspaceStoreTest`, `PerspectiveShellTest`
(Umschalten in beide Richtungen, `app-metal-analysis.png`).

Nachtrag 2026-12-19: Zeiträume und Farben sind einstellbar (Zahnrad im Panel → „Zeiträume und
Farben …“ oder Einstellungen → Multi-Timeframe), Standard ist die eingebaute Leiter;
gespeichert in `timeframes.json`, gilt sofort für alle offenen Panels. Legendeneinträge blenden
die Linie per Klick aus und dimmen sich, ein weiterer Klick zeigt sie wieder. Nachweis:
`TimeframePreferencesTest`, `TimeframeSettingsTest`, `TimeframePreferencesRenderTest`
(`timeframe-settings-metal.png`, `-dark.png`, `timeframes-custom-dark.png`). Die Legende hat
zudem ein „+“ (abgeschaltete Zeiträume hinzufügen, Dialog) und je Eintrag ein
Rechtsklick-Menü (Zeitraum tauschen, Farbe aus Vorgaben oder frei, Standardfarbe, Ausblenden,
Entfernen); Nachweis `MultiTimeframeLegendTest` (`timeframes-legend-dark.png`).

## Blocker

1. **Kostenschätzung (`costs`)**: Erlaubte Werte für `type`, `mode`, `expiry` und die
   Antwortstruktur sind unbekannt. Das Web-Bundle ist ohne Anmeldung nicht mehr abrufbar
   (Index 401, altes Bundle 404). Es werden keine geratenen Werte an den Broker gesendet.
   Nächster Schritt: In angemeldeter Websitzung eine Kostenvorschau öffnen und den
   `costs`-Request (Parameter ohne Konto-/Betragsdaten) dokumentieren.
2. **Handelsmöglichkeiten (`createCaps`, `tradeExchanges`)**: Request-Parameter und Schema
   unbekannt. Fachmodell und Ordermaske sind vorbereitet (siehe
   [Orderformen](../domain/order-forms.md)); der comdirect-Adapter meldet die Fähigkeiten bis
   zur Bestätigung ehrlich als unbekannt und bietet nur die ungeprüften Basistypen an.
3. **Orderbuch**: Struktur einer nichtleeren `orders`-Antwort fehlt; die Ansicht liest die
   Felder aus der Web-Analyse vorläufig und lässt Fehlendes leer. `--inspect-account-schema`
   erfasst `orders` bereits anonymisiert; benötigt mindestens eine offene oder ausgeführte Order.
4. **Depotpositionen**: Struktur nichtleerer `positions` fehlt (gleicher Probe).

## Gemeinsame Bedienkonzepte

Im ursprünglichen AiTrader existierten weder eigene Order- noch Watchlist-Fenster
(nur Menüeinträge bzw. `TODO: ORDER widget instrument support`). Das Depotfenster kapselte
ein Herstellertabellenmodell und ist nicht übertragbar. Übernommen wurden Suchfenster,
Chart-Darstellungen, Chart-Optionsmenü, Zoom-/Pan-Konzept und Fenstertitel.

## Live-Checkliste

1. Anmelden, Suche `DAX`: Trefferzahl, Hinweis auf Treffer ohne Details, Tooltip-Kennungen.
2. Suchtreffer → 📈: Chart lädt, Statuszeile zeigt „zuletzt HH:mm:ss“; während der
   Handelszeit muss der Zeitstempel fortlaufend wechseln.
3. Alle Zeiträume/Intervalle über das Optionsmenü durchschalten.
4. Suchtreffer → 📋: Orderticket zeigt Geld/Brief; Brief übernehmen; Kurswert und Guthaben.
5. Suchtreffer → ☆: Eintrag erscheint in der Watchlist; gleiche Aktie im Orderticket
   öffnen – es darf nur ein Ticker-Abonnement entstehen.
6. Beenden über das Fenster: Prozess muss ohne Verzögerung enden.

## Smoke-Test-Beendigung

Nicht reproduzierbar: `build` + `--smoke-test` endet nach 15 s mit Exit-Code 0. Alle
Hintergrund-Threads sind Daemon-Threads, ausgenommen `watchlist-storage` (beendet sich nach
dem letzten Schreibvorgang beim Schließen der Watchlist).

## Technische Indikatoren (2026-12-19)

Ta4j 0.18 in `ai-trader-analysis` hinter `IndicatorEngine` (siehe Architektur §13): SMA, EMA,
Bollinger, Supertrend, RSI, MACD, ATR, ADX, OBV; Auswahl über einen Icon-Button mit
durchsuchbarem Popup, mehrere gleichzeitig, parametrisierbar, entfernbar; Speicherung in der
Chartkonfiguration je Panel. Nachweise: `Ta4jIndicatorEngineTest` (Handrechnung SMA,
Wertebereiche, OBV-Akkumulation, MACD-Histogramm, Rundreise der Einstellungen),
`IndicatorRenderTest` (`build/ui-preview/indicators-metal.png`, `indicators-dark.png`,
`indicator-popup-dark.png`), Persistenz in `JsonWorkspaceStoreTest`, Command in
`WorkspaceCommandBusTest`. Offen: zusätzliche Historie für den Vorlauf anfordern (derzeit
werden die ersten Kerzen des geladenen Zeitraums ausgeblendet), Indikatoren im
Multi-Timeframe-Chart, Screener auf Basis von `IndicatorResult.latest`.

### Indikatorenkatalog vervollständigt (Ticket #4)

Abgleich mit dem `IndicatorManager` des früheren ProTraders (Miguel0888/AiTrader). Neu, alle über
das bestehende Such-Popup (deutsch und englisch durchsuchbar), parametrisierbar und persistiert:

| Im Chart | Eigener Bereich |
|---|---|
| WMA, Envelopes (Hüllkurven, Abstand in %), Highest, Lowest, Parabolic SAR (als Punkte), Gewichteter Schlusskurs (WTC) | Stochastik schnell (FSTOC) und langsam (SSTOC) mit %K/%D, CCI, Aroon Up/Down, Momentum, ROC (Balken), Williams %R, DMI (DX, +DI, -DI), Standardabweichung, Historische Volatilität (SHV, in %), A/D-Linie, A/D-Oszillator |

Standardparameter folgen dem ProTrader (z. B. Stochastik 10, Williams %R 10, Aroon 25, ROC 12,
SAR 0,02/0,2). Ta4j liefert WMA, Highest/Lowest, SAR, CCI, Aroon, ROC, DX und
Standardabweichung; Stochastik, Williams %R, Momentum, SHV, A/D-Linie, A/D-Oszillator und WTC
rechnet `IndicatorMath` selbst, weil Ta4j sie nicht hat oder bei Kerzen ohne Spanne durch null
teilt (der Wert wird dann fortgeschrieben, unendliche Werte werden zu Lücken). Nicht übernommen:
DSMA (zwei SMA lassen sich kombinieren), Volumen (im Chart vorhanden), Trade Circles (Ticket
#18).

Nachgezogen am 2026-12-28:

- **Pivot-Punkte (PPT)** im Chart: P, R1, S1, R2, S2 aus Hoch, Tief und Schluss des Handelstags
  davor (`P = (H + L + C) / 3`, `R1 = 2P - L`, `S1 = 2P - H`, `R2 = P + (H - L)`,
  `S2 = P - (H - L)`), als Stufen je Tag. Ein Chart von heute enthält den Vortag nicht: das
  Chartfenster lädt dafür einmal je Instrument zwei Wochen Tageskerzen und reicht sie über
  `IndicatorContext` an die Berechnung. Der laufende Tag verändert seine eigenen Linien nie. Die
  Kursskala richtet sich weiter nach den Kerzen; eine Linie außerhalb erscheint erst, wenn der
  Kurs in ihre Nähe kommt. Der Tag wird in der Zeitzone des Rechners bestimmt.
- **TDI** wie im ProTrader ist der Trend Detection Index (Standard 20): TD ist die Summe des
  Momentums über die Periode, TDI ist `|TD|` minus das absolute Momentum der Periode davor.
  TDI über null heißt Trend, das Vorzeichen von TD gibt die Richtung; die Markierung steht oben
  bei Aufwärts- und unten bei Abwärtstrend und bleibt stehen, solange kein neuer Trend beginnt.
- **Traders Dynamic Index (TDYN)**, den der ProTrader nicht hat: RSI 13, Kurslinie (Schnitt
  über 2), Signallinie (über 7), Marktbasis (über 34) und Bänder mit 1,6185 Abweichungen.
Nachweise: `ExtendedIndicatorsTest` (Handrechnungen, Vorlauf und Wertebereich für jeden Typ,
flache Kerzen, Rundreise der Einstellungen, Suche), `IndicatorRenderTest`
(`indicators-extended-metal.png`, `indicators-extended-dark.png`).

## Comdirect-Informer-Datenerhebung über GraalPy (2026-12-19)

Machbarkeit nachgewiesen: GraalPy 24.2.1 auf JDK 21 (keine Java-25-Migration nötig) führt die
Stock-Collector-Skripte unverändert aus; 35 Originaltests grün, Live-DAX 40/40 in 15,5 s,
Live-Katalog 128 Indizes in 205 s. Grenzen: `subprocess` mit `sys.executable` steht eingebettet
nicht zur Verfügung (betrifft nur drei Tests des Vergleichsskripts), `jsonschema`
(`validate_json.py`) ist kein Teil der Stdlib und wurde nicht übernommen; die Validierung
erfolgt in Java über Records und Statuswerte. Erster Kontextstart ~5–10 s (Entpacken der
GraalPy-Ressourcen in `%LOCALAPPDATA%/org.graalvm.polyglot`). Siehe Architektur §13.

## Wertpapierinformationen, Analysten und Derivate-Finder (2026-12-19)

Erweiterung der Informer-Anbindung über dieselbe Playwright-Infrastruktur; Architektur §13
„Wertpapierinformationen und Derivate-Finder“, Bedienung mit Bildern in
`docs/informer-guide.md`. Befund der Seitenanalyse (2026-12-19, ohne Anmeldung): Portrait,
Stammdaten, Jahresbilanz (fünf Jahre) und Dividendenhistorie sind öffentlich und serverseitig
gerendert; Bilanzprognose (KGV/KBV/KUV-Schätzungen) und Analystenbewertungen sind nur für
Kunden (Umleitung auf das Login). Beide Finder sind öffentlich und zustandslos per GET-URL
ausführbar (`OFFSET`-Paginierung mit 20 Zeilen, `SORT`/`SORTDIR`, Basiswert-Autocomplete
`Name|ID_NOTATION`); der Zertifikatefinder hat elf Typen mit je eigenem Formular (Hebel,
Index, Basket, Discount, Aktienanleihen, Bandbreite, Outperformance, Express, Bonus,
Kapitalschutz); Turbo und Faktor gibt es bei comdirect nicht als eigene Typen, sie fallen unter
„Hebel (Knock-Out)“.

Live nachgewiesen (2026-12-19): SAP-Fundamentaldaten in 3,8 s (23 Kennzahlen × 5 Jahre,
22 Dividendenjahre, KGVe/DIVe, Marktkapitalisierung, Portrait), Optionsscheinsuche DAX-Calls
BNP Paribas Hebel > 10 (607 Treffer, 31 Seiten, Seite 2 verschieden, Sortierschlüssel für
11 Spalten), Knock-outs auf SAP (ca. 6.000 Treffer, Kriterienzeile bestätigt den Basiswert),
Basiswert per Name und per ISIN aufgelöst. Nicht live geprüft: die Kundenseiten
(Bilanzprognose, Analystenbewertung), weil dafür eine echte Anmeldung nötig ist. Der Leser
nutzt die Websitzung des Broker-Logins, interpretiert die Tabellen generisch (Datum/Haus/
Bewertung/Kursziel, Kaufen/Halten/Verkaufen-Zähler) und bewahrt jede Tabelle wörtlich; bei
der nächsten angemeldeten Sitzung zeigt das Panel „Analysten“ bzw. „Prognose“, was comdirect
liefert, und meldet eine abgelaufene Sitzung statt Daten zu erfinden.

Nachtrag 2026-12-19: Finder-Panels führen mehrere Suchen als Reiter („+“), zeigen Kurs und
Übernahme des Basiswerts (Chart, Watchlist) und speichern Standardkriterien je Finder und
Typ (`finder-defaults.json`, Einstellungen → Derivate-Finder). Nachweis: `FinderDefaultsTest`.
Nachtrag 2026-12-30: Beide Fenster sind neu gebaut, siehe
[Optionsscheine und Zertifikate finden](../oberflaeche/derivate-finden.md).

Datenhaltung: je Erhebung ein JSON-Snapshot unter `informer/fundamentals/<ISIN>/` und
`informer/analysts/<ISIN>/` (Zeitstempel, Quelle, Verfügbarkeit, Sitzung, Originaltexte);
automatische Aktualisierung beim Anzeigen ab n Tagen (Einstellungen, Standard 7, 0 = manuell),
keine Doppelabrufe; Suchergebnisse der Finder bleiben nur im Speicher (letztes Ergebnis je
Finder). Offen: Extraktion weiterer öffentlicher Seiten (Kennzahlen-Tab mit
Performance/Volatilität/Beta), Screener auf Basis von `FundamentalFigure.baseValue`, CSV-Export
der Trefferliste, Auswahl der Spalten (`COLUMN=`), Datum-Eingabe für „Eigener Zeitraum“ als
Datepicker.

## Sitzungs-Keep-alive (2026-12-19)

Das Diagnoseprotokoll zeigte den Abbruch nach 10:40 min als „WebSocket closed by peer, code
1000, reason 'Session closed by User'“ bei weiterhin beantworteten Heartbeats: comdirect lässt
die Websitzung nach etwa zehn Minuten ohne authentifizierte HTTP-Anfrage auslaufen, die
WebSocket-Echos zählen nicht. Da der Anmelde-Browser nach dem Login geschlossen wird, fehlt die
Seite, die die Sitzung sonst frisch hält. `SessionKeepAlive` (adapter-comdirect) sendet nun
nach dem Login alle n Minuten (Standard 4, Einstellungen → Anmeldung → Verbindung, 1–9) ein
authentifiziertes GET der ProTrader-Seite mit den Sitzungscookies, protokolliert Statuscode und
Dauer (nie Cookies) und erkennt eine Umleitung zur Anmeldung als verlorene Sitzung. Der
originale Java-Client pingte seinen XTP-Socket alle 30 s; das ist auf den WebSocket nicht
übertragbar. Ob die Seitenanfrage die Sitzung tatsächlich verlängert, zeigt das Protokoll der
nächsten Sitzung („Session keep-alive HTTP 200“ und keine Trennung nach zehn Minuten); falls
nicht, ist der nächste Kandidat die Anfrage, die die ProTrader-Seite selbst periodisch sendet.

## Wiederverbindung (2026-12-19, Ticket #13)

Trennungsursachen werden unterschieden (Benutzer, Transport, Anmeldung abgelaufen, Serverende).
Nur Transportfehler werden automatisch mit der bestehenden Anmeldung wiederaufgenommen
(5 Versuche, 2–60 s); währenddessen bleiben die Daten abgeblendet als veraltet sichtbar, danach
abonnieren die Ansichten genau einmal neu. Alles andere verlangt eine neue Anmeldung durch den
Benutzer. Der lesende Praxistest über mehrere Stunden steht aus. Details und Testprotokoll:
`docs/architecture/session-recovery.md`.

## Verbindungsdiagnose (2026-12-19)

Die TBMX-Sitzung bricht im Betrieb nach einiger Zeit ab, Ursache noch offen. Ohne das
Verbindungsverhalten zu ändern, wurde Diagnose ergänzt: Der Verbindungsindikator in der
Statusleiste zeigt „Verbunden · hh:mm:ss“ mit laufender Sitzungsdauer und nach einem Abbruch
„Getrennt · hh:mm:ss“ mit eingefrorener Dauer (Reset erst beim nächsten Verbindungsaufbau).
Das Protokoll `~/.ai-trader/logs/aitrader-0.log` (rotierend, `DiagnosticLog`) enthält je
Sitzung Öffnen, Handshake-Dauer, jeden Heartbeat mit Antwortzeit, Close-Code und -Grund des
WebSockets, Transportfehler sowie Anzahl, Typ und Zeitpunkt der letzten gesendeten und
empfangenen Nachricht (`TbmxConnectionLog`; nur der erste Token einer Nachricht, keine
Zugangsdaten, Header oder Inhalte) und die Zustandswechsel des `ConnectionController` mit
Dauer. Auswertung: Tritt der Abbruch immer nach derselben Dauer auf (festes Timeout), nach
einem unbeantworteten Heartbeat (Transport) oder mit einem bestimmten Close-Code (Session
serverseitig beendet, z. B. fehlender Refresh)?
