# Workspace, Commands und KI-Bedienbarkeit

Stand: 2026-12-18. Konzept für das UI-Refactoring der JavaFX-Anwendung und die
spätere KI-Anbindung. Abschnitte 2 und 3 wurden am 2026-12-18 durch das Tool-Window- und
Perspektivenmodell (Abschnitt 13) ersetzt; Abschnitte 4–9 gelten weiterhin.

Ergänzt `target-architecture.md` (Module), `workspaces.md` (Farbgruppen des WebTraders)
und `desktop-first.md` (JavaFX zuerst, Java 21). Diese Entscheidungen bleiben bestehen.

## 1. Ziel

AiTrader soll vom Benutzer und von einer KI gleichwertig bedienbar sein. Dafür wird die
Anwendung um das ausgewählte Instrument herum organisiert und jede relevante
Benutzeraktion als UI-unabhängiger Command bzw. jede Information als Query modelliert.
JavaFX, der integrierte Chat, ein MCP-Server und die spätere React-MCP-App rufen
dieselben Commands auf und lesen denselben Workspace-Zustand.

Drei Clients müssen durch dasselbe Modell bedient werden:

| Client | KI-Anbieter | Chat-Seitenleiste | Workspace-Instanz |
|---|---|---|---|
| JavaFX-Desktop | integriert: Ollama, OpenRouter, OpenAI-kompatibel | ja, rechts | eine pro Prozess |
| Externer Assistent (ChatGPT/Claude) steuert den Desktop | extern über MCP | nein (Desktop zeigt nur an) | dieselbe wie Desktop |
| React-MCP-App (ChatGPT-Plugin) | ChatGPT selbst | nein | eine pro ChatGPT-Sitzung, ohne JavaFX |

Folgerung: Der Workspace-Zustand und die Commands dürfen nicht in `ai-trader-desktop`
liegen und keine JavaFX-Typen verwenden. Sie gehören in den Core.

## 2. Layout der Desktop-Anwendung

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ ☰  AiTrader   [ Instrument suchen … ]            Workspace ▾   Uhr   _ □ ✕   │  Titelleiste (bestehend)
├──┬─────────────┬───────────────────────────────────────────┬─────────────────┤
│★ │ Watchlist   │  SAP SE · XETRA · EUR            184,50 € │ KI-Assistent  ▸ │
│🔍│ ───────────│  ┌─────────────────────────────────────┐   │                 │
│📈│ SAP  +1,24 │  │ Chart (CandleChart)                 │   │ Chatverlauf     │
│🏭│ Siemens…   │  │ Zeitraum · Intervall · Darstellung  │   │                 │
│💼│            │  └─────────────────────────────────────┘   │ ───────────── │
│  │            │  Nachrichten zum Instrument                │ Order-Ticket    │
│  │            │  14:35 Quartalszahlen …                    │ (optional)      │
├──┴─────────────┴───────────────────────────────────────────┴─────────────────┤
│ Konto · Positionswert · Guthaben                                 ● Verbunden │  Statusleiste (bestehend)
└──────────────────────────────────────────────────────────────────────────────┘
```

| Bereich | Inhalt | Verhalten |
|---|---|---|
| Titelleiste | bestehende `MainWindow`-Leiste: Hamburger, globale Suche, Uhr, Fensterknöpfe; die sechs View-Buttons entfallen zugunsten eines Workspace-Wählers | unverändert übernommen |
| Market Explorer (links) | Icon-Leiste (Rail) + Inhalt: Watchlists, Suche, Depot; später Branchen, Indizes, Screener, Verlauf | Breite per `SplitPane`-Divider, einklappbar auf die Rail, ganz ausblendbar (`Strg+B`) |
| Arbeitsfläche (Mitte) | ein oder mehrere Panels in einem Raster; Standard: Chart oben, Instrumentnachrichten unten | Panels können in ein eigenes `Stage` abgedockt werden (Mehrmonitor) |
| Rechte Seitenleiste | KI-Assistent (Chat); darunter oder als Tab das Orderticket | Breite veränderbar, einklappbar, ausblendbar (`Strg+J`); bis zur KI-Anbindung zeigt der Chat einen Platzhalter mit Hinweis |
| Statusleiste | bestehende `FxStatusBar` | unverändert |

Keine frei überlappenden internen Fenster mehr. `DockPane` (absolute Positionierung,
Kaskade) entfällt als Standard. `DockWidget` bleibt als Rahmen eines Panels erhalten
(Titel, Aktionsleiste, Optionsmenü ▼, Aktualisieren ↻, Abdocken ↗, Schließen ✕); seine
Drag-/Resize-Logik innerhalb des `DockPane` wird nicht mehr verwendet.

### Workspaces

Ein Workspace ist eine gespeicherte Anordnung: Explorer-Modus, Panels im Raster, rechte
Leiste, Gruppenverknüpfung. Vordefiniert (analog zu den drei WebTrader-Layouts in
`workspaces.md`):

| Workspace | Panels |
|---|---|
| Analyse | Chart, Nachrichten zum Instrument |
| Trading | Chart, Kursübersicht, Orderticket rechts |
| Depot | Depot, Orders (sobald verfügbar), Chart |

Später: Multi-Chart-Workspace mit mehreren Chart-Panels (Multi-Timeframe), siehe §9.

## 3. Komponentenstruktur (Desktop)

```
demo.ui.fx
├── shell/
│   ├── WorkspaceShell          BorderPane: Titelleiste, SplitPane(Explorer | Area | Side), Statusleiste
│   ├── SidebarPane             einklappbarer Container mit Rail; für links und rechts
│   └── PanelHost               Raster der Panels, Abdocken, Fokus
├── explorer/
│   ├── MarketExplorer          Rail + Content, schaltet Explorer-Modi um
│   ├── ExplorerView            Interface: Node content(), ExplorerMode mode(), close()
│   ├── WatchlistExplorer       aus WatchlistView (Tabelle + Kurse), Auswahl → Command
│   ├── SearchExplorer          aus InstrumentSearchView (Treffertabelle), Auswahl → Command
│   └── PortfolioExplorer       aus PortfolioView
├── panel/
│   ├── WorkspacePanel          Interface: Node content(), PanelKind kind(), optionsMenu(), titleProperty(), close()
│   ├── ChartPanel              aus HistoricalChartView; reagiert auf Gruppenauswahl
│   ├── NewsPanel               zeigt StoriesView; „Dieser Wert“ folgt dem Instrument der Gruppe
│   ├── QuotePanel              Kursübersicht (Last, Bid, Ask, Tagesdaten) für die Gruppe
│   ├── OrderPanel              aus OrderPreparationView; übernimmt Gruppenauswahl
│   └── PortfolioPanel          aus PortfolioView
├── assistant/
│   └── AssistantPane           Chat-Seitenleiste (Platzhalter bis §8)
└── workspace/
    ├── FxWorkspace             JavaFX-Projektion des Core-Workspace: Properties, FX-Thread-Marshalling
    └── FxCommandDispatcher     führt Commands auf dem FX-Thread aus, liefert CompletableFuture
```

Bestehende Views bleiben erhalten und werden eingebettet. Was sich an ihnen ändert:

| View | Änderung |
|---|---|
| `HistoricalChartView` → `ChartPanel` | eigener `InstrumentPicker` entfällt; Toolbar behält Handelsplatz, Zeitraum, Intervall, Darstellung, Volumen; Instrument kommt aus der Gruppe |
| `OrderPreparationView` → `OrderPanel` | Picker entfällt; Kopfzeile zeigt Instrument/Handelsplatz der Gruppe, Handelsplatz bleibt wählbar |
| `WatchlistView` → `WatchlistExplorer` | Picker und Suchzeile entfallen (Hinzufügen über Suche/Explorer-Kontextmenü); Doppelklick oder Enter gibt den Wert weiter (`PickInstrument`) |
| `InstrumentSearchView` → `SearchExplorer` | Spalten und Aktionen bleiben; Enter/Doppelklick löst `SelectInstrument` aus, Aktionsspalten rufen Commands |
| `LiveNewsView` → `NewsPanel` | seit 30.12.2026 durch `StoriesView` ersetzt, siehe [Nachrichten](../oberflaeche/nachrichten.md) |
| `PortfolioView` | unverändert, zweifach verwendbar (Explorer und Panel) |
| `InstrumentPicker` | bleibt als Komponente für unverknüpfte Panels (Gruppe „keine“) und Dialoge |

Entfällt: `WindowManager`, `DesktopViews`, `ViewId`-Buttons in der Titelleiste, `DockPane`.
`FxHamburgerMenu` zeigt Workspaces, Panels und Explorer-Modi statt Fensterliste.

## 4. Workspace-Zustand (Core)

Neues Paket `com.aresstack.aitrader.application.workspace` in `ai-trader-core`. Keine
JavaFX-, Jackson- oder Anbieter-Abhängigkeit; nur Records, Interfaces und Listener.

```java
record WorkspaceState(
    String workspaceId,                       // "analysis", "trading", "depot", eigene
    ExplorerMode explorerMode,                // WATCHLIST, SEARCH, PORTFOLIO, SECTORS, INDICES, SCREENER, HISTORY
    boolean explorerVisible, boolean assistantVisible,
    Map<String, Selection> selectionByGroup,  // Gruppe oder "@" + panelId; Selection = Instrument + Listing (optional)
    List<PanelState> panels,                  // offene Panels in Rasterreihenfolge
    ConnectionState connection)               // DISCONNECTED, CONNECTING, CONNECTED

record PanelState(String panelId, PanelKind kind, String group /* null = unverknüpft */,
                  PanelSettings settings, boolean undocked)

sealed interface PanelSettings permits ChartSettings, NewsSettings, OrderSettings, EmptySettings
record ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean volume,
                     List<OverlaySpec> overlays, List<ComparisonSpec> comparisons)   // overlays/comparisons zunächst leer
