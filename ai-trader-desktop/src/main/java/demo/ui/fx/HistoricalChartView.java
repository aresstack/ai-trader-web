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
import javafx.collections.ListChangeListener;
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
    private final CandleChart chart = new CandleChart();
    private final Label status = new Label();
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Chart");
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

    public HistoricalChartView(MarketOverview overview, ConnectionController connection) {
        this.overview = overview;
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
        Button latest = new demo.ui.fx.ui.IconButton(demo.ui.fx.toolwindow.Icons.SKIP_END,
                "Neueste Kerzen zeigen und automatisch skalieren", "Doppelklick");
        latest.setOnAction(event -> chart.resetView());
        styleButton.setId("chart-styles");
        javafx.scene.control.ContextMenu styleMenu = new javafx.scene.control.ContextMenu();
        styleMenu.getItems().addAll(radioItems("", styles, List.of(ChartStyle.values())));
        styleButton.setOnAction(event -> styleMenu.show(styleButton, javafx.geometry.Side.BOTTOM, 0, 0));
        demo.ui.fx.ui.Toolbar controls = new demo.ui.fx.ui.Toolbar(picker, ranges, periods,
                new demo.ui.fx.ui.ToolbarSeparator(), styleButton, volume, latest);
        controls.setPadding(new Insets(0, 0, 4, 0));
        status.getStyleClass().add("panel-status");
        chart.setPlaceholder("Kein Instrument ausgewählt");
        chart.setDark(Theme.current().dark());
        themeSubscription = Theme.onChange(theme -> chart.setDark(theme.dark()));
        setPadding(new Insets(8));
        setTop(controls);
        setCenter(chart);
        setBottom(status);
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

    /** Follow a workspace selection; a missing listing is resolved through the picker. */
    public void showSelection(Instrument instrument, Listing listing) {
        if (instrument == null) {
            picker.clear();
            return;
        }
        if (listing != null) picker.showListing(instrument.name(), listing);
        else picker.showInstrument(instrument);
    }

    /** Hide the free-text search when the chart is linked to a selection group. */
    public void setLinked(boolean linked) {
        picker.setSearchVisible(!linked);
        picker.setInstrumentVisible(!linked);
    }

    public void setOnListingChosen(java.util.function.Consumer<Listing> handler) {
        picker.setOnUserListingChange(handler);
    }

    public void setOnSettingsChanged(java.util.function.Consumer<PanelSettings.ChartSettings> handler) {
        onSettingsChanged = handler == null ? settings -> { } : handler;
    }

    public PanelSettings.ChartSettings settings() {
        return new PanelSettings.ChartSettings(ranges.getValue(), periods.getValue(), styles.getValue(),
                volume.isSelected(), List.of(), List.of());
    }

    /** Apply settings from the workspace without reporting them back. */
    public void applySettings(PanelSettings.ChartSettings settings) {
        if (settings.equals(settings())) return;
        applyingSettings = true;
        try {
            if (ranges.getValue() != settings.range()) ranges.setValue(settings.range());
            if (periods.getValue() != settings.period()) periods.setValue(settings.period());
            if (styles.getValue() != settings.style()) styles.setValue(settings.style());
            volume.setSelected(settings.showVolume());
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
        MenuItem choose = new MenuItem("Instrument wählen…");
        choose.setOnAction(event -> picker.focusQuery());
        items.add(choose);
        items.add(new SeparatorMenuItem());
        items.addAll(radioItems("Darstellung: ", styles, List.of(ChartStyle.values())));
        CheckMenuItem showVolume = new CheckMenuItem("Volumen anzeigen");
        showVolume.selectedProperty().bindBidirectional(volume.selectedProperty());
        items.add(showVolume);
        items.add(new SeparatorMenuItem());
        items.addAll(radioItems("Zeitraum: ", ranges, List.of(ChartRange.values())));
        items.add(new SeparatorMenuItem());
        items.addAll(radioItems("Intervall: ", periods, List.of(AggregationPeriod.values())));
        return items;
    }

    private <T> List<MenuItem> radioItems(String prefix, ComboBox<T> source, List<T> allValues) {
        ToggleGroup group = new ToggleGroup();
        List<RadioMenuItem> items = new ArrayList<>();
        for (T value : allValues) {
            RadioMenuItem item = new RadioMenuItem(prefix + source.getConverter().toString(value));
            item.setToggleGroup(group);
            item.setOnAction(event -> source.setValue(value));
            items.add(item);
        }
        Runnable sync = () -> {
            for (int i = 0; i < items.size(); i++) {
                T value = allValues.get(i);
                items.get(i).setDisable(!source.getItems().contains(value));
                items.get(i).setSelected(value.equals(source.getValue()));
            }
        };
        sync.run();
        source.valueProperty().addListener((observable, oldValue, value) -> sync.run());
        source.getItems().addListener((ListChangeListener<T>) change -> sync.run());
        return new ArrayList<>(items);
    }

    private void configureRangeAndPeriod() {
        ranges.getItems().setAll(ChartRange.values());
        ranges.setValue(ChartPreferences.range());
        periods.setConverter(new StringConverter<>() {
            @Override public String toString(AggregationPeriod value) { return ChartRange.periodLabel(value); }
            @Override public AggregationPeriod fromString(String value) { return null; }
        });
        periods.getItems().setAll(ranges.getValue().periods());
        AggregationPeriod stored = ChartPreferences.period();
        periods.setValue(ranges.getValue().periods().contains(stored) ? stored : ranges.getValue().periods().get(0));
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
        volume.setSelected(ChartPreferences.showVolume());
        chart.setShowVolume(volume.isSelected());
        volume.selectedProperty().addListener((observable, oldValue, value) -> {
            chart.setShowVolume(value);
            ChartPreferences.setShowVolume(value);
            settingsChanged();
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

    private void connectionChanged(ConnectionController.State state) {
        if (state == ConnectionController.State.CONNECTED) {
            if (picker.listing() != null) selectListing(picker.listing());
        } else if (state == ConnectionController.State.DISCONNECTED) {
            retireHistory();
            version++;
            chart.setCandles(Collections.emptyList());
            chart.setPlaceholder("Nicht verbunden");
            status.setText("");
        }
    }

    private void selectListing(Listing listing) {
        retireHistory();
        long request = ++version;
        chart.setCandles(Collections.emptyList());
        updateCaption(listing);
        if (listing == null) {
            chart.setPlaceholder("Kein Instrument ausgewählt");
        chart.setDark(Theme.current().dark());
        themeSubscription = Theme.onChange(theme -> chart.setDark(theme.dark()));
            return;
        }
        ChartRange selectedRange = ranges.getValue();
        AggregationPeriod selectedPeriod = periods.getValue();
        if (selectedRange == null || selectedPeriod == null) return;
        chart.setPeriod(selectedPeriod);
        chart.setPlaceholder("Lädt …");
        status.setText("");
        HistoryRequest range = selectedRange.request(LocalDate.now(), selectedPeriod);
        executor.submit(() -> subscribe(request, listing, range));
    }

    private void subscribe(long request, Listing listing, HistoryRequest range) {
        try {
            Subscription created = overview.subscribeHistory(listing, range,
                    value -> Platform.runLater(() -> {
                        if (!closed && version == request) showHistory(value);
                    }),
                    error -> Platform.runLater(() -> {
                        if (!closed && version == request) showError(error);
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

    private void updateCaption(Listing listing) {
        Instrument instrument = picker.instrument();
        String name = instrument == null ? "" : instrument.name();
        title.set(name.isBlank() ? "Chart" : "Chart – " + name);
        if (listing == null) {
            chart.setCaption(name);
            return;
        }
        chart.setCaption(name + " · " + InstrumentText.listing(listing) + " · "
                + ChartRange.periodLabel(periods.getValue()));
    }

    private void showHistory(HistoricalDataSnapshot snapshot) {
        chart.setPlaceholder("Keine Daten für Zeitraum und Intervall");
        chart.setCandles(snapshot.candles());
        status.setText(snapshot.candles().isEmpty() ? ""
                : snapshot.candles().size() + " Kerzen · " + UPDATE_TIME.format(LocalTime.now()));
    }

    private void showError(Throwable failure) {
        String message = InstrumentText.failure(failure);
        chart.setPlaceholder(message);
        status.setText(message);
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
        closed = true;
        connection.stateProperty().removeListener(connectionListener);
        version++;
        retireHistory();
        themeSubscription.close();
        picker.close();
        executor.shutdown();
    }
}
