package demo.ui.fx;

import com.aresstack.aitrader.analysis.timeframe.MultiTimeframeAnalysis;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframeMode;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.chart.MultiTimeframeChart;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.ValueChip;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Multi-timeframe analysis of the selected instrument: one line per timeframe on a shared
 * relative time axis. The legend runs from the longest to the shortest timeframe, toggles
 * lines, mirrors the hover and shows each timeframe's change; the price mode is a quiet chip.
 */
public final class MultiTimeframeView extends BorderPane implements AutoCloseable {
    private final MarketOverview overview;
    private final ConnectionController connection;
    private final MultiTimeframeAnalysis analysis = new MultiTimeframeAnalysis();
    private final MultiTimeframeChart chart = new MultiTimeframeChart(analysis);
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Multi-Timeframe");
    private final Label status = new Label();
    private final Map<Timeframe, ToggleButton> legend = new EnumMap<>(Timeframe.class);
    private final Map<Timeframe, Label> changes = new EnumMap<>(Timeframe.class);
    private final ValueChip modeChip = new ValueChip("Kursachse");
    private final Map<Timeframe, Circle> dots = new EnumMap<>(Timeframe.class);
    private Subscription preferenceSubscription = () -> { };
    private com.aresstack.aitrader.analysis.timeframe.TimeframePreferences preferences =
            demo.ui.fx.timeframe.TimeframeSettings.get().preferences();
    private static final java.time.format.DateTimeFormatter SINCE =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(java.time.ZoneId.systemDefault());
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "multi-timeframe");
        thread.setDaemon(true);
        return thread;
    });
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private Subscription themeSubscription = () -> { };
    private Listing listing;
    private long version;
    private boolean closed;

    public MultiTimeframeView(MarketOverview overview, ConnectionController connection) {
        this.overview = overview;
        this.connection = connection;
        connection.stateProperty().addListener(connectionListener);
        chart.setDark(demo.ui.fx.theme.ThemeManager.get().dark());
        themeSubscription = demo.ui.fx.theme.ThemeManager.get().onChange(theme -> chart.setDark(theme.dark()));
        chart.setOnHover(this::highlight);
        chart.setPalette(timeframe -> preferences.colour(timeframe));
        setCenter(chart);
        setBottom(footer());
        applyPreferences(preferences, false);
        preferenceSubscription = demo.ui.fx.timeframe.TimeframeSettings.get().onChange(next -> Platform.runLater(() -> {
            if (!closed) applyPreferences(next, true);
        }));
    }

    /**
     * Take over the user's timeframes and colours. Switching a timeframe on or off changes which
     * histories are loaded, so the selection is shown again; a colour change only repaints.
     */
    private void applyPreferences(com.aresstack.aitrader.analysis.timeframe.TimeframePreferences next, boolean reloadIfNeeded) {
        boolean enabledChanged = !next.enabled().equals(preferences.enabled());
        preferences = next;
        for (Timeframe timeframe : Timeframe.values()) {
            boolean enabled = next.enabled(timeframe);
            ToggleButton toggle = legend.get(timeframe);
            toggle.setVisible(enabled);
            toggle.setManaged(enabled);
            dots.get(timeframe).setFill(javafx.scene.paint.Color.web(next.colour(timeframe)));
        }
        chart.setPalette(next::colour);
        if (enabledChanged && reloadIfNeeded && listing != null) show(instrumentFor(listing), listing);
        else chart.refresh();
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Legend longest first, change per timeframe, then the mode chip and settings. */
    private Toolbar footer() {
        HBox items = new HBox(2);
        items.setAlignment(Pos.CENTER_LEFT);
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            Circle dot = new Circle(4, javafx.scene.paint.Color.web(preferences.colour(timeframe)));
            dots.put(timeframe, dot);
            Label change = new Label("");
            change.getStyleClass().add("caption");
            changes.put(timeframe, change);
            Label name = new Label(timeframe.abbreviation());
            name.setMinWidth(Region.USE_PREF_SIZE);
            HBox graphic = new HBox(4, dot, name, change);
            graphic.setAlignment(Pos.CENTER_LEFT);
            ToggleButton toggle = new ToggleButton();
            toggle.setGraphic(graphic);
            toggle.getStyleClass().addAll("pill", "legend-pill");
            toggle.setSelected(true);
            toggle.setFocusTraversable(false);
            toggle.setTooltip(new Tooltip(timeframe.label()));
            // One click hides the line and dims the entry; the next click brings both back.
            toggle.setOnAction(event -> {
                chart.setVisible(timeframe, toggle.isSelected());
                graphic.setOpacity(toggle.isSelected() ? 1 : 0.35);
            });
            toggle.setOnMouseEntered(event -> highlight(timeframe));
            toggle.setOnMouseExited(event -> highlight(null));
            legend.put(timeframe, toggle);
            items.getChildren().add(toggle);
        }
        // Change figures need room; a narrow window keeps them in the tooltips only.
        widthProperty().addListener((observable, oldValue, width) -> {
            boolean wide = width.doubleValue() >= 960;
            changes.values().forEach(label -> {
                label.setVisible(wide);
                label.setManaged(wide);
            });
        });
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        status.getStyleClass().add("caption");
        status.setVisible(false);
        status.setManaged(false);
        modeChip.setMinWidth(Region.USE_PREF_SIZE);
        modeChip.setValue(chart.mode().shortLabel());
        modeChip.setItems(() -> {
            ToggleGroup group = new ToggleGroup();
            List<MenuItem> menu = new ArrayList<>();
            for (TimeframeMode mode : TimeframeMode.values()) {
                RadioMenuItem item = new RadioMenuItem(mode.label());
                item.setToggleGroup(group);
                item.setSelected(chart.mode() == mode);
                item.setOnAction(event -> {
                    chart.setMode(mode);
                    modeChip.setValue(mode.shortLabel());
                });
                menu.add(item);
            }
            return menu;
        });
        IconButton settings = new IconButton(Icons.GEAR, "Darstellung");
        ContextMenu settingsMenu = new ContextMenu();
        settings.setOnAction(event -> {
            CheckMenuItem area = new CheckMenuItem("Längsten Zeitraum als Fläche hinterlegen");
            area.setSelected(chart.areaForLongest());
            area.setOnAction(ignored -> chart.setAreaForLongest(area.isSelected()));
            MenuItem periods = new MenuItem("Zeiträume und Farben …");
            periods.setOnAction(ignored -> demo.ui.fx.timeframe.TimeframePreferencesDialog.show(
                    getScene() == null ? null : getScene().getWindow()));
            settingsMenu.getItems().setAll(area, new javafx.scene.control.SeparatorMenuItem(), periods);
            settingsMenu.show(settings, javafx.geometry.Side.TOP, 0, -2);
        });
        Toolbar footer = new Toolbar(items, status, grow, modeChip, settings);
        footer.setPadding(new Insets(0, 6, 2, 8));
        return footer;
    }

    private void highlight(Timeframe timeframe) {
        legend.forEach((candidate, toggle) -> {
            toggle.getStyleClass().remove("hovered");
            if (timeframe == candidate) toggle.getStyleClass().add("hovered");
        });
    }

    /** Follow the selection; every timeframe loads independently, missing ones stay greyed. */
    public void show(Instrument instrument, Listing listing) {
        this.listing = listing;
        retire();
        analysis.clear();
        changes.values().forEach(label -> label.setText(""));
        legend.values().forEach(toggle -> toggle.setDisable(false));
        title.set(instrument == null ? "Multi-Timeframe" : "Multi-Timeframe  " + instrument.name());
        status.setText("");
        if (listing == null) {
            chart.setPlaceholder("Kein Instrument ausgewählt");
            chart.refresh();
            return;
        }
        if (connection.state() != ConnectionController.State.CONNECTED) {
            chart.setPlaceholder("Nicht verbunden");
            chart.refresh();
            return;
        }
        chart.setPlaceholder("Lädt …");
        chart.refresh();
        long request = ++version;
        LocalDate today = LocalDate.now();
        for (Timeframe timeframe : preferences.enabledLongestFirst()) {
            executor.submit(() -> subscribe(request, listing, timeframe, today));
        }
    }

    private void subscribe(long request, Listing target, Timeframe timeframe, LocalDate today) {
        try {
            Subscription created = overview.subscribeHistory(target, timeframe.request(today),
                    snapshot -> Platform.runLater(() -> {
                        if (closed || version != request) return;
                        analysis.put(timeframe, timeframe.select(snapshot.candles(), java.time.ZoneId.systemDefault()));
                        received(timeframe);
                    }),
                    error -> Platform.runLater(() -> {
                        if (closed || version != request || connection.isLinkDown()) return;
                        unavailable(timeframe, InstrumentText.failure(error));
                    }));
            Platform.runLater(() -> {
                if (closed || version != request) closeOffThread(created);
                else subscriptions.add(created);
            });
        } catch (RuntimeException failure) {
            Platform.runLater(() -> {
                if (!closed && version == request) unavailable(timeframe, InstrumentText.failure(failure));
            });
        }
    }

    private void received(Timeframe timeframe) {
        ToggleButton toggle = legend.get(timeframe);
        boolean present = analysis.available().contains(timeframe);
        toggle.setDisable(!present);
        toggle.getTooltip().setText(present ? timeframe.label() : timeframe.label() + " – keine Daten");
        Label change = changes.get(timeframe);
        analysis.change(timeframe).ifPresentOrElse(percent -> {
            String text = String.format(Locale.GERMANY, "%+.1f %%", percent);
            change.setText(text);
            change.getStyleClass().removeAll("price-up", "price-down");
            change.getStyleClass().add(percent >= 0 ? "price-up" : "price-down");
            toggle.getTooltip().setText(timeframe.label() + "  " + text + coverageNote(timeframe));
        }, () -> change.setText(""));
        chart.setPlaceholder(analysis.isEmpty() ? "Keine Daten für dieses Instrument" : "");
        chart.refresh();
    }

    /** Incomplete history is said in the tooltip: since when data exists and how much of the span that is. */
    private String coverageNote(Timeframe timeframe) {
        return analysis.coverage(timeframe)
                .filter(coverage -> !coverage.complete())
                .map(coverage -> String.format(Locale.GERMANY, "%nDaten ab %s · %.0f %% des Zeitraums",
                        SINCE.format(coverage.first()), coverage.fraction() * 100))
                .orElse("");
    }

    private void unavailable(Timeframe timeframe, String message) {
        analysis.remove(timeframe);
        ToggleButton toggle = legend.get(timeframe);
        toggle.setDisable(true);
        toggle.getTooltip().setText(timeframe.label() + " – " + message);
        changes.get(timeframe).setText("");
        chart.setPlaceholder(analysis.isEmpty() ? message : "");
        chart.refresh();
    }

    private void connectionChanged(ConnectionController.State state) {
        demo.ui.fx.connection.StaleData.mark(chart, state == ConnectionController.State.RECONNECTING);
        if (state == ConnectionController.State.RECONNECTING) {
            status.setText(demo.ui.fx.connection.StaleData.NOTICE);
        } else if (state == ConnectionController.State.CONNECTED && listing != null) {
            show(instrumentFor(listing), listing);
        } else if (state == ConnectionController.State.DISCONNECTED) {
            retire();
            analysis.clear();
            chart.setPlaceholder("Nicht verbunden");
            chart.refresh();
        }
    }

    private static Instrument instrumentFor(Listing listing) {
        return new Instrument(listing.instrumentId(), listing.instrumentId(), listing.venue(), listing.currency(),
                "", "", listing.priceFactor(), List.of(listing.exchangeId()));
    }

    private void retire() {
        version++;
        List<Subscription> previous = new ArrayList<>(subscriptions);
        subscriptions.clear();
        if (!previous.isEmpty()) executor.submit(() -> previous.forEach(Subscription::close));
    }

    private static void closeOffThread(Subscription subscription) {
        Thread cleanup = new Thread(subscription::close, "multi-timeframe-cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    @Override public void close() {
        closed = true;
        connection.stateProperty().removeListener(connectionListener);
        retire();
        themeSubscription.close();
        preferenceSubscription.close();
        executor.shutdown();
    }
}