```

`ChartRange` und `ChartStyle` wandern dafür aus dem Desktop in den Core (sie sind
UI-frei). Der Zustand ist vollständig serialisierbar; die Serialisierung (XML für die
lokale Ablage wie `LocalWatchlistStore`, JSON für MCP) liegt außerhalb des Core.

`Workspace` hält den Zustand und ist beobachtbar:

```java
interface WorkspaceObserver { void onEvent(WorkspaceEvent event); }
final class Workspace { WorkspaceState state(); Subscription observe(WorkspaceObserver o); ... }
```

Eine Instanz pro Client-Sitzung: Desktop hat genau eine, die MCP-App eine pro
ChatGPT-Sitzung. `WorkspaceState` enthält keine Kursdaten, nur Referenzen; Kurse,
Kerzen und Nachrichten werden über Queries geliefert.

### Verknüpfung der Fenster

Jedes Fenster, das ein Instrument zeigt (`PanelKind.instrumentBound()`), hat links in seinem Titel eine Kette. Sie sagt,
woher es sein Instrument hat, und ihr Menü ändert das. Alle diese Fenster erben Kette, Kürzel und Suche von
`InstrumentPanelFrame` und `InstrumentTitle`; ein neues Fenster muss dafür nichts tun.

| Kette | Bedeutung | `PanelState.group` |
|---|---|---|
| ohne Farbe | dynamische Gruppe: Das Fenster folgt dauerhaft dem Fenster mit dem Fokus. So startet jedes neue Fenster, auch der Chart | `FOKUS` (`FOCUS_GROUP`) |
| farbig | feste Gruppe (`ColourGroup`: Gelb, Rot, Blau, Grün, Orange, Violett, Türkis, Rosa): dasselbe Instrument in allen Fenstern dieser Farbe, auch in anderen Perspektiven | `GELB`, `ROT` … |
| durchgestrichen | eigenes Instrument, gespeichert unter `"@" + panelId` | `null` |

**Wer führt.** Es führt das Fenster, in dem der Nutzer zuletzt gearbeitet hat, sofern es ein eigenes Instrument oder eine
Farbe hat, egal ob es in der Mitte oder an der Seite steht (`ActiveWindows`). Durchgestrichen heißt nur, dass ein Fenster nicht
folgt; führen kann es trotzdem. Wird das führende Fenster geschlossen, geparkt oder ausgeblendet, übernimmt das vorige. Wird es selbst
verknüpft, ändert sich nichts: Sein Instrument bleibt in ihm und in allen verknüpften Fenstern stehen, bis der Nutzer sich einem anderen
Fenster zuwendet oder etwas in einer Liste wählt. Was dahinter liegt, spielt keine Rolle. Ein verknüpftes Fenster führt nie, und ein
Fenster ohne Instrument (Marktübersicht, Screener) ändert nichts. Ebenso ein Nachrichtenfenster, das gerade nicht von seinem Instrument
handelt, etwa auf „Wichtiges“ (`PanelState.aboutInstrument`): Sein Titel nennt keins, also zieht ein Klick hinein die anderen auch nicht
auf eins.
Nach jedem Command gibt der Bus das Instrument des führenden Fensters an die verknüpften weiter (`followFocus`).

**Wahl in einer Liste.** In jeder Liste, die andere Fenster steuert (`PanelKind.lists()`), markieren ein Klick und die Pfeiltasten
nur. So lässt sie sich in Ruhe durchsehen, sortieren und ordnen. Ein Doppelklick oder Enter gibt den Wert weiter, und um seine
Zeile steht ein gepunkteter Rahmen (`ListPick`, siehe
[Listen, die andere Fenster steuern](../oberflaeche/bausteine.md#listen-die-andere-fenster-steuern-listpick)). Auch Listen haben links
im Titel eine Kette. Sie sagt, wohin der Wert geht:

| Kette der Liste | Wer den Wert zeigt | Gemerkt unter |
|---|---|---|
| ohne Farbe | alle Fenster mit Kette ohne Farbe, bis der Nutzer sich einem führenden Fenster zuwendet | `A` (`DEFAULT_GROUP`) |
| farbig | nur die Fenster dieser Farbe | der Farbe |
| durchgestrichen | kein anderes Fenster; es öffnet sich ein eigener Chart | `"@" + panelId` |

A ist keine Gruppe von Fenstern, sondern die letzte Wahl in einer Liste. Folgt der Liste kein Chart, öffnet sich einer mit ihrer Kette;
ein verdeckter kommt nach vorn, wenn auch sonst kein Fenster der Mitte zu sehen ist, das ihr folgt (`PickInstrument`, `Chart.THERE`).
Was ein Fenster in sich selbst zeigt, etwa Einzelheiten neben der Liste, geht weiter nach der Markierung.
Auch die Firmennamen in den Nachrichten sind so eine Liste. Ein durchgestrichenes Nachrichtenfenster behält dabei seinen eigenen Wert,
nur ein Chart öffnet sich.

**Die Ordermaske** (`OrderPanel`) hat Kette, Kürzel und Suche wie jedes Fenster mit Instrument. Was im Titel steht, ist immer das
Papier der Order, damit niemand einen Chart ansieht und ein anderes kauft. Den Handelsplatz eines Charts übernimmt sie nur, wenn der
Nutzer ihn dort selbst gewählt hat; sonst gilt der übliche. Eingaben gehören zu ihrem Papier: Ein anderes beginnt leer, und eine
angefangene Order steht wieder da, sobald ihr Papier zurück ist, eine halbe Stunde lang auch über den Link „Angefangene Order“.
Bereitet ein anderes Fenster eine Order vor, nennt `PrepareOrder` das Papier gleich mit. Die Maske geht dorthin, egal welche Kette sie
hat, behält ihre Kette und nimmt die mit ihr verknüpften Fenster mit. Erst dann bekommt sie Stückzahl und Preis
(`OrderDraftPrepared`), so stehen diese nie neben einem anderen Papier.

**Der Handelsplan** (`TradePlanView`) handelt von dem Wert, den sein Titel nennt: einer Aktie, einem Index oder einem Schein darauf,
den der Plan dann kauft. Kommt dort ein anderer Wert hin, erscheint der Plan, den es zu ihm schon gibt, sonst ein neuer. Umgekehrt
nimmt ein Plan, den der Nutzer in diesem Fenster oder aus einem anderen öffnet, den Titel und die verknüpften Fenster mit. So geht
jedes Fenster vor, das von sich aus zu einem anderen Wert wechselt: `workspace.turnTo(…)` (`TurnToInstrument`) lässt seine Kette, wie
sie ist. Nur wer den Wert im Titel selbst nennt, löst damit ein verknüpftes Fenster.

**Zweite Stufe: Ort und Branche.** Fenster mit Listen teilen auch, worauf sie eingegrenzt sind: auf ein Land, eine Region oder einen
Index, und auf eine Branche (`MarketScope`). Wählt der Nutzer in einem Fenster „Japan“, zeigen alle Fenster mit derselben Kette nur noch
Japan, soweit sie das können (`PanelKind.narrowedBy()`).

- **Ein Fenster mit Instrument reagiert nie darauf.** Ein Chart kann sich nicht nach einem Land richten. Den Chart eines Index öffnet
  nur, wer den Index selbst doppelklickt.
- **Nachrichten sind beides**, eine Liste und ein Fenster zu einem Wert. Hier gilt, was der Nutzer zuletzt gewählt hat: ein Ort oder
  eine Branche, bis der nächste Wert kommt ([Nachrichten](../oberflaeche/nachrichten.md)). Ob eine Wahl frisch ist, sagt
  `ScopeChanged.sourcePanelId`; ohne Fenster kam der Ort nur aus einer anderen Perspektive mit. Ein Klick in ein farbiges oder
  durchgestrichenes Nachrichtenfenster grenzt niemanden ein, denn es zeigt vielleicht gerade seinen Wert.
- **Was gilt, steht vor dem Namen des Fensters** (`ScopeChips`) und geht dort mit einem Klick weg, auch in den verknüpften Fenstern. Kann
  ein Fenster gerade nichts damit anfangen, steht es dort grau und nennt den Grund (`WorkspacePanel.outOfScope()`).
- **Die Kette wirkt wie beim Instrument.** Eine Farbe bleibt unter sich, ein durchgestrichenes Fenster für sich. Fenster mit Kette ohne
  Farbe folgen auch einem farbigen oder durchgestrichenen, sobald es im Fokus steht und eingegrenzt ist. Eines, das alles zeigt, ändert nichts.
- **Verknüpfen und Lösen.** Wer sich verknüpft, übernimmt, worauf die anderen eingegrenzt sind; das erste Fenster einer Farbe bringt
  seinen Filter mit. Beim Lösen bleibt er stehen. Er bleibt auch über den Neustart.

Ein Fenster meldet seine Wahl mit `workspace.showPlace(ort)` und `workspace.showBranch(branche)` (`null` hebt sie auf) und bekommt, was gilt, mit
`WorkspacePanel.scopeChanged(scope)`. Die Namen der Branchen sind die aus `CompanyDirectory`, die Länder zweistellige ISO-Codes.

**Reiter mit eigener Kette.** „Optionsscheine“ und „Zertifikate“ haben Reiter (`PanelKind.tabbed()`), jeder mit einem Instrument und
einer Kette (`PanelTab`). Der vordere Reiter ist das Fenster: Seine Kette steht auch im Titel, und das Fenster führt oder folgt mit
seinem Instrument. Für die Reiter dahinter gilt:

| Kette des Reiters | Was er zeigt |
|---|---|
| ohne Farbe | geht mit, sobald anderswo etwas gewählt wird, in einer Liste oder mit einem Klick in ein anderes führendes Fenster. Wechselt der Nutzer nur zwischen den Reitern eines Fensters, behält jeder, was er zeigt |
| farbig | was die Farbe zeigt |
| durchgestrichen | behält sein Instrument |

Das Plus öffnet ganz rechts einen verknüpften Reiter und holt ihn nach vorn. Von selbst öffnet, schließt oder löst sich keiner, und der
letzte bleibt offen. Was ein Reiter zeigt, sagt `WorkspaceState.selectionOf(panelId, tabId)`; was er für sich behält, steht unter
`"@" + panelId + "#" + tabId` und zieht um, sobald er nach vorn kommt (`TabKeys`). Wer etwas nennt, während er schon weiterblättert, meint
den Reiter, der dabei vorn stand. In der Oberfläche füllt `WindowTabs` die Zeile mit den Reitern, siehe
[Reiter](../oberflaeche/bausteine.md#reiter-tabpane-und-tabrow).

**Reiter ohne eigene Kette.** Die Reiter von „Unternehmen“ sind feste Ansichten derselben Aktie (`FixedViews`). Sie haben keine
Kennung und keine Kette, sondern zeigen, was ihr Fenster zeigt.

**Reiter wechseln das Fenster.** Beide Arten lassen sich mit `TakeOutTab` und `MoveTab` in ein eigenes oder ein anderes Fenster legen;
`TabMoves` hat die Regeln dazu. Ein Befehl nennt einen Reiter so, wie er in `PanelState.tabNames()` steht. Erst meldet `TabMoved`, dass
der Reiter umgezogen ist, danach kommt, was aus den beiden Fenstern wird. Wer sich etwas zu einem Reiter merkt, zieht es mit
`TabMoved` um. Was dabei für den Nutzer gilt, steht unter [Reiter herausnehmen](../oberflaeche/reiter.md).

**Andere Perspektive.** Beim Wechsel behält eine Farbe ihr Instrument. Führt drüben kein Fenster, kommt das Instrument mit, mit dem
der Nutzer gerade gearbeitet hat. Aus einer abgetrennten Perspektive (`CreatePerspective(name, vorlage, apart)`, so läuft eine
Lektion der Trading-Schule) kommt nichts mit, und ihre Farben gelten nur in ihr.

**Regeln.** Verknüpft wird das Instrument samt Handelsplatz. Zeitraum und Intervall gehören jedem Chart selbst, deshalb
kann derselbe Wert in mehreren Charts mit verschiedenen Zeiträumen stehen.

| Aktion | Verhalten | Command |
|---|---|---|
| Fenster über Menü, Rechtsklick, Suche oder Tastenkürzel öffnen | das offene mit der Kette ohne Farbe kommt nach vorn, sonst geht ein neues auf; ein Chart ist immer ein neuer. Das Suchfeld steht nur im Titel, wenn noch nirgends ein Instrument offen ist | `OpenPanel.named(kind)` |
| „Orderbuch, weiteres Fenster“ im Menü | noch ein Fenster mit Kette ohne Farbe | `OpenPanel.fresh(kind)` |
| Instrument im Titel eingeben oder hineinziehen | ein verknüpftes Fenster wird unverknüpft, ein unverknüpftes wechselt sein Instrument, bei einer Farbe wechselt die ganze Farbe | `AssignInstrument(panelId, …)` |
| Doppelklick oder Enter in einer Liste, die andere Fenster steuert | der Wert geht an alle Fenster mit der Kette der Liste | `PickInstrument` |
| in einer Liste Land, Region, Index oder Branche wählen | alle Listen mit derselben Kette zeigen nur noch das | `ShowPlace`, `ShowBranch` |
| einen anderen Plan oder die angefangene Order öffnen, „Strategien prüfen“ im Menü eines Werts | das Fenster geht zu diesem Wert, behält seine Kette und nimmt die mit ihr verknüpften Fenster mit | `TurnToInstrument(panelId, …)` |
| Treffer der Suche, „Im neuen Chart zeigen“ im Menü einer Zeile | neuer Chart mit eigenem Instrument (durchgestrichene Kette) an dem Platz, der zu Charts passt | `OpenInstrumentPanel.of(CHART, …)` |
| Doppelklick auf einen Handelsplatz | neuer Chart an genau diesem Platz; er behält ihn auch nach einem Neustart (`Selection.venueChosen`) | `OpenInstrumentPanel.at(CHART, …)` |
| Kette ohne Farbe wählen | das Fenster mit dem Fokus behält sein Instrument, bis anderswo etwas gewählt wird; ein anderes zeigt, was die verknüpften Fenster zeigen | `LinkPanel(panelId, FOKUS)` |
| Farbe wählen | das Fenster zeigt, was die Farbe zeigt; das erste Fenster einer Farbe bringt sein Instrument mit | `LinkPanel(panelId, group)` |
| durchgestrichene Kette wählen | das Fenster kehrt zu seinem letzten eigenen Instrument zurück; es bleibt gemerkt, solange das Fenster verknüpft ist | `LinkPanel(panelId, null)` |

**Speichern.** Das eigene Instrument steht als `selection` am Fenster (`PanelConfiguration.selection`), weil Fenster-IDs bei jedem
Laden neu vergeben werden, und ebenso am Reiter (`TabConfiguration`); `selections` der Perspektive enthält die Gruppen. Alte Dateien werden beim Laden übersetzt
(`Perspectives.loadedGroup`): A wird zur Kette ohne Farbe, B zu Gelb, C zu Rot. Ein unverknüpftes Seitenfenster steht als
`FEST` (`PanelConfiguration.PINNED`) in der Datei. Der Chart einer Vorlage ist verknüpft wie alle anderen; nur neben einem Fenster, das
führt, behält er das Instrument aus A als eigenes. Vor dem Login wartet jede Gruppe und jedes Fenster auf sein Instrument
(`pendingSelections`).

**Was im Titel steht.** `InstrumentCode` nimmt das Kürzel des Anbieters, sonst die WKN, sonst die Kurzform der ISIN ohne Land, führende
Nullen und Prüfziffer. Der Platz ist immer 6 Zeichen breit, damit sich dahinter nichts verschiebt. Das ist nur Anzeige: Intern und beim
Kopieren zählt die volle ISIN. Ruht die Maus auf dem Kürzel, zeigt `InstrumentCard` Name, Art, WKN und ISIN, bei einem Schein auch
Basiswert, Basispreis und Laufzeit (`ProductText`).

**Schein und Aktie.** Ist ein Schein gewählt, zeigen Fenster über das Unternehmen die Aktie dahinter; der Chart zeigt den Schein und auf Knopfdruck die Aktie. Das Instrument des
Fensters bleibt der Schein, auch für die Verknüpfung; hinter dem Namen des Fensters steht, was es zeigt. Siehe
[Schein und Basiswert](schein-und-basiswert.md#welche-fenster-die-aktie-hinter-dem-schein-zeigen).

Drag & Drop läuft über `demo.ui.fx.dnd.InstrumentDrag`/`InstrumentTransfer` (eigenes `DataFormat`, Instrument bleibt im Prozess, nicht
aufgelöste Kennungen wie ISINs löst der Bus beim Drop auf). Zeilen einer Watchlist lassen sich zu mehreren ziehen und wandern dabei:
`InstrumentLoad` sagt, von welcher Liste sie kommen. Ein Fenster, das einen Wert zeigt, nimmt nur einen einzelnen an, siehe
[Mit der Maus ordnen](../oberflaeche/watchlist.md#mit-der-maus-ordnen). Nachrichten zeigen ohne Instrument weiter allgemeine Meldungen.

## 5. Commands

Commands sind unveränderliche Records; `CommandBus.execute(command)` liefert ein
`CompletableFuture<CommandResult>`. Jede Oberfläche ruft denselben Bus; die Desktop-
Implementierung marshalt auf den FX-Thread, führt den Core-Teil aus und aktualisiert die
Projektion. Kein Command löst Netzwerkkommunikation auf dem FX-Thread aus.

| Command | Parameter | Wirkung |
|---|---|---|
| `SelectInstrument` | `group`, `instrumentId` oder `listingId`, optional `source` | setzt Auswahl der Gruppe; Listing wird nach `SelectionDefaults` ergänzt |
| `SelectListing` | `group`, `listingId` | wechselt Handelsplatz der Gruppe |
| `PickInstrument` | `panelId` der Liste, Instrument und optional `listing`, `chart` | gibt einen Wert dorthin, wohin die Kette der Liste führt; `chart` sagt, ob ein Chart ihn zeigen soll: `NONE`, `THERE` (einer soll da sein) oder `IN_FRONT` |
| `TurnToInstrument` | `panelId` oder null, `instrument`, `listing` | ein Fenster wechselt von sich aus zu einem Instrument; ohne Farbe gilt es für alle verknüpften, mit Farbe für die Farbe, durchgestrichen nur für das Fenster |
| `ShowPlace` / `ShowBranch` | `panelId`, `place` oder `branch`, null für alles | grenzt die Listen mit derselben Kette ein, siehe [Verknüpfung der Fenster](#verknüpfung-der-fenster) |
| `OpenPanel` | `kind`, `group`, optional `settings` | fügt Panel hinzu oder fokussiert vorhandenes |
| `ClosePanel` | `panelId` | |
| `UndockPanel` | `panelId`, `undocked` | Mehrmonitor: Panel in eigenes Fenster oder zurück |
| `PlaceOutside` | `panelId`, `place` (x, y, Breite, Höhe, maximiert) | merkt sich, wo ein abgedocktes Fenster auf den Bildschirmen steht |
| `LinkPanel` | `panelId`, `group` oder null | Kette ohne Farbe (`FOKUS`), eine Farbe oder unverknüpft, siehe [Verknüpfung der Fenster](#verknüpfung-der-fenster); Instanz bleibt |
| `OpenTab` | `panelId`, auf Wunsch `instrument` und `listing` | neuer Reiter ganz rechts und vorn; ohne Instrument verknüpft, mit einem behält er es |
| `ShowTab` / `CloseTab` | `panelId`, `tabId` | holt einen Reiter nach vorn oder schließt ihn; geschlossene kommen mit `Strg+Z` zurück |
| `LinkTab` | `panelId`, `tabId`, `group` oder null | wie `LinkPanel` für einen Reiter, auch einen dahinter; er behält dabei, was er zeigt |
| `TakeOutTab` | `panelId`, `tab`, auf Wunsch `place` (`WindowPlace`) | gibt einem Reiter ein eigenes Fenster, die Antwort nennt es; der einzige eines Fensters bleibt. Ziele: wo Platz ist, neben einem Fenster, in einer Seitenleiste, neben dem Programm |
| `MoveTab` | `panelId`, `tab`, `toPanelId`, auf Wunsch `index` | legt einen Reiter in ein anderes Fenster, wo er vorn steht, oder im eigenen an eine andere Stelle. Das Fenster, das seinen letzten hergibt, geht zu |
| `ShowTool` | `panelId` oder Art-Id, `visible` | Panel im Slot ein-/ausblenden; fehlende Einzelinstanz-Art wird im Standardslot geöffnet |
| `MoveTool` | `panelId` oder Art-Id, Slot oder `CENTER`, `index` | dieselbe Instanz in einen Slot oder als Fenster in die Mitte |
| `MovePanel` | `panelId`, `bounds` (x, y, Breite, Höhe) | Position und Größe des Panel-Fensters im Arbeitsbereich |
| `MaximizePanel` | `panelId`, `maximized` | füllt den Arbeitsbereich; Wiederherstellen kehrt zu `bounds` zurück |
| `MinimizePanel` | `panelId`, `minimized` | parkt ein Fenster der Mitte in der Statusleiste; `false` stellt es mit `bounds` und `maximized` wieder her |
| `FocusPanel` | `panelId` | holt das Fenster nach vorn; ein minimiertes Fenster wird dabei wiederhergestellt |
| `ConfigureChart` | `panelId` oder `group`, Felder von `ChartSettings` (alle optional) | Zeitraum, Intervall, Darstellung, Volumen; später Overlays, Vergleiche |
| `SetExplorerMode` | `mode` | |
| `ShowExplorer` / `ShowAssistant` | `visible` | |
| `SwitchWorkspace` | `workspaceId` | lädt gespeicherte Anordnung |
| `SaveWorkspace` | `workspaceId`, `name` | |
| `AddToWatchlist` / `RemoveFromWatchlist` | `watchlistId`, `listingId`, beim Hinzufügen auch `place` | nutzt bestehende `WatchlistStore`; ohne `watchlistId` gilt die Liste, von der die Sterne sprechen |
| `MoveWatchlistEntries` | `fromId`, `toId`, `listingIds`, `place` | verschiebt Werte in eine andere Liste oder an eine andere Stelle derselben; rückgängig mit `Strg+Z` |
| `PrepareOrder` | `instrument` oder `instrumentId`, `listing`, `side`, `type`, `quantity`, `limit`, `stop`, `validUntil` | öffnet das Orderticket mit diesem Instrument und füllt es **unverbindlich** aus; keine Übermittlung |
| `OpenNewsArticle` | `articleId` | zeigt Artikel im News-Panel |
| `Connect` / `Disconnect` | – | Brokersitzung; `Connect` erfordert weiterhin photoTAN durch den Nutzer |

Nicht vorhanden, bewusst: `PlaceOrder`, `CancelOrder`, `ChangeOrder`. Der
`TbmxReadOnlyGuard` blockiert diese Topics ohnehin. Wenn Handel später kommt, erhält er
einen eigenen Command-Typ mit Freigabepflicht (§8, `ToolApprovalGate`).

Ergebnis: `CommandResult(boolean ok, String message, WorkspaceState state)`; Fehler
sind fachlich (`UnknownInstrument`, `NotConnected`, `PanelNotFound`), keine Stacktraces.

## 6. Queries

Lesend, ohne Zustandsänderung, mit denselben Use Cases wie die UI (`MarketOverview`,
`NewsDesk`, `StoryTexts`, `ValuePortfolio`):

| Query | Liefert |
|---|---|
| `GetWorkspaceState` | `WorkspaceState` |
| `SearchInstruments(text)` | `InstrumentSearchResult` |
| `GetListings(instrumentId)` | Listings |
| `GetMarketData(listingId)` | `MarketDataSnapshot` |
| `GetHistory(listingId, range, period)` | `HistoricalDataSnapshot` (Kerzen, begrenzt) |
| `data_news`, `data_article` | Meldungen aus dem gemeinsamen Bestand und Artikeltexte, siehe [Ein Bestand für alle Nachrichten](nachrichten-bestand.md) |
| `GetPortfolio()` / `GetCash()` | Depot, Guthaben |
| `GetWatchlists()` | lokale Watchlists |
| `ReviewOrderDraft(...)` | `ReviewOrderDraft.Review` ohne Übermittlung |

Queries liefern Domänentypen; Serialisierung für MCP/JSON erfolgt im MCP-Modul.
Für Cloud-KI-Anbieter gilt Datensparsamkeit: Depot- und Guthabenwerte gehen nur in den
Modellkontext, wenn der Nutzer es in den KI-Einstellungen freigegeben hat (§8).

## 7. Events

`WorkspaceEvent` (sealed): `InstrumentSelected(group, selection, sourcePanelId)`,
`ListingSelected`, `PanelOpened`, `PanelClosed`, `TabMoved`, `PanelUndocked`, `ChartConfigured`,
`ExplorerModeChanged`, `SidebarVisibilityChanged`, `WorkspaceSwitched`,
`NewsArticleOpened`, `ConnectionChanged`; vorbereitet für später: `ChartRegionSelected`
(Nutzer markiert Bereich im Chart), `IndicatorAdded`.

Verbraucher: JavaFX-Projektion (aktualisiert Panels), MCP-Server (optional als
Notifications), integrierter Assistent (Kontext „der Nutzer schaut gerade auf …“).
Ereignisse sind Fakten über den Workspace, keine Marktdaten; Kursaktualisierungen
laufen weiterhin über die bestehenden `Subscription`-Ports.

## 8. Spätere KI-Integration

Noch nicht umzusetzen; das Refactoring muss nur die Andockpunkte schaffen.

### Wiederverwendung (geprüft am 2026-12-17)

| Bedarf | Quelle | Befund |
|---|---|---|
| Chat-Port, Streaming | `enterprise-ai-client` `chat-api`: `ChatCompletionPort`, `ChatStreamListener`, `ChatTask`; Domänentypen in `astu.chat` | plain Java 8, JDK + Gson |
| OpenAI-kompatible Anbindung | `chat-openai`: `OpenAiCompatibleChatAdapter` (`/chat/completions`, SSE) | deckt OpenRouter, Ollama `/v1`, eigene Endpunkte ab; keine Anbieter-Enums |
| Tool-Runden | `astu.acropolis.tool`: `AiTool`, `ToolRegistry`, `ChatCompletionsToolLoop` (max. 8 Runden), `ToolActivityListener` | Tools als OpenAI-Function-Schema |
| Freigabe | `astu.approval.ToolApprovalGate` (ALLOW/DENY/ASK, fail-closed, 5 min Timeout) | Grundlage für jede spätere Handelsaktion |
| Ollama-Modelle, VRAM | `askai` `ollama4j-java8`: `listModels`, `ps`, `unloadModel`, `OllamaRunningModelInfo.getSizeVram()` | Herkunft der Bibliothek nicht belegt (Paketname `io.github.ollama4j`); vor Übernahme klären |
| MCP-Verträge | `proasteion.katagogion`: `McpToolContribution`, `McpToolHandler`, `McpToolType` | framework-frei |
| MCP-Server im Desktop | `mcp-solon-runtime`: Streamable HTTP, nur 127.0.0.1, Pfad mit Token | kein Spring nötig; passt zur JavaFX-App |
| React-MCP-App | `maestro-mcp`: Spring AI `@McpTool`, `@McpResource ui://…` mit `text/html;profile=mcp-app`, React + `@modelcontextprotocol/ext-apps`, `McpHostGateway.ts` (`callServerTool`), JWT via `anauthentia-jwt` | Blaupause; maestro-mcp hat keine LICENSE-Datei |
| Whisper | Worktree `C:\Projects\aresstack\sh-ci-whisper-edt`, `app/transcription/*`, `app/speech/WhisperDictationService`; `com.aresstack:directml-whisper-audio:0.3.2` | Java 21, DirectML, Windows; als Bibliothek extrahieren |
| Chat-UI | nur Swing (`exedra.ui.chat`, askai `OllamaChatPanel`) | JavaFX-Chatpanel wird neu geschrieben; `ChatShellModel` (ohne Swing) ist übernehmbar |

