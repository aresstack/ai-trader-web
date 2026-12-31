package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import demo.ui.fx.chart.CandleChart;
import com.aresstack.aitrader.domain.ChartStyle;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Historical chart window: instrument and listing selection, range, aggregation period,
 * renderer and a live-updating price and volume chart.
 */
public final class HistoricalChartView extends BorderPane implements AutoCloseable, TitledView {
    private static final DateTimeFormatter UPDATE_TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final MarketOverview overview;
    private final ConnectionController connection;
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private final InstrumentPicker picker;
    private final ComboBox<ChartRange> ranges = new demo.ui.fx.ui.CompactComboBox<>();
    private final ComboBox<AggregationPeriod> periods = new demo.ui.fx.ui.CompactComboBox<>();
    /** Value model of the chart style; shown through {@link #styleButton}, never as a combo. */
    private final ComboBox<ChartStyle> styles = new ComboBox<>();
    private final demo.ui.fx.ui.IconButton styleButton = new demo.ui.fx.ui.IconButton(
            demo.ui.fx.toolwindow.Icons.CANDLES, "Chartstil");
    private final ToggleButton volume = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.VOLUME, "Volumen ein- oder ausblenden");
    /** Plays the running price of this chart as music; only one chart plays at a time. */
    private final ToggleButton music = new demo.ui.fx.ui.ToggleIconButton(
            demo.ui.fx.toolwindow.Icons.NOTE, "Kurs als Musik");
    private Runnable musicSubscription = () -> { };
    private Runnable soundSubscription = () -> { };
    private final CandleChart chart = new CandleChart();
    /** Other securities over the candles, in percent. */
    private final demo.ui.fx.chart.ComparisonControl comparison = new demo.ui.fx.chart.ComparisonControl(chart, java.time.ZoneId.systemDefault());
    private final demo.ui.fx.chart.EventControl happened = new demo.ui.fx.chart.EventControl(chart, java.time.ZoneId.systemDefault());
    /** Where the security is heading, in words beside the legend. */
    private final demo.ui.fx.chart.TrendControl trend;
    private final Label status = new Label();
    /** With less room than this the status stays away. */
    private static final double STATUS_WIDTH = 70;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Chart");
    private final Label price = new Label("–");
    private final Label change = new Label();
    /** What the price shows, as values: a second copy in the window's title bar follows them. */
    private final javafx.beans.property.StringProperty priceText = new javafx.beans.property.SimpleStringProperty("–");
    private final javafx.beans.property.StringProperty changeText = new javafx.beans.property.SimpleStringProperty("");
    private final javafx.beans.property.StringProperty changeHint = new javafx.beans.property.SimpleStringProperty("");
    /** 1 rising, -1 falling, 0 unchanged, 2 while no change is known. */
    private final javafx.beans.property.IntegerProperty changeDirection = new javafx.beans.property.SimpleIntegerProperty(2);
    private javafx.scene.Node rowQuote;
    private javafx.scene.Node titleQuote;
    private javafx.scene.Node cardQuote;
    /** The volume as an indicator: one entry of the indicator list, drawn in the area under the price. */
    private static final com.aresstack.aitrader.analysis.indicator.IndicatorSpec VOLUME =
            com.aresstack.aitrader.analysis.indicator.IndicatorSpec.of(com.aresstack.aitrader.analysis.indicator.IndicatorType.VOLUME);
    private boolean syncingVolume;
    /** The candle under the mouse (else the latest one) in the footer's centre: time and prices, volume and change. */
    private final Label candleValues = new Label();
    private final Label candleExtra = new Label();
    private boolean volumeHasData = true;
    private final demo.ui.fx.ui.SearchField search = new demo.ui.fx.ui.SearchField("Wertpapier suchen …");
    /** The price row; whatever does not fit in a narrow window leaves it whole, the quick access first. */
    private final demo.ui.fx.ui.FitRow header = new demo.ui.fx.ui.FitRow(8);
    /** Quick access: the drawing tools used last, next to the tool buttons. */
    private final javafx.scene.layout.HBox recentTools = new javafx.scene.layout.HBox(2);
    private final demo.ui.fx.ui.ValueChip instrumentChip = new demo.ui.fx.ui.ValueChip("Wertpapier");
    private final demo.ui.fx.ui.ValueChip periodChip = new demo.ui.fx.ui.ValueChip("Intervall");
    private java.util.function.Supplier<Instrument> venueOwner = () -> null;
    private final demo.ui.fx.ui.ValueChip venueChip = new demo.ui.fx.ui.ValueChip("Handelsplatz");
    private final ToggleGroup rangePills = new ToggleGroup();
    private final javafx.scene.layout.HBox pills = new javafx.scene.layout.HBox(2);
    private Subscription quoteSubscription;
    private long quoteVersion;
    private final List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> indicators = new ArrayList<>();
    /** Indicators that stay configured but are not drawn, and the user's colours; both part of the settings. */
    private final java.util.Set<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> hiddenIndicators = new java.util.HashSet<>();
    private final java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, String> indicatorColours = new java.util.HashMap<>();
    /** The sound an indicator makes at its signal, as stored: the sound's id, then "|" and the other average it crosses, if any. */
    private final java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, String> indicatorSounds = new java.util.HashMap<>();
    private final java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, SignalWatch> signalWatches = new java.util.HashMap<>();
    private Object signalSeries;
    private java.time.Instant signalCandle;

    /** Watches one indicator for its signal; {@code other} is the average it is to cross, null for its own signal. */
    private record SignalWatch(com.aresstack.aitrader.analysis.sound.IndicatorSignal signal, com.aresstack.aitrader.analysis.indicator.IndicatorSpec other) {
    }

    /** What an indicator sounds like and, for a moving average, which other one it is to cross. */
    public record IndicatorTone(java.util.Optional<demo.ui.fx.sound.IndicatorSound> sound, String partner) {
        static IndicatorTone parse(String stored) {
            String text = stored == null ? "" : stored;
            int cut = text.indexOf('|');
            return new IndicatorTone(demo.ui.fx.sound.IndicatorSound.parse(cut < 0 ? text : text.substring(0, cut)),
                    cut < 0 ? "" : text.substring(cut + 1).strip());
        }

        String stored() {
            String id = sound.map(demo.ui.fx.sound.IndicatorSound::id).orElse("");
            return partner.isEmpty() ? id : id + "|" + partner;
        }
    }
    private final javafx.scene.layout.HBox quick = new demo.ui.fx.ui.TrimRow(2);
    /** Turns the window into another view of the same security; null where the chart is all there is. */
    private javafx.scene.control.ToggleButton viewSwitch;
    private final com.aresstack.aitrader.analysis.indicator.IndicatorEngine engine =
            new com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine();
    private final demo.ui.fx.chart.IndicatorPopup indicatorPopup = new demo.ui.fx.chart.IndicatorPopup();
    private final demo.ui.fx.ui.IconButton indicatorButton = new demo.ui.fx.ui.IconButton(
            demo.ui.fx.toolwindow.Icons.INDICATORS, "Indikatoren");
    private final demo.ui.fx.ui.IconButton settingsButton = new demo.ui.fx.ui.IconButton(
            demo.ui.fx.toolwindow.Icons.SLIDERS, "Chart-Einstellungen");
    /** How the chart looks under a name; null where nothing offers templates. */
    private demo.ui.fx.chart.TemplateControl templates;
    private List<com.aresstack.aitrader.domain.Candle> candles = List.of();
    /** Chart and candlestick patterns: what is looked for, the button, and the worker that looks. */
    private final java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> patterns =
            java.util.EnumSet.copyOf(com.aresstack.aitrader.analysis.pattern.PatternKind.defaults());
    private boolean patternsChosen;
    /** All patterns out of the picture at once; the selection stays as it is. */
    private boolean patternsHidden;
    private final com.aresstack.aitrader.analysis.pattern.PatternRegistry patternRegistry =
            com.aresstack.aitrader.analysis.pattern.PatternRegistry.standard();
    private final demo.ui.fx.chart.PatternPopup patternPopup = new demo.ui.fx.chart.PatternPopup();
    private final demo.ui.fx.ui.IconButton patternButton = new demo.ui.fx.ui.IconButton(demo.ui.fx.chart.PatternPopup.ICON, "Muster");
    private final ExecutorService patternExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "chart-patterns");
        thread.setDaemon(true);
        return thread;
    });
    private final java.util.concurrent.atomic.AtomicLong patternVersion = new java.util.concurrent.atomic.AtomicLong();
    /** Fingerprint of the closed candles and the selection the chart's patterns were computed for. */
    private long patternFingerprint;
    private int patternResets;
    /** Looks again when the strictness changes, in this chart's list, in another one or in the settings. */
    private final Runnable patternRules =
            com.aresstack.aitrader.analysis.pattern.PatternRules.observe(() -> Platform.runLater(this::patternRulesChanged));
    /** How often patterns were right; null while nobody can say. */
    private demo.ui.fx.research.evidence.PatternRecords patternRecords;
    /** Daily candles before the chart's first candle, for indicators that work on whole trading days. */
    private List<com.aresstack.aitrader.domain.Candle> dailyCandles = List.of();
    private DailyKey dailyKey;
    private boolean dailyLoading;
    private long dailyRetryAt;

    /** @param readOn the trading day it was read on: a list read while a day ran does not know that day's close */
    private record DailyKey(Listing listing, java.time.LocalDate from, java.time.LocalDate readOn) {
    }
    // Data supply diagnostics: the server's list, the newest trade folded in, counts and times of both streams.
    private static final System.Logger DATA_LOG = System.getLogger("demo.ui.fx.chart.data");
    private static final java.util.prefs.Preferences PREFERENCES = java.util.prefs.Preferences.userNodeForPackage(HistoricalChartView.class);
    private static final String DIAGNOSTICS_KEY = "chart.diagnostics";
    private static final java.time.ZoneId ZONE = java.time.ZoneId.systemDefault();
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZONE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private final Label diagnostics = new Label();
    private List<com.aresstack.aitrader.domain.Candle> serverCandles = List.of();
    private final com.aresstack.aitrader.analysis.live.LiveSeries live = new com.aresstack.aitrader.analysis.live.LiveSeries();
    private com.aresstack.aitrader.domain.MarketDataSnapshot.Quote lastTrade;
    private HistoricalDataSnapshot lastSnapshot;
    private com.aresstack.aitrader.domain.MarketDataSnapshot lastQuote;
    /** When candles or a trade last reached this chart; the status line names it once the connection is gone. */
    private java.time.Instant lastUpdateAt;
    /** The listing a window restored before the login waits for; its last candles are shown meanwhile. */
    private String waitingListing;
    /** The candles on screen are remembered ones of an earlier run, not yet replaced by the provider's. */
    private boolean rememberedOnScreen;
    /**
     * The price the change was measured against last, and its day when it was an earlier trade and
     * not the previous close. Kept with the remembered candles, so a chart without a connection
     * shows the change of its last state instead of none.
     */
    private java.math.BigDecimal changeReference;
    private java.time.LocalDate changeReferenceDay;
    private long rememberedAtNanos;
    static final String WAITING = demo.ui.fx.connection.Offline.LATER;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    /** Trading hours of the listing on screen: which day "Heute" means and which prices lie outside the session. */
    private com.aresstack.aitrader.application.chart.VenueHours hours =
            com.aresstack.aitrader.application.chart.VenueHours.unknown(ZONE);
    /**
     * What was asked for, and which of the candles belong to the range. The live series holds the days before the range
     * as well; {@link #candles} are only those on screen.
     */
    private com.aresstack.aitrader.application.chart.ChartSpan span;
    /** An answer with fewer trading days than the range has, held back while more are asked for. */
    private HistoricalDataSnapshot heldBack;
    /** Shows the held back answer when the wider one does not come. */
    private final javafx.animation.PauseTransition heldBackLongEnough = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(4));
    /** The trading day on screen as text beside the price; empty while a longer range is chosen. */
    private final javafx.beans.property.StringProperty dayText = new javafx.beans.property.SimpleStringProperty("");
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("ccc dd.MM.", java.util.Locale.GERMAN);
    /** The period the provider's candles really have; differs from the selected one when it answers coarser. */
    private AggregationPeriod deliveredPeriod;
    /** Second candles ask anew regularly, so their range never outgrows what the provider delivers. */
    private final javafx.animation.PauseTransition secondsRenewal =
            new javafx.animation.PauseTransition(javafx.util.Duration.millis(
                    com.aresstack.aitrader.application.chart.HistoryReach.SECONDS_RENEWAL.toMillis()));
    private Listing diagnosedListing;
    private int historyUpdates;
    private int quoteUpdates;
    private java.time.Instant lastQuoteAt;
    private final java.util.ArrayDeque<Long> historyTimes = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Long> quoteTimes = new java.util.ArrayDeque<>();
    /** Own trading activity in the chart: three separate switches, remembered between sessions. */
    private final javafx.beans.property.BooleanProperty showOrders = new javafx.beans.property.SimpleBooleanProperty();
    private final javafx.beans.property.BooleanProperty showPositions = new javafx.beans.property.SimpleBooleanProperty();
    private final javafx.beans.property.BooleanProperty showExecutions = new javafx.beans.property.SimpleBooleanProperty();
    private Subscription rateNews = () -> { };
    private com.aresstack.aitrader.application.chart.ChartTradeMarkers tradeMarkers =
            new com.aresstack.aitrader.application.chart.ChartTradeMarkers();
    private final ChangeListener<com.aresstack.aitrader.application.chart.TradeActivity> tradeListener =
            (observable, oldValue, value) -> updateTrades();
    private ObservableValue<com.aresstack.aitrader.application.chart.TradeActivity> tradeActivity;
    private long indicatorVersion;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "historical-chart");
        thread.setDaemon(true);
        return thread;
    });
    private boolean updatingPeriods;
    private boolean applyingSettings;
    private java.util.function.Consumer<PanelSettings.ChartSettings> onSettingsChanged = settings -> { };
    private long version;
    private boolean closed;
    private Subscription historySubscription;
    private Subscription themeSubscription = () -> { };
    private final com.aresstack.aitrader.analysis.drawing.DrawingStore drawingStore;
    private com.aresstack.aitrader.analysis.drawing.DrawingScope drawingScope;
    private final demo.ui.fx.chart.DrawingMenu drawingMenu = new demo.ui.fx.chart.DrawingMenu(chart);
    private final demo.ui.fx.ui.IconButton drawingButton = new demo.ui.fx.ui.IconButton(
            demo.ui.fx.chart.DrawingMenu.ICON, "Zeichenwerkzeuge");

    // ── Company figures as indicators ───────────────────────────
    private com.aresstack.aitrader.application.SecurityInformation fundamentalSource;
    private Subscription fundamentalEvents = () -> { };
    private String fundamentalIsin = "";
    private com.aresstack.aitrader.application.fundamentals.FundamentalHistory fundamentals =
            com.aresstack.aitrader.application.fundamentals.FundamentalHistory.empty();
    private boolean fundamentalsLoaded;
    private final java.util.Set<String> fundamentalsAsked = new java.util.HashSet<>();

    // ── Index contributions under the chart ─────────────────────
    private final demo.ui.fx.chart.IndexContributionPane contributionPane = new demo.ui.fx.chart.IndexContributionPane();
    private final javafx.scene.control.SplitPane split = new javafx.scene.control.SplitPane();
    private final ToggleButton contributionButton = new ToggleButton("Indexbeiträge");
    private final ExecutorService contributionExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "index-contributions-load");
        thread.setDaemon(true);
        return thread;
    });
    private demo.ui.fx.chart.IndexContributionSupport contributionSupport;
    private java.util.function.Consumer<Boolean> onContributionsChanged = on -> { };
    /** The index the charted instrument stands for; null for anything else. */
    private com.aresstack.aitrader.domain.MarketIndex chartIndex;
    private long indexLookup;
    private long contributionVersion;
    private boolean contributionLoading;
    private boolean contributionDirty;
    private long contributionLoadedAt;
    private int contributionColumns = -1;
    private HistoryRequest contributionRequest;
    private double splitPosition = 0.5;
    private final javafx.animation.PauseTransition contributionTimer = new javafx.animation.PauseTransition();
    /** How often a running candle may trigger a recalculation; a new candle always does. */
    private static final long CONTRIBUTION_REFRESH_MILLIS = 30_000;

    /** Drawings of all charts share one file and one cache, so two chart windows never overwrite each other. */
    private static com.aresstack.aitrader.analysis.drawing.DrawingStore sharedDrawingStore;
    private static java.nio.file.Path sharedDrawingFile;

    /** Open charts, so a change shows at once in every other chart of the same instrument and venue. */
    private static final java.util.Set<HistoricalChartView> OPEN = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** What is drawn into the charts; an alarm on a drawn line looks it up there. */
    public static synchronized com.aresstack.aitrader.analysis.drawing.DrawingStore sharedDrawingStore() {
        java.nio.file.Path file = AiTraderApplication.dataDirectory().resolve("drawings.json");
        if (!file.equals(sharedDrawingFile)) {
            sharedDrawingStore = new demo.ui.fx.chart.JsonDrawingStore(file);
            sharedDrawingFile = file;
        }
        return sharedDrawingStore;
    }

    public HistoricalChartView(MarketOverview overview, ConnectionController connection) {
        this(overview, connection, sharedDrawingStore());
    }

    public HistoricalChartView(MarketOverview overview, ConnectionController connection,
                               com.aresstack.aitrader.analysis.drawing.DrawingStore drawingStore) {
        this.drawingStore = drawingStore;
        this.overview = overview;
        trend = new demo.ui.fx.chart.TrendControl(overview);
        OPEN.add(this);
        this.connection = connection;
        connection.stateProperty().addListener(connectionListener);
        picker = new InstrumentPicker(overview, "chart");
        picker.setOnStatus(status::setText);
        picker.setOnListingSelected(this::selectListing);
        ranges.setId("chart-ranges");
        periods.setId("chart-periods");
        status.setId("chart-status");
        configureRangeAndPeriod();
        configureAppearance();
        configureTrades();
        configureMusic();
        Button latest = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.SKIP_END,
                "Neueste Kerzen zeigen und automatisch skalieren", "Doppelklick");
        latest.setOnAction(event -> chart.resetView());
        styleButton.setId("chart-styles");
        javafx.scene.control.ContextMenu styleMenu = new javafx.scene.control.ContextMenu();
        demo.ui.fx.present.AdvisorMay.open(styleButton, () -> radioItems(styles, List.of(ChartStyle.values()))).setOnAction(event -> {
            styleMenu.getItems().setAll(radioItems(styles, List.of(ChartStyle.values())));
            styleMenu.show(styleButton, javafx.geometry.Side.BOTTOM, 0, 0);
        });
        // The picker stays the selection model but is not shown; header and footer mirror it.
        picker.setVisible(false);
        picker.setManaged(false);
        demo.ui.fx.ui.IconButton settings = settingsButton;
        settings.setId("chart-settings");
        javafx.scene.control.ContextMenu settingsMenu = new javafx.scene.control.ContextMenu();
        demo.ui.fx.present.AdvisorMay.open(settings, () -> settingsItems(latest)).setOnAction(event -> {
            settingsMenu.getItems().setAll(settingsItems(latest));
            settingsMenu.show(settings, javafx.geometry.Side.TOP, 0, -2);
        });
        configureHeader();
        configureFooter();
        javafx.scene.layout.Region grow = new javafx.scene.layout.Region();
        javafx.scene.layout.HBox.setHgrow(grow, javafx.scene.layout.Priority.ALWAYS);
        status.getStyleClass().add("caption");
        status.setMaxWidth(Double.MAX_VALUE);
        javafx.scene.layout.HBox.setHgrow(status, javafx.scene.layout.Priority.SOMETIMES);
        indicatorButton.setId("chart-indicators");
        indicatorPopup.setOnChange(this::indicatorsChanged);
        indicatorPopup.setAvailable(this::available);
        indicatorPopup.setColours(this::indicatorColour);
        indicatorButton.setOnAction(event -> {
            loadFundamentals(false);
            indicatorPopup.show(indicatorButton, List.copyOf(indicators));
        });
        configureDrawings();
        configureContributions();
        comparison.setOnBoxes(this::rebuildQuickBar);
        comparison.setOnChosen(this::settingsChanged);
        patternButton.setId("chart-patterns");
        patternPopup.setOnChange(this::patternsChanged);
        patternPopup.setOnPatternsHidden(this::setPatternsHidden);
        patternPopup.setOnFilter(this::setPatternFilter);
        patternPopup.setOnLines(this::setPatternLines);
        patternButton.setOnAction(event -> {
            patternPopup.showFilter(chart.patternFilter());
            patternPopup.showLines(chart.patternLines());
            patternPopup.show(patternButton, patterns, patternsHidden);
        });
        // One click for all of them: the right mouse button takes the patterns out of the chart and back.
        patternButton.setOnMouseClicked(event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.SECONDARY) setPatternsHidden(!patternsHidden);
        });
        showPatternState();
        quick.setId("chart-quick-bar");
        quick.getStyleClass().add("pill-row");
        quick.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        chart.setLowerCollapsed(ChartPreferences.lowerCollapsed());
        chart.setOnLowerCollapsed(ChartPreferences::setLowerCollapsed);
        javafx.scene.layout.Region growRight = new javafx.scene.layout.Region();
        javafx.scene.layout.HBox.setHgrow(growRight, javafx.scene.layout.Priority.ALWAYS);
        // In a narrow window nothing is squeezed or cut: the candle counter narrows down, then whole
        // controls leave: volume and change of the candle first, then the ones the settings menu offers
        // as well (trading venue, range, interval), the candle's prices last. Chart style and settings stay.
        demo.ui.fx.ui.FitRow footer = new demo.ui.fx.ui.FitRow(demo.ui.fx.ui.Ui.GAP);
        footer.getStyleClass().addAll("toolbar", "chart-footer");
        footer.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        footer.setMinHeight(demo.ui.fx.ui.Ui.TOOLBAR_HEIGHT);
        footer.setPrefHeight(demo.ui.fx.ui.Ui.TOOLBAR_HEIGHT);
        footer.setMaxHeight(demo.ui.fx.ui.Ui.TOOLBAR_HEIGHT);
        for (javafx.scene.layout.Region region : List.of(pills, contributionButton, periodChip, venueChip, music, styleButton, settings)) {
            region.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        }
        status.setMinWidth(0);
        status.widthProperty().addListener((observable, before, width) -> showStatusWhereItFits());
        status.textProperty().addListener((observable, before, text) -> showStatusWhereItFits());
        footer.shrinks(status);
        javafx.scene.Node extraSlot = footer.givesWay(candleExtra, demo.ui.fx.ui.Ui.GAP);
        // The music button leaves early; the settings menu offers the music as well.
        javafx.scene.Node musicSlot = footer.givesWay(music, demo.ui.fx.ui.Ui.GAP);
        javafx.scene.Node venueSlot = footer.givesWay(venueChip, demo.ui.fx.ui.Ui.GAP);
        javafx.scene.Node contributionSlot = footer.givesWay(contributionButton, demo.ui.fx.ui.Ui.GAP);
        javafx.scene.Node pillSlot = footer.givesWay(pills, demo.ui.fx.ui.Ui.GAP);
        javafx.scene.Node periodSlot = footer.givesWay(periodChip, demo.ui.fx.ui.Ui.GAP);
        // The candle's values stand in the centre. Their width only grows, so nothing jumps while the
        // mouse moves. Volume and change leave before anything else, the prices after everything else.
        candleValues.setId("chart-candle-values");
        candleExtra.setId("chart-candle-extra");
        for (Label label : List.of(candleValues, candleExtra)) {
            label.getStyleClass().add("chart-readout");
            label.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        }
        javafx.scene.Node valuesSlot = footer.givesWay(candleValues, demo.ui.fx.ui.Ui.GAP);
        chart.setOnReadout(readout -> {
            showReadout(candleValues, readout.candle());
            showReadout(candleExtra, readout.extra().strip());
        });
        footer.getChildren().addAll(pillSlot, status, grow, valuesSlot, extraSlot, growRight, contributionSlot, periodSlot, venueSlot, musicSlot, styleButton, settings);
        demo.ui.fx.ui.Ui.clipToBounds(footer);
        chart.setId("chart-plot");
        // In a low window the candles give way as far as they can still be painted; the rows above and below them stay whole.
        chart.setMinHeight(120);
        chart.setPlaceholder("Kein Wertpapier ausgewählt");
        chart.setCaption("");
        chart.setDark(demo.ui.fx.theme.ThemeManager.get().dark());
        contributionPane.setDark(demo.ui.fx.theme.ThemeManager.get().dark());
        themeSubscription = demo.ui.fx.theme.ThemeManager.get().onChange(theme -> {
            chart.setDark(theme.dark());
            contributionPane.setDark(theme.dark());
            comparison.themeChanged();
        });
        setTop(header());
        setCenter(chart);
        setBottom(new javafx.scene.layout.VBox(footer, picker));
        // The frame decides the size: header and footer never push the content wider than the window.
        setMinWidth(0);
        setMinHeight(0);
    }

    /**
     * The contribution pane shares the chart's time axis: the chart reports its window after every
     * rendering pass, the pane reports spans, hovered columns and zoom back. The button only shows
     * for an instrument that is an index of the catalog.
     */
    private void configureContributions() {
        contributionButton.setId("chart-contributions");
        contributionButton.getStyleClass().add("pill");
        contributionButton.setFocusTraversable(false);
        contributionButton.setTooltip(new Tooltip("Bestandteile des Index unter dem Chart: wer hat die Bewegung getragen, gebremst oder kaum beeinflusst?"
                + "\nZeitraum markieren: in der Matrix ziehen oder im Chart Umschalt + ziehen. Doppelklick oder Esc hebt die Auswahl auf."));
        contributionButton.setVisible(false);
        contributionButton.setManaged(false);
        contributionButton.selectedProperty().addListener((observable, before, on) -> {
            layoutContributions();
            if (!applyingSettings) onContributionsChanged.accept(on);
        });
        contributionTimer.setOnFinished(event -> reloadContributions(false));
        secondsRenewal.setOnFinished(event -> renewHistory());
        split.setOrientation(javafx.geometry.Orientation.VERTICAL);
        split.setId("chart-split");
        chart.setOnTimeView(contributionPane::setTimeView);
        contributionPane.setOnHover(chart::setLinkedIndex);
        contributionPane.setOnZoom(chart::zoomTime);
        contributionPane.setOnPan(chart::panCandles);
        contributionPane.setOnWheelPan(chart::panByWheel);
        contributionPane.setOnSelection(this::selectSpan);
        contributionPane.setOnOptionsChanged(() -> ChartPreferences.setContributionOptions(contributionPane.options()));
        contributionPane.applyOptions(ChartPreferences.contributionOptions());
        contributionPane.setIndustryColours(ChartPreferences.industryColours(), ChartPreferences::setIndustryColours);
        contributionPane.setOnOpenMember(member -> {
            if (contributionSupport != null) contributionSupport.openMember(member, ranges.getValue(), periods.getValue());
        });
    }

    /**
     * The source of the company figures offered among the indicators (revenue, earnings per share,
     * dividend and the like, one value per fiscal year). Without it they are listed but greyed out.
     */
    public void setFundamentals(com.aresstack.aitrader.application.SecurityInformation information) {
        fundamentalSource = information;
        fundamentalEvents.close();
        fundamentalEvents = information == null ? () -> { } : information.observe(event -> {
            if (event instanceof com.aresstack.aitrader.application.SecurityInformation.Event.FundamentalsUpdated updated) {
                Platform.runLater(() -> {
                    if (!closed && updated.snapshot().isin().equalsIgnoreCase(fundamentalIsin)) loadFundamentals(true);
                });
            }
        });
        loadFundamentals(true);
    }

    /** The figures the charted security has, as far as they are read; for tests and the assistant. */
    public com.aresstack.aitrader.application.fundamentals.FundamentalHistory fundamentals() {
        return fundamentals;
    }

    /** Every indicator can be chosen; only a company figure this security does not have cannot. */
    private boolean available(com.aresstack.aitrader.analysis.indicator.IndicatorType type) {
        return !type.fundamental() || fundamentalAvailable(type);
    }

    private boolean fundamentalAvailable(com.aresstack.aitrader.analysis.indicator.IndicatorType type) {
        return com.aresstack.aitrader.analysis.indicator.FundamentalIndicators.available(type, fundamentals);
    }

    /**
     * Read the stored figures of the charted security, off the FX thread. While a figure is among
     * the indicators, figures that are missing or old are fetched once per security; the new
     * snapshot comes back through the source's event.
     */
    private void loadFundamentals(boolean again) {
        Instrument instrument = picker.instrument();
        String isin = instrument == null || instrument.isin() == null ? "" : instrument.isin().strip().toUpperCase(java.util.Locale.ROOT);
        boolean wanted = indicators.stream().anyMatch(spec -> spec.type().fundamental());
        com.aresstack.aitrader.application.SecurityInformation source = fundamentalSource;
        boolean fetch = wanted && source != null && !isin.isEmpty() && fundamentalsAsked.add(isin);
        boolean changed = !isin.equals(fundamentalIsin);
        if (changed) {
            fundamentalIsin = isin;
            fundamentals = com.aresstack.aitrader.application.fundamentals.FundamentalHistory.empty();
            fundamentalsLoaded = false;
        }
        if (source == null || isin.isEmpty()) {
            if (!fundamentalsLoaded) {
                fundamentalsLoaded = true;
                rebuildQuickBar();
            }
            return;
        }
        if (!changed && !again && !fetch) return;
        Thread loader = new Thread(() -> {
            try {
                var history = com.aresstack.aitrader.application.fundamentals.FundamentalHistory.of(source.fundamentalsHistory(isin));
                Platform.runLater(() -> {
                    if (closed || !isin.equals(fundamentalIsin)) return;
                    fundamentals = history;
                    fundamentalsLoaded = true;
                    rebuildQuickBar();
                    indicatorPopup.setAvailable(this::available);
                    if (indicators.stream().anyMatch(spec -> spec.type().fundamental())) recomputeIndicators();
                });
                if (fetch) source.ensureFundamentals(isin);
            } catch (RuntimeException failure) {
                // No figures: the boxes stay greyed out; the company window reports why.
            }
        }, "chart-fundamentals");
        loader.setDaemon(true);
        loader.start();
    }

    /** Offer to compare with other securities; {@code null} takes the comparison out of the chart. */
    public void setComparisons(demo.ui.fx.chart.ComparisonSource source) {
        comparison.setSource(overview, source);
    }

    /** The securities compared with, e.g. for tests and the assistant. */
    public demo.ui.fx.chart.ComparisonControl comparison() {
        return comparison;
    }

    /** What happened to the charted security, as marks at the time axis; {@code null} takes them out of the chart. */
    public void setEvents(com.aresstack.aitrader.application.chart.ChartEvents events) {
        // Only a chart of one day begins with the price its change is measured from.
        happened.setPriceBefore(() -> oneDay() ? changeReference : null);
        happened.setSource(events);
    }

    public demo.ui.fx.chart.EventControl events() {
        return happened;
    }

    /** Where the security is heading over weeks, months and a year. */
    public demo.ui.fx.chart.TrendControl trend() {
        return trend;
    }

    /** Offer the index contributions; {@code null} hides them. */
    public void setIndexContributions(demo.ui.fx.chart.IndexContributionSupport support) {
        contributionSupport = support;
        lookUpIndex(picker.instrument());
    }

    public void setOnContributionsChanged(java.util.function.Consumer<Boolean> handler) {
        onContributionsChanged = handler == null ? on -> { } : handler;
    }

    /** Switch the contributions on or off, e.g. from the stored window settings; the button follows. */
    public void setContributions(boolean on) {
        boolean before = applyingSettings;
        applyingSettings = true;
        try {
            contributionButton.setSelected(on);
        } finally {
            applyingSettings = before;
        }
    }

    public boolean contributions() {
        return contributionButton.isSelected();
    }

    /** The pane under the chart, e.g. for tests and the assistant. */
    public demo.ui.fx.chart.IndexContributionPane contributionPane() {
        return contributionPane;
    }

    public demo.ui.fx.chart.CandleChart chart() {
        return chart;
    }

    /** True while the pane is shown: the instrument is an index and the switch is on. */
    public boolean contributionsShown() {
        return getCenter() == split;
    }

    private void selectSpan(int from, int to) {
        contributionPane.setSelection(from, to);
        chart.setSelectedRange(from, to);
    }

    /** Find out off the FX thread whether the instrument is an index of the catalog. */
    private void lookUpIndex(Instrument instrument) {
        long request = ++indexLookup;
        demo.ui.fx.chart.IndexContributionSupport support = contributionSupport;
        if (support == null || instrument == null) {
            showIndex(null);
            return;
        }
        contributionExecutor.submit(() -> {
            com.aresstack.aitrader.domain.MarketIndex found;
            try {
                found = support.indexOf(instrument).orElse(null);
            } catch (RuntimeException unavailable) {
                found = null;
            }
            com.aresstack.aitrader.domain.MarketIndex index = found;
            Platform.runLater(() -> {
                if (!closed && indexLookup == request) showIndex(index);
            });
        });
    }

    private void showIndex(com.aresstack.aitrader.domain.MarketIndex index) {
        boolean same = index == null ? chartIndex == null : chartIndex != null && index.isin().equals(chartIndex.isin());
        chartIndex = index;
        contributionButton.setVisible(index != null);
        contributionButton.setManaged(index != null);
        if (same) return;
        layoutContributions();
    }

    /** Put the pane under the chart or take it away; the chart gives the row names room on its left. */
    private void layoutContributions() {
        boolean show = chartIndex != null && contributionButton.isSelected();
        if (show == contributionsShown()) {
            if (show) reloadContributions(true);
            return;
        }
        if (show) {
            setCenter(null);
            split.getItems().setAll(chart, contributionPane);
            javafx.scene.control.SplitPane.setResizableWithParent(contributionPane, true);
            setCenter(split);
            split.setDividerPositions(splitPosition);
            chart.setLeftInset(demo.ui.fx.chart.IndexContributionPane.NAME_WIDTH);
            chart.setRangeSelection(true, this::selectSpan);
            reloadContributions(true);
        } else {
            if (!split.getDividers().isEmpty()) splitPosition = split.getDividerPositions()[0];
            contributionVersion++;
            contributionLoading = false;
            split.getItems().clear();
            setCenter(chart);
            chart.setLeftInset(0);
            chart.setRangeSelection(false, null);
            chart.setLinkedIndex(-1);
        }
    }

    /**
     * Calculate the contributions for the candles the chart shows. A new instrument, range or
     * interval starts over and drops whatever is still on its way; a live update of the same
     * series recalculates when a candle was added, otherwise at most every half minute.
     */
    private void reloadContributions(boolean fresh) {
        if (!contributionsShown() || chartIndex == null || contributionSupport == null) return;
        if (fresh) {
            contributionVersion++;
            contributionLoading = false;
            contributionColumns = -1;
            selectSpan(-1, -1);
            contributionPane.setIndexName(shortIndexName(), periods.getValue() == AggregationPeriod.ONE_DAY);
            contributionPane.setMessage(candles.isEmpty()
                    ? connection.state() == ConnectionController.State.CONNECTED ? "Lädt …" : "Nicht verbunden"
                    : "Kursreihen der Indexmitglieder werden geladen …");
        }
        if (candles.isEmpty() || contributionRequest == null) return;
        if (contributionLoading) {
            contributionDirty = true;
            return;
        }
        long now = System.currentTimeMillis();
        long wait = CONTRIBUTION_REFRESH_MILLIS - (now - contributionLoadedAt);
        if (!fresh && candles.size() == contributionColumns && wait > 0) {
            // The update is not dropped: the latest candles are calculated once the pause is over.
            contributionTimer.stop();
            contributionTimer.setDuration(javafx.util.Duration.millis(wait + 50));
            contributionTimer.playFromStart();
            return;
        }
        contributionTimer.stop();
        long request = contributionVersion;
        List<com.aresstack.aitrader.domain.Candle> source = candles;
        AggregationPeriod period = periods.getValue();
        HistoryRequest range = contributionRequest;
        com.aresstack.aitrader.domain.MarketIndex index = chartIndex;
        demo.ui.fx.chart.IndexContributionSupport support = contributionSupport;
        contributionLoading = true;
        contributionDirty = false;
        contributionExecutor.submit(() -> {
            java.util.Optional<com.aresstack.aitrader.analysis.contribution.IndexContributions.Result> result = java.util.Optional.empty();
            String failure = null;
            try {
                result = support.service().load(index.isin(), source, period, range,
                        () -> closed || contributionVersion != request, done -> { });
                if (result.isEmpty()) failure = "Für " + index.name() + " ist noch keine Mitgliederliste erfasst.";
            } catch (java.util.concurrent.CancellationException moved) {
                return;
            } catch (RuntimeException failed) {
                failure = "Indexbeiträge: " + InstrumentText.failure(failed);
            }
            var loaded = result;
            String message = failure;
            Platform.runLater(() -> {
                // An answer for an index, range or interval the user has left is dropped.
                if (closed || contributionVersion != request) return;
                contributionLoading = false;
                contributionLoadedAt = System.currentTimeMillis();
                contributionColumns = source.size();
                contributionPane.setWeightsNote(support.weightsNote(index.isin()));
                if (loaded.isPresent()) contributionPane.setResult(loaded.get());
                else contributionPane.setMessage(message);
                if (contributionDirty) reloadContributions(false);
                else if (loaded.isPresent() && support.weightsPending()) {
                    // Company data for the weights is on its way, also when most of it is there already: look again by itself, the price series are kept.
                    contributionTimer.stop();
                    contributionTimer.setDuration(javafx.util.Duration.millis(CONTRIBUTION_REFRESH_MILLIS));
                    contributionTimer.playFromStart();
                }
            });
        });
    }

    private String shortIndexName() {
        Instrument instrument = picker.instrument();
        String name = instrument != null && !instrument.name().isBlank() ? instrument.name() : chartIndex.name();
        return name.replace(" Performance-Index", "").replace("®", "").strip();
    }

    /** Drawing tools behind one button; drawings are saved per instrument and venue on every change. */
    private void configureDrawings() {
        drawingButton.setId("chart-drawings");
        demo.ui.fx.present.AdvisorMay.open(drawingButton, () -> drawingMenu.toolMenu().getItems())
                .setOnAction(event -> drawingMenu.toolMenu().show(drawingButton, javafx.geometry.Side.BOTTOM, 0, 2));
        demo.ui.fx.chart.DrawingLayer layer = chart.drawings();
        layer.addToolListener(tool -> {
            drawingButton.setIcon(tool == null ? demo.ui.fx.chart.DrawingMenu.ICON : tool.icon());
            drawingButton.setTooltipText(tool == null ? "Zeichenwerkzeuge"
                    : "Zeichenmodus: " + tool.label() + " (Esc beendet)");
            if (tool == null) drawingButton.getStyleClass().remove("drawing-active");
            else if (!drawingButton.getStyleClass().contains("drawing-active")) drawingButton.getStyleClass().add("drawing-active");
            if (tool != null) rememberTool(tool);
            else showRecentTools();
        });
        recentTools.setId("chart-recent-tools");
        recentTools.setAlignment(javafx.geometry.Pos.CENTER);
        showRecentTools();
        layer.setOnChange(this::saveDrawings);
        layer.setPrompter(prompt -> {
            javafx.scene.control.TextInputDialog dialog = new javafx.scene.control.TextInputDialog();
            dialog.setTitle("Zeichnung");
            dialog.setHeaderText(null);
            dialog.setContentText(prompt.label());
            if (getScene() != null) dialog.initOwner(getScene().getWindow());
            return dialog.showAndWait();
        });
        chart.setOnDrawingMenu((x, y) -> drawingMenu(x, y).show(chart, x, y));
        chart.setOnPatternMenu((matches, x, y) -> withActions(patternMenu(matches)).show(chart, x, y));
        chart.setOnGlowMenu((found, at) -> withActions(glowMenu(found)).show(chart, at.getX(), at.getY()));
        chart.setOnSpotMenu(spot -> spotMenu(spot).show(chart, spot.screenX(), spot.screenY()));
    }

    // ── Right click and price lines ────────────────────────────

    /**
     * A drawing the user has clicked with the right button.
     *
     * @param price the price under the mouse, or null below the price area
     */
    public record DrawingSpot(com.aresstack.aitrader.analysis.drawing.Drawing drawing, java.math.BigDecimal price, double screenX, double screenY) {
    }

    /** The security the chart shows now; null while it shows none. */
    public Instrument instrument() {
        return picker.instrument();
    }

    /** Where its prices come from; null while no venue is chosen. */
    public Listing listing() {
        return picker.listing();
    }

    private java.util.function.Function<DrawingSpot, List<MenuItem>> drawingActions = spot -> List.of();
    private java.util.function.Function<java.math.BigDecimal, List<MenuItem>> spotActions = price -> List.of();

    /** What the program offers for a drawing, above the entries that change how it looks. */
    public void setDrawingActions(java.util.function.Function<DrawingSpot, List<MenuItem>> actions) {
        drawingActions = actions == null ? spot -> List.of() : actions;
    }

    /** The menu of the drawing that is selected. */
    javafx.scene.control.ContextMenu drawingMenu(double screenX, double screenY) {
        javafx.scene.control.ContextMenu menu = drawingMenu.drawingMenu();
        List<MenuItem> actions = chart.drawings().selected()
                .map(drawing -> drawingActions.apply(new DrawingSpot(drawing, chart.spot().price(), screenX, screenY))).orElse(List.of());
        if (!actions.isEmpty()) {
            menu.getItems().add(0, new SeparatorMenuItem());
            menu.getItems().addAll(0, actions);
        }
        return withActions(menu);
    }

    /**
     * What the program offers for the charted security at a price: the common entries every window with
     * securities has. The price is the one under the mouse, or null below the price area.
     */
    public void setSpotActions(java.util.function.Function<java.math.BigDecimal, List<MenuItem>> actions) {
        spotActions = actions == null ? price -> List.of() : actions;
    }

    /** The menu of a place where the picture has none of its own: the common entries, then what the chart itself can do there. */
    javafx.scene.control.ContextMenu spotMenu(CandleChart.Spot spot) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        menu.getItems().addAll(spotActions.apply(spot.price()));
        if (!menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().add(drawingMenu.here(spot));
        return menu;
    }

    /** Below the entries of a drawing or a pattern the common ones for the price there; none appears twice. */
    private javafx.scene.control.ContextMenu withActions(javafx.scene.control.ContextMenu menu) {
        java.util.Set<String> there = new java.util.HashSet<>();
        for (MenuItem item : menu.getItems()) if (item.getText() != null) there.add(item.getText());
        List<MenuItem> actions = demo.ui.fx.ui.MenuDividers.tidy(spotActions.apply(chart.spot().price()).stream()
                .filter(item -> item.getText() == null || !there.contains(item.getText())).toList());
        if (actions.isEmpty()) return menu;
        menu.getItems().add(new SeparatorMenuItem());
        menu.getItems().addAll(actions);
        return menu;
    }

    private com.aresstack.aitrader.application.chart.PriceLines priceLines;
    private java.util.function.Supplier<Instrument> priceLinesOf = () -> null;
    private Subscription priceLineEvents = () -> { };

    /**
     * Horizontal price lines other parts of the program have for the charted security. They are asked again
     * whenever one of them says its lines changed; a line the user moved goes back to the part it came from.
     *
     * @param window whose window the chart is in, asked every time: in that of a warrant its share has the lines of this
     *               warrant only; null for the charted security itself
     */
    public void setPriceLines(com.aresstack.aitrader.application.chart.PriceLines lines, java.util.function.Supplier<Instrument> window) {
        priceLineEvents.close();
        priceLines = lines;
        priceLinesOf = window;
        priceLineEvents = lines == null ? () -> { } : lines.listen(() -> {
            if (Platform.isFxApplicationThread()) showPriceLines();
            else Platform.runLater(this::showPriceLines);
        });
        chart.setOnPriceLineMoved((shown, price) -> {
            shown.source().moved(shown.line(), picker.instrument(), picker.listing(), price);
            // The line stands where its owner has it now, also when it did not follow.
            showPriceLines();
        });
        showPriceLines();
    }

    private void showPriceLines() {
        if (closed) return;
        chart.setPriceLines(priceLines == null || picker.instrument() == null ? List.of()
                : priceLines.lines(picker.instrument(), picker.listing(), priceLinesOf.get()));
    }

    private java.util.function.Consumer<com.aresstack.aitrader.analysis.pattern.PatternMatch> onAskAdvisor;

    /** Who hands a pattern to the advisor; without it the menu entry is greyed out. */
    public void setOnAskAdvisor(java.util.function.Consumer<com.aresstack.aitrader.analysis.pattern.PatternMatch> handler) {
        onAskAdvisor = handler;
    }

    /** Who knows how often a pattern was right: a line in the box at its symbol, an entry in its menu and the figures in the list. */
    public void setPatternRecords(demo.ui.fx.research.evidence.PatternRecords records) {
        patternRecords = records;
        chart.patternLayer().setRemark(match -> patternRecords == null ? "" : patternRecords.line(match, candlePeriod()));
        patternPopup.setRecords(records, this::candlePeriod);
    }

    /** What opens the settings of the recognition from the list of patterns; without it the list has no button for them. */
    public void setOnPatternSettings(Runnable handler) {
        patternPopup.setOnSettings(handler);
    }

    /**
     * The one menu of a right-click on a pattern's symbol: ask the advisor about it, and let it glow as an
     * advisor would (this one, or all of its kind) or take its glow away again. A symbol that stands for
     * several patterns of one candle has a submenu for each.
     */
    public javafx.scene.control.ContextMenu patternMenu(List<com.aresstack.aitrader.analysis.pattern.PatternMatch> matches) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        for (com.aresstack.aitrader.analysis.pattern.PatternMatch match : matches) {
            if (matches.size() == 1) {
                menu.getItems().addAll(patternItems(match));
            } else {
                javafx.scene.control.Menu one = new javafx.scene.control.Menu(match.kind().label());
                one.getItems().addAll(patternItems(match));
                menu.getItems().add(one);
            }
        }
        return menu;
    }

    private List<MenuItem> patternItems(com.aresstack.aitrader.analysis.pattern.PatternMatch match) {
        List<MenuItem> items = new ArrayList<>();
        MenuItem ask = new MenuItem("Berater fragen");
        ask.setId("pattern-ask-advisor");
        ask.setDisable(onAskAdvisor == null);
        ask.setOnAction(event -> onAskAdvisor.accept(match));
        items.add(ask);
        if (patternRecords != null) items.add(patternRecords.item(match, candlePeriod()));
        items.add(demo.ui.fx.ui.Terms.question(match.kind().label()));
        items.add(new SeparatorMenuItem());
        String id = demo.ui.fx.chart.PatternLayer.id(match);
        List<demo.ui.fx.chart.GlowLayer.Highlight> glowing = chart.glow().highlights().stream().filter(highlight ->
                chart.glow().matches(highlight).stream().anyMatch(one -> demo.ui.fx.chart.PatternLayer.id(one).equals(id))).toList();
        if (glowing.isEmpty()) {
            // The same way an advisor highlights: the next free neon colour, removed by a right-click.
            String label = match.kind().label();
            MenuItem one = new MenuItem("Hervorheben");
            one.setId("pattern-glow-one");
            one.setOnAction(event -> highlight(label, java.util.EnumSet.of(match.kind()), id, ""));
            MenuItem kind = new MenuItem("Alle „" + label + "“ hervorheben");
            kind.setId("pattern-glow-kind");
            kind.setOnAction(event -> highlight(label, java.util.EnumSet.of(match.kind()), null, ""));
            items.add(one);
            items.add(kind);
        } else {
            for (demo.ui.fx.chart.GlowLayer.Highlight highlight : glowing) {
                items.addAll(glowItems(new demo.ui.fx.chart.GlowLayer.Found(highlight, id)));
            }
        }
        return items;
    }

    // ── Highlights ─────────────────────────────────────────────

    /** A highlight just set and the patterns that glow for it. */
    public record Highlighted(demo.ui.fx.chart.GlowLayer.Highlight highlight,
                              List<com.aresstack.aitrader.analysis.pattern.PatternMatch> matches) {
    }

    /**
     * Let every pattern of some kinds glow in one colour, e.g. all head and shoulders. The patterns are looked
     * for in the chart's candles whatever the chart itself shows of them, also while the user has them hidden.
     * The result arrives when the candles are searched.
     *
     * @param only   a single pattern ({@link demo.ui.fx.chart.PatternLayer#id}) instead of all of the kinds; null for all
     * @param colour a neon colour by name or {@code #rrggbb}; blank takes the next one no highlight uses yet
     */
    public java.util.concurrent.CompletableFuture<Highlighted> highlight(String label,
            java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> kinds, String only, String colour) {
        demo.ui.fx.chart.GlowLayer.Highlight highlight = chart.glow().add(label, kinds, only, colour);
        java.util.concurrent.CompletableFuture<Highlighted> done = new java.util.concurrent.CompletableFuture<>();
        recomputeGlow(() -> done.complete(new Highlighted(highlight, chart.glow().matches(highlight))));
        return done;
    }

    /** Take one highlight away, or all of them with {@code null}; true when there was one. */
    public boolean endHighlight(String id) {
        boolean any = id == null ? chart.glow().clear() : chart.glow().remove(id);
        chart.glowChanged();
        return any;
    }

    public List<demo.ui.fx.chart.GlowLayer.Highlight> highlights() {
        return chart.glow().highlights();
    }

    private long glowFingerprint;

    /** Look for the highlighted kinds in the closed candles, off the JavaFX thread; {@code after} runs once they are set. */
    private void recomputeGlow(Runnable after) {
        List<com.aresstack.aitrader.domain.Candle> snapshot = candles;
        java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> wanted = chart.glow().kinds();
        if (snapshot.isEmpty() || wanted.isEmpty()) {
            glowFingerprint = 0;
            chart.glow().setMatches(List.of());
            chart.glowChanged();
            if (after != null) after.run();
            return;
        }
        boolean running = !snapshot.getLast().time().plus(candlePeriod().length()).isBefore(java.time.Instant.now());
        int closedCandles = running ? snapshot.size() - 1 : snapshot.size();
        com.aresstack.aitrader.domain.Candle newest = snapshot.get(Math.max(0, closedCandles - 1));
        com.aresstack.aitrader.analysis.pattern.PatternSettings rules = com.aresstack.aitrader.analysis.pattern.PatternRules.inForce();
        long fingerprint = 31L * wanted.hashCode() + closedCandles * 1_000_003L + newest.time().hashCode() * 31L
                + newest.close().hashCode() + snapshot.getFirst().time().hashCode() * 7L + rules.hashCode() * 961L;
        if (after == null && fingerprint == glowFingerprint) return;
        glowFingerprint = fingerprint;
        patternExecutor.submit(() -> {
            List<com.aresstack.aitrader.analysis.pattern.PatternMatch> found = List.of();
            try {
                found = patternRegistry.detect(com.aresstack.aitrader.analysis.pattern.PatternSeries.of(snapshot, closedCandles), wanted, rules);
            } catch (RuntimeException failure) {
                System.getLogger("demo.ui.fx.chart.patterns").log(System.Logger.Level.WARNING, "Pattern recognition for a highlight failed", failure);
            }
            List<com.aresstack.aitrader.analysis.pattern.PatternMatch> result = found;
            Platform.runLater(() -> {
                // A tick of the running candle replaces the list but not the closed candles that were searched:
                // the result holds as long as nothing asked for another search since.
                if (!closed && glowFingerprint == fingerprint) {
                    chart.glow().setMatches(result);
                    chart.glowChanged();
                }
                if (after != null) after.run();
            });
        });
    }

    /** Right click on a glowing pattern: take it, its whole highlight or all highlights away. */
    javafx.scene.control.ContextMenu glowMenu(demo.ui.fx.chart.GlowLayer.Found found) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        // The glowing pattern can be handed to the advisor like one asked about at its symbol.
        chart.glow().matches(found.highlight()).stream()
                .filter(match -> demo.ui.fx.chart.PatternLayer.id(match).equals(found.pattern())).findFirst().ifPresent(match -> {
                    MenuItem ask = new MenuItem("Berater fragen");
                    ask.setId("pattern-ask-advisor");
                    ask.setDisable(onAskAdvisor == null);
                    ask.setOnAction(event -> onAskAdvisor.accept(match));
                    menu.getItems().addAll(ask, new SeparatorMenuItem());
                });
        menu.getItems().addAll(glowItems(found));
        return menu;
    }

    private List<MenuItem> glowItems(demo.ui.fx.chart.GlowLayer.Found found) {
        demo.ui.fx.chart.GlowLayer glow = chart.glow();
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        if (glow.matches(found.highlight()).size() > 1) {
            MenuItem one = new MenuItem("Nur dieses Muster nicht mehr hervorheben");
            one.setId("glow-remove-one");
            one.setOnAction(event -> {
                glow.exclude(found.highlight().id(), found.pattern());
                chart.glowChanged();
            });
            menu.getItems().add(one);
        }
        MenuItem group = new MenuItem("Hervorhebung „" + found.highlight().label() + "“ entfernen");
        group.setId("glow-remove");
        group.setOnAction(event -> endHighlight(found.highlight().id()));
        menu.getItems().add(group);
        if (glow.highlights().size() > 1) {
            MenuItem all = new MenuItem("Alle Hervorhebungen entfernen");
            all.setId("glow-remove-all");
            all.setOnAction(event -> endHighlight(null));
            menu.getItems().add(all);
        }
        return new ArrayList<>(menu.getItems());
    }

    /**
     * Draw an indicator: one that is configured but hidden is shown again, another one is added. For an
     * advisor; the user's own indicators and their colours stay as they are.
     */
    public void showIndicator(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        if (indicators.contains(spec)) {
            if (hiddenIndicators.contains(spec)) setIndicatorHidden(spec, false);
            return;
        }
        List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> specs = new ArrayList<>(indicators);
        specs.add(spec);
        indicatorsChanged(specs);
    }

    /** Show the drawings of a listing; switching interval or range keeps them as they are. */
    private void showDrawings(Listing listing) {
        com.aresstack.aitrader.analysis.drawing.DrawingScope scope =
                listing == null ? null : com.aresstack.aitrader.analysis.drawing.DrawingScope.of(listing);
        if (java.util.Objects.equals(scope, drawingScope)) return;
        drawingScope = scope;
        // A highlight belongs to what was explained in the chart of one value; another value starts without.
        if (chart.glow().clear()) chart.glowChanged();
        List<com.aresstack.aitrader.analysis.drawing.Drawing> loaded = List.of();
        if (scope != null) {
            try {
                loaded = drawingStore.load(scope);
            } catch (RuntimeException failure) {
                status.setText("Zeichnungen: " + InstrumentText.failure(failure));
            }
        }
        chart.drawings().setDrawings(loaded);
        chart.refresh();
    }

    /**
     * Hand the drawings to the store at once (it writes the file in the background), then show them
     * in every other open chart of the same scope, so no chart keeps a stale list that a later save
     * would write back.
     */
    private void saveDrawings(List<com.aresstack.aitrader.analysis.drawing.Drawing> drawings) {
        com.aresstack.aitrader.analysis.drawing.DrawingScope scope = drawingScope;
        if (scope == null || closed) return;
        // What is drawn for a moment only is in this chart alone.
        List<com.aresstack.aitrader.analysis.drawing.Drawing> kept = drawings.stream()
                .filter(drawing -> !demo.ui.fx.chart.DrawingLayer.passing(drawing)).toList();
        try {
            drawingStore.save(scope, kept);
        } catch (RuntimeException failure) {
            status.setText("Zeichnungen: " + InstrumentText.failure(failure));
        }
        for (HistoricalChartView other : List.copyOf(OPEN)) {
            if (other != this && !other.closed && other.drawingStore == drawingStore && scope.equals(other.drawingScope)) {
                other.chart.drawings().setDrawings(kept);
                other.chart.refresh();
            }
        }
    }

    /** Drawings of the current chart, e.g. for tests and the assistant. */
    public demo.ui.fx.chart.DrawingLayer drawings() {
        return chart.drawings();
    }

    /** Whether candles are still on their way; without the connection none are. */
    public boolean loading() {
        return chart.candles().isEmpty() && !demo.ui.fx.connection.Offline.is(connection);
    }

    /** Its first two letters say nothing: a status that is cut needs room for some words. */
    private void showStatusWhereItFits() {
        status.setOpacity(status.getWidth() < Math.min(STATUS_WIDTH, status.prefWidth(-1)) ? 0 : 1);
    }

    /**
     * The price row. Top left, where the eye goes first, sit the indicators as small coloured boxes:
     * the legend of what the chart draws. Then the price with its change, unless the window shows
     * them in its title bar, and the trend in words; in the right corner the tools that put something into the chart
     * (drawings, patterns, indicators, comparisons, events) with the tools used last beside them and, for "Heute", the
     * trading day it shows. In a narrow window whole parts leave the row instead of being squeezed:
     * the trend shortens first, then the quick access leaves, the search, the change, the instrument
     * name and the day; the indicator boxes leave last, one by one.
     */
    private javafx.scene.layout.HBox header() {
        price.getStyleClass().add("value-large");
        price.setId("chart-price");
        price.textProperty().bind(priceText);
        javafx.scene.Node changeBox = changeBox(change, "chart-change");
        javafx.scene.layout.Region grow = new javafx.scene.layout.Region();
        javafx.scene.layout.HBox.setHgrow(grow, javafx.scene.layout.Priority.ALWAYS);
        search.setPrefWidth(200);
        search.setId("chart-header-search");
        diagnostics.getStyleClass().add("caption");
        diagnostics.setId("chart-diagnostics");
        diagnostics.setMinWidth(0);
        setDiagnosticsVisible(PREFERENCES.getBoolean(DIAGNOSTICS_KEY, false));
        for (javafx.scene.layout.Region region : List.of(price, search, instrumentChip)) {
            region.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        }
        List<demo.ui.fx.ui.IconButton> buttons = List.of(drawingButton, patternButton, indicatorButton, comparison.button(), happened.button());
        buttons.forEach(demo.ui.fx.ui.IconButton::enlarge);
        javafx.scene.layout.HBox tools = new javafx.scene.layout.HBox(2);
        tools.getChildren().addAll(buttons);
        tools.setId("chart-tools");
        tools.setAlignment(javafx.geometry.Pos.CENTER);
        tools.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        javafx.scene.Node recentSlot = header.givesWay(recentTools, 8);
        javafx.scene.Node searchSlot = header.givesWay(search, 8);
        javafx.scene.Node changeSlot = header.givesWay(changeBox, 8);
        javafx.scene.Node instrumentSlot = header.givesWay(instrumentChip, 8);
        javafx.scene.Node daySlot = header.givesWay(dayLabel(), 8);
        javafx.scene.layout.HBox quote = new javafx.scene.layout.HBox(8, price, changeSlot);
        quote.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        quote.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        rowQuote = quote;
        header.shrinks(diagnostics);
        header.shrinks(trend.line());
        header.shrinksLast(quick);
        header.getChildren().addAll(quick, quote, trend.line(), diagnostics, grow, searchSlot, instrumentSlot, daySlot, recentSlot, tools);
        header.setId("chart-header");
        header.getStyleClass().add("chart-header");
        demo.ui.fx.ui.Ui.clipToBounds(header);
        header.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        return header;
    }

    /**
     * The change of the day: a round sign, green with an arrow up, red with an arrow down, grey with
     * a dash at no change, and behind it the percentage without a plus or minus.
     */
    private javafx.scene.Node changeBox(Label text, String id) {
        text.setId(id);
        text.getStyleClass().add("heading");
        text.textProperty().bind(changeText);
        demo.ui.fx.ui.ChangeBadge box = new demo.ui.fx.ui.ChangeBadge(text);
        box.setId(id + "-box");
        Tooltip hint = new Tooltip();
        hint.textProperty().bind(changeHint);
        Tooltip.install(box, hint);
        Runnable show = () -> {
            int direction = changeDirection.get();
            boolean known = direction != 2;
            box.setVisible(known);
            box.setManaged(known);
            box.show(known ? direction : 0);
        };
        changeDirection.addListener((observable, before, value) -> show.run());
        show.run();
        return box;
    }

    /**
     * Price and change for the window's title bar, where they stand centred beside the name. While
     * this node is on screen the price row leaves them out; in a window without such a title bar
     * they stay in the row.
     */
    public javafx.scene.Node titleQuote() {
        if (titleQuote != null) return titleQuote;
        javafx.scene.Node box = quote("chart-title");
        box.sceneProperty().addListener((observable, before, scene) -> showRowQuote(scene == null));
        showRowQuote(box.getScene() == null);
        titleQuote = box;
        return box;
    }

    /** Price and change once more, for the card under the instrument's code while the title bar has no room for them. */
    public javafx.scene.Node cardQuote() {
        if (cardQuote == null) cardQuote = quote("chart-card");
        return cardQuote;
    }

    private javafx.scene.Node quote(String id) {
        Label current = new Label();
        current.setId(id + "-price");
        current.getStyleClass().add("title-price");
        current.textProperty().bind(priceText);
        current.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        javafx.scene.layout.HBox box = new javafx.scene.layout.HBox(8, current, changeBox(new Label(), id + "-change"));
        box.setId(id + "-quote");
        box.getStyleClass().add("title-quote");
        box.setAlignment(javafx.geometry.Pos.CENTER);
        box.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        return box;
    }

    /** The trading day a chart of one day shows, with the hours in its tooltip; gone while a longer range is on screen. */
    private Label dayLabel() {
        Label label = new Label();
        label.setId("chart-day");
        label.getStyleClass().add("caption");
        label.textProperty().bind(dayText);
        label.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        label.visibleProperty().bind(dayText.isNotEmpty());
        label.managedProperty().bind(label.visibleProperty());
        Tooltip hint = new Tooltip();
        hint.setOnShowing(event -> hint.setText(dayHint()));
        label.setTooltip(hint);
        return label;
    }

    /** Until when the day runs, or when trading goes on; nothing but the date is known for a venue without known hours. */
    private String dayHint() {
        java.time.Instant now = java.time.Instant.now();
        if (hours.known() && hours.running(now)) {
            java.time.LocalDate day = hours.dayAt(now);
            if (!candles.isEmpty() && dayOf(candles.getLast()).isBefore(day)) return "Letzter Handelstag. Seitdem kein neuer Kurs";
            if (hours.everyDay()) return "Handel rund um die Uhr. Der Tag beginnt um " + HOUR.format(hours.startOf(day).atZone(ZONE)) + " Uhr";
            return (hours.aroundTheClock() ? "Der Handelstag endet um " : "Handel bis ") + HOUR.format(hours.endOf(day).atZone(ZONE)) + " Uhr";
        }
        return hours.nextOpening(now).map(next -> {
            java.time.ZonedDateTime opening = next.atZone(ZONE);
            boolean today = opening.toLocalDate().equals(java.time.LocalDate.now(ZONE));
            return "Letzter Handelstag. Weiter " + (today ? "heute" : "am " + WEEKDAY.format(opening)) + " um " + HOUR.format(opening) + " Uhr";
        }).orElse("Tag der letzten Kerze");
    }

    private void showDay() {
        dayText.set(!oneDay() || candles.isEmpty() ? "" : WEEKDAY.format(dayOf(candles.getLast())));
    }

    /** Whether the chart shows a single trading day: "1T". */
    private boolean oneDay() {
        return ranges.getValue() != null && ranges.getValue().tradingDays() == 1;
    }

    /** The trading day at the venue a candle belongs to; a day in New York ends after midnight here. Daily candles carry their date. */
    private java.time.LocalDate dayOf(com.aresstack.aitrader.domain.Candle candle) {
        return candlePeriod() == AggregationPeriod.ONE_DAY ? candle.time().atZone(ZONE).toLocalDate() : hours.dateOf(candle.time());
    }

    private void showRowQuote(boolean shown) {
        if (rowQuote == null) return;
        rowQuote.setVisible(shown);
        rowQuote.setManaged(shown);
    }

    private static final String RECENT_TOOLS_KEY = "chart.recentDrawingTools";
    private static final int RECENT_TOOLS = 4;

    /** Ids of the drawing tools used last, newest first; shared by all charts and kept across restarts. */
    public static List<String> recentToolIds() {
        List<String> ids = new ArrayList<>();
        for (String id : PREFERENCES.get(RECENT_TOOLS_KEY, "").split(",")) {
            if (!id.isBlank()) ids.add(id.strip());
        }
        return ids;
    }

    /** Forget the quick access; for tests. */
    public static void clearRecentTools() {
        PREFERENCES.remove(RECENT_TOOLS_KEY);
        for (HistoricalChartView view : List.copyOf(OPEN)) view.showRecentTools();
    }

    private void rememberTool(com.aresstack.aitrader.analysis.drawing.DrawingTool tool) {
        List<String> ids = recentToolIds();
        if (ids.isEmpty() || !ids.getFirst().equals(tool.id())) {
            // A tool that is already in the quick access keeps its place, so the buttons do not jump around.
            if (!ids.contains(tool.id())) {
                ids.addFirst(tool.id());
                while (ids.size() > RECENT_TOOLS) ids.removeLast();
                PREFERENCES.put(RECENT_TOOLS_KEY, String.join(",", ids));
            }
        }
        for (HistoricalChartView view : List.copyOf(OPEN)) view.showRecentTools();
    }

    /** One small button per recently used tool; a click starts drawing with it, a second click ends it. */
    private void showRecentTools() {
        demo.ui.fx.chart.DrawingLayer layer = chart.drawings();
        recentTools.getChildren().clear();
        for (String id : recentToolIds()) {
            com.aresstack.aitrader.analysis.drawing.DrawingTool tool = layer.tools().find(id).orElse(null);
            if (tool == null) continue;
            boolean active = layer.activeTool() == tool;
            demo.ui.fx.ui.IconButton button = new demo.ui.fx.ui.IconButton(tool.icon(),
                    active ? tool.label() + ": Zeichenmodus beenden" : tool.label() + " (zuletzt benutzt)");
            button.setId("chart-recent-" + tool.id());
            if (active) button.getStyleClass().add("drawing-active");
            button.setOnAction(event -> {
                layer.setActiveTool(layer.activeTool() == tool ? null : tool);
                chart.requestFocus();
                chart.refresh();
            });
            recentTools.getChildren().add(button);
        }
        if (!recentTools.getChildren().isEmpty()) recentTools.getChildren().add(new demo.ui.fx.ui.ToolbarSeparator());
        boolean any = !recentTools.getChildren().isEmpty();
        recentTools.setVisible(any);
        recentTools.setManaged(any);
    }

    private void configureHeader() {
        search.textField().setOnAction(event -> picker.search(search.getText()));
        instrumentChip.setItems(() -> {
            List<MenuItem> items = new ArrayList<>();
            for (Instrument candidate : picker.instruments()) {
                RadioMenuItem item = new RadioMenuItem(InstrumentText.label(candidate));
                item.setSelected(candidate.equals(picker.instrument()));
                item.setOnAction(event -> picker.chooseInstrument(candidate));
                items.add(item);
            }
            return items;
        });
        picker.instrumentProperty().addListener((observable, oldValue, value) -> {
            instrumentChip.setValue(value == null ? "Wertpapier" : value.name());
            lookUpIndex(value);
            if (value != null && !value.name().isBlank() && !value.name().equals(search.getText())) search.setText(value.name());
        });
        instrumentChip.setValue("Wertpapier");
        venueChip.setItems(this::venueItems);
        picker.listingProperty().addListener((observable, oldValue, value) -> {
            venueChip.setValue(value == null ? "Handelsplatz" : value.venue());
            venueChip.setDisable(value == null);
            followQuote(value, !(rememberedOnScreen && value != null));
        });
        venueChip.setValue("Handelsplatz");
        venueChip.setDisable(true);
    }

    /** Quick ranges as pills on the left; interval as a chip on the right. */
    private void configureFooter() {
        pills.getStyleClass().add("pill-row");
        pills.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        for (ChartRange range : demo.ui.fx.chart.ChartLabels.QUICK_RANGES) {
            ToggleButton pill = new ToggleButton(demo.ui.fx.chart.ChartLabels.range(range));
            pill.getStyleClass().add("pill");
            pill.setToggleGroup(rangePills);
            pill.setUserData(range);
            pill.setFocusTraversable(false);
            pill.setTooltip(new Tooltip(range.toString()));
            pill.setOnAction(event -> {
                if (pill.isSelected()) ranges.setValue(range);
                else pill.setSelected(true);
            });
            pills.getChildren().add(pill);
        }
        Runnable syncPills = () -> rangePills.getToggles().forEach(toggle ->
                toggle.setSelected(toggle.getUserData() == ranges.getValue()));
        syncPills.run();
        ranges.valueProperty().addListener((observable, oldValue, value) -> syncPills.run());
        periodChip.setItems(() -> radioItems(periods, List.of(AggregationPeriod.values())));
        Runnable syncPeriod = () -> periodChip.setValue(demo.ui.fx.chart.ChartLabels.period(periods.getValue()));
        syncPeriod.run();
        periods.valueProperty().addListener((observable, oldValue, value) -> syncPeriod.run());
    }

    /** Rarely used choices: volume, reset, the long range list and the instrument search. */
    private List<MenuItem> settingsItems(Button latest) {
        List<MenuItem> items = new ArrayList<>();
        CheckMenuItem showVolume = new CheckMenuItem("Volumen anzeigen");
        showVolume.setSelected(volume.isSelected());
        showVolume.setOnAction(event -> volume.setSelected(showVolume.isSelected()));
        items.add(showVolume);
        items.add(trend.menu(this));
        CheckMenuItem playMusic = new CheckMenuItem("Kurs als Musik");
        playMusic.setSelected(music.isSelected());
        playMusic.setDisable(music.isDisable());
        playMusic.setOnAction(event -> music.fire());
        items.add(playMusic);
        if (viewSwitch != null) {
            CheckMenuItem other = new CheckMenuItem(viewSwitch.getAccessibleText());
            other.setSelected(viewSwitch.isSelected());
            other.setOnAction(event -> viewSwitch.fire());
            items.add(other);
        }
        MenuItem reset = new MenuItem("Neueste Kerzen zeigen");
        reset.setOnAction(event -> latest.fire());
        items.add(reset);
        CheckMenuItem diagnose = new CheckMenuItem("Diagnose der Kursversorgung anzeigen");
        diagnose.setSelected(diagnostics.isVisible());
        diagnose.setOnAction(event -> {
            PREFERENCES.putBoolean(DIAGNOSTICS_KEY, diagnose.isSelected());
            for (HistoricalChartView view : OPEN) view.setDiagnosticsVisible(diagnose.isSelected());
        });
        items.add(diagnose);
        // What mouse and keys do: on request only, never as text in the chart.
        javafx.scene.control.Menu help = new javafx.scene.control.Menu("Maus und Tasten");
        for (String line : CandleChart.HELP) help.getItems().add(new MenuItem(line));
        items.add(help);
        items.add(new SeparatorMenuItem());
        items.addAll(tradeItems());
        items.add(new SeparatorMenuItem());
        if (templates != null) items.add(templates.menu(settingsButton));
        // Range, interval and trading venue are here as well, so they stay reachable when a narrow window has no room for their chips.
        items.add(choice("Zeitraum", ranges, List.of(ChartRange.values())));
        items.add(choice("Intervall", periods, List.of(AggregationPeriod.values())));
        javafx.scene.control.Menu venue = new javafx.scene.control.Menu("Handelsplatz");
        venue.getItems().addAll(venueItems());
        venue.setDisable(venue.getItems().isEmpty());
        items.add(venue);
        return items;
    }

    /** Last price and change against the previous close, from the shared market-data stream. */
    /**
     * Every venue of the security on screen, and in grey what the broker does not tell. In the window of a warrant that shows
     * its share the list says first whose venues these are.
     */
    public List<MenuItem> venueItems() {
        List<MenuItem> items = new ArrayList<>();
        Instrument shown = picker.instrument(), owner = venueOwner.get();
        if (picker.listings().isEmpty()) return items;
        if (shown != null && owner != null && !owner.id().equals(shown.id())) items.add(note("Börsen von " + overview.commonName(shown)));
        for (Listing candidate : picker.listings()) {
            RadioMenuItem item = new RadioMenuItem(InstrumentText.listing(candidate));
            item.setSelected(candidate.equals(picker.listing()));
            item.setOnAction(event -> picker.chooseListing(candidate));
            items.add(item);
        }
        for (String missing : com.aresstack.aitrader.application.venue.VenueGaps.of(shown, picker.listings())) items.add(note(missing));
        return items;
    }

    private static MenuItem note(String text) {
        MenuItem item = new MenuItem(text);
        item.setMnemonicParsing(false);
        item.setDisable(true);
        return item;
    }

    /** @param owner the security the window belongs to, which is not always the one its chart shows */
    public void setVenueOwner(java.util.function.Supplier<Instrument> owner) {
        venueOwner = owner;
    }

    private void followQuote(Listing listing) {
        followQuote(listing, true);
    }

    /** @param fresh false keeps the price on screen until the next one arrives: the same instrument after a pause */
    private void followQuote(Listing listing, boolean fresh) {
        Subscription previous = quoteSubscription;
        quoteSubscription = null;
        if (previous != null) executor.submit(previous::close);
        long request = ++quoteVersion;
        quoteUpdates = 0;
        quoteTimes.clear();
        lastQuoteAt = null;
        if (fresh) {
            lastQuote = null;
            priceText.set("–");
            changeText.set("");
            changeDirection.set(2);
            changeReference = null;
            changeReferenceDay = null;
        }
        if (listing == null || connection.state() != ConnectionController.State.CONNECTED) return;
        executor.submit(() -> {
            try {
                Subscription created = overview.subscribeMarketData(listing,
                        snapshot -> Platform.runLater(() -> {
                            if (!closed && quoteVersion == request) {
                                showQuote(snapshot, listing);
                                applyTrade(snapshot, listing);
                            }
                        }),
                        error -> { });
                Platform.runLater(() -> {
                    if (closed || quoteVersion != request) closeOffThread(created);
                    else quoteSubscription = created;
                });
            } catch (RuntimeException ignored) {
                // Without market data the header simply shows no price.
            }
        });
    }

    private void showQuote(com.aresstack.aitrader.domain.MarketDataSnapshot snapshot, Listing listing) {
        lastQuote = snapshot;
        showPrice(listing);
    }

    /**
     * The price in the header is the last trade of the market-data stream. Where that stream has
     * fallen behind the candles (a session the provider pushes no prices to keeps showing an old
     * trade), the close of the last candle is the newer price and is shown instead.
     */
    private void showPrice(Listing listing) {
        if (listing == null) return;
        var quote = lastQuote == null ? java.util.Optional.<com.aresstack.aitrader.domain.MarketDataSnapshot.Quote>empty() : lastQuote.last();
        com.aresstack.aitrader.domain.Candle candle = candles.isEmpty() ? null : candles.getLast();
        boolean behind = candle != null
                && (quote.isEmpty() || (quote.get().time() != null && quote.get().time().isBefore(candle.time())));
        java.math.BigDecimal last = behind ? candle.close() : quote.map(com.aresstack.aitrader.domain.MarketDataSnapshot.Quote::price).orElse(null);
        if (last == null) return;
        java.time.Instant at = behind ? null : quote.get().time();
        trend.price(last.doubleValue(), at != null ? hours.dateOf(at) : candle == null ? null : dayOf(candle));
        priceText.set(String.format(java.util.Locale.GERMANY, "%,.2f", last) + (listing.currency().isBlank() ? "" : " " + listing.currency()));
        // Without the stream (a state shown before the login) the reference kept with that state counts.
        if (lastQuote != null) {
            java.time.LocalDate traded = quote.isEmpty() || quote.get().time() == null ? null : hours.dateOf(quote.get().time());
            // A trade of an earlier day that the stream still calls its last one is the close the candles started from.
            if (behind && traded != null && traded.isBefore(dayOf(candle))) {
                changeReference = quote.get().price();
                changeReferenceDay = traded;
            } else {
                java.time.LocalDate day = behind ? dayOf(candle) : traded;
                java.math.BigDecimal stated = lastQuote.previousClose().orElse(null);
                // Once a day is finished the stream may already measure the next one.
                if (day != null && hours.over(day, java.time.Instant.now())) {
                    List<com.aresstack.aitrader.domain.Candle> daily = daily(day);
                    // What the header says stays until the days before are read.
                    if (dailyLoading && daily.isEmpty()) return;
                    var reference = com.aresstack.aitrader.application.chart.DayReference.of(daily, day, last, stated, ZONE).orElse(null);
                    changeReference = reference == null ? null : reference.price();
                    changeReferenceDay = reference == null ? null : reference.day();
                } else {
                    changeReference = stated;
                    changeReferenceDay = null;
                }
            }
        }
        java.math.BigDecimal base = changeReference;
        java.time.LocalDate baseDay = changeReferenceDay;
        if (base != null && base.signum() != 0) {
            double percent = last.subtract(base).multiply(java.math.BigDecimal.valueOf(100))
                    .divide(base, java.math.MathContext.DECIMAL64).doubleValue();
            // The sign is the round arrow in front; what rounds to 0,00 counts as unchanged.
            long hundredths = Math.round(percent * 100);
            changeText.set(String.format(java.util.Locale.GERMANY, "%.2f %%", Math.abs(hundredths) / 100.0));
            changeDirection.set(Long.signum(hundredths));
            changeHint.set((hundredths > 0 ? "Gestiegen" : hundredths < 0 ? "Gefallen" : "Unverändert") + (baseDay != null
                    ? " zum letzten Kurs vom " + DAY.format(baseDay)
                    : " zum Vortagesschluss"));
        } else {
            changeText.set("");
            changeDirection.set(2);
        }
    }

    @Override public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    public void openEntry(WatchlistEntry entry) {
        picker.showListing(entry.instrumentName(), entry.listing());
    }

    public void openInstrument(Instrument instrument) {
        picker.showInstrument(instrument);
    }

    public void showSelection(Instrument instrument, Listing listing) {
        showSelection(instrument, listing, false);
    }

    /**
     * Follow a workspace selection; a missing listing is resolved through the picker.
     *
     * @param venueChosen the chart is to stay at this listing, whatever suits charts better
     */
    public void showSelection(Instrument instrument, Listing listing, boolean venueChosen) {
        if (instrument == null) {
            picker.clear();
            return;
        }
        // Every other listing of the instrument stays choosable.
        if (listing != null) picker.showListingWithAlternatives(instrument, listing, venueChosen);
        else picker.showInstrument(instrument);
    }

    /** Where the prices on screen come from: the venue handed over, the best one for charts or the one the user picked. */
    public javafx.beans.property.ReadOnlyObjectProperty<Listing> venueProperty() {
        return picker.listingProperty();
    }

    /** Hide the free-text search when the chart is linked to a selection group. */
    public void setLinked(boolean linked) {
        picker.setSearchVisible(!linked);
        picker.setInstrumentVisible(!linked);
        for (javafx.scene.Node node : List.of(search, instrumentChip)) {
            node.setVisible(!linked);
            node.setManaged(!linked);
        }
    }

    public void setOnListingChosen(java.util.function.Consumer<Listing> handler) {
        picker.setOnUserListingChange(handler);
    }

    /** See {@link InstrumentPicker#setVenuePreselection}. */
    public void setVenuePreselection(com.aresstack.aitrader.application.workspace.ListingPreference rule) {
        picker.setVenuePreselection(rule);
    }

    /** See {@link InstrumentPicker#setListingPreference}. */
    public void setListingPreference(com.aresstack.aitrader.application.workspace.ListingPreference preference) {
        picker.setListingPreference(preference);
    }

    public void setOnSettingsChanged(java.util.function.Consumer<PanelSettings.ChartSettings> handler) {
        onSettingsChanged = handler == null ? settings -> { } : handler;
    }

    public PanelSettings.ChartSettings settings() {
        return new PanelSettings.ChartSettings(ranges.getValue(), periods.getValue(), styles.getValue(),
                // A shown volume is the switch alone, as before it was an indicator; only a hidden one is listed.
                volume.isSelected(), indicators.stream().filter(spec -> !spec.equals(VOLUME) || hiddenIndicators.contains(spec)).map(spec -> spec.toOverlay()
                        .withHidden(hiddenIndicators.contains(spec)).withColour(indicatorColours.getOrDefault(spec, ""))
                        .withSound(indicatorSounds.getOrDefault(spec, ""))).toList(),
                comparison.specs(), false, false, patternsChosen ? patterns.stream()
                        .map(com.aresstack.aitrader.analysis.pattern.PatternKind::id).toList() : null, patternsHidden,
                chart.patternFilter() == demo.ui.fx.chart.PatternLayer.Filter.ALL ? null : chart.patternFilter().id(),
                chart.patternLines());
    }

    /** How visible the lines of formations are while nothing points at them, as the pattern popup's slider sets it. */
    public void setPatternLines(int percent) {
        if (chart.patternLines() == Math.max(0, Math.min(100, percent))) return;
        chart.setPatternLines(percent);
        settingsChanged();
    }

    /** Which formations the chart draws by their state, as the pattern popup chooses it. */
    public void setPatternFilter(demo.ui.fx.chart.PatternLayer.Filter filter) {
        if (chart.patternFilter() == filter) return;
        chart.setPatternFilter(filter);
        settingsChanged();
    }

    /** The patterns this chart looks for. */
    public java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> patterns() {
        return patterns.isEmpty() ? java.util.Set.of() : java.util.EnumSet.copyOf(patterns);
    }

    /** Choose the patterns to look for, as the pattern popup does; an empty set switches the recognition off. */
    public void setPatterns(java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> kinds) {
        patternsChanged(kinds);
    }

    private void patternsChanged(java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> kinds) {
        patterns.clear();
        patterns.addAll(kinds);
        patternsChosen = true;
        settingsChanged();
        recomputePatterns();
    }

    /** Whether the patterns are out of the picture although some are chosen. */
    public boolean patternsHidden() {
        return patternsHidden;
    }

    /** Take every pattern out of the chart at once, or bring them back; the selection is kept. */
    public void setPatternsHidden(boolean hidden) {
        if (patternsHidden == hidden) return;
        patternsHidden = hidden;
        showPatternState();
        settingsChanged();
        recomputePatterns();
    }

    private void showPatternState() {
        patternButton.setTooltipText(patternsHidden ? "Muster · ausgeblendet\nRechtsklick blendet alle wieder ein"
                : "Muster\nRechtsklick blendet alle aus");
        patternButton.getStyleClass().remove("tool-off");
        if (patternsHidden) patternButton.getStyleClass().add("tool-off");
    }

    private void patternRulesChanged() {
        if (!closed) recomputePatterns();
    }

    /**
     * Look for the chosen patterns in the closed candles, off the JavaFX thread. The candle that is
     * still running is left out, so a pattern never appears and disappears with the ticks; and as
     * long as the closed candles, the selection and the strictness are the same, nothing is computed again.
     */
    private void recomputePatterns() {
        recomputeGlow(null);
        List<com.aresstack.aitrader.domain.Candle> snapshot = candles;
        java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> wanted = patternsHidden ? java.util.Set.of() : patterns();
        if (snapshot.isEmpty() || wanted.isEmpty()) {
            patternVersion.incrementAndGet();
            patternFingerprint = 0;
            chart.setPatterns(List.of());
            return;
        }
        boolean running = !snapshot.getLast().time().plus(candlePeriod().length()).isBefore(java.time.Instant.now());
        int closedCandles = running ? snapshot.size() - 1 : snapshot.size();
        com.aresstack.aitrader.analysis.pattern.PatternSettings rules = com.aresstack.aitrader.analysis.pattern.PatternRules.inForce();
        long request = patternVersion.incrementAndGet();
        // The chart drops the patterns when another series arrives; then the last result no longer counts.
        long known = chart.patternResets() == patternResets ? patternFingerprint : 0;
        patternExecutor.submit(() -> {
            if (patternVersion.get() != request) return;
            try {
                long fingerprint = 31L * (31L * wanted.hashCode() + rules.hashCode()) + closedCandles;
                for (int i = 0; i < closedCandles; i++) {
                    com.aresstack.aitrader.domain.Candle candle = snapshot.get(i);
                    fingerprint = fingerprint * 1_000_003L + candle.time().hashCode() * 31L + candle.close().hashCode()
                            + candle.high().hashCode() * 7L + candle.low().hashCode() * 13L + candle.open().hashCode() * 17L;
                }
                if (fingerprint == known) return;
                List<com.aresstack.aitrader.analysis.pattern.PatternMatch> found = patternRegistry.detect(
                        com.aresstack.aitrader.analysis.pattern.PatternSeries.of(snapshot, closedCandles), wanted, rules);
                long computed = fingerprint;
                Platform.runLater(() -> {
                    if (closed || patternVersion.get() != request) return;
                    patternFingerprint = computed;
                    patternResets = chart.patternResets();
                    chart.setPatterns(found);
                });
            } catch (RuntimeException failure) {
                System.getLogger("demo.ui.fx.chart.patterns").log(System.Logger.Level.WARNING, "Pattern recognition failed", failure);
            }
        });
    }

    /** True while an indicator is configured but not drawn. */
    public boolean isIndicatorHidden(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        return hiddenIndicators.contains(spec);
    }

    /** Draw or hide one configured indicator; the configuration itself stays. */
    public void setIndicatorHidden(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec, boolean hidden) {
        if (hidden) hiddenIndicators.add(spec);
        else hiddenIndicators.remove(spec);
        syncVolume();
        rebuildQuickBar();
        recomputeIndicators();
        settingsChanged();
    }

    /** The user's colour for one indicator; empty restores the built-in one. */
    public void setIndicatorColour(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec, String colour) {
        if (colour == null || colour.isBlank()) indicatorColours.remove(spec);
        else indicatorColours.put(spec, colour);
        rebuildQuickBar();
        pushIndicatorColours();
        settingsChanged();
    }

    /** The sound of one indicator and, for a moving average, the other average it is to cross. */
    public IndicatorTone indicatorTone(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        return IndicatorTone.parse(indicatorSounds.get(spec));
    }

    /**
     * Gives one indicator its sound; null takes it away. The sound is heard when the indicator's signal
     * appears, which follows from the indicator and its parameters.
     *
     * @param partner the short name of another moving average of this chart the indicator is to cross
     *                (e.g. {@code SMA 50}); empty for the indicator's own signal
     */
    public void setIndicatorSound(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec, demo.ui.fx.sound.IndicatorSound sound, String partner) {
        String stored = new IndicatorTone(java.util.Optional.ofNullable(sound), partner == null ? "" : partner.strip()).stored();
        if (stored.isEmpty()) indicatorSounds.remove(spec);
        else indicatorSounds.put(spec, stored);
        signalWatches.remove(spec);
        rebuildQuickBar();
        settingsChanged();
    }

    /**
     * The newly computed indicators: each one with a sound is asked whether its signal appeared just now.
     * Another security, another interval or a gap in the candles only tells where things stand.
     */
    private void hearIndicators(List<com.aresstack.aitrader.analysis.indicator.IndicatorResult> results,
                                List<com.aresstack.aitrader.domain.Candle> source) {
        if (indicatorSounds.isEmpty() || source.isEmpty()) {
            signalWatches.clear();
            return;
        }
        Object series = List.of(String.valueOf(picker.listing()), String.valueOf(candlePeriod()));
        java.time.Instant newest = source.getLast().time();
        boolean gap = signalCandle != null && (newest.isBefore(signalCandle)
                || java.time.Duration.between(signalCandle, newest).compareTo(candlePeriod().length().multipliedBy(2)) > 0);
        if (!series.equals(signalSeries) || gap) signalWatches.clear();
        signalSeries = series;
        signalCandle = newest;
        signalWatches.keySet().removeIf(spec -> results.stream().noneMatch(result -> result.spec().equals(spec)));
        for (com.aresstack.aitrader.analysis.indicator.IndicatorResult result : results) {
            IndicatorTone tone = indicatorTone(result.spec());
            if (tone.sound().isEmpty()) continue;
            com.aresstack.aitrader.analysis.indicator.IndicatorResult other = tone.partner().isEmpty() ? null : results.stream()
                    .filter(candidate -> !candidate.spec().equals(result.spec())
                            && com.aresstack.aitrader.analysis.sound.IndicatorSignal.average(candidate.spec().type())
                            && candidate.spec().label().equals(tone.partner())).findFirst().orElse(null);
            com.aresstack.aitrader.analysis.indicator.IndicatorSpec otherSpec = other == null ? null : other.spec();
            SignalWatch watch = signalWatches.get(result.spec());
            if (watch == null || !java.util.Objects.equals(watch.other(), otherSpec)) {
                watch = new SignalWatch(new com.aresstack.aitrader.analysis.sound.IndicatorSignal(), otherSpec);
                signalWatches.put(result.spec(), watch);
            }
            watch.signal().next(result, source, other)
                    .ifPresent(direction -> demo.ui.fx.sound.IndicatorSounds.get().play(tone.sound().get(), direction));
        }
    }

    private void pushIndicatorColours() {
        java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, javafx.scene.paint.Color> colours = new java.util.HashMap<>();
        indicatorColours.forEach((spec, hex) -> {
            try {
                colours.put(spec, javafx.scene.paint.Color.web(hex));
            } catch (IllegalArgumentException invalid) {
                // An unreadable colour falls back to the built-in one.
            }
        });
        chart.setIndicatorColours(colours);
    }

    private javafx.scene.paint.Color indicatorColour(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        String hex = indicatorColours.get(spec);
        if (hex != null) {
            try {
                return javafx.scene.paint.Color.web(hex);
            } catch (IllegalArgumentException invalid) {
                // Fall through to the built-in colour.
            }
        }
        int instance = 0;
        for (com.aresstack.aitrader.analysis.indicator.IndicatorSpec candidate : indicators) {
            if (candidate.equals(spec)) break;
            if (candidate.type() == spec.type()) instance++;
        }
        return demo.ui.fx.chart.IndicatorColours.of(spec.type(), "value", instance);
    }

    /**
     * The legend top left: one small box per configured indicator, filled with the indicator's
     * colour and showing its symbol (its short name while no symbol is drawn yet). A click hides
     * or shows the indicator (a hidden one keeps its box, without the filling), a right-click
     * offers colour, parameters and removal; name and parameters are in the tooltip. Same list
     * as the indicator popup, so there is one configuration. The switch to the other view of the window
     * stands right of the volume.
     */
    private void rebuildQuickBar() {
        quick.getChildren().clear();
        for (com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec : List.copyOf(indicators)) {
            boolean hidden = hiddenIndicators.contains(spec);
            boolean volume = spec.type() == com.aresstack.aitrader.analysis.indicator.IndicatorType.VOLUME;
            // A value without turnover (an index) has nothing to show: its box is greyed out.
            // A company figure this security does not have: the same.
            boolean missing = spec.type().fundamental() && fundamentalsLoaded && !fundamentalAvailable(spec.type());
            boolean empty = missing || volume && !candles.isEmpty() && !chart.hasVolume();
            javafx.scene.paint.Color colour = indicatorColour(spec);
            // The symbol stays readable on any filling: dark on a light colour, white on a dark one.
            double brightness = 0.299 * colour.getRed() + 0.587 * colour.getGreen() + 0.114 * colour.getBlue();
            javafx.scene.paint.Color ink = hidden ? colour : brightness > 0.6 ? javafx.scene.paint.Color.web("#15181d") : javafx.scene.paint.Color.WHITE;
            javafx.scene.control.ToggleButton box = new javafx.scene.control.ToggleButton();
            var icon = demo.ui.fx.chart.IndicatorIcons.of(spec.type());
            if (icon.isPresent()) {
                box.setGraphic(icon.get().node(18, ink));
            } else {
                box.setText(spec.type().shortName());
                box.setTextFill(ink);
            }
            box.setId("chart-indicator-" + spec.type().id());
            box.getStyleClass().add("indicator-box");
            String hex = demo.ui.fx.timeframe.TimeframePreferencesDialog.hex(colour);
            box.setStyle(hidden ? "-fx-background-color: transparent; -fx-border-color: " + hex + ";"
                    : "-fx-background-color: " + hex + "; -fx-border-color: " + hex + ";");
            box.setOpacity(empty ? 0.4 : 1);
            box.setSelected(!hidden);
            box.setFocusTraversable(false);
            box.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            box.setTooltip(new javafx.scene.control.Tooltip(spec.label() + " · " + spec.type().label()
                    + (missing ? "\nFür diesen Wert gibt es diese Kennzahl nicht." : empty ? "\nFür diesen Wert gibt es keine Umsätze." : hidden ? "\nAusgeblendet" : "")
                    + toneText(spec)
                    + "\nKlick: ein-/ausblenden · Rechtsklick: Farbe, Ton, Parameter, entfernen"));
            box.setOnAction(event -> setIndicatorHidden(spec, !box.isSelected()));
            box.setContextMenu(indicatorMenu(spec));
            quick.getChildren().add(box);
        }
        quick.getChildren().addAll(comparison.boxes());
        if (viewSwitch != null) quick.getChildren().add(indicators.contains(VOLUME) ? 1 : 0, viewSwitch);
        boolean any = !quick.getChildren().isEmpty();
        quick.setVisible(any);
        quick.setManaged(any);
    }

    /** Puts the switch to another view of the window beside the volume; the settings menu offers it as well. */
    public void setViewSwitch(javafx.scene.control.ToggleButton toggle) {
        viewSwitch = toggle;
        rebuildQuickBar();
    }

    /** How far from the left edge the switch stands, for its counterpart in the other view. */
    public javafx.beans.value.ObservableNumberValue viewSwitchX() {
        return quick.layoutXProperty().add(viewSwitch.layoutXProperty());
    }

    private void showReadout(Label label, String text) {
        boolean any = !text.isEmpty();
        if (!any) label.setPrefWidth(javafx.scene.layout.Region.USE_COMPUTED_SIZE);
        label.setText(text);
        label.setVisible(any);
        label.setManaged(any);
        if (!any) return;
        javafx.scene.text.Text measure = new javafx.scene.text.Text(text);
        measure.setFont(label.getFont());
        double width = Math.ceil(measure.getLayoutBounds().getWidth()) + 2;
        if (width > label.getPrefWidth()) label.setPrefWidth(width);
    }

    /** The volume area follows the indicator list: drawn while the volume is configured and not hidden. */
    private void syncVolume() {
        boolean shown = indicators.contains(VOLUME) && !hiddenIndicators.contains(VOLUME);
        chart.setShowVolume(shown);
        if (volume.isSelected() != shown) {
            syncingVolume = true;
            try {
                volume.setSelected(shown);
            } finally {
                syncingVolume = false;
            }
        }
        if (!applyingSettings) ChartPreferences.setShowVolume(shown);
    }

    /** The line of the tooltip that says what sounds when; empty without a sound. */
    private String toneText(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        IndicatorTone tone = indicatorTone(spec);
        if (tone.sound().isEmpty()) return "";
        return "\nTon: " + tone.sound().get().label() + " · " + signalText(spec, tone.partner());
    }

    /** In words: the moment at which this indicator sounds. */
    private String signalText(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec, String partner) {
        if (!partner.isEmpty() && averagePartners(spec).contains(partner)) return "kreuzt " + partner;
        return com.aresstack.aitrader.analysis.sound.IndicatorSignal.kind(spec.type())
                .map(com.aresstack.aitrader.analysis.sound.IndicatorSignal.Kind::text).orElse("");
    }

    /** The other moving averages of this chart a moving average can cross, by their short names. */
    private List<String> averagePartners(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        if (!com.aresstack.aitrader.analysis.sound.IndicatorSignal.average(spec.type())) return List.of();
        return indicators.stream().filter(other -> !other.equals(spec)
                && com.aresstack.aitrader.analysis.sound.IndicatorSignal.average(other.type())).map(com.aresstack.aitrader.analysis.indicator.IndicatorSpec::label).distinct().toList();
    }

    /** The submenu that gives an indicator its sound, as "Farbe" gives it its colour. */
    private javafx.scene.control.Menu toneMenu(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu("Ton");
        var kind = com.aresstack.aitrader.analysis.sound.IndicatorSignal.kind(spec.type());
        // An indicator without a moment that could sound: nothing to choose.
        if (kind.isEmpty()) {
            menu.setDisable(true);
            return menu;
        }
        IndicatorTone tone = indicatorTone(spec);
        List<String> partners = averagePartners(spec);
        String partner = partners.contains(tone.partner()) ? tone.partner() : "";
        javafx.scene.control.ToggleGroup sounds = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.RadioMenuItem none = new javafx.scene.control.RadioMenuItem("Kein Ton");
        none.setToggleGroup(sounds);
        none.setSelected(tone.sound().isEmpty());
        none.setOnAction(event -> setIndicatorSound(spec, null, partner));
        menu.getItems().add(none);
        for (demo.ui.fx.sound.IndicatorSound sound : demo.ui.fx.sound.IndicatorSound.values()) {
            javafx.scene.control.RadioMenuItem item = new javafx.scene.control.RadioMenuItem(sound.label());
            item.setToggleGroup(sounds);
            item.setSelected(tone.sound().filter(sound::equals).isPresent());
            item.setOnAction(event -> {
                setIndicatorSound(spec, sound, partner);
                demo.ui.fx.sound.IndicatorSounds.get().preview(sound);
            });
            menu.getItems().add(item);
        }
        menu.getItems().add(new javafx.scene.control.SeparatorMenuItem());
        if (partners.isEmpty()) {
            // When it sounds is the indicator's own business: said here, set under "Parameter bearbeiten".
            javafx.scene.control.MenuItem when = new javafx.scene.control.MenuItem("Klingt, wenn: " + kind.get().text());
            when.setDisable(true);
            menu.getItems().add(when);
        } else {
            javafx.scene.control.ToggleGroup moments = new javafx.scene.control.ToggleGroup();
            javafx.scene.control.RadioMenuItem price = new javafx.scene.control.RadioMenuItem("Klingt, wenn: " + kind.get().text());
            price.setToggleGroup(moments);
            price.setSelected(partner.isEmpty());
            price.setOnAction(event -> setIndicatorSound(spec, tone.sound().orElse(null), ""));
            menu.getItems().add(price);
            for (String other : partners) {
                javafx.scene.control.RadioMenuItem item = new javafx.scene.control.RadioMenuItem("Klingt, wenn: " + spec.label() + " kreuzt " + other);
                item.setToggleGroup(moments);
                item.setSelected(other.equals(partner));
                item.setOnAction(event -> setIndicatorSound(spec, tone.sound().orElse(null), other));
                menu.getItems().add(item);
            }
        }
        return menu;
    }

    private static final List<String> INDICATOR_SWATCHES = List.of("#F5B700", "#26C6DA", "#9B6BFF", "#4A90E2", "#35B88A", "#E06464",
            "#FF8A3D", "#E040FB", "#FFFFFF", "#B0BEC5");

    private javafx.scene.control.ContextMenu indicatorMenu(com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec) {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        Runnable rebuild = () -> {
            menu.getItems().clear();
            javafx.scene.control.MenuItem edit = new javafx.scene.control.MenuItem("Parameter bearbeiten …");
            edit.setOnAction(event -> indicatorPopup.show(indicatorButton, List.copyOf(indicators)));
            javafx.scene.control.Menu colour = new javafx.scene.control.Menu("Farbe");
            for (String hex : INDICATOR_SWATCHES) {
                javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(hex);
                javafx.scene.shape.Rectangle box = new javafx.scene.shape.Rectangle(12, 12, javafx.scene.paint.Color.web(hex));
                box.setArcWidth(3);
                box.setArcHeight(3);
                item.setGraphic(box);
                item.setOnAction(event -> setIndicatorColour(spec, hex));
                colour.getItems().add(item);
            }
            javafx.scene.control.ColorPicker picker = new javafx.scene.control.ColorPicker(indicatorColour(spec));
            picker.setPrefWidth(120);
            picker.setOnAction(event -> setIndicatorColour(spec, demo.ui.fx.timeframe.TimeframePreferencesDialog.hex(picker.getValue())));
            javafx.scene.control.MenuItem reset = new javafx.scene.control.MenuItem("Standardfarbe");
            reset.setDisable(!indicatorColours.containsKey(spec));
            reset.setOnAction(event -> setIndicatorColour(spec, ""));
            colour.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), new javafx.scene.control.CustomMenuItem(picker, false), reset);
            boolean hidden = hiddenIndicators.contains(spec);
            javafx.scene.control.MenuItem toggle = new javafx.scene.control.MenuItem(hidden ? "Einblenden" : "Ausblenden");
            toggle.setOnAction(event -> setIndicatorHidden(spec, !hidden));
            javafx.scene.control.MenuItem remove = new javafx.scene.control.MenuItem("Entfernen");
            remove.setOnAction(event -> {
                List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> remaining = new ArrayList<>(indicators);
                remaining.remove(spec);
                indicatorsChanged(remaining);
            });
            // The volume has no parameters and its bars keep the colours of rising and falling candles.
            if (spec.equals(VOLUME)) menu.getItems().addAll(toggle, remove);
            else menu.getItems().addAll(edit, colour, toneMenu(spec), new javafx.scene.control.SeparatorMenuItem(), toggle, remove);
            menu.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), demo.ui.fx.ui.Terms.question(spec.type().label()));
        };
        rebuild.run();
        menu.setOnShowing(event -> rebuild.run());
        return menu;
    }

    /** The chart templates, in the menus of this chart and among its indicators. The chart closes them with itself. */
    public void setTemplates(demo.ui.fx.chart.TemplateControl control) {
        templates = control;
        control.among(indicatorPopup);
    }

    /** Active indicators, e.g. for tests and the assistant. */
    public List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> indicators() {
        return List.copyOf(indicators);
    }

    private void indicatorsChanged(List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> specs) {
        List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> before = List.copyOf(indicators);
        indicators.clear();
        // The volume is there once or not at all, and its box is the first one.
        if (specs.contains(VOLUME)) indicators.add(VOLUME);
        for (com.aresstack.aitrader.analysis.indicator.IndicatorSpec spec : specs) {
            if (!spec.equals(VOLUME)) indicators.add(spec);
        }
        // An indicator whose parameters were edited is the same one to the user: it keeps colour and sound.
        for (com.aresstack.aitrader.analysis.indicator.IndicatorSpec old : List.copyOf(indicatorSounds.keySet())) carryOver(old, before, specs, indicatorSounds);
        for (com.aresstack.aitrader.analysis.indicator.IndicatorSpec old : List.copyOf(indicatorColours.keySet())) carryOver(old, before, specs, indicatorColours);
        hiddenIndicators.retainAll(specs);
        indicatorColours.keySet().retainAll(specs);
        indicatorSounds.keySet().retainAll(specs);
        syncVolume();
        rebuildQuickBar();
        pushIndicatorColours();
        nameIndicators();
        recomputeIndicators();
        settingsChanged();
    }

    private void nameIndicators() {
        indicatorButton.setTooltipText(indicators.isEmpty() ? "Indikatoren" : "Indikatoren: "
                + String.join(", ", indicators.stream().map(com.aresstack.aitrader.analysis.indicator.IndicatorSpec::label).toList()));
    }

    /** Moves what belonged to an indicator that is gone to the one new indicator of its kind, if there is exactly one. */
    private static void carryOver(com.aresstack.aitrader.analysis.indicator.IndicatorSpec old, List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> before, List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> specs, java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, String> values) {
        if (specs.contains(old)) return;
        List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> fresh = specs.stream().filter(spec -> spec.type() == old.type() && !before.contains(spec)
                && !values.containsKey(spec)).toList();
        long gone = before.stream().filter(spec -> spec.type() == old.type() && !specs.contains(spec)).count();
        if (fresh.size() == 1 && gone == 1) values.put(fresh.getFirst(), values.get(old));
    }

    /** Compute off the FX thread; stale results are dropped when candles or specs changed meanwhile. */
    private void recomputeIndicators() {
        // Same moments as the indicators: new candles, another instrument or interval.
        recomputePatterns();
        // The volume's box is greyed out for a value without turnover; that shows with the candles.
        boolean turnover = candles.isEmpty() || chart.hasVolume();
        if (turnover != volumeHasData) {
            volumeHasData = turnover;
            rebuildQuickBar();
        }
        loadFundamentals(false);
        long request = ++indicatorVersion;
        // Hidden indicators stay configured but are neither computed nor drawn.
        // The volume is drawn by the chart itself from the candles.
        List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> specs = indicators.stream()
                .filter(spec -> !hiddenIndicators.contains(spec) && !spec.equals(VOLUME))
                // A company figure this security does not have gets no empty pane.
                .filter(spec -> !spec.type().fundamental() || fundamentalAvailable(spec.type())).toList();
        List<com.aresstack.aitrader.domain.Candle> source = candles;
        if (specs.isEmpty() || source.isEmpty()) {
            chart.setIndicators(List.of());
            return;
        }
        if (specs.stream().anyMatch(spec -> spec.type().needsDailyCandles())) daily(dayOf(source.getFirst()));
        var context = new com.aresstack.aitrader.analysis.indicator.IndicatorContext(dailyCandles, ZONE, fundamentals);
        executor.submit(() -> {
            try {
                var results = engine.computeAll(specs, source, context);
                Platform.runLater(() -> {
                    if (closed || indicatorVersion != request) return;
                    chart.setIndicators(results);
                    hearIndicators(results, source);
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && indicatorVersion == request) status.setText("Indikator: " + InstrumentText.failure(failure));
                });
            }
        });
    }

    /**
     * Daily candles from at least a week before a day on: pivot points need the trading day before the first candle,
     * and a finished day is measured against the close before it. A chart of one day holds neither. They are read once
     * per listing and trading day; a failed load is tried again after a minute, not with every tick. A daily chart
     * carries its own days.
     *
     * @return what is there by now; indicators and header are told when more has come
     */
    private List<com.aresstack.aitrader.domain.Candle> daily(java.time.LocalDate day) {
        if (candlePeriod() == AggregationPeriod.ONE_DAY) return candles;
        Listing listing = picker.listing();
        if (listing == null || connection.state() != ConnectionController.State.CONNECTED) return dailyCandles;
        java.time.LocalDate first = candles.isEmpty() ? day : candles.getFirst().time().atZone(ZONE).toLocalDate();
        if (day.isBefore(first)) first = day;
        java.time.LocalDate readOn = hours.dateOf(java.time.Instant.now());
        boolean fits = dailyKey != null && dailyKey.listing().equals(listing) && dailyKey.readOn().equals(readOn)
                && !dailyKey.from().isAfter(first.minusDays(7));
        if (fits && (dailyLoading || !dailyCandles.isEmpty() || System.currentTimeMillis() < dailyRetryAt)) return dailyCandles;
        DailyKey key = fits ? dailyKey : new DailyKey(listing, first.minusDays(14), readOn);
        if (!fits) dailyCandles = List.of();
        dailyKey = key;
        // The trend is told from the same candles over more years: what was read for it is not asked for again.
        List<com.aresstack.aitrader.domain.Candle> known = trend.days(listing, readOn, key.from());
        if (!known.isEmpty()) {
            dailyLoading = false;
            dailyCandles = known;
            return known;
        }
        dailyLoading = true;
        Thread loader = new Thread(() -> {
            List<com.aresstack.aitrader.domain.Candle> days = List.of();
            String failure = "";
            try {
                days = overview.history(listing, new HistoryRequest(key.from(), AggregationPeriod.ONE_DAY)).candles();
            } catch (RuntimeException unavailable) {
                failure = InstrumentText.failure(unavailable);
            }
            List<com.aresstack.aitrader.domain.Candle> read = days;
            String problem = failure;
            Platform.runLater(() -> {
                if (closed || !key.equals(dailyKey)) return;
                dailyLoading = false;
                dailyRetryAt = System.currentTimeMillis() + 60_000;
                dailyCandles = read;
                showPrice(picker.listing());
                boolean needed = indicators.stream().anyMatch(spec -> !hiddenIndicators.contains(spec) && spec.type().needsDailyCandles());
                if (needed && problem.isEmpty()) recomputeIndicators();
                else if (needed) status.setText("Pivot-Punkte: Tageskerzen fehlen (" + problem + ")");
            });
        }, "chart-daily-candles");
        loader.setDaemon(true);
        loader.start();
        return dailyCandles;
    }

    /** Apply settings from the workspace without reporting them back. */
    public void applySettings(PanelSettings.ChartSettings settings) {
        if (settings.equals(settings())) return;
        applyingSettings = true;
        try {
            if (ranges.getValue() != settings.range()) ranges.setValue(settings.range());
            if (periods.getValue() != settings.period()) periods.setValue(settings.period());
            if (styles.getValue() != settings.style()) styles.setValue(settings.style());
            comparison.show(settings.comparisons());
            java.util.Set<com.aresstack.aitrader.analysis.pattern.PatternKind> kinds = java.util.EnumSet.noneOf(
                    com.aresstack.aitrader.analysis.pattern.PatternKind.class);
            if (settings.patterns() == null) kinds.addAll(com.aresstack.aitrader.analysis.pattern.PatternKind.defaults());
            else settings.patterns().forEach(id -> com.aresstack.aitrader.analysis.pattern.PatternKind.byId(id).ifPresent(kinds::add));
            boolean chosen = settings.patterns() != null;
            chart.setPatternFilter(demo.ui.fx.chart.PatternLayer.Filter.byId(settings.patternFilter()));
            chart.setPatternLines(settings.patternLines());
            if (chosen != patternsChosen || !kinds.equals(patterns) || patternsHidden != settings.patternsHidden()) {
                patterns.clear();
                patterns.addAll(kinds);
                patternsChosen = chosen;
                patternsHidden = settings.patternsHidden();
                showPatternState();
                recomputePatterns();
            }
            List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> specs = new ArrayList<>();
            java.util.Set<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> hidden = new java.util.HashSet<>();
            java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, String> colours = new java.util.HashMap<>();
            java.util.Map<com.aresstack.aitrader.analysis.indicator.IndicatorSpec, String> sounds = new java.util.HashMap<>();
            for (PanelSettings.OverlaySpec overlay : settings.overlays()) {
                com.aresstack.aitrader.analysis.indicator.IndicatorSpec.fromOverlay(overlay).ifPresent(spec -> {
                    specs.add(spec);
                    if (overlay.hidden()) hidden.add(spec);
                    if (!overlay.colour().isEmpty()) colours.put(spec, overlay.colour());
                    if (!overlay.sound().isEmpty()) sounds.put(spec, overlay.sound());
                });
            }
            // Settings from before the volume was an indicator only carry the switch; a switch turned
            // off from outside takes a shown volume out again.
            boolean hiddenVolume = !settings.showVolume() && hidden.contains(VOLUME);
            specs.remove(VOLUME);
            hidden.remove(VOLUME);
            if (settings.showVolume() || hiddenVolume) specs.addFirst(VOLUME);
            if (hiddenVolume) hidden.add(VOLUME);
            boolean changed = !specs.equals(indicators) || !hidden.equals(hiddenIndicators) || !colours.equals(indicatorColours)
                    || !sounds.equals(indicatorSounds);
            if (changed) {
                indicators.clear();
                indicators.addAll(specs);
                hiddenIndicators.clear();
                hiddenIndicators.addAll(hidden);
                indicatorColours.clear();
                indicatorColours.putAll(colours);
                indicatorSounds.clear();
                indicatorSounds.putAll(sounds);
                syncVolume();
                rebuildQuickBar();
                pushIndicatorColours();
                nameIndicators();
                recomputeIndicators();
                indicatorPopup.follow(List.copyOf(indicators));
            }
        } finally {
            applyingSettings = false;
        }
    }

    private void settingsChanged() {
        if (!applyingSettings) onSettingsChanged.accept(settings());
    }

    /** Build the widget options menu like the original chart: renderer, volume, range and interval. */
    public List<MenuItem> optionsMenu() {
        List<MenuItem> items = new ArrayList<>();
        MenuItem choose = new MenuItem("Wertpapier wählen…");
        choose.setOnAction(event -> search.textField().requestFocus());
        items.add(choose);
        items.add(new SeparatorMenuItem());
        if (templates != null) items.add(templates.menu(indicatorButton));
        items.add(choice("Darstellung", styles, List.of(ChartStyle.values())));
        items.add(choice("Zeitraum", ranges, List.of(ChartRange.values())));
        items.add(choice("Intervall", periods, List.of(AggregationPeriod.values())));
        items.add(new SeparatorMenuItem());
        CheckMenuItem showVolume = new CheckMenuItem("Volumen anzeigen");
        showVolume.selectedProperty().bindBidirectional(volume.selectedProperty());
        items.add(showVolume);
        items.add(trend.menu(this));
        items.addAll(tradeItems());
        items.add(new SeparatorMenuItem());
        items.add(demo.ui.fx.export.ExportActions.item("Kursdaten als CSV exportieren …", this::exportCandles));
        items.add(demo.ui.fx.export.ExportActions.item("Chart drucken …", this::printChart));
        return items;
    }

    /** Separate switches for own orders, entry price and executions; display only, never editable. */
    private List<MenuItem> tradeItems() {
        List<MenuItem> items = new ArrayList<>();
        items.add(tradeItem("Eigene Orders anzeigen", "chart-trade-orders", showOrders));
        items.add(tradeItem("Einstandskurs anzeigen", "chart-trade-positions", showPositions));
        items.add(tradeItem("Ausführungen anzeigen", "chart-trade-executions", showExecutions));
        return items;
    }

    private static CheckMenuItem tradeItem(String text, String id, javafx.beans.property.BooleanProperty value) {
        CheckMenuItem item = new CheckMenuItem(text);
        item.setId(id);
        item.selectedProperty().bindBidirectional(value);
        return item;
    }

    private void configureTrades() {
        com.aresstack.aitrader.application.chart.TradeLayers stored = ChartPreferences.tradeLayers();
        showOrders.set(stored.orders());
        showPositions.set(stored.positions());
        showExecutions.set(stored.executions());
        javafx.beans.InvalidationListener changed = observable -> {
            ChartPreferences.setTradeLayers(tradeLayers());
            updateTrades();
        };
        showOrders.addListener(changed);
        showPositions.addListener(changed);
        showExecutions.addListener(changed);
    }

    /** Signals of the trade plan as confirmation marks, apart from the execution marks of the account. */
    public void setSignalMarks(List<demo.ui.fx.chart.CandleChart.SignalMark> marks) {
        chart.setSignalMarks(marks);
    }

    public List<demo.ui.fx.chart.CandleChart.SignalMark> signalMarks() {
        return chart.signalMarks();
    }

    /** Follow the selected account's orders, positions and executions; {@code null} shows none. */
    public void setTradeActivity(ObservableValue<com.aresstack.aitrader.application.chart.TradeActivity> source) {
        setTradeActivity(source, com.aresstack.aitrader.application.currency.CurrencyRates.none());
    }

    /** @param rates for the entry price of a depot that is kept in another currency than the chart's */
    public void setTradeActivity(ObservableValue<com.aresstack.aitrader.application.chart.TradeActivity> source,
                                 com.aresstack.aitrader.application.currency.CurrencyRates rates) {
        rateNews.close();
        tradeMarkers = new com.aresstack.aitrader.application.chart.ChartTradeMarkers(rates);
        rateNews = rates.onChange(() -> Platform.runLater(() -> {
            if (!closed) updateTrades();
        }));
        if (tradeActivity != null) tradeActivity.removeListener(tradeListener);
        tradeActivity = source;
        if (source != null) source.addListener(tradeListener);
        updateTrades();
    }

    public com.aresstack.aitrader.application.chart.TradeLayers tradeLayers() {
        return new com.aresstack.aitrader.application.chart.TradeLayers(showOrders.get(), showPositions.get(),
                showExecutions.get());
    }

    /** Switch the layers, e.g. for tests and the assistant; the menu follows. */
    public void setTradeLayers(com.aresstack.aitrader.application.chart.TradeLayers layers) {
        showOrders.set(layers.orders());
        showPositions.set(layers.positions());
        showExecutions.set(layers.executions());
    }

    /** Rebuilt on every candle, listing, period, activity or switch change, so markers never go stale. */
    private void updateTrades() {
        showPriceLines();
        var activity = tradeActivity == null ? null : tradeActivity.getValue();
        chart.setTradeMarkers(tradeMarkers.markers(picker.listing(), activity, tradeLayers(), candles,
                candlePeriod()));
    }

    /** The visible candles: what the chart shows, not the whole loaded history. */
    private void exportCandles() {
        List<com.aresstack.aitrader.domain.Candle> visible = chart.visibleCandles();
        List<List<String>> rows = new ArrayList<>();
        for (com.aresstack.aitrader.domain.Candle candle : visible) {
            rows.add(java.util.Arrays.asList(CANDLE_TIME.format(candle.time().atZone(java.time.ZoneId.systemDefault())),
                    plain(candle.open()), plain(candle.high()), plain(candle.low()), plain(candle.close()),
                    plain(candle.volume())));
        }
        com.aresstack.aitrader.application.export.CsvTable table = new com.aresstack.aitrader.application.export.CsvTable(
                List.of("Zeit", "Eröffnung", "Hoch", "Tief", "Schluss", "Volumen"), rows);
        demo.ui.fx.export.CsvExportDialog.export(demo.ui.fx.export.ExportActions.window(this), title.get(), () -> table);
    }

    private void printChart() {
        CandleChart copy = chart.printCopy();
        String metadata = (ranges.getValue() == null ? "" : demo.ui.fx.chart.ChartLabels.range(ranges.getValue()) + " · ")
                + demo.ui.fx.chart.ChartLabels.period(periods.getValue()) + " · " + chart.visibleCandles().size() + " Kerzen";
        demo.ui.fx.export.PrintPreview.show(demo.ui.fx.export.ExportActions.window(this), title.get(),
                area -> demo.ui.fx.export.PrintPages.chart(title.get(), metadata, copy, area));
    }

    private static String plain(java.math.BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private static final java.time.format.DateTimeFormatter CANDLE_TIME =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");

    /** A submenu with all values of a choice: flat, range, interval and style alone would fill a small screen. */
    private static <T> javafx.scene.control.Menu choice(String name, ComboBox<T> source, List<T> allValues) {
        javafx.scene.control.Menu menu = new javafx.scene.control.Menu(name);
        menu.getItems().addAll(radioItems(source, allValues));
        return menu;
    }

    /** The values as they stand now; every menu is made anew when it opens. */
    private static <T> List<MenuItem> radioItems(ComboBox<T> source, List<T> allValues) {
        ToggleGroup group = new ToggleGroup();
        List<MenuItem> items = new ArrayList<>();
        for (T value : allValues) {
            RadioMenuItem item = new RadioMenuItem(source.getConverter().toString(value));
            item.setToggleGroup(group);
            item.setDisable(!source.getItems().contains(value));
            item.setSelected(value.equals(source.getValue()));
            item.setOnAction(event -> source.setValue(value));
            items.add(item);
        }
        return items;
    }

    private void configureRangeAndPeriod() {
        ranges.getItems().setAll(ChartRange.values());
        // Angelo, 2026-12-28: every chart starts with today in one-minute candles; the last choice is
        // still written to the preferences, so remembering it can come back.
        ranges.setValue(ChartRange.DEFAULT);
        periods.setConverter(new StringConverter<>() {
            @Override public String toString(AggregationPeriod value) { return ChartRange.periodLabel(value); }
            @Override public AggregationPeriod fromString(String value) { return null; }
        });
        periods.getItems().setAll(ranges.getValue().periods());
        periods.setValue(ChartRange.DEFAULT_PERIOD);
        ranges.valueProperty().addListener((observable, oldValue, value) -> updatePeriods(value));
        periods.valueProperty().addListener((observable, oldValue, value) -> {
            if (updatingPeriods || value == null) return;
            ChartPreferences.setPeriod(value);
            selectListing(picker.listing());
            settingsChanged();
        });
    }

    private void configureAppearance() {
        styles.getItems().setAll(ChartStyle.values());
        styles.setValue(ChartPreferences.style());
        chart.setStyle(styles.getValue());
        showStyle(styles.getValue());
        styles.valueProperty().addListener((observable, oldValue, value) -> {
            chart.setStyle(value);
            showStyle(value);
            ChartPreferences.setStyle(value);
            settingsChanged();
        });
        if (ChartPreferences.showVolume()) indicators.add(VOLUME);
        applyingSettings = true;
        try {
            syncVolume();
        } finally {
            applyingSettings = false;
        }
        rebuildQuickBar();
        // The switch of the menus: on puts the volume into the indicator list, off takes it out.
        volume.selectedProperty().addListener((observable, oldValue, value) -> {
            if (syncingVolume) return;
            List<com.aresstack.aitrader.analysis.indicator.IndicatorSpec> specs = new ArrayList<>(indicators);
            specs.remove(VOLUME);
            hiddenIndicators.remove(VOLUME);
            if (value) specs.addFirst(VOLUME);
            indicatorsChanged(specs);
        });
        chart.setPeriod(periods.getValue());
    }

    private void showStyle(ChartStyle style) {
        if (style == null) return;
        styleButton.setIcon(switch (style) {
            case CANDLESTICK -> demo.ui.fx.toolwindow.Icons.CANDLES;
            case BAR -> demo.ui.fx.toolwindow.Icons.BAR_CHART;
            case LINE -> demo.ui.fx.toolwindow.Icons.LINE_CHART;
            case STEP -> demo.ui.fx.toolwindow.Icons.STEP_CHART;
            case MOUNTAIN -> demo.ui.fx.toolwindow.Icons.AREA_CHART;
            case DOT -> demo.ui.fx.toolwindow.Icons.DOT_CHART;
        });
        styleButton.setTooltipText("Chartstil: " + style);
    }

    private void updatePeriods(ChartRange range) {
        if (range == null) return;
        ChartPreferences.setRange(range);
        AggregationPeriod previous = periods.getValue();
        updatingPeriods = true;
        try {
            periods.getItems().setAll(range.periods());
            periods.setValue(range.periods().contains(previous) ? previous : range.periods().get(0));
        } finally {
            updatingPeriods = false;
        }
        ChartPreferences.setPeriod(periods.getValue());
        selectListing(picker.listing());
        settingsChanged();
    }

    /**
     * A chart that shows candles keeps them when the connection goes: nothing is cleared and no
     * notice is drawn over it, the status line says what happened. With the connection back the
     * same range is asked for again, and its answer brings the candles that were missed.
     */
    private void connectionChanged(ConnectionController.State state) {
        boolean kept = !candles.isEmpty();
        demo.ui.fx.connection.StaleData.mark(chart, state == ConnectionController.State.RECONNECTING);
        if (state == ConnectionController.State.RECONNECTING) {
            status.setText(demo.ui.fx.connection.StaleData.NOTICE);
        } else if (state == ConnectionController.State.CONNECTED) {
            picker.askAgain();
            Listing listing = picker.listing();
            if (listing != null) {
                if (kept) resumeHistory(listing);
                else selectListing(listing);
                followQuote(listing, !kept);
            }
            trend.connected();
        } else if (state == ConnectionController.State.DISCONNECTED && kept) {
            followQuote(null, false);
            retireHistory();
            comparison.disconnected();
            // Nothing of the ended session is delivered into the chart any more.
            version++;
            secondsRenewal.stop();
            remember();
            status.setText(disconnectedStatus());
        } else if (state == ConnectionController.State.DISCONNECTED) {
            followQuote(null);
            retireHistory();
            comparison.disconnected();
            version++;
            candles = List.of();
            trend.selected(null);
            showDay();
            live.reset();
            demo.ui.fx.sound.MarketMusic.get().restart(this);
            chart.setCandles(Collections.emptyList());
            chart.setIndicators(List.of());
            reloadContributions(true);
            updateTrades();
            chart.setPlaceholder(WAITING);
            status.setText("");
        }
    }

    /**
     * What a chart of this listing showed last, for a window restored before the login: the
     * candles stay until the connection brings the current ones, and the status line names the
     * time of the last candle, so the old state is not taken for a current price.
     *
     * @return false when nothing is remembered for the listing with the chosen range and interval
     */
    public boolean showRemembered(String listingId) {
        if (closed || listingId == null || picker.listing() != null) return false;
        waitingListing = listingId;
        var remembered = demo.ui.fx.chart.ChartMemory.get().recall(listingId, ranges.getValue(), periods.getValue()).orElse(null);
        if (remembered == null) return false;
        retireHistory();
        version++;
        secondsRenewal.stop();
        live.reset();
        demo.ui.fx.sound.MarketMusic.get().restart(this);
        serverCandles = List.of();
        lastSnapshot = null;
        deliveredPeriod = remembered.delivered();
        chart.setPeriod(candlePeriod());
        setHours(null, remembered.listing());
        candles = remembered.candles();
        span = com.aresstack.aitrader.application.chart.ChartSpan.of(ranges.getValue(), periods.getValue(), hours, java.time.Instant.now());
        chart.setCandles(candles);
        showStart();
        showDay();
        rememberedOnScreen = true;
        lastUpdateAt = remembered.savedAt();
        if (!remembered.title().isBlank()) title.set(remembered.title());
        lastQuote = null;
        changeReference = remembered.reference();
        changeReferenceDay = remembered.referenceDay();
        showPrice(remembered.listing());
        recomputeIndicators();
        recomputePatterns();
        status.setText(disconnectedStatus());
        return true;
    }

    /** The window waits for no instrument any more, e.g. because it was cleared. */
    public void stopWaiting() {
        waitingListing = null;
    }

    private String disconnectedStatus() {
        // The time first: in a narrow window the end of the line is cut off.
        return "Stand " + stamp(candles.getLast()) + " · nicht verbunden";
    }

    /** When a candle began: the time today, else with its date; only the date for a whole day. */
    private String stamp(com.aresstack.aitrader.domain.Candle candle) {
        java.time.ZonedDateTime time = candle.time().atZone(ZONE);
        if (candlePeriod() == AggregationPeriod.ONE_DAY) return DAY.format(time);
        return (time.toLocalDate().equals(java.time.LocalDate.now(ZONE)) ? UPDATE_TIME : STAMP).format(time);
    }

    /** Hands the candles on screen to the memory, for the next start before a login. */
    private void remember() {
        Listing listing = picker.listing();
        if (listing == null || candles.isEmpty() || rememberedOnScreen || ranges.getValue() == null || periods.getValue() == null) return;
        rememberedAtNanos = System.nanoTime();
        demo.ui.fx.chart.ChartMemory.get().remember(new demo.ui.fx.chart.ChartMemory.State(listing, title.get(), ranges.getValue(),
                periods.getValue(), deliveredPeriod, candles, java.time.Instant.now(), changeReference, changeReferenceDay));
    }

    private void selectListing(Listing listing) {
        setHours(picker.instrument(), listing);
        trend.selected(listing);
        if (listing != null && rememberedOnScreen && listing.id().value().equals(waitingListing) && !candles.isEmpty()) {
            // The instrument of the remembered candles is known again: they stay until the answer replaces them.
            waitingListing = null;
            lastTrade = null;
            diagnosedListing = listing;
            historyUpdates = 0;
            historyTimes.clear();
            refreshDiagnostics();
            updateTrades();
            showDrawings(listing);
            updateCaption(listing);
            resumeHistory(listing);
            return;
        }
        rememberedOnScreen = false;
        if (listing != null) waitingListing = null;
        retireHistory();
        long request = ++version;
        candles = List.of();
        showDay();
        serverCandles = List.of();
        live.reset();
        demo.ui.fx.sound.MarketMusic.get().restart(this);
        lastSnapshot = null;
        deliveredPeriod = null;
        secondsRenewal.stop();
        lastTrade = null;
        diagnosedListing = listing;
        historyUpdates = 0;
        historyTimes.clear();
        refreshDiagnostics();
        chart.setCandles(Collections.emptyList());
        contributionRequest = null;
        reloadContributions(true);
        updateTrades();
        showDrawings(listing);
        updateCaption(listing);
        if (listing == null) {
            comparison.cleared();
            happened.cleared();
            chart.setPlaceholder(waitingListing == null ? "Kein Wertpapier ausgewählt" : WAITING);
            // Still waiting for the login, e.g. after another range was chosen: what is remembered for that one.
            if (waitingListing != null) showRemembered(waitingListing);
            return;
        }
        ChartRange selectedRange = ranges.getValue();
        AggregationPeriod selectedPeriod = periods.getValue();
        if (selectedRange == null || selectedPeriod == null) return;
        chart.setPeriod(selectedPeriod);
        chart.setPlaceholder("Lädt …");
        status.setText("");
        HistoryRequest range = requestNow(selectedRange, selectedPeriod);
        contributionRequest = range;
        comparison.asked(picker.instrument(), listing, range, true);
        executor.submit(() -> subscribe(request, listing, range));
        if (selectedPeriod == AggregationPeriod.ONE_SECOND) secondsRenewal.playFromStart();
    }

    /** What to ask for as of now: the trading days of the range, counted back from the last one of the venue. */
    private HistoryRequest requestNow(ChartRange range, AggregationPeriod period) {
        heldBack = null;
        heldBackLongEnough.stop();
        span = com.aresstack.aitrader.application.chart.ChartSpan.of(range, period, hours, java.time.Instant.now());
        return span.request();
    }

    /**
     * An answer with fewer trading days than the range has (nobody has traded yet, a holiday nobody knew of) is held
     * back while more days are asked for; it is shown after all when they do not come.
     *
     * @return whether more was asked for
     */
    private boolean askWider(HistoricalDataSnapshot thin) {
        Listing listing = picker.listing();
        if (span == null || listing == null) return false;
        var wider = span.widened(thin.candles(), thin.period(), lastTrade == null ? null : lastTrade.time()).orElse(null);
        if (wider == null) return false;
        span = wider;
        heldBack = thin;
        retireHistory();
        long request = ++version;
        HistoryRequest range = wider.request();
        contributionRequest = range;
        comparison.asked(picker.instrument(), listing, range, false);
        executor.submit(() -> subscribe(request, listing, range));
        heldBackLongEnough.setOnFinished(event -> {
            if (!closed && version == request) showHeldBack();
        });
        heldBackLongEnough.playFromStart();
        return true;
    }

    /** @return whether there was something to show */
    private boolean showHeldBack() {
        HistoricalDataSnapshot thin = heldBack;
        heldBack = null;
        heldBackLongEnough.stop();
        if (thin == null || thin.candles().isEmpty()) return false;
        showCandles(thin);
        return true;
    }

    /** The calendar the candles are filled by: an evening in New York goes on after midnight here, a night does not. */
    private java.time.ZoneId gridZone() {
        return candlePeriod() == AggregationPeriod.ONE_DAY ? ZONE : hours.zone();
    }

    private void setHours(Instrument instrument, Listing listing) {
        hours = listing == null ? com.aresstack.aitrader.application.chart.VenueHours.unknown(ZONE)
                : com.aresstack.aitrader.application.chart.VenueHours.of(instrument, listing);
        chart.setHours(hours);
    }

    /** The same chart with a fresh range: the candles stay until the new list arrives, nothing else is reset. */
    private void renewHistory() {
        Listing listing = picker.listing();
        ChartRange selectedRange = ranges.getValue();
        AggregationPeriod selectedPeriod = periods.getValue();
        if (closed || listing == null || selectedRange == null || selectedPeriod != AggregationPeriod.ONE_SECOND
                || connection.state() != ConnectionController.State.CONNECTED) return;
        resumeHistory(listing);
    }

    /** Asks for the range on screen again, from now; what is shown stays until the answer replaces it. */
    private void resumeHistory(Listing listing) {
        ChartRange selectedRange = ranges.getValue();
        AggregationPeriod selectedPeriod = periods.getValue();
        if (closed || listing == null || selectedRange == null || selectedPeriod == null) return;
        retireHistory();
        long request = ++version;
        HistoryRequest range = requestNow(selectedRange, selectedPeriod);
        // The index contributions load their members over the same moving range, and so do the compared securities.
        contributionRequest = range;
        comparison.asked(picker.instrument(), listing, range, false);
        executor.submit(() -> subscribe(request, listing, range));
        if (selectedPeriod == AggregationPeriod.ONE_SECOND) secondsRenewal.playFromStart();
        else secondsRenewal.stop();
    }

    /** Interval of the candles on screen: what the provider delivered, else what is selected. */
    private AggregationPeriod candlePeriod() {
        return deliveredPeriod != null ? deliveredPeriod : periods.getValue();
    }

    private void subscribe(long request, Listing listing, HistoryRequest range) {
        try {
            Subscription created = overview.subscribeHistory(listing, range,
                    value -> Platform.runLater(() -> {
                        if (!closed && version == request) showHistory(value);
                    }),
                    error -> Platform.runLater(() -> {
                        if (!closed && version == request && !connection.isLinkDown()) showError(error);
                    }));
            Platform.runLater(() -> {
                if (closed || version != request) closeOffThread(created);
                else historySubscription = created;
            });
        } catch (RuntimeException failure) {
            Platform.runLater(() -> {
                if (!closed && version == request) showError(failure);
            });
        }
    }

    /** Window title like the original: name and key, nothing else; the canvas keeps no caption. */
    private void updateCaption(Listing listing) {
        Instrument instrument = picker.instrument();
        String name = instrument == null ? "" : instrument.name();
        String key = instrument == null ? "" : !instrument.wkn().isBlank() ? instrument.wkn()
                : instrument.symbol() == null ? "" : instrument.symbol();
        title.set(name.isBlank() ? "Chart" : key.isBlank() ? name : name + "  " + key);
    }

    private void showHistory(HistoricalDataSnapshot answer) {
        if (askWider(answer)) return;
        heldBack = null;
        heldBackLongEnough.stop();
        showCandles(answer);
    }

    /**
     * Puts the trading days of the range on screen, out of everything the live series holds. As soon as a new day has its
     * first price, a chart of one day shows only that one and writes it from its beginning, as for a freshly chosen range.
     *
     * @return whether a candle opened or a day went
     */
    private boolean showSpan() {
        List<com.aresstack.aitrader.domain.Candle> before = candles;
        List<com.aresstack.aitrader.domain.Candle> next = span == null ? live.candles() : span.shown(live.candles(), candlePeriod());
        boolean anotherDay = oneDay() && !before.isEmpty() && !next.isEmpty() && !dayOf(before.getLast()).equals(dayOf(next.getLast()));
        if (anotherDay) {
            chart.setCandles(Collections.emptyList());
            demo.ui.fx.sound.MarketMusic.get().restart(this);
        }
        candles = next;
        chart.setCandles(candles);
        if (before.isEmpty() || anotherDay) showStart();
        comparison.candles(candles, hours);
        happened.candles(picker.instrument(), picker.listing(), candles, candlePeriod(), hours);
        if (!candles.isEmpty()) trend.security(picker.instrument(), picker.listing(), hours);
        showDay();
        if (anotherDay) reloadContributions(true);
        return before.size() != next.size() || !before.isEmpty() && !before.getFirst().time().equals(next.getFirst().time());
    }

    /** A range is first seen as a whole. Only a day that is still running shows its latest candles, which can be read. */
    private void showStart() {
        if (!oneDay() || span == null || span.over(candles, candlePeriod(), java.time.Instant.now())) chart.showWhole();
    }

    private void showCandles(HistoricalDataSnapshot snapshot) {
        chart.setPlaceholder("Keine Daten für Zeitraum und Intervall");
        rememberedOnScreen = false;
        lastSnapshot = snapshot;
        serverCandles = snapshot.candles();
        historyUpdates++;
        mark(historyTimes);
        // The server's list is the truth; the newest trade stays on top only where it is known to be newer.
        // One candle per interval like the ProTrader: intervals without a trade are filled flat within the day.
        AggregationPeriod before = candlePeriod();
        deliveredPeriod = snapshot.period() == periods.getValue() ? null : snapshot.period();
        if (candlePeriod() != before) chart.setPeriod(candlePeriod());
        live.server(serverCandles, candlePeriod(), gridZone());
        showSpan();
        feedMusic();
        lastUpdateAt = java.time.Instant.now();
        if (System.nanoTime() - rememberedAtNanos > java.util.concurrent.TimeUnit.SECONDS.toNanos(30)) remember();
        showPrice(picker.listing());
        reloadContributions(false);
        updateTrades();
        recomputeIndicators();
        status.setText(candles.isEmpty() ? ""
                : candles.size() + (candles.size() == 1 ? " Kerze" : " Kerzen") + " · Letzte Kerze " + stamp(candles.getLast())
                + (deliveredPeriod == null ? "" : " · Anbieter liefert für diesen Zeitraum " + ChartRange.periodLabel(deliveredPeriod)));
        List<com.aresstack.aitrader.domain.Candle> list = snapshot.candles();
        DATA_LOG.log(System.Logger.Level.INFO, "History {0} {1} {2}: update #{3}, {4} candles{5}, lastAggregateEnd {6}, expectedClose {7}",
                snapshot.listing().venue(), snapshot.listing().id().value(), snapshot.period().wireValue(), historyUpdates, list.size(),
                list.isEmpty() ? "" : ", first " + list.get(0).time() + ", last " + list.get(list.size() - 1).time(),
                snapshot.lastAggregateEndTime(), snapshot.expectedClosingTime());
        refreshDiagnostics();
    }

    /** Every trade of the market-data stream moves the open candle; a trade after its interval opens the next one. */
    private void applyTrade(com.aresstack.aitrader.domain.MarketDataSnapshot snapshot, Listing listing) {
        snapshot.last().ifPresent(trade -> {
            lastTrade = trade;
            lastUpdateAt = java.time.Instant.now();
            quoteUpdates++;
            lastQuoteAt = snapshot.receivedAt();
            mark(quoteTimes);
            if (quoteUpdates == 1 || quoteUpdates % 50 == 0) {
                DATA_LOG.log(System.Logger.Level.INFO, "Quotes {0} {1}: {2} updates, last trade {3} x {4} at {5}, quality {6}",
                        listing.venue(), listing.id().value(), quoteUpdates, trade.price(), trade.size(), trade.time(), snapshot.quality());
            }
            List<com.aresstack.aitrader.domain.Candle> before = live.candles();
            List<com.aresstack.aitrader.domain.Candle> merged = live.trade(trade, candlePeriod(), gridZone());
            if (trade.price() != null) demo.ui.fx.sound.MarketMusic.get().price(this, trade.price().doubleValue());
            if (merged != before) {
                boolean opened = showSpan();
                if (opened) feedMusic();
                recomputeIndicators();
                reloadContributions(false);
                // An execution that waited for its candle gets its marker as soon as a trade opens it.
                if (opened) updateTrades();
                // A new day runs: the range asks anew before it outgrows what the provider serves in this interval.
                if (opened && span != null && span.outgrown(merged, candlePeriod(), java.time.Instant.now())) resumeHistory(listing);
            }
        });
        refreshDiagnostics();
    }

    /**
     * The button that turns this chart's price into music. Off until asked for and remembered for the next start, and only one chart plays:
     * turning it on here turns it off elsewhere. While the sounds are off at the clock it cannot be chosen.
     */
    private void configureMusic() {
        music.setId("chart-music");
        demo.ui.fx.sound.MarketMusic player = demo.ui.fx.sound.MarketMusic.get();
        demo.ui.fx.sound.SoundSwitch sounds = demo.ui.fx.sound.SoundSwitch.get();
        music.setOnAction(event -> {
            rememberMusic(music.isSelected());
            if (music.isSelected()) {
                player.follow(this);
                feedMusic();
                if (lastTrade != null && lastTrade.price() != null) player.price(this, lastTrade.price().doubleValue());
            } else {
                player.stop(this);
            }
        });
        // Right-click: how loud the music plays, heard at once and remembered.
        javafx.scene.control.Slider loudness = new javafx.scene.control.Slider(0, 100, player.volume());
        loudness.setId("chart-music-volume");
        loudness.setPrefWidth(160);
        loudness.setTooltip(new Tooltip("Lautstärke der Musik"));
        loudness.valueProperty().addListener((observable, before, value) -> player.volume((int) Math.round(value.doubleValue())));
        javafx.scene.control.CustomMenuItem loudnessItem = new javafx.scene.control.CustomMenuItem(loudness, false);
        loudnessItem.getStyleClass().add("slider-menu-item");
        // Beside it: what of the music is heard, each part named by what it says about the market.
        javafx.scene.control.Menu hearing = new javafx.scene.control.Menu("Was zu hören ist");
        hearing.setId("chart-music-parts");
        for (demo.ui.fx.sound.MarketMusic.Part part : demo.ui.fx.sound.MarketMusic.Part.values()) {
            CheckMenuItem item = new CheckMenuItem(part.text());
            item.setSelected(player.hears(part));
            item.setOnAction(event -> player.hear(part, item.isSelected()));
            hearing.getItems().add(item);
        }
        hearing.setOnShowing(event -> {
            demo.ui.fx.sound.MarketMusic.Part[] parts = demo.ui.fx.sound.MarketMusic.Part.values();
            for (int i = 0; i < hearing.getItems().size(); i++) {
                if (!(hearing.getItems().get(i) instanceof CheckMenuItem item)) continue;
                item.setSelected(item.getUserData() instanceof String voice ? player.hears(voice) : player.hears(parts[i]));
            }
        });
        // The other tracks of the piece, each silent until it has something to say; every kind of event has its own entry.
        hearing.getItems().add(new javafx.scene.control.SeparatorMenuItem());
        for (com.aresstack.aitrader.analysis.sound.orchestra.Composer.Choice voice : player.voices()) {
            CheckMenuItem item = new CheckMenuItem(voice.text());
            item.setUserData(voice.id());
            item.setSelected(player.hears(voice.id()));
            item.setOnAction(event -> player.hear(voice.id(), item.isSelected()));
            hearing.getItems().add(item);
        }
        javafx.scene.control.ContextMenu loudnessMenu = new javafx.scene.control.ContextMenu(loudnessItem, hearing);
        loudnessMenu.setOnShowing(event -> loudness.setValue(player.volume()));
        music.setContextMenu(loudnessMenu);
        Runnable show = () -> {
            if (closed) return;
            music.setSelected(player.follows(this));
            music.setDisable(!sounds.on());
            // Switched on but no price arrives: the note says so by its colour, the tooltip in words.
            boolean waiting = sounds.on() && player.follows(this) && player.state() == demo.ui.fx.sound.MarketMusic.State.WAITING;
            music.getStyleClass().remove("waiting");
            if (waiting) music.getStyleClass().add("waiting");
            String problem = player.problem();
            music.setTooltip(new Tooltip(!sounds.on() ? "Kurs als Musik\nDie Töne sind an der Uhr ausgeschaltet."
                    : problem != null ? "Kurs als Musik\n" + problem
                    : !player.follows(this) ? "Kurs als Musik\nDer Kurs ist die Melodie, der langfristige Verlauf gibt ihr das Instrument, "
                    + "und die übrigen Spuren melden sich nur, wenn es etwas zu sagen gibt."
                    : "Kurs als Musik\n" + player.state().text() + (player.hearing().isEmpty() ? "" : "\n" + player.hearing())));
        };
        musicSubscription = player.onChange(() -> Platform.runLater(show));
        soundSubscription = sounds.onChange(on -> Platform.runLater(show));
        // The music was on when the application closed: the first chart that opens plays again.
        if (musicRemembered() && !player.playing()) {
            player.follow(this);
            if (lastTrade != null && lastTrade.price() != null) player.price(this, lastTrade.price().doubleValue());
        }
        show.run();
    }

    private static final String MUSIC_KEY = "music.on";
    /** The daily candles of the last eight years of the listing the music plays, and for which listing they are. */
    private List<com.aresstack.aitrader.domain.Candle> longCourse = List.of();
    private Listing longListing;
    private long longRetryAt;

    /**
     * The music's long-term context: the daily candles of the last eight years, the longest timeframe of the
     * analysis view, loaded once per listing while this chart is played. They give the piece its lead
     * instrument, the overture, the long time levels and the levels of support and resistance. A failed load
     * is tried again after a minute; until they are there the music plays from the chart's candles alone.
     */
    private void feedLongCourse() {
        demo.ui.fx.sound.MarketMusic player = demo.ui.fx.sound.MarketMusic.get();
        Listing listing = picker.listing();
        if (!player.follows(this) || listing == null) return;
        java.time.LocalDate today = java.time.LocalDate.now(ZONE);
        if (listing.equals(longListing)) {
            if (!longCourse.isEmpty()) player.daily(this, longCourse, closedDays(longCourse, today));
            if (!longCourse.isEmpty() || System.currentTimeMillis() < longRetryAt) return;
        }
        longListing = listing;
        longCourse = List.of();
        longRetryAt = System.currentTimeMillis() + 60_000;
        Thread loader = new Thread(() -> {
            try {
                List<com.aresstack.aitrader.domain.Candle> loaded = List.copyOf(overview.history(listing,
                        com.aresstack.aitrader.analysis.timeframe.Timeframe.EIGHT_YEARS.request(today)).candles());
                Platform.runLater(() -> {
                    if (closed || !listing.equals(longListing)) return;
                    longCourse = loaded;
                    player.daily(this, loaded, closedDays(loaded, today));
                });
            } catch (RuntimeException failure) {
                DATA_LOG.log(System.Logger.Level.INFO, "Market music: no long-term course for {0}: {1}",
                        listing.id().value(), InstrumentText.failure(failure));
            }
        }, "chart-music-long-course");
        loader.setDaemon(true);
        loader.start();
    }

    /** Today's candle is still running; the long course is read from the closed days only. */
    private static int closedDays(List<com.aresstack.aitrader.domain.Candle> days, java.time.LocalDate today) {
        return !days.isEmpty() && days.getLast().time().atZone(ZONE).toLocalDate().equals(today) ? days.size() - 1 : days.size();
    }

    private static boolean musicRemembered() {
        try {
            return java.util.prefs.Preferences.userNodeForPackage(demo.ui.fx.sound.MarketMusic.class).getBoolean(MUSIC_KEY, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void rememberMusic(boolean on) {
        try {
            java.util.prefs.Preferences.userNodeForPackage(demo.ui.fx.sound.MarketMusic.class).putBoolean(MUSIC_KEY, on);
        } catch (RuntimeException e) {
            // The choice then holds until the application closes.
        }
    }

    /** The candles the music reads trend and usual range from; only the chart that is played sends them. */
    private void feedMusic() {
        demo.ui.fx.sound.MarketMusic player = demo.ui.fx.sound.MarketMusic.get();
        if (!player.follows(this) || candles.isEmpty()) return;
        feedLongCourse();
        List<com.aresstack.aitrader.domain.Candle> snapshot = List.copyOf(candles);
        boolean running = !snapshot.getLast().time().plus(candlePeriod().length()).isBefore(java.time.Instant.now());
        player.candles(this, snapshot, running ? snapshot.size() - 1 : snapshot.size(), candlePeriod().length());
    }

    void setDiagnosticsVisible(boolean on) {
        diagnostics.setVisible(on);
        diagnostics.setManaged(on);
        if (on) refreshDiagnostics();
    }

    /** Venue, price kind, last trade and candle times, aggregate count and the update rates of both streams. */
    private void refreshDiagnostics() {
        if (!diagnostics.isVisible()) return;
        Listing listing = diagnosedListing;
        String text = (listing == null ? "–" : listing.venue() + " (" + listing.id().value() + ")") + " · Umsatz"
                + " · Kurs " + (lastTrade == null || lastTrade.time() == null ? "–" : CLOCK.format(lastTrade.time()))
                + (lastQuoteAt == null ? "" : ", empfangen " + CLOCK.format(lastQuoteAt))
                + " · Kerze " + (candles.isEmpty() ? "–" : CLOCK.format(candles.get(candles.size() - 1).time()))
                + (lastSnapshot == null || lastSnapshot.lastAggregateEndTime() == null ? "" : ", Ende " + CLOCK.format(lastSnapshot.lastAggregateEndTime()))
                + " · " + serverCandles.size() + " Aggregate"
                + " · Historie " + historyUpdates + " (" + perMinute(historyTimes) + "/min)"
                + " · Kurse " + quoteUpdates + " (" + perMinute(quoteTimes) + "/min)";
        diagnostics.setText(text);
        diagnostics.setTooltip(new Tooltip("Diagnose der Kursversorgung: Handelsplatz (Listing-Kennung), Kursart, Zeit des letzten "
                + "Umsatzes und sein Empfang, Beginn der letzten Kerze und Ende des letzten Aggregats laut Server, Anzahl der "
                + "Aggregate der Historie, Aktualisierungen der Historie und der Kurse insgesamt und je Minute."));
    }

    /** Records an update; entries older than a minute go at once, also while the diagnostics line is hidden. */
    private static void mark(java.util.ArrayDeque<Long> times) {
        times.addLast(System.nanoTime());
        perMinute(times);
    }

    private static int perMinute(java.util.ArrayDeque<Long> times) {
        long cutoff = System.nanoTime() - java.util.concurrent.TimeUnit.MINUTES.toNanos(1);
        while (!times.isEmpty() && times.peekFirst() < cutoff) times.pollFirst();
        return times.size();
    }

    private void showError(Throwable failure) {
        if (showHeldBack()) return;
        // Without a login nothing is wrong with the chart: it fills by itself after it.
        boolean offline = connection.state() != ConnectionController.State.CONNECTED;
        String message = offline ? WAITING : InstrumentText.failure(failure);
        chart.setPlaceholder(message);
        status.setText(offline ? "" : message);
    }

    private void retireHistory() {
        Subscription previous = historySubscription;
        historySubscription = null;
        if (previous != null) executor.submit(previous::close);
    }

    private static void closeOffThread(Subscription subscription) {
        Thread cleanup = new Thread(subscription::close, "chart-subscription-cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    @Override public void close() {
        remember();
        closed = true;
        demo.ui.fx.sound.MarketMusic.get().stop(this);
        musicSubscription.run();
        soundSubscription.run();
        indicatorPopup.close();
        if (templates != null) templates.close();
        fundamentalEvents.close();
        priceLineEvents.close();
        patternRules.run();
        comparison.close();
        happened.close();
        trend.close();
        patternPopup.hide();
        patternExecutor.shutdownNow();
        OPEN.remove(this);
        connection.stateProperty().removeListener(connectionListener);
        if (tradeActivity != null) tradeActivity.removeListener(tradeListener);
        rateNews.close();
        version++;
        secondsRenewal.stop();
        retireHistory();
        Subscription quotes = quoteSubscription;
        quoteSubscription = null;
        if (quotes != null) executor.submit(quotes::close);
        themeSubscription.close();
        picker.close();
        contributionVersion++;
        contributionTimer.stop();
        contributionExecutor.shutdown();
        executor.shutdown();
    }
}