LangChain4j ist damit nicht erforderlich; es bliebe als alternativer Adapter hinter
`ChatCompletionPort` möglich. Keine Spring-Abhängigkeit im Desktop.

Bezugsweg: `space-harvester` kopiert die EAC-Quellen mit `UPSTREAM.md` + SHA-256 (so
kam auch `ai-trader-adapter-keepass` zustande). Für den dritten Konsumenten ist eine
Veröffentlichung von `chat-api`, `chat-openai`, `astu` (Tool/Approval) und `katagogion`
als `com.aresstack`-Artefakte vorzuziehen; Entscheidung offen (§12).

### Gemeinsame Tool-Infrastruktur

```
ai-trader-core        Commands, Queries, WorkspaceState           (JDK)
ai-trader-tools       ToolCatalog: je Command/Query ein Tool mit JSON-Schema   (JDK)
   ├─ Adapter → enterprise-ai ToolRegistry/AiTool     (integrierter Chat)
   └─ Adapter → katagogion McpToolContribution         (MCP-Server, MCP-App)
```

Ein Tool wird einmal definiert (`select_instrument`, `configure_chart`,
`get_workspace_state`, `search_instruments`, `get_history`, `get_news`,
`prepare_order`, …) und in beide Richtungen exportiert. Der Explorer und die Panels
rufen nicht die Tools, sondern direkt die Commands; die Tools sind eine Hülle.

### Desktop-Chat

`AssistantPane` (rechts): Modellanbieter (Ollama lokal Standard, OpenRouter, eigener
Endpunkt), Modellliste vom Server, Streaming, Tool-Aktivität sichtbar, Freigabedialog
für ASK-Tools, Diktat über Whisper. API-Schlüssel über die vorhandene KeePass-Anbindung.
Der Assistent erhält `GetWorkspaceState` als Kontext und reagiert auf `WorkspaceEvent`s
(„Was ist an dieser Stelle passiert?“ bezieht sich auf die aktuelle Auswahl).

### Externe Steuerung des Desktops

Der Desktop startet optional den Solon-MCP-Server (Loopback, Token). ChatGPT/Claude
rufen dieselben Tools; der Desktop zeigt die Wirkung, weil Commands über den einen Bus
laufen. Kein zweiter Zustand, kein UI-Scripting.

### React-MCP-App

Eigenes Modul `ai-trader-mcp-app` (Spring AI, nach Maestro-Muster): Tools = derselbe
`ToolCatalog`, Ressource `ui://aitrader/app-vN`, React-Bundle als Single-File. Pro
ChatGPT-Sitzung eine `Workspace`-Instanz im Server; die React-App liest den Zustand über
`get_workspace_state` und ruft Commands über `callServerTool`. ChatGPT ist dort der
KI-Anbieter; es gibt keine Chat-Seitenleiste und keinen Ollama-Pfad. Live-Kurse in der
React-App laufen nicht über Tool-Aufrufe, sondern über einen gesonderten abgesicherten
Datenstrom (offen, siehe `target-architecture.md`). Brokersitzung und photoTAN bleiben
außerhalb der MCP-App; welche Sitzung die App nutzt, ist eine eigene Entscheidung.

## 9. Vorbereitung für Analysefunktionen (nicht jetzt)

| Funktion | Andockpunkt im Konzept |
|---|---|
| Multi-Timeframe | mehrere `ChartPanel`s im Raster, gleiche Gruppe, verschiedene `ChartSettings`; Rendite-Kacheln als eigenes `PanelKind.PERFORMANCE` mit Query `GetPerformance(listingId, ranges[])` |
| Indikatoren (Ta4j) | `ChartSettings.overlays: List<OverlaySpec>`; Berechnung in `ai-trader-analysis` aus `Candle`-Listen; `CandleChart.setOverlays(List<Series>)` zeichnet zusätzliche Serien in Preis- oder Unterfenster |
| Markt-/Branchenvergleich | `ChartSettings.comparisons: List<ComparisonSpec>` (Listing, normiert auf 100); Datenquelle für Branchen/Indizes offen |
| Nachrichtenereignisse im Chart | `NewsHeadline.instrumentIds` + Query `GetNews(instrumentId)`; Chart erhält Marker-Serie |
| Rücksetzeranalyse, Screener | eigene Use Cases in `ai-trader-analysis`, Explorer-Modus `SCREENER`, Panel `PULLBACK` |
| Backtesting | eigenes Modul, nutzt `HistoricalDataPort` |

Alle diese Erweiterungen fügen Settings-Typen, Panel-Arten und Queries hinzu, ändern
aber weder Bus, Zustand noch Gruppenmodell.

## 10. Voraussetzungen und Nebenarbeiten

- `NewsHeadline` um `instrumentIds` erweitern; `TbmxNewsPort` liest das Feld (laut
  Web-Analyse vorhanden; Live-Bestätigung ausstehend). `NewsPort.loadNews(filter)` für
  Instrumentfilter.
- `ChartRange`, `ChartStyle` in den Core verschieben.
- Explorer-Modi Branchen und Indizes erst, wenn eine Datenquelle für Zusammensetzungen
  bestätigt ist (in TBMX bisher nicht identifiziert). Bis dahin nicht anlegen.
- Persistenz des Workspace: XML im Benutzerverzeichnis (`aitrader.home`), gleicher
  Mechanismus wie `LocalWatchlistStore`.

## 11. Umsetzungsplan

| Schritt | Inhalt | Nachweis |
|---|---|---|
| 1 | Core: `workspace`-Paket mit `WorkspaceState`, `Workspace`, Commands, Queries, Events, Gruppenlogik; `ChartRange`/`ChartStyle` verschieben | Unit-Tests: Gruppensynchronisation ohne Echo, unverknüpftes Panel bleibt, Panel öffnen/schließen, Serialisierungs-Roundtrip (im Desktop-Test) |
| 2 | Desktop: `FxWorkspace`, `FxCommandDispatcher`, `WorkspaceShell` mit Explorer-Rail, Arbeitsfläche, rechter Leiste, Ein-/Ausblenden, Breiten | FX-Test: Shell startet, Leisten klappen, Zustand spiegelt Sichtbarkeit |
| 3 | Panels: Chart, News, Order, Quote aus bestehenden Views; Explorer: Watchlist, Suche, Depot; Workspaces Analyse/Trading/Depot | FX-Tests aus heute anpassen: Suche → Auswahl → Chart/Order/Watchlist reagieren über Commands |
| 4 | Abdocken, Persistenz, Hamburger-Menü, Entfernen von `WindowManager`/`DockPane`/`DesktopViews`; Smoke-Test anpassen | Smoke-Test öffnet Workspace statt fünf Fenster |
| 5 | `ai-trader-tools`: `ToolCatalog` aus Commands/Queries mit JSON-Schema | Unit-Test: jedes Tool ruft genau einen Command/Query |
| 6 | Design-System: ein CSS, Typografie, Farben, Kurszellen, Light/Dark | Vorschau-PNGs |

Schritte 1 bis 3 sind der jetzige Auftrag; 4 schließt den Umbau ab; 5 und 6 danach.
Die heutigen Funktionen (Suche, Chart, Orderticket, Watchlist, Statusleiste, Anmeldung,
Nachrichten) bleiben zu jedem Zeitpunkt lauffähig; der Umbau erfolgt in Commits, die
jeweils bauen und testen.

## 12. Offene Entscheidungen

1. **Bezug der Enterprise-AI-Module:** Quellen kopieren (wie space-harvester) oder als
   `com.aresstack`-Artefakte veröffentlichen? Empfehlung: veröffentlichen.
2. **MCP-Server im Desktop:** Solon-Runtime (EAC, kein Spring) oder Spring AI (Maestro)?
   Empfehlung: Solon im Desktop, Spring AI nur in der MCP-App.
3. **Standardverknüpfung:** entschieden am 2026-12-30: Jedes neue Fenster folgt dem Fenster mit dem Fokus, feste Gruppen
   haben eine Farbe, siehe [Verknüpfung der Fenster](#verknüpfung-der-fenster).
4. **Orderticket rechts (Tab neben Chat) oder als Panel in der Mitte?** Empfehlung:
   rechts im Trading-Workspace, in der Mitte nur auf Wunsch.
5. **JSON im Desktop:** Für die Workspace-Persistenz XML (keine neue Abhängigkeit) oder
   Jackson im Desktop-Modul? Empfehlung: XML.
6. **Lizenz maestro-mcp** fehlt; vor Übernahme von Code nachtragen.

## 13. Tool Windows und Perspektiven (Stand 2026-12-18, umgesetzt)

Ersetzt die festen Seitenleisten aus §2/§3. Referenz ist das Tool-Window-Konzept von
IntelliJ IDEA; die Web-MCP-App bleibt eine eigene Präsentationsschicht.

### Layout

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ ☰ Marktüberblick × | Analyse × | Trading × | +   AiTrader  [🔍 Suchen Strg+K] 🕐 _ □ ✕ │
├──┬──────────────┬──────────────────────────────────────┬──────────────┬──┤
│★ │ Watchlist  – │ Chart – GERMANY DAX(TR)               │ Order      – │💬│  oben
│🔍│              │                                       │              │🎫│
│  ├──────────────┤                                       ├──────────────┤  │
│💼│ Depot      – │                                       │ Nachrichten –│📰│  unten
├──┴──────────────┴──────────────────────────────────────┴──────────────┴──┤
│ Konto · Positionswert · Verfügbar                              ● verbunden │
└──────────────────────────────────────────────────────────────────────────────┘
```

- Titelleiste (`TitleBar`): links Menü und Perspektiven-Tabs mit „+“, rechts globale Suche, Zinsen
  und Dollarkurs, Uhr, Fensterknöpfe; der Name steht nur bei genug Platz in der Mitte. Keine
  Umschaltbuttons für Seitenbereiche. Uhr und Fensterknöpfe hängen am rechten Rand. Die Namen der
  Perspektiven bleiben ganz lesbar: Ihr Schließkreuz zeigt nur der aktive Reiter und der unter der Maus,
  und in schmalen Fenstern geben zuerst die freie Mitte, die Kennzahlen neben der Uhr und das Suchfeld
  Platz ab. Erst danach werden die längsten Namen gekürzt (`PerspectiveTabs.widths`).
- Linke und rechte Rail mit oberem und unterem Abschnitt; je Abschnitt ist ein Panel
  offen; Icons per Drag-and-drop zwischen allen vier Bereichen und auf die Mitte verschiebbar
  (`demo.ui.fx.toolwindow`, generisch, ohne Fachabhängigkeiten).
- Mitte: freie Fenster (`PanelHost` als `DockPane` mit `DockWidget`s) für Chart, Kurse, Depot,
  Nachrichten; Mindestbreite 480 px. Siehe „Fenstersystem“ unten.
- Statusleiste bleibt dauerhaft sichtbar.

### Ein Panelmodell für Seiten und Mitte

Seitenbereiche und zentrale Arbeitsfläche sind keine getrennten View-Systeme, sondern
Platzierungen derselben Panels. Jedes Panel (`PanelState`, Kind aus `PanelKind`: Chart,
Kurse, Nachrichten, Depot, Watchlist, Suche, Order, KI-Assistent) sitzt entweder in einem der
vier Slots oder in der Mitte; die Platzierung steht in `ToolArrangement` (Slot-Reihenfolge und
offenes Panel je Slot, Ids sind Panel-Ids) und wird je Perspektive gespeichert
(`PanelConfiguration.placement`/`open`, Schema 3; Schema 2 wird migriert).

| Komponente | Verantwortung |
|---|---|
| `PanelRegistry` (Desktop) | eine Instanz je Panel-Id, Erzeugung über `PanelFactory`, Auswahl-Routing, Schließen |
| `WorkspaceCommandBus` (Core) | Platzierung und Lebenszyklus: `OpenPanel`, `ClosePanel`, `ShowTool`, `MoveTool`, `LinkPanel` |
| `PanelHost` (`DockPane`) | zeigt die Panels der Mitte als frei bewegliche Fenster |
| `ToolWindowLayout`/`ToolRail` | zeigt die Panels der Slots; Öffnen, Einklappen, Verschieben |
| `Perspectives` | Speichern und Wiederherstellen der Anordnung je Perspektive |

Regeln: Verschieben hängt die bestehende Instanz um (Knopf „Als Fenster in die Mitte“ in der
Slot-Kopfzeile, Menü „Anheften“ im Fenster, Rail-Icon auf die Mitte ziehen); es wird nichts neu
erzeugt. `OpenPanel` fokussiert ein vorhandenes Panel einer Einzelinstanz-Art (alles außer
Chart) statt ein zweites zu öffnen; im Slot wird es eingeblendet, in der Mitte nach vorn
geholt. `ShowTool`/`MoveTool` akzeptieren Panel-Ids oder Art-Ids wie `order`. Die Instanzstrategie
ist je `PanelKind` konfiguriert (`multiInstance`): Chart, Kurse, Nachrichten, Watchlist und
Orderbuch dürfen mehrfach existieren (verschiedene Instrumente, Strategien, allgemeine neben
instrumentbezogenen Nachrichten); Order-Ticket, Suche, Depot und Assistent gibt es einmal.
Ein normaler Aufruf fokussiert immer die vorhandene Instanz; „Watchlist, weiteres Fenster“ im
Menü (`OpenPanel` mit `focusExisting=false`) erzeugt bewusst eine zusätzliche Instanz, die als
Fenster in der Mitte erscheint.

### Fenstersystem der Mitte (wiederhergestellt aus 38837b9)

`demo.ui.fx.window.DockWidget`/`DockPane` sind die ursprünglichen internen Fenster:
frei verschiebbar, an acht Kanten und Ecken größenveränderbar (Minimum 180×120),
Einrasten an Bereichsrändern und Nachbarfenstern (15 px), Abdocken in ein eigenes
rahmenloses Fenster und Zurückdocken, Maximieren/Wiederherstellen (Knopf oder Doppelklick
auf die Kopfzeile), Fokus holt nach vorn. Tool Windows ordnen nur die Seitenbereiche.

Jede Perspektive besitzt ihre eigene Anordnung: `PanelState` trägt `bounds`
(`PanelBounds`, null = Kaskade bis zur ersten Platzierung), `maximized` und `minimized`; alles
steht in `PanelConfiguration` und in `perspectives.json`. Das Fenstersystem meldet Nutzeraktionen als
Commands (`MovePanel`, `MaximizePanel`, `MinimizePanel`, `UndockPanel`, `PlaceOutside`, `FocusPanel`, `MoveTool`) und
wendet die Ereignisse (`PanelMoved`, `PanelMinimized`, `PanelDockingChanged`, `PanelFocused`) wieder
auf die Widgets an; dadurch steuern Chat oder MCP dieselben Fenster wie die Maus.

Abgedockte Fenster gehören weiter zu ihrer Perspektive, bleiben aber auf dem Bildschirm, wenn der Nutzer eine andere wählt, und
arbeiten dort weiter: Ihre Befehle gehen an die eigene Perspektive (`FxPerspectives.of(panelId)`), und Fenster mit der Kette ohne
Farbe gehen über die Perspektiven hinweg miteinander. Wer aufzählt, was auf dem Bildschirm steht, nimmt sie mit `alsoOnScreen()`
dazu. `PanelState.outside` hält ihren Platz auf den Bildschirmen fest. `PerspectiveHost.showOutside()` holt sie beim Start auch
dann, wenn ihre Perspektive nicht zu sehen ist, sobald die gezeigte steht. Gibt es den Bildschirm nicht mehr, wählt
`ScreenPlaces` einen Platz, an dem man sie sieht.

Taskleiste (Ticket #23, erweitert 2026-12-20): Anders als im alten Pro-Trader verschwinden
minimierte Fenster nicht in eine eigene, oft verdeckte Leiste am unteren Rand. Die vorhandene
Statusleiste dient in ihrer Mitte als Taskleiste (`WindowTaskbar`) und zeigt wie die
Windows-Taskleiste dauerhaft **alle** frei beweglichen Fenster der aktiven Perspektive, nicht nur
die minimierten: ein quadratisches, panelspezifisches Icon je Fenster in der stabilen Reihenfolge
des Öffnens; Fokussieren und Verschieben ändern die Reihenfolge nicht. Vier Zustände
(`WindowState`), nur dezent markiert, ohne Gelb oder Orange: aktiv (dezenter Hintergrund),
sichtbar (normales Icon), verdeckt (dezenter, abgerundeter Rahmen), minimiert (abgedunkeltes
Icon). `PanelHost` leitet den Zustand aus Fenstergeometrie und Z-Reihenfolge der Rahmen ab: das
oberste angedockte Fenster ist aktiv, ein abgedocktes Fenster ist aktiv, wenn seine Stage den
Fokus hat; verdeckt ist ein Fenster, wenn die Vereinigung der darüberliegenden Fenster mindestens
75 % seiner Fläche bedeckt (`WindowOcclusion`, reine Geometrie, mehrere Überdecker zählen
gemeinsam, Überlappungen nur einmal). Tooltip: vollständiger Fenstertitel (Art, Instrument,
Kennung bzw. Handelsplatz, wie das Panel ihn setzt) und der Zustand auf einer zweiten Zeile.
Klick sendet `FocusPanel`: bringt das Fenster nach vorn bzw. stellt ein minimiertes mit Position,
Größe und Maximierung wieder her; Kontextmenü bietet „In den Vordergrund“/„Minimieren“ bzw.
„Wiederherstellen“, Anheften und Schließen. Überlauf als „+n“-Menü, keine zusätzliche Höhe. Das
Icon lässt sich wie ein Seitenleisten-Knopf auf eine Seitenleiste, einen offenen Seitenbereich
oder die Mitte ziehen. Die Panelinstanz bleibt beim Minimieren erhalten; das Fenster wird nur aus
der Arbeitsfläche genommen. Die Überdeckungserkennung dient allein der Orientierung; wiedergefunden
wird jedes Fenster über sein dauerhaftes Icon.

Ein Fenster der Mitte lässt sich zudem an seiner Titelleiste direkt auf eine Seitenleiste oder einen
offenen Seitenbereich ziehen (`MoveTool`); gültige Ziele werden hervorgehoben, Escape bricht ab.
Außerhalb der Ziele bleibt das freie Verschieben mit Einrasten unverändert.

Kopfzeile je Fenster: Kette und Kürzel (nur bei Fenstern mit Instrument, siehe
[Verknüpfung der Fenster](#verknüpfung-der-fenster)), Name der Fensterart, panel-eigene Bedienelemente, dann Optionen (mit
„Anheften“ in einen Slot), Aktualisieren, Abdocken, Maximieren, Minimieren, Schließen – alle als Icons mit Tooltip.
Slot-Kopfzeilen beginnen ebenso mit Kette und Kürzel und zeigen die panel-eigenen Bedienelemente, Optionen (nur wenn
vorhanden), „Als Fenster in die Mitte“ und Ausblenden. Was in einem schmalen Fenster keinen Platz hat, steht im Menü „⋯“,
siehe [Titelleiste eines Fensters](../oberflaeche/bausteine.md#titelleiste-eines-fensters-panelheader).

### Theme-System

`aitrader.css` enthält Geometrie, Abstände und Komponenten für alle Themes; `theme-metal.css`
und `theme-dark.css` definieren nur Farben, Verläufe und Effekte als `-at-*`-Tokens.
`demo.ui.fx.theme.ThemeManager` ist die einzige Stelle, die das aktive Thema kennt: er stylt
jede Scene beim Öffnen (Hauptfenster, abgedockte Panel-Fenster, Dialoge, Alerts über die
Fensterliste), schaltet zur Laufzeit alle offenen Fenster um, ohne Views neu zu erzeugen,
benachrichtigt Canvas-Komponenten (Chart-Palette, analoge Uhr) und speichert die Wahl in den
Benutzereinstellungen. Auswahl: Einstellungen → „Darstellung“ oder Menü → „Darstellung“.
Themes: Metallic (Standard, die ursprüngliche Identität) und Dark (abgestuftes Anthrazit mit
blauem Akzent). Inline-Farben in Views sind untersagt; Komponenten nutzen Style-Klassen.

### Informationshierarchie (gilt für alle Panels)

Die Oberfläche darf mit der Zahl ihrer Funktionen nicht komplexer werden. Für jedes
Bedienelement gilt vor dem Einbau:

| Funktion | Darstellung |
|---|---|
| Häufige Aktion | direkt erreichbar als Icon-Button |
| Seltene Aktion | Optionsmenü |
| Konfiguration | kompaktes Popup oder Menü |
| Erklärung | Tooltip |
| Aktueller Zustand | dezente, anklickbare Anzeige (`ValueChip`), keine ComboBox |
| Fachlicher Inhalt | maximal verfügbarer Platz |

Der Chart ist die Referenz: Kopfzeile mit Name und Kennung (Fenstertitel) sowie Kurs und
Veränderung zum Vortagesschluss; die Kerzen füllen das Fenster; unten links Zeitraum-Pillen
(1T 5T 1M 3M 6M 1J 5J), unten rechts Intervall und Handelsplatz als `ValueChip`, Chartstil
und Einstellungen (Volumen, Zurücksetzen, alle Zeiträume) als Icons. Handelsplatz und
Intervall werden zuerst automatisch nach den Standardregeln gewählt. Die Instrumentsuche
erscheint nur bei unverknüpften Charts in der Kopfzeile.

### Multi-Timeframe-Ansicht (`ai-trader-analysis`, Paket `timeframe`)

Eigenes Gradle-Modul ohne JavaFX-Abhängigkeit, später auch Heimat der Indikatoren
(Ta4j), Vergleiche und Strategien. `Timeframe` ist eine Zweierpotenz-Leiter (8J, 4J, 2J, 1J,
6M, 3M, 6W, 3W, 1½W, 1T; Reihenfolge längster zuerst = Legendenreihenfolge) mit festen
Spektralfarben (warm = kurz: 1T rot, 1½W orange, 3W gelb, 6W gelbgrün, 3M grün, 6M cyan, 1J
blau, 2J indigo, 4J blauviolett, 8J violett), die unabhängig von Thema und Auswahl gleich
bleiben. „1T“ ist der letzte Handelstag nach derselben Regel wie im Chart
([Zeiträume nach Börsentagen](../domain/boersentage.md)); die längeren Zeiträume zählen vom letzten Handelstag zurück.
`MultiTimeframeAnalysis` normalisiert ausschließlich die Zeitachse: der **angeforderte**
Zeitraum (`Timeframe.span`) wird auf die volle Breite abgebildet (x = 0 nomineller Beginn,
x = 1 letzte Kerze), die Kursachse bleibt gemeinsam. Liefert der Anbieter weniger Historie
(etwa fünf von acht Jahren), bleibt der fehlende Anteil links leer und die vorhandenen Kerzen
belegen den rechten Teil im echten Verhältnis (`TimeframeCoverage`: nomineller Beginn, erste
und letzte Kerze, Anteil); nichts wird gestreckt, interpoliert oder aufgefüllt. Verschiebungen
durch Wochenenden und Feiertage (bis sechs Tage) gelten nicht als fehlende Historie.
Modi (`TimeframeMode`): absoluter Kurs, relativ zum aktuellen Kurs, Performance je Zeitraum.
Jeder Punkt behält Datum und Kurs der echten Kerze; es werden nur tatsächlich gelieferte
historische Daten verwendet, fehlende Zeiträume sind ausgegraut. Bei unvollständiger
Historie nennt der Tooltip des Legendenknopfs das erste Datum und den abgedeckten Anteil.

Desktop: `MultiTimeframeChart` (Canvas) zeichnet die Linien, Kürzel-Tags am Linienanfang,
optional den längsten sichtbaren Zeitraum als Fläche, Crosshair mit tatsächlichem Datum und
Kurs je Linie; die Linie unter der Maus wird hervorgehoben, die übrigen gedimmt. Die
Zeitachse gehört der hervorgehobenen Linie und läuft über deren nominellen Zeitraum: im leeren
Anfangsstück zeitproportional, im Datenbereich an den Kerzen. Der
tatsächliche Zeitpunkt des angezeigten Punkts wird auf allen anderen Linien an der zeitlich
zugehörigen Kerze (`MultiTimeframeAnalysis.at`, letzte Kerze bei oder vor dem Zeitpunkt) als
roter, ungefüllter Ring markiert; liegt der Zeitpunkt außerhalb eines Zeitraums, gibt es dort
keinen Marker.
Zeiträume und Farben sind einstellbar (`TimeframePreferences` im Analysemodul: aktive
Zeiträume und Farbe je Zeitraum, Standard = eingebaute Leiter; `TimeframeSettings` im Desktop
hält den aktuellen Wert wie der `ThemeManager` einmal für alle Panels und schreibt
`timeframes.json`). Der Dialog „Zeiträume und Farben“ (Zahnrad im Panel) und
Einstellungen → Chart zeigen je Zeitraum Schalter und Farbwähler, längster zuerst, plus „Standard
wiederherstellen“; abgeschaltete Zeiträume werden nicht geladen und fehlen in Chart und
Legende, der Chart zeichnet über `setPalette`. Ein Klick auf einen Legendeneintrag blendet
die Linie aus und dimmt den Eintrag, der nächste Klick holt beides zurück. Rechts neben der
Legende sitzt ein „+“ wie bei den Perspektiven-Reitern: sein Menü bietet die abgeschalteten
Zeiträume zum Hinzufügen und den Dialog. Rechtsklick auf einen Eintrag öffnet das
Linienmenü: „Zeitraum“ tauscht die Linie gegen einen freien Zeitraum (belegte sind
gesperrt), „Farbe“ bietet die Spektralfarben, einen freien Farbwähler und die Standardfarbe,
dazu „Ausblenden“ und „Aus der Leiter entfernen“. Alles läuft über die gemeinsamen
Präferenzen, andere Panels folgen.
Native Windows-Fensterverwaltung (`ai-trader-adapter-windows`): Das Hauptfenster und
abgedockte Fenster sind `StageStyle.UNDECORATED` und wurden bisher über `stage.setX/setY`
verschoben; Windows sah dabei keinen Verschiebevorgang, PowerToys FancyZones und Windows Snap
blieben stumm. Der Adapter bindet `user32.dll` und `dwmapi.dll` über die Foreign Function &
Memory API (Java 21 Preview, kein JNA, keine DLL): nach `stage.show()` findet
`NativeWindows.attach` das Fenster über einen kurz gesetzten eindeutigen Titel, setzt
`WS_THICKFRAME | WS_MINIMIZEBOX | WS_MAXIMIZEBOX` (FancyZones zont Popup-Fenster nur damit),
ersetzt die Fensterprozedur, damit `WM_NCCALCSIZE` die ganze Fläche als Client-Bereich meldet
(kein sichtbarer Rahmen; maximiert wird um die Rahmendicke der Monitor-DPI eingerückt), und
schaltet DWMs dünnen Rand ab. Beim ersten Drag-Ereignis auf der Titelleiste gibt
`NativeWindows.beginMove` die Maus frei und sendet `WM_NCLBUTTONDOWN`/`HTCAPTION`: Windows
führt seine eigene Verschiebeschleife, meldet `EVENT_SYSTEM_MOVESIZESTART/END`, FancyZones und
Snap reagieren wie bei jedem Fenster; Klicks und Doppelklicks laufen weiter über JavaFX.
`beginMove` kehrt erst zurück, wenn der Nutzer loslässt, und muss deshalb direkt aus dem Mausereignis aufgerufen werden, nie aus
`Platform.runLater`: JavaFX gibt unter Windows eine solche Aufgabe nach der anderen heraus und wartet, bis sie fertig ist. Das
Programm stünde also still, solange der Nutzer das Fenster hält. Aus dem Mausereignis heraus laufen Kurse, Bilder und Aufgaben
weiter, und ein `AnimationTimer` zeigt, wo man das Fenster ablegen kann. Ist das Hauptfenster maximiert, bekommt es zuerst seine
frühere Größe, und Windows übernimmt es nach dem nächsten Bild; vorher kennt das System sie nicht. Beides prüft `SystemMoveTest`
mit einem nachgestellten Windows.
Primär/sekundär sind die logischen Maustasten (Linkshändereinstellung gilt). Die
FFM-Implementierung (`src/ffm`, mit `--enable-preview` übersetzt) wird per Namen geladen; auf
anderen Systemen oder in einer JVM ohne das Flag bleibt alles bei der JavaFX-Steuerung.
Oberfläche, Titelleiste und Themes ändern sich nicht. Nachweis: `WindowsNativeWindowsTest`
(Swing-Fenster: Stile, Client = Fenster), `PerspectiveShellTest` auf Windows (Stage gebunden,
Größe und Titel unverändert).

Launcher (`ai-trader-launcher`, für Java 8 übersetzt, aus Space Harvester übernommen):
`Main-Class` des ausführbaren JARs. Läuft die JVM nicht als Java 21, sucht
`JavaRuntimeFinder` genau ein Java 21 (gemerkte Installation, `ai-trader.java`/
`AI_TRADER_JAVA`, JAVA_HOME, PATH, Herstellerordner, `~/.jdks`, `~/.gradle/jdks`, scoop,
sdkman) und startet dasselbe JAR damit neu; läuft Java 21 ohne `--enable-preview
--enable-native-access=ALL-UNNAMED`, startet es sich selbst damit neu (`ProcessHandle`),
`-Dai-trader.relaunched=true` verhindert Schleifen, Systemeigenschaften und Argumente werden
weitergereicht, ohne Konsole (javaw) erscheinen Fehler als Dialog. Der Einstieg `AiTraderDesktop.main`
ruft denselben Launcher (`relaunchIfFlagsMissing`): ein Start der Hauptklasse ohne die Flags (IDE-
Startkonfiguration, `java -cp`) startet die JVM mit ihnen neu und wartet; unter einem Debugger
(JDWP-Agent) bleibt die JVM stehen, die native Fensterverwaltung ist dann aus. Die geteilte
IntelliJ-Konfiguration `.run/AiTrader.run.xml` setzt die Flags von vornherein. `verifyLauncherInJar`
(Teil von `appJar`) prüft wie bei AskAI: Main-Class ist der Launcher als Java-8-Klassendatei, Einstieg
und FFM-Bindung liegen im JAR. Gradle: `shadowJar`
(`appJar`) baut `AiTrader.jar` mit zusammengeführten Service-Dateien; `run` und die
Desktop-Tests setzen dieselben Flags; die CI startet das JAR mit `--smoke-test`.
Fensterraster (Snap-Zonen, nach dem Vorbild von PowerToys FancyZones): Ein Fenster der
Mitte wird mit der ersten Maustaste am Titel gezogen; ein Klick mit der zweiten Taste während
des Ziehens schaltet die Zonen ein, sie bleiben nach dem Loslassen der zweiten Taste stehen,
ein weiterer Klick schaltet sie aus, ohne das Ziehen zu beenden (Umschalter wie bei
FancyZones, kein Halten; Zustandsautomat `SnapGesture`, UI-unabhängig getestet). `SnapOverlay`
blendet über der zentralen Fläche die Zonen des aktiven Rasters ein, die Zone unter dem
Zeiger wird hervorgehoben; beim Loslassen der ersten Taste mit eingeblendeten Zonen rastet das
Fenster über `SnapPanel(panelId, zone, areaWidth, areaHeight, gap)` in Position und Größe der Zone
ein (Abstand zwischen den Fenstern einstellbar wie in FancyZones, Standard 0 px, also berührend;
Maximierung aufgehoben), ohne Zonen bleibt das freie Verschieben mit
Einrasten an Rändern unverändert; Escape bricht ab. Die Zonenkästen sind unverwaltete Kinder
und werden allein aus der Fläche bemessen (ein verwaltetes Kind wurde je Layoutdurchlauf um
seine Strichbreite größer: das wachsende Raster). Primär/sekundär sind die logischen Tasten,
die Linkshändereinstellung des Systems gilt also. Modell UI-unabhängig im
Core: `SnapZone` (relative Position und Größe, `bounds(area, gap)`), `SnapLayout` (Vorlagen
2 × 2, 2 Spalten, 3 Spalten, 2 × 3, 1 + 2, 3 × 3, 2 Zeilen; `custom(rows, columns)`,
`zoneAt`). `SnapSettings` (Desktop, `snap-layout.json`) hält Standardraster, eigenes
Zeilen × Spalten-Raster und je Perspektive eine Wahl; Einstellungen → Darstellung und
☰ → Fenster anordnen → Raster beim Ziehen. Die Zonen beziehen sich nur auf die zentrale Fläche;
Seitenleisten und Statusleiste bleiben unberührt. `DockPane`/`DockWidget` bleiben bestehen;
der Widget bekommt dafür den Hook `SnapZones` neben `DragDock`.
Chartfenster je Wertpapier (`OpenInstrumentPanel(CHART, …)`): Jede ausdrückliche
Öffnungsaktion (Treffer der Suche, „Im neuen Chart zeigen“ im Menü einer Zeile, Doppelklick im
Optionsschein-/Zertifikatefenster) erzeugt ein neues, unabhängiges Chartfenster. Der
Bus legt das Panel unverknüpft an, wählt das Instrument samt Handelsplatz unter dem eigenen
Schlüssel des Fensters (`PanelState.ownGroup`, Präfix `@`) aus und wendet die
Chart-Regeln und das Standardprofil an. Bereits offene Charts behalten Instrument und
Auswahl; Gruppe A bleibt unberührt. Ein solches Fenster gilt als „unverknüpft“
(`linked()` false, durchgestrichene Kette) und lässt sich über das Menü der Kette jederzeit
verknüpfen oder einer Farbe zuordnen; seine private Auswahl ist Teil der Perspektive und wird wie jede
andere gespeichert und beim Start wiederhergestellt. Order- und Watchlist-Aktionen arbeiten
weiterhin auf der Auswahl der Gruppe A; der Handelsplatzvergleich wechselt bewusst den
Handelsplatz des verknüpften Charts.
Schnellzugriffsleiste: Die untere Chartleiste ist dreigeteilt, links die Zeiträume, rechts
Werkzeuge und Einstellungen, in der Mitte die Schnellzugriffe im Stil der Legende. Im
Chartmodus steht dort je konfiguriertem Indikator eine Pille (Farbpunkt, Name, ×): Linksklick
blendet den Indikator aus oder ein (abgedunkelt, bleibt konfiguriert, wird nicht berechnet),
Rechtsklick öffnet Parameter, Farbe (Vorgaben, freier Farbwähler, Standardfarbe), Ein-/
Ausblenden und Entfernen, das × entfernt ihn. Pillen und Indikator-Popup arbeiten auf
derselben Liste; der Zustand liegt in `OverlaySpec` (`hidden`, `colour`) und damit in den
Chart-Einstellungen der Perspektive, auch über einen Neustart. Im Analysemodus stehen neben
den Zeitraum-Pillen die Referenzebenen als Pillen (SMA 50/200, SMA 20/38/100, Zonen, 52W,
Hoch, Kennzahlen), Klick schaltet die Ebene, gespeichert in den Timeframe-Präferenzen.
Referenzwerte (`ai-trader-analysis`, Paket `reference`): `ReferenceAnalysis.compute(daily)`
berechnet UI-unabhängig aus Tageskerzen die gleitenden Durchschnitte 20/38/50/100/200 (nur
die, für die die Historie reicht), das letzte Golden oder Death Cross der 50er und 200er
Linie mit Datum, 52-Wochen-Hoch und -Tief, den Höchstkurs der verfügbaren Historie mit Datum
(ehrlich als „Hoch seit <Jahr>“ benannt, nie als Allzeithoch), die Entwicklung seit
Jahresbeginn gegen den letzten Vorjahresschluss (nur wenn die Historie den Jahresanfang
abdeckt), RSI 14, ATR 14, ADX 14, das Volumen des letzten Tages relativ zum
20-Tage-Schnitt sowie Unterstützungs- und Widerstandszonen (`PriceZone`: Swing-Hochs und
-Tiefs mit Fenster ±5 Tage, zu Bändern gebündelt bei ≤ 1,5 % Abstand, ab zwei Berührungen, je
drei nächste unter und über dem Kurs). Nicht berechenbare Werte fehlen, statt geschätzt zu
werden. Der Analysemodus zeichnet diese Werte auf der gemeinsamen Kursachse
(Durchschnitte gestrichelt, 52-Wochen-Marken und Höchstkurs gepunktet, Zonen als weiche
Bänder; im Modus „Performance“ nicht, weil jede Linie eine andere Basis hat) und zeigt die
Kennzahlen kompakt in einer Zeile über dem Chart. Die Ebenen (`AnalysisLayer`) schaltet das
Zahnradmenü, gespeichert in den Timeframe-Präferenzen; Quelle ist die längste geladene
Tageshistorie (8J, sonst die nächste). Relative Stärke gegen Branche oder Index fehlt noch,
weil dafür eine Vergleichsreihe nötig ist.
Die Multi-Timeframe-Ansicht ist ein Modus des Chartfensters, keine eigene Fensterart: `ChartPanel` hält
`HistoricalChartView` und (bei Bedarf) `MultiTimeframeView` übereinander. Der Umschalter (`TimeframeSwitch`, ein
Knopf mit Symbol) sitzt oben links im Chart rechts neben dem Volumen und in beiden Ansichten an derselben Stelle,
damit ein zweiter Klick zurückführt; im Titel des Fensters steht er nicht. In sehr schmalen Fenstern bietet ihn das
Menü der Chart-Einstellungen an. Für die Berater und die Trading-Schule heißt die Einstellung
„Multi-Timeframe-Ansicht“ (`TimeframeSwitch.NAME`). An: alle Zeiträume des
Instruments im selben Fenster; aus: der klassische Chart mit allen Einstellungen, Indikatoren
und Zeichnungen, die währenddessen unangetastet bleiben. Instrument, Handelsplatz, Geometrie
und Gruppe bleiben erhalten. Der Zustand ist `ChartSettings.analysis`, wird über
`ConfigureChart(…, analysis)` gesetzt und mit der Perspektive gespeichert. `PanelKind.TIMEFRAMES`
bleibt für gespeicherte Perspektiven lesbar, wird aber nicht mehr angeboten; die Vorlage
„Analyse“ enthält stattdessen ein zweites Chartfenster im Analysemodus.
`MultiTimeframeView` folgt der Auswahlgruppe, lädt je Zeitraum eine Historie
(`Timeframe.request`) und zeigt unten die Legende (längster links), die Veränderung je
Zeitraum, den Modus als `ValueChip` und die Flächenoption unter „Darstellung“. In schmalen Fenstern verlassen
ganze Teile die Leiste, nichts wird abgeschnitten: erst die Referenzebenen, dann die Veränderungen (sie stehen im
Tooltip), Modus und Plus, zuletzt die kürzesten Zeiträume. Alles davon steht auch im Menü „Darstellung“. Panel-Art
`PanelKind.TIMEFRAMES` (mehrfach erlaubt), in der Vorlage „Analyse“ enthalten.
Kreuzungen der Linien sind keine zeitgleichen Ereignisse; der Crosshair macht das sichtbar.

### Technische Indikatoren (`ai-trader-analysis`, Paket `indicator`)

Ta4j 0.18 (für Java 21 gebaut) liefert viele der Berechnungen; was die Bibliothek nicht hat, zu
langsam oder anders als die Erfinder rechnet (RSI, ATR, ADX, Supertrend), steht in `IndicatorMath`.
Beides bleibt vollständig in `Ta4jIndicatorEngine` gekapselt: Domäne und Oberfläche sehen nur `IndicatorType`
(SMA, EMA, Bollinger, Supertrend, RSI, MACD, ATR, ADX, OBV mit Platzierung, Parametern,
Hilfslinien und festem Wertebereich), `IndicatorSpec` (Typ plus Parameter, Umwandlung von und
nach `PanelSettings.OverlaySpec`), `IndicatorResult`/`IndicatorLine` (Linien als double-Arrays
je Kerze, `NaN` für Vorlauf und Lücken) und `IndicatorEngine`. Der Vorlauf wird aus den
Parametern abgeleitet und ausgeblendet; `IndicatorResult.latest` liefert den letzten
zuverlässigen Wert für Assistent und Screener. `IndicatorCatalog.search` ist die Suche.

Chart: ein Icon-Button „Indikatoren“ öffnet `IndicatorPopup` (Suchfeld über dem Katalog,
Klick oder Enter fügt hinzu; darunter die aktiven Indikatoren mit Spinnern je Parameter,
Vorlaufangabe und Entfernen). Jede Änderung geht als vollständige Liste über
`ConfigureChart.overlays` in die Chartkonfiguration (`ChartSettings.overlays`, persistiert als
`indicators` im JSON) und zurück in die Ansicht; der Chart rechnet im Hintergrund neu, bei
neuen Kursdaten ebenso. Kursbezogene Indikatoren liegen auf der Kursskala (Bänder gefüllt,
Supertrend farbig nach Richtung, Legende mit aktuellem Wert); Oszillatoren erhalten eigene,
zeitlich synchronisierte Bereiche zwischen Kurs und Volumen mit Hilfslinien, Histogramm,
Achsenwerten und Fadenkreuz-Ablesung. Farben je Indikatorlinie sind fest
(`IndicatorColours`), eine zweite Instanz desselben Typs wird farblich verschoben.

### Comdirect-Informer-Datenerhebung (GraalPy, Stand 2026-12-19)

Die erprobte Extraktion aus dem privaten Stock-Repository (`scripts/collect_dax.py`,
`collect_index_catalog.py`, `collect_all_index_members.py`, `compare_index_composition.py`)
läuft unverändert in **GraalPy 24.2.1** (Polyglot API, für JDK 21 gebaut) innerhalb der JVM;
keine CPython-Installation. Die Skripte liegen als Ressourcen in
`ai-trader-adapter-comdirect` (`informer/python/scripts`), `PythonRuntime` entpackt sie in das
Datenverzeichnis und startet den Kontext (`python.PythonPath`, Host-Zugriff für den Browser).
`informer_bridge.py` ersetzt den Argos-MCP-Client der Skripte durch eine gleichnamige Fassade
(`call_tool`/`evaluate`) über ein Java-Objekt `BrowserBridge` und reproduziert die
Orchestrierung der `main`-Routinen ohne deren Dateiarchiv; Ergebnisse kommen als JSON und
werden in Java auf Records abgebildet. Die DOM-Ausdrücke, die Filter-Schleife über Regionen
und Branchen, Paginierung, ISIN- und `ID_NOTATION`/`ID_NOTATION_INDEX`-Extraktion,
Duplikaterkennung, Vollständigkeitsstatus und der Snapshot-Vergleich stammen aus den
Originalskripten.

Browser: `PlaywrightBrowserBridge` (Playwright Java wie beim Broker-Login, aber eigener
Headless-Kontext ohne Sitzungscookies, Consent-Banner wird abgelehnt). `page.evaluate`
führt dieselben `async () => {...}`-Ausdrücke aus wie zuvor Argos/Camoufox.

Core (anbieterunabhängig): `MarketIndex`, `IndexCatalog`, `IndexMember`, `IndexComposition`
(Status COMPLETE/PARTIAL/UNAVAILABLE/ERROR, `Change`), Ports `IndexCatalogPort`,
`IndexMembersPort`, `IndexDataStore`; Anwendungsdienst `IndexDirectory` (gespeicherte Daten
sofort, Aktualisierung auf Anforderung, Ereignisse `CatalogUpdated`, `CompositionUpdated`
mit Änderungen gegen den letzten COMPLETE-Snapshot, `Progress`, `Failed`). Speicherung:
`JsonIndexDataStore` unter `~/.ai-trader/informer/` (`index-catalog.json`, je Index
`index-memberships/<ISIN>/<Zeitstempel>.json`, Snapshots werden angehängt, nie
überschrieben; Zeitstempel, Quelle, Status und Fehler je Snapshot; von mehreren gleichen in
Folge bleiben nur der erste und der letzte). Keine Übernahme der GitHub-Archivstruktur.

Was eine Liste wert ist (2026-12-30): Die Mitgliederzahl der Comdirect-Übersicht ist oft älter
als die Liste selbst (Hang Seng China 40 gegen 50). Mehr Mitglieder als gezählt gelten deshalb
als vollständig, und erst unter 90 % spricht die Oberfläche von einem Teil
(`IndexComposition.fragment`). Eine doppelt genannte Aktie verwirft die Liste nicht mehr, eine
Weiterleitung auf dieselbe Seite mit `CIF_Check=true` ist kein Fehler. Eine misslungene, leere
oder deutlich kürzere Lesung verdeckt keine bessere frühere (`IndexDirectory.composition`; die
letzte Antwort steht in `lastReading`).

Desktop: Panel „Marktübersicht“ (`PanelKind.INDICES`, Slot links unten, früher „Indizes“), am
2026-12-30 neu gebaut. Bedienung und Aufbau: [Marktübersicht](../oberflaeche/marktuebersicht.md).

- Datenbeschaffung unsichtbar: `IndexAutoUpdate` (Core) lädt die Indexliste, wenn keine da ist,
  aktualisiert sie im Hintergrund, wenn sie älter als 7 Tage ist, und holt Mitglieder, sobald
  ein Index gewählt wird, die Unternehmensansicht sie braucht oder eine Regions-/Landwahl
  Branchenindizes verorten muss, die `IndexGuide` nicht kennt (fehlend oder älter als 7 Tage;
  Fehler frühestens nach 15 min erneut). Eine Warteschlange, sichtbarer Index zuerst. „Listen
  der Werte jetzt erneuern“ unter ⋯ erzwingt nur Liste und gewählten Index sofort.
- Listen, die niemand ansieht, braucht das Programm trotzdem (Screener, Branchen, Marktkarte,
  Index-Watchlists). `MarketDataUpdates.keepCurrent` erneuert sie deshalb seit dem 2026-12-30
  selbst (`IndexAutoUpdate.renewOne`): höchstens eine je Minute, zuerst die der angebotenen
  Märkte und der Index-Watchlists, ohne Meldung am Bildschirm; nach einem Fehler am nächsten
  Tag, ohne Mitgliederliste nach 30 Tagen, und wenn Comdirect nicht antwortet, mit wachsenden
  Pausen bis vier Stunden.
- Fortschritt und Fehler im Klartext: erster Start mit Fortschrittsbalken („Schritt 14 von
  30 · Automobile · 59 Indizes“), sonst eine dünne Linie über der Liste; technische Meldungen
  werden übersetzt (`IndexAutoUpdate.describe`), gespeicherte Daten bleiben sichtbar.
- Grundbestand: `IndexSeed` legt bei leerem Datenverzeichnis die mitgelieferte echte Erhebung
  ab (Katalog 2026-12-19 über 30 Filter, 128 Mitglieder-Snapshots mit Originalzeitpunkten, aus
  dem Stock-Repo per `tools/index-seed/build_index_seed.py`). Vorhandene Daten werden nie
  überschrieben; veraltete Teile ersetzt die automatische Aktualisierung.
- Herkunft der Zuordnungen (`MarketMap`): Regionen/Branchen sind die Comdirect-Filter, unter
  denen ein Index erschien; Ländernamen darunter (Deutschland, USA …) werden als Land in ihrer
  Region geführt (`MarketGeography`). Branchenindizes haben bei Comdirect keine Region; wo sie
  zu Hause sind, sagt `IndexGuide`. Kennt er einen nicht, zählt das Land (sonst die Region), das
  mindestens 80 % der Mitglieder teilen. Unternehmen: Land = ISIN-Sitzland, Branche = Branchenindizes, in denen das
  Unternehmen Mitglied ist; ohne solche Mitgliedschaft keine Branche (nicht geraten).

Nachweise: `GraalPyCompatibilityTest` führt 35 Originaltests der Collector-Skripte in GraalPy
aus (die drei Vergleichstests starten das Skript per `subprocess` und sind deshalb über den
Bridge-Test abgedeckt); `InformerBridgeTest` fährt Katalog, 40 Mitglieder über zwei
Seiten und den Vergleich durch die Python-Pipeline mit gescripteten DOM-Antworten;
`InformerLiveTest` (nur mit `AITRADER_LIVE_INFORMER=1`, Katalog zusätzlich
`AITRADER_LIVE_INFORMER_CATALOG=1`) hat am 2026-12-19 die 40 DAX-Mitglieder in 15,5 s und
den Katalog mit 128 Indizes über 30 Filter in 205 s live erfasst. Marktübersicht:
`MarketMapTest`, `IndexAutoUpdateTest` (Core), `MarketMapRealDataTest` (echte Erhebung aus dem
Grundbestand), `IndexesFirstRunTest` (FX, leere Installation: Laden ohne Klick, nicht
erreichbares Comdirect), `IndexesViewTest` (FX, Demo-Märkte: Kurse, Gewinner und Verlierer,
Weitergabe, Filter aus anderen Fenstern, schmal und breit).

### Wertpapierinformationen und Derivate-Finder (Comdirect Informer, Stand 2026-12-19)

Dieselbe Browserinfrastruktur (`PlaywrightBrowserBridge`, msedge headless) liest jetzt auch
die Wertpapierseiten und die beiden Finder des Informers. Die Seiten sind serverseitig
gerendert; die Leser holen das HTML über die Bridge (`content()`, `currentUrl()`, `fetch()`)
und werten es in Java mit jsoup aus (`InformerHtml`: Tabellen als `InfoSection`, Label/Wert-
Paare, deutsche Zahlen mit Einheitstext, `title`-Attribute für gekürzte Zellen). Die
GraalPy-Skripte bleiben allein für Indexkatalog und -mitglieder zuständig; eine zweite
Browser- oder Sitzungsverwaltung gibt es nicht.

**Öffentlich vs. Kunden.** Übersicht (Stammdaten, Branche, Marktkapitalisierung, Streubesitz,
KGVe, DIVe, Firmenportrait, Kontakt), Jahresbilanz (fünf Geschäftsjahre: GuV, Bilanz,
Renditen) und Dividendenhistorie sind öffentlich. Bilanzprognose (geschätzte KGV/KBV/KUV) und
Analystenbewertungen zeigt comdirect nur angemeldeten Kunden (`[K]`, „FÜR KUNDEN“, Umleitung
nach `kunde.comdirect.de`). Dafür hält `ComdirectConnection` nach dem Broker-Login die
Cookies der Websitzung als `CustomerWebSession` im Speicher (nie persistiert, nie
protokolliert) und `PlaywrightBrowserBridge(headless, session)` legt sie in seinen Kontext;
eine zweite Anmeldung findet nicht statt. Ohne Sitzung werden die Kundenseiten gar nicht erst
angefragt (`DataAvailability.LOGIN_REQUIRED`); eine abgelaufene Sitzung wird an der
Login-Umleitung erkannt und als solche gemeldet, nie durch Daten ersetzt.

**Core.** `SecurityFundamentals` (ISIN, WKN, Name, Zeitstempel, Quelle, URL, Verfügbarkeit,
`authenticated`, `CompanyProfile`, `FundamentalFigure`-Liste mit Label, Periode, Wert, Einheit,
Art HISTORICAL/CURRENT/ESTIMATE und Originaltext, `DividendRecord`-Liste, Prognose-
Verfügbarkeit, wörtliche `InfoSection`s), `AnalystOpinions` (Anbieter-Konsens getrennt vom
AiTrader-seitig berechneten `AnalystConsensus.derive`, Einzelbewertungen mit Haus, Datum,
normalisierter Empfehlung plus Originalwortlaut, Vorher, Kursziel), Ports `SecurityInfoPort`
und `SecurityInfoStore`; Finder: `FinderForm` (Felder des Anbieters mit Typ TEXT/NUMBER/RANGE/
CHOICE/FLAG/UNDERLYING/DATE/HIDDEN, Optionen, Gruppe, Voreinstellung; Produkttypen),
`FinderQuery` (Parameterwerte des Anbieters, Seite, Sortierung), `FinderResultPage` (Spalten,
Sortierschlüssel, Kriterienzeile, Treffer mit Zellen wörtlich, Seitenzahl, Trefferzahl),
`DerivativeFinderPort` (`form`, `search`, `underlyings`). Dienste: `SecurityInformation`
(gespeicherter Snapshot sofort, Aktualisierung manuell oder automatisch ab konfigurierbarem
Alter, Ereignisse, keine Doppelabrufe) und `DerivativeFinder` (Formulare sechs Stunden im
Cache, die letzten 80 Trefferseiten im Speicher; Suchergebnisse werden nicht archiviert).

**Adapter.** `InformerSecurityInfo` liest Übersicht → `ID_NOTATION` → Jahresbilanz →
Dividenden (→ Bilanzprognose, Analystenbewertung mit Sitzung); jede Jahrestabelle wird zu
Kennzahlen je Periode, die Währung kommt aus der Bilanzierungszeile, Prozentzeilen sind an
ihrem Label erkennbar, Platzhalter bleiben leer. `InformerDerivativeFinder` liest das
Formular `form#FORM` der Finderseite (Radios als Auswahl, `*_FROM/_TO` als Bereich,
`*_VALUE` mit `*_COMPARATOR` als Zahl mit Vergleich, Felder hinter „Mehr Kriterien“ als
Gruppe; Zertifikatetyp über den Umschalter `/inf/derivate/selector/selector.html`), führt
die Suche als die zustandslose GET-URL aus, die auch die Trefferliste selbst benutzt
(`FORM_NAME`, alle Kriterien, `UNDERLYING_TYPE`, `SORT`/`SORTDIR`, `OFFSET` = Seite − 1, 20
Zeilen je Seite), liest Zeilen aus `td[data-label]` (Einzelwertzellen, gesponserte Zeilen
übersprungen), Sortierschlüssel aus Kopf-Links und Sortier-Radios, Trefferzahl und
Kriterienzeile; Basiswerte kommen aus dem Autocomplete-Snippet (`Name|ID_NOTATION`, auch per
ISIN). Speicherung: `JsonSecurityInfoStore` unter `informer/fundamentals/<ISIN>/` und
`informer/analysts/<ISIN>/`, je Erhebung eine Datei, nie überschrieben.

**Desktop.** `PanelKind.COMPANY` („Unternehmen“ mit den Reitern Profil · Bilanz · Prognose ·
Dividende · Analysten · Kennzahlen, siehe [Unternehmen](../oberflaeche/unternehmen.md)) in Slot
rechts unten jeder Vorlage, folgt dem Fenster mit dem Fokus. `PanelKind.ANALYSTS` und
`PanelKind.FUNDAMENTAL_CHART` sind nur noch Einträge im Menü, die dieses Fenster im passenden
Reiter öffnen (`PanelKind.window()`); `PanelKind.WARRANTS`/`CERTIFICATES` (Fenster der Mitte,
mehrfach): das Formular der Bank mit ihrer Trefferliste und, über „Vorschläge“ rechts neben den Reitern, die
Suche nach der eigenen Erwartung, beides beschrieben in [Optionsscheine und Zertifikate finden](../oberflaeche/derivate-finden.md).
Standardkriterien je Finder und Zertifikatetyp: `FinderDefaults`, `finder-defaults.json`. Vorlage „Derivate“ (Chart, beide
Finder, Unternehmen offen). Einstellungen → Firmen und Derivate: automatische Aktualisierung ab n Tagen (0 = manuell).

**Nachweise.** `InformerSecurityInfoTest`/`InformerDerivativeFinderTest` gegen HTML-Fixtures
im Aufbau der Anbieterseiten (`FixtureBrowser`), `SecurityInformationTest`,
`DerivativeFinderTest`, `JsonSecurityInfoStoreTest`, `PerspectiveShellTest`
(Unternehmen im Slot, Vorlage „Derivate“ mit Auswahlübernahme und Suche),
`demo.ui.fx.research.company.CompanyWindowTest` (alle Reiter in der Demo bedient),
`demo.ui.fx.research.finder` (beide Finder in der Demo bedient).
Live (`AITRADER_LIVE_INFORMER=1`): `InformerSecurityInfoLiveTest` (SAP: Portrait, 23 Kennzahlen
über fünf Jahre, 22 Dividendenjahre, Prognose LOGIN_REQUIRED, 3,8 s) und
`InformerDerivativeFinderLiveTest` (Optionsscheinformular 26 Felder, DAX-Calls 607 Treffer
über 31 Seiten mit Sortierung, Zertifikatetypen, Hebel- und Discount-Formular, Knock-outs auf
SAP ca. 6.000 Treffer, Basiswert per Name und ISIN).

### Geometrie- und Komponentenbibliothek (`demo.ui.fx.ui`)

Einheitliche Maße (`Ui`): Kopfzeilen 26 px, Toolbars 30 px, Bedienelemente 24 px,
Icons 13 px, Abstand 6 px; dieselben Werte stehen als Literale in `aitrader.css`, weil
JavaFX-CSS keine numerischen Variablen kennt. Komponenten: `IconButton`,
`ToggleIconButton` (Tooltip mit Tastenkürzel), `CompactComboBox` (nie abgeschnittener Wert),
`Toolbar` (feste Höhe, vertikal zentriert, `grow`/`spacer`/`separator`), `ToolbarSeparator`,
`ValueChip` (anklickbarer Zustand mit Popup-Menü), `Dialogs.decorate` (eigene Titelleiste),
`PanelHeader` (die eine Titelleiste aller Fenster, auch der abgedockten),
`SearchField` (Icon, Feld, Leeren). Die Navigationsleiste ist `toolwindow.ToolRail`.
Icons statt Beschriftungen für Aktualisieren, Suche, Filter, Optionen, Abdocken,
Maximieren, Schließen, Chartstil (Menü mit Stil-Icons), Volumen, Verknüpfung; Text bleibt
für Instrumente, Handelsplätze, Zeiträume, Ordertypen und Handelsaktionen.
`InstrumentPicker` bricht in schmalen Tool Windows auf zwei Zeilen um statt abzuschneiden.

### Perspektiven

`Perspectives` (Core) hält geöffnete Perspektiven in Tab-Reihenfolge, je eine `Workspace`-
Instanz, die aktive Kennung und persistiert debounced über `WorkspaceStore`
(`~/.ai-trader/perspectives.json`, Schema 2). Inaktive Perspektiven bleiben samt Panels und
Abonnements am Leben (`PerspectiveHost`); der Wechsel baut nichts neu auf.

Commands: `CreatePerspective(name, templateId, apart)`, `RenamePerspective`, `DuplicatePerspective`,
`ClosePerspective`, `ActivatePerspective`, `ReorderPerspectives`; Tool Windows: `ShowTool`,
`MoveTool`, `ArrangeTools`, `ResizeTools`. Vorlagen (`PerspectiveTemplates`): Heute,
Marktüberblick, Weltlage, Analyse, Handel planen, Derivate, Trading, Depot; sie sind Startpunkte, keine
Programmfunktionen. Anordnung und erster Wert: `docs/oberflaeche/fensterplaetze.md`.

`WorkspaceState` je Perspektive: `tools: ToolArrangement`, `selections`, `panels`,
`connection`; `WorkspaceConfiguration` ist der persistierte Teil ohne Laufzeitdaten.

### Globale Suche

`GlobalSearch`: rechts in der Titelleiste, kompakt (180 px). Ein Klick hinein oder Strg+K dehnt sie
über den Platz links von ihr aus (420 px), ein Klick woandershin, ein geöffneter Treffer oder Escape
macht sie wieder klein; in der Leiste verschiebt sich dabei nichts. Beide Breiten zieht der Nutzer am
linken Rand, das Ausdehnen lässt sich in den Einstellungen abschalten (`SearchFieldWidth`, gemerkt in
den Preferences). Den Fokus, den JavaFX beim Start oder nach dem Schließen eines Fensters von selbst
vergibt, nimmt die Titelleiste und nicht das Suchfeld.
Treffer im Popup schon beim Tippen, Pfeiltasten, Enter = Chart, Umschalt+Enter = Order,
Alt+Enter = Watchlist. Eindeutige Treffer (ein Ergebnis, exakte WKN/ISIN/Kennung oder ein Name wie „dax“)
öffnet Enter sofort („Ergebnis zuerst“). Dieselbe Trefferliste (`InstrumentFinder`) steht hinter den
Suchfeldern der Fenster; Reihenfolge der Treffer: [Instrumentensuche](../domain/instrumentensuche.md).
Nur hier stehen auch Fenster, Perspektiven, Befehle, Einstellungen, Anleitungen und Fachbegriffe darin, gesammelt auf dem
Reiter „Programm“ (`ProgramSearch`).

### Regelbasierte Standardwerte

`application.defaults`: `SelectionPolicy` mit `ListingRule`s (Typ, Emittent, Zweck Kurs
oder Handel), perspektivenspezifischer Überschreibung, globalem Handelsplatz, optionalem
Merken manueller Wahl und `ChartRule`s (Zeitraum, Intervall, Darstellung je Typ).
Priorität: Nutzerwahl → gemerkt → bevorzugter Handelsplatz der Einstellungen → Typ+Emittent →
Emittent → Typ → Perspektive → global → erstes verfügbares Listing. Nur verfügbare Listings werden gewählt. `Defaults` implementiert
`ListingPreference`, persistiert über `SelectionPolicyStore` (`defaults.json`). Der Bus merkt
sich manuelle Handelsplatzwechsel und wendet Chart-Regeln beim Öffnen neuer Charts an.
Emittentenregeln greifen erst, wenn der Anbieter einen Emittenten liefert (Feld
`Instrument.issuer`, derzeit leer).

### Texte

Keine permanenten Bedienhinweise; Platzhalter und Tooltips statt Labels; Verbindungs- und
Ladezustände als kurze Zustandsworte („Nicht verbunden“, „Lädt …“); interne Begriffe
(TBMX) erscheinen nicht in Nutzertexten (`InstrumentText.failure`).

### Offen

- Einstellungsdialog für `SelectionPolicy` (Regeln editieren); bisher nur Datei.
- Indikator-Menü im Chart, sobald Indikatoren vorhanden sind.
- Rail-Icons für Branchen, Indizes, Screener, Verlauf erst mit Datenquelle.
