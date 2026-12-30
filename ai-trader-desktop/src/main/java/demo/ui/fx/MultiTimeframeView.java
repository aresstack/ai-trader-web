package demo.ui.fx;

import com.aresstack.aitrader.analysis.timeframe.MultiTimeframeAnalysis;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframeMode;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.ChartSpan;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.chart.MultiTimeframeChart;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.StyleSwitch;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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
    /** The entries of the legend that are in use, longest timeframe first; the last ones leave where there is no room. */
    private final demo.ui.fx.ui.TrimRow legendRow = new demo.ui.fx.ui.TrimRow(ENTRY_GAP);
    private final Map<Timeframe, Label> changes = new EnumMap<>(Timeframe.class);
    private final ValueChip modeChip = new ValueChip("Kursachse");
    private final Map<Timeframe, Circle> dots = new EnumMap<>(Timeframe.class);
    private final Map<com.aresstack.aitrader.analysis.reference.AnalysisLayer, ToggleButton> layerPills =
            new EnumMap<>(com.aresstack.aitrader.analysis.reference.AnalysisLayer.class);
    private final javafx.scene.layout.FlowPane figures = new javafx.scene.layout.FlowPane(10, 2);
    /** Where the instrument is heading, in words: the same as in the chart, at the same place. */
    private final demo.ui.fx.chart.TrendControl trend;
    private final HBox trendRow = new HBox();
    /** Above the lines: the switch back to the chart, if there is one, the trend and the figures. */
    private final HBox head = new HBox(new javafx.scene.layout.VBox(trendRow, figures));
    /** As high as the chart's row of tools. */
    private static final double HEAD = 36;
    private final com.aresstack.aitrader.analysis.reference.ReferenceAnalysis reference =
            new com.aresstack.aitrader.analysis.reference.ReferenceAnalysis();
    private com.aresstack.aitrader.analysis.reference.ReferenceLevels levels;
    private Timeframe levelsSource;
    private Subscription preferenceSubscription = () -> { };
    private com.aresstack.aitrader.analysis.timeframe.TimeframePreferences preferences =
            demo.ui.fx.timeframe.TimeframeSettings.get().preferences();
    /** Between the entries of the legend, and inside one between its name and its change. */
    private static final double ENTRY_GAP = 2, CHANGE_GAP = 4;
    private static final java.time.format.DateTimeFormatter SINCE =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(java.time.ZoneId.systemDefault());
    private final List<Subscription> subscriptions = new ArrayList<>();
    /** The stream of the last trading day; asked anew when it holds no prices or another day has begun. */
    private Subscription dayStream;
    private long dayVersion;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "multi-timeframe");
        thread.setDaemon(true);
        return thread;
    });
    private final ChangeListener<ConnectionController.State> connectionListener =
            (observable, oldValue, state) -> connectionChanged(state);
    private Subscription themeSubscription = () -> { };
    private Instrument instrument;
    private Listing listing;
    private VenueHours hours;
    private long version;
    private boolean closed;

    public MultiTimeframeView(MarketOverview overview, ConnectionController connection) {
        this.overview = overview;
        this.connection = connection;
        trend = new demo.ui.fx.chart.TrendControl(overview);
        connection.stateProperty().addListener(connectionListener);
        chart.setDark(demo.ui.fx.theme.ThemeManager.get().dark());
        themeSubscription = demo.ui.fx.theme.ThemeManager.get().onChange(theme -> chart.setDark(theme.dark()));
        chart.setOnHover(this::highlight);
        chart.setPalette(timeframe -> preferences.colour(timeframe));
        setCenter(chart);
        figures.setId("timeframe-figures");
        figures.setPadding(new Insets(3, 10, 2, 10));
        trendRow.getChildren().add(trend.line());
        trendRow.setAlignment(Pos.CENTER_LEFT);
        trendRow.setPadding(new Insets(6, 10, 2, 8));
        trendRow.setMinHeight(HEAD);
        trendRow.managedProperty().bind(trend.line().managedProperty());
        trendRow.visibleProperty().bind(trendRow.managedProperty());
        trendRow.managedProperty().addListener((observable, before, shown) -> showFigures(figures.isManaged()));
        HBox.setHgrow(head.getChildren().getFirst(), Priority.ALWAYS);
        head.getStyleClass().add("figure-strip");
        showFigures(false);
        setTop(head);
        setBottom(footer());
        setMinWidth(0);
        setMinHeight(0);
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
        legendRow.getChildren().setAll(next.enabledLongestFirst().stream().map(legend::get).toList());
        for (Timeframe timeframe : Timeframe.values()) dots.get(timeframe).setFill(javafx.scene.paint.Color.web(next.colour(timeframe)));
        chart.setPalette(next::colour);
        chart.setLayers(next.layers());
        layerPills.forEach((layer, toggle) -> {
            toggle.setSelected(next.layer(layer));
            toggle.getGraphic().setOpacity(next.layer(layer) ? 1 : 0.35);
        });
        showFigures(next.layer(com.aresstack.aitrader.analysis.reference.AnalysisLayer.FIGURES) && levels != null);
        if (enabledChanged && reloadIfNeeded && listing != null) show(instrument, listing);
        else chart.refresh();
    }

    /**
     * Reference values come from the longest daily history that arrived; a longer one replaces
     * the figures of a shorter one. Computed off the FX thread, shown as lines and as a strip.
     */
    private void updateLevels(Timeframe arrived, long request) {
        if (arrived.intraday()) return;
        if (levelsSource != null && levelsSource.ordinal() < arrived.ordinal() && levels != null) return;
        List<com.aresstack.aitrader.domain.Candle> candles = analysis.candles(arrived);
        executor.submit(() -> {
            java.util.Optional<com.aresstack.aitrader.analysis.reference.ReferenceLevels> computed = reference.compute(candles);
            Platform.runLater(() -> {
                if (closed || version != request) return;
                if (levelsSource != null && levelsSource.ordinal() < arrived.ordinal() && levels != null) return;
                levelsSource = arrived;
                levels = computed.orElse(null);
                chart.setLevels(levels);
                renderFigures();
            });
        });
    }

    /**
     * Puts the switch back to the chart above the lines, where its counterpart stands in the chart.
     *
     * @param x how far from the left edge that is
     */
    public void setViewSwitch(javafx.scene.control.ToggleButton toggle, javafx.beans.value.ObservableNumberValue x) {
        Region before = new Region();
        before.minWidthProperty().bind(x);
        // As high as the chart's row of tools, also beside figures in several lines, so that nothing moves with a click.
        HBox row = new HBox(before, toggle);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 0, 2, 0));
        row.setMinSize(Region.USE_PREF_SIZE, HEAD);
        row.setMaxHeight(HEAD);
        figures.setAlignment(Pos.CENTER_LEFT);
        head.getChildren().add(0, row);
        head.setAlignment(Pos.TOP_LEFT);
        showFigures(figures.isManaged());
    }

    private void showFigures(boolean on) {
        figures.setVisible(on);
        figures.setManaged(on);
        boolean beside = head.getChildren().size() > 1;
        // Alone beside the switch they stand at its height, below the trend right under it.
        figures.setMinHeight(beside && !trendRow.isManaged() ? HEAD : 0);
        boolean any = on || beside || trendRow.isManaged();
        head.setVisible(any);
        head.setManaged(any);
    }

    /** The strip above the chart: the figures the market quotes, each with its source span in the tooltip. */
    private void renderFigures() {
        figures.getChildren().clear();
        boolean strip = levels != null && preferences.layer(com.aresstack.aitrader.analysis.reference.AnalysisLayer.FIGURES);
        showFigures(strip);
        if (!strip) return;
        java.text.DecimalFormat price = new java.text.DecimalFormat("#,##0.00", java.text.DecimalFormatSymbols.getInstance(Locale.GERMANY));
        levels.average(50).ifPresent(value -> figure("SMA 50", price.format(value), trendClass(levels.current(), value)));
        levels.average(200).ifPresent(value -> figure("SMA 200", price.format(value), trendClass(levels.current(), value)));
        if (levels.lastCross() != null) {
            boolean golden = levels.lastCross().kind() == com.aresstack.aitrader.analysis.reference.ReferenceLevels.TrendCross.Kind.GOLDEN;
            figure(golden ? "Golden Cross" : "Death Cross", java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy").format(levels.lastCross().date()),
                    golden ? "price-up" : "price-down");
        }
        if (levels.high52() != null) figure("52W-Hoch", price.format(levels.high52()), "");
        if (levels.low52() != null) figure("52W-Tief", price.format(levels.low52()), "");
        if (levels.historicHigh() != null && levels.yearsOfHistory() >= 2) {
            figure("Hoch seit " + levels.from().getYear(), price.format(levels.historicHigh()), "");
        }
        if (levels.ytdPercent() != null) figure("YTD", String.format(Locale.GERMANY, "%+.1f %%", levels.ytdPercent()), levels.ytdPercent() >= 0 ? "price-up" : "price-down");
        if (levels.rsi() != null) figure("RSI 14", String.format(Locale.GERMANY, "%.0f", levels.rsi()), levels.rsi() >= 70 ? "price-down" : levels.rsi() <= 30 ? "price-up" : "");
        if (levels.atr() != null) figure("ATR 14", price.format(levels.atr()), "");
        if (levels.adx() != null) figure("ADX 14", String.format(Locale.GERMANY, "%.0f", levels.adx()), "");
        if (levels.relativeVolume() != null) figure("Rel. Volumen", String.format(Locale.GERMANY, "%.1f×", levels.relativeVolume()), "");
        Label source = new Label(levels.tradingDays() + " Handelstage seit " + java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy").format(levels.from()));
        source.getStyleClass().add("caption");
        figures.getChildren().add(source);
    }

    private static String layerColour(com.aresstack.aitrader.analysis.reference.AnalysisLayer layer) {
        return switch (layer) {
            case MOVING_AVERAGES -> "#4A90E2";
            case EXTRA_AVERAGES -> "#8C96A3";
            case ZONES -> "#35B88A";
            case RANGE_52W -> "#9AA3AE";
            case HISTORIC_HIGH -> "#C9A227";
            case FIGURES -> "#B0BEC5";
        };
    }

    private static String layerShort(com.aresstack.aitrader.analysis.reference.AnalysisLayer layer) {
        return switch (layer) {
            case MOVING_AVERAGES -> "SMA 50/200";
            case EXTRA_AVERAGES -> "SMA 20/38/100";
            case ZONES -> "Zonen";
            case RANGE_52W -> "52W";
            case HISTORIC_HIGH -> "Hoch";
            case FIGURES -> "Kennzahlen";
        };
    }

    private static String trendClass(double current, double average) {
        return current > average ? "price-up" : current < average ? "price-down" : "";
    }

    private void figure(String name, String value, String style) {
        Label caption = new Label(name);
        caption.getStyleClass().add("caption");
        Label text = new Label(value);
        text.getStyleClass().add("figure-value");
        if (!style.isEmpty()) text.getStyleClass().add(style);
        HBox box = new HBox(4, caption, text);
        box.setAlignment(Pos.CENTER_LEFT);
        figures.getChildren().add(box);
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /**
     * Legend longest first, change per timeframe, the reference layers, then the scale and the settings. Nothing is
     * squeezed or cut in a narrow window: the layers leave first, then the changes, the scale and the plus, which the
     * menu of the settings offers as well, and last the shortest timeframes.
     */
    private Region footer() {
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            Circle dot = new Circle(4, javafx.scene.paint.Color.web(preferences.colour(timeframe)));
            dots.put(timeframe, dot);
            Label change = new Label("");
            change.getStyleClass().add("caption");
            change.setMinWidth(Region.USE_PREF_SIZE);
            changes.put(timeframe, change);
            Label name = new Label(timeframe.abbreviation());
            name.setMinWidth(Region.USE_PREF_SIZE);
            HBox graphic = new HBox(CHANGE_GAP, dot, name, change);
            graphic.setAlignment(Pos.CENTER_LEFT);
            ToggleButton toggle = new ToggleButton();
            toggle.setGraphic(graphic);
            toggle.getStyleClass().addAll("pill", "legend-pill");
            toggle.setSelected(true);
            toggle.setFocusTraversable(false);
            toggle.setMinWidth(Region.USE_PREF_SIZE);
            toggle.setTooltip(new Tooltip(timeframe.label()));
            // One click hides the line and dims the entry; the next click brings both back.
            toggle.setOnAction(event -> {
                chart.setVisible(timeframe, toggle.isSelected());
                graphic.setOpacity(toggle.isSelected() ? 1 : 0.35);
            });
            toggle.setOnMouseEntered(event -> highlight(timeframe));
            toggle.setOnMouseExited(event -> highlight(null));
            toggle.setContextMenu(lineMenu(timeframe, toggle));
            legend.put(timeframe, toggle);
        }
        // "+" like the perspective tabs: bring back a switched-off timeframe or open the full dialog.
        javafx.scene.control.Button add = new javafx.scene.control.Button();
        add.setId("timeframe-add");
        add.setGraphic(Icons.of(Icons.PLUS, 14));
        add.getStyleClass().addAll("icon-button", "tab-add");
        add.setTooltip(new Tooltip("Zeitraum hinzufügen"));
        add.setFocusTraversable(false);
        ContextMenu addMenu = new ContextMenu();
        demo.ui.fx.present.AdvisorMay.open(add, this::addItems).setOnAction(event -> {
            addMenu.getItems().setAll(addItems());
            addMenu.show(add, javafx.geometry.Side.TOP, 0, -2);
        });
        // Reference layers as the same kind of pills: a click switches the layer, remembered for every panel.
        demo.ui.fx.ui.TrimRow layers = new demo.ui.fx.ui.TrimRow(ENTRY_GAP);
        layers.setAlignment(Pos.CENTER_LEFT);
        for (com.aresstack.aitrader.analysis.reference.AnalysisLayer layer : com.aresstack.aitrader.analysis.reference.AnalysisLayer.values()) {
            Circle dot = new Circle(4, javafx.scene.paint.Color.web(layerColour(layer)));
            Label name = new Label(layerShort(layer));
            name.setMinWidth(Region.USE_PREF_SIZE);
            HBox graphic = new HBox(4, dot, name);
            graphic.setAlignment(Pos.CENTER_LEFT);
            ToggleButton toggle = new ToggleButton();
            toggle.setId("layer-" + layer.name());
            toggle.setGraphic(graphic);
            toggle.getStyleClass().addAll("pill", "legend-pill", "layer-pill");
            toggle.setFocusTraversable(false);
            toggle.setMinWidth(Region.USE_PREF_SIZE);
            toggle.setSelected(preferences.layer(layer));
            graphic.setOpacity(toggle.isSelected() ? 1 : 0.35);
            toggle.setTooltip(new Tooltip(layer.label() + "\nKlick: ein-/ausblenden"));
            toggle.setOnAction(event -> updatePreferences(preferences.withLayer(layer, toggle.isSelected())));
            layerPills.put(layer, toggle);
            layers.getChildren().add(toggle);
        }
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        status.getStyleClass().add("caption");
        status.setVisible(false);
        status.setManaged(false);
        modeChip.setMinWidth(Region.USE_PREF_SIZE);
        modeChip.setValue(chart.mode().shortLabel());
        modeChip.setItems(this::scaleItems);
        IconButton settings = new IconButton(Icons.SLIDERS, "Darstellung");
        settings.setId("timeframe-settings");
        ContextMenu settingsMenu = new ContextMenu();
        demo.ui.fx.present.AdvisorMay.open(settings, this::settingsItems).setOnAction(event -> {
            settingsMenu.getItems().setAll(settingsItems());
            settingsMenu.show(settings, javafx.geometry.Side.TOP, 0, -2);
        });
        legendRow.setAlignment(Pos.CENTER_LEFT);
        demo.ui.fx.ui.FitRow footer = new demo.ui.fx.ui.FitRow(demo.ui.fx.ui.Ui.GAP) {
            @Override protected void layoutChildren() {
                showChanges(getWidth() - snappedLeftInset() - snappedRightInset() - add.prefWidth(-1) - modeChip.prefWidth(-1)
                        - settings.prefWidth(-1) - 5 * getSpacing());
                super.layoutChildren();
            }
        };
        footer.getStyleClass().add("toolbar");
        footer.setId("timeframe-footer");
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.setMinHeight(demo.ui.fx.ui.Ui.TOOLBAR_HEIGHT);
        footer.setPrefHeight(demo.ui.fx.ui.Ui.TOOLBAR_HEIGHT);
        footer.setMaxHeight(demo.ui.fx.ui.Ui.TOOLBAR_HEIGHT);
        footer.setPadding(new Insets(0, 6, 2, 8));
        footer.shrinks(layers);
        footer.shrinksLast(legendRow);
        footer.getChildren().addAll(legendRow, footer.givesWay(add, demo.ui.fx.ui.Ui.GAP), layers, status, grow,
                footer.givesWay(modeChip, demo.ui.fx.ui.Ui.GAP), settings);
        demo.ui.fx.ui.Ui.clipToBounds(footer);
        return footer;
    }

    /** The changes stand in the legend where all of them have room, else only in the tooltips. */
    private void showChanges(double room) {
        double needed = -ENTRY_GAP;
        for (Timeframe timeframe : preferences.enabledLongestFirst()) {
            Label change = changes.get(timeframe);
            double own = CHANGE_GAP + change.prefWidth(-1);
            needed += ENTRY_GAP + legend.get(timeframe).prefWidth(-1) + (change.isManaged() ? 0 : own);
        }
        boolean all = needed <= room;
        changes.values().forEach(label -> {
            if (label.isManaged() == all) return;
            label.setVisible(all);
            label.setManaged(all);
        });
    }

    /** What the price axis counts in. */
    private List<MenuItem> scaleItems() {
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
    }

    /** The menu of "+": the timeframes switched off, and the dialog for all of them. */
    private List<MenuItem> addItems() {
        List<MenuItem> entries = new ArrayList<>();
        for (Timeframe timeframe : Timeframe.longestFirst()) {
            if (preferences.enabled(timeframe)) continue;
            MenuItem item = new MenuItem(timeframe.abbreviation() + " · " + timeframe.label());
            item.setGraphic(swatch(preferences.colour(timeframe)));
            item.setOnAction(ignored -> updatePreferences(preferences.withEnabled(timeframe, true)));
            entries.add(item);
        }
        if (entries.isEmpty()) {
            MenuItem all = new MenuItem("Alle Zeiträume sind aktiv");
            all.setDisable(true);
            entries.add(all);
        }
        entries.add(new javafx.scene.control.SeparatorMenuItem());
        entries.add(timeframesDialog());
        return entries;
    }

    /** The menu of the gear: the lines, the scale, the area behind the longest line and the market's reference marks. */
    private List<MenuItem> settingsItems() {
        List<MenuItem> entries = new ArrayList<>();
        // Lines and scale are here as well, so they stay reachable when a narrow window has no room for them.
        javafx.scene.control.Menu lines = new javafx.scene.control.Menu("Zeiträume");
        for (Timeframe timeframe : preferences.enabledLongestFirst()) {
            ToggleButton toggle = legend.get(timeframe);
            String change = changes.get(timeframe).getText();
            CheckMenuItem item = new CheckMenuItem(timeframe.abbreviation() + (change.isEmpty() ? "" : "  " + change));
            item.setGraphic(swatch(preferences.colour(timeframe)));
            item.setSelected(toggle.isSelected());
            item.setDisable(toggle.isDisabled());
            item.setOnAction(ignored -> toggle.fire());
            lines.getItems().add(item);
        }
        entries.add(lines);
        javafx.scene.control.Menu scale = new javafx.scene.control.Menu("Kursachse");
        scale.getItems().addAll(scaleItems());
        entries.add(scale);
        CheckMenuItem area = new CheckMenuItem("Längsten Zeitraum als Fläche hinterlegen");
        area.setSelected(chart.areaForLongest());
        area.setOnAction(ignored -> chart.setAreaForLongest(area.isSelected()));
        entries.add(area);
        entries.add(trend.menu(this));
        entries.add(new javafx.scene.control.SeparatorMenuItem());
        // Reference layers: the market's standard marks, each one switchable and remembered.
        for (com.aresstack.aitrader.analysis.reference.AnalysisLayer layer : com.aresstack.aitrader.analysis.reference.AnalysisLayer.values()) {
            CheckMenuItem item = new CheckMenuItem(layer.label());
            item.setSelected(preferences.layer(layer));
            item.setOnAction(ignored -> updatePreferences(preferences.withLayer(layer, item.isSelected())));
            entries.add(item);
        }
        entries.add(new javafx.scene.control.SeparatorMenuItem());
        entries.add(timeframesDialog());
        return entries;
    }

    private MenuItem timeframesDialog() {
        MenuItem dialog = new MenuItem("Zeiträume und Farben …");
        dialog.setOnAction(ignored -> demo.ui.fx.timeframe.TimeframePreferencesDialog.show(
                getScene() == null ? null : getScene().getWindow()));
        return dialog;
    }

    /** Preset colours offered in the line menu: the built-in spectrum plus a few neutral and strong tones. */
    private static final List<String> SWATCHES = List.of("#A560FF", "#8A6CF7", "#6A7EEE", "#4A90E2", "#26C6DA", "#3DBE8B", "#A3D63A",
            "#F5B700", "#FF8C42", "#FF4A3D", "#E91E63", "#00BCD4", "#FFFFFF", "#B0BEC5");

    private static javafx.scene.Node swatch(String colour) {
        javafx.scene.shape.Rectangle box = new javafx.scene.shape.Rectangle(12, 12, javafx.scene.paint.Color.web(colour));
        box.setArcWidth(3);
        box.setArcHeight(3);
        box.setStroke(javafx.scene.paint.Color.web("#00000040"));
        return box;
    }

    /**
     * Right-click on a legend entry: swap the line to another timeframe, give it another colour
     * (preset or free), or remove it from the ladder. Everything goes through the shared
     * preferences, so other panels follow.
     */
    private ContextMenu lineMenu(Timeframe timeframe, ToggleButton toggle) {
        ContextMenu menu = new ContextMenu();
        // An empty context menu never opens, so the entries are built now and rebuilt on every opening.
        Runnable rebuild = () -> {
            menu.getItems().clear();
            javafx.scene.control.Menu span = new javafx.scene.control.Menu("Zeitraum");
            ToggleGroup group = new ToggleGroup();
            for (Timeframe candidate : Timeframe.longestFirst()) {
                RadioMenuItem item = new RadioMenuItem(candidate.abbreviation() + " · " + candidate.label());
                item.setToggleGroup(group);
                item.setSelected(candidate == timeframe);
                // A timeframe already shown by another entry cannot be taken twice.
                item.setDisable(candidate != timeframe && preferences.enabled(candidate));
                item.setOnAction(ignored -> {
                    if (candidate != timeframe) {
                        updatePreferences(preferences.withEnabled(timeframe, false).withEnabled(candidate, true));
                    }
                });
                span.getItems().add(item);
            }
            javafx.scene.control.Menu colour = new javafx.scene.control.Menu("Farbe");
            for (String hex : SWATCHES) {
                MenuItem item = new MenuItem(hex.equalsIgnoreCase(timeframe.colour()) ? hex + " (Standard)" : hex);
                item.setGraphic(swatch(hex));
                item.setOnAction(ignored -> updatePreferences(preferences.withColour(timeframe, hex)));
                colour.getItems().add(item);
            }
            javafx.scene.control.ColorPicker picker = new javafx.scene.control.ColorPicker(
                    javafx.scene.paint.Color.web(preferences.colour(timeframe)));
            picker.setPrefWidth(120);
            picker.setOnAction(ignored -> updatePreferences(preferences.withColour(timeframe,
                    demo.ui.fx.timeframe.TimeframePreferencesDialog.hex(picker.getValue()))));
            javafx.scene.control.CustomMenuItem free = new javafx.scene.control.CustomMenuItem(picker, false);
            MenuItem reset = new MenuItem("Standardfarbe");
            reset.setDisable(preferences.colour(timeframe).equalsIgnoreCase(timeframe.colour()));
            reset.setOnAction(ignored -> updatePreferences(preferences.withColour(timeframe, "")));
            colour.getItems().addAll(new javafx.scene.control.SeparatorMenuItem(), free, reset);
            MenuItem hide = new MenuItem(toggle.isSelected() ? "Ausblenden" : "Einblenden");
            // fire() flips the selection itself and then runs the toggle's action with the new state.
            hide.setOnAction(ignored -> toggle.fire());
            MenuItem remove = new MenuItem("Aus der Leiter entfernen");
            remove.setDisable(preferences.enabledLongestFirst().size() <= 1);
            remove.setOnAction(ignored -> updatePreferences(preferences.withEnabled(timeframe, false)));
            menu.getItems().addAll(span, colour, new javafx.scene.control.SeparatorMenuItem(), hide, remove);
        };
        rebuild.run();
        menu.setOnShowing(event -> rebuild.run());
        return menu;
    }

    private void updatePreferences(com.aresstack.aitrader.analysis.timeframe.TimeframePreferences next) {
        demo.ui.fx.timeframe.TimeframeSettings.get().update(next);
    }

    /** What an advisor can name and point at: one entry per loaded timeframe with its change. */
    public demo.ui.fx.present.Presentable presentation() {
        return new demo.ui.fx.present.Presentable() {
            @Override public String heading() {
                return "Trend und Zeiträume im Vergleich (" + chart.mode().shortLabel() + ")";
            }

            @Override public List<Choice> choices() {
                return trend.choices("Darstellung");
            }

            @Override public List<Item> items() {
                List<Item> items = new java.util.ArrayList<>(trend.named());
                for (Timeframe timeframe : Timeframe.longestFirst()) {
                    if (!analysis.available().contains(timeframe)) continue;
                    String change = analysis.change(timeframe)
                            .map(value -> String.format(java.util.Locale.GERMANY, "%+.2f%%", value)).orElse("ohne Wert");
                    items.add(new Item(timeframe.abbreviation(), timeframe.label() + ": " + change
                            + (chart.isVisible(timeframe) ? "" : " (Linie ausgeblendet)")));
                }
                return items;
            }

            @Override public java.util.Optional<Spot> show(String id) {
                java.util.Optional<Spot> told = trend.spot(id, MultiTimeframeView.this.lookup("#timeframe-settings"));
                if (told.isPresent()) return told;
                for (Timeframe timeframe : Timeframe.values()) {
                    if (!timeframe.abbreviation().equalsIgnoreCase(id) || !analysis.available().contains(timeframe)) continue;
                    ToggleButton toggle = legend.get(timeframe);
                    if (toggle == null) return java.util.Optional.empty();
                    chart.highlight(timeframe);
                    highlight(timeframe);
                    return java.util.Optional.of(new Spot(toggle, toggle::getLayoutBounds));
                }
                return java.util.Optional.empty();
            }

            @Override public void release() {
                chart.highlight(null);
                highlight(null);
            }

            @Override public boolean loading() {
                return listing != null && analysis.available().isEmpty();
            }
        };
    }

    private void highlight(Timeframe timeframe) {
        legend.forEach((candidate, toggle) -> {
            toggle.getStyleClass().remove("hovered");
            if (timeframe == candidate) toggle.getStyleClass().add("hovered");
        });
    }

    /** Follow the selection; every timeframe loads independently, missing ones stay greyed. */
    public void show(Instrument instrument, Listing listing) {
        this.instrument = instrument;
        this.listing = listing;
        trend.selected(listing);
        retire();
        analysis.clear();
        levels = null;
        levelsSource = null;
        chart.setLevels(null);
        renderFigures();
        changes.values().forEach(label -> label.setText(""));
        legend.values().forEach(toggle -> toggle.setDisable(false));
        title.set(instrument == null ? "Multi-Timeframe" : "Multi-Timeframe  " + instrument.name());
        status.setText("");
        if (listing == null) {
            chart.setPlaceholder(instrument == null ? "Kein Wertpapier ausgewählt" : "Noch kein Handelsplatz bekannt");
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
        hours = VenueHours.of(instrument, listing);
        LocalDate last = hours.dayAt(Instant.now());
        for (Timeframe timeframe : preferences.enabledLongestFirst()) {
            if (timeframe == Timeframe.ONE_DAY) subscribeDay(request, listing, day(hours));
            else executor.submit(() -> subscribe(request, listing, timeframe, timeframe.request(last)));
        }
        trend.security(instrument, listing, hours);
    }

    /** Where the instrument is heading over weeks, months and a year. */
    public demo.ui.fx.chart.TrendControl trend() {
        return trend;
    }

    /** The newest price is the one of the shortest timeframe that has arrived. */
    private void tellTrend() {
        for (Timeframe timeframe : Timeframe.longestFirst().reversed()) {
            List<Candle> candles = analysis.candles(timeframe);
            if (candles.isEmpty()) continue;
            Candle last = candles.getLast();
            trend.price(last.close().doubleValue(), timeframe.intraday() ? hours.dateOf(last.time())
                    : last.time().atZone(java.time.ZoneId.systemDefault()).toLocalDate());
            return;
        }
    }

    private static ChartSpan day(VenueHours hours) {
        return ChartSpan.of(ChartRange.TODAY, Timeframe.ONE_DAY.period(), hours, Instant.now());
    }

    /**
     * The last trading day of the venue in minutes, as in a chart of one day: it stays until the new one has prices. Where
     * there are none (a holiday nobody knew of), the days before are asked for.
     */
    private void subscribeDay(long request, Listing target, ChartSpan span) {
        long asked = ++dayVersion;
        retireDay();
        executor.submit(() -> {
            try {
                Subscription created = overview.subscribeHistory(target, span.request(),
                        snapshot -> Platform.runLater(() -> {
                            if (!closed && version == request && dayVersion == asked) dayArrived(request, target, span, snapshot);
                        }),
                        error -> Platform.runLater(() -> {
                            if (closed || version != request || dayVersion != asked || connection.isLinkDown()) return;
                            unavailable(Timeframe.ONE_DAY, InstrumentText.failure(error));
                        }));
                Platform.runLater(() -> {
                    if (closed || version != request || dayVersion != asked) closeOffThread(created);
                    else dayStream = created;
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (!closed && version == request && dayVersion == asked) unavailable(Timeframe.ONE_DAY, InstrumentText.failure(failure));
                });
            }
        });
    }

    private void dayArrived(long request, Listing target, ChartSpan span, HistoricalDataSnapshot snapshot) {
        List<Candle> candles = snapshot.candles();
        Optional<ChartSpan> wider = span.widened(candles, snapshot.period(), null);
        if (wider.isPresent()) {
            subscribeDay(request, target, wider.get());
            return;
        }
        arrived(Timeframe.ONE_DAY, request, span.curve(candles, snapshot.period()));
        if (span.outgrown(candles, snapshot.period(), Instant.now())) subscribeDay(request, target, day(span.hours()));
    }

    private void subscribe(long request, Listing target, Timeframe timeframe, com.aresstack.aitrader.domain.HistoryRequest history) {
        try {
            Subscription created = overview.subscribeHistory(target, history,
                    snapshot -> Platform.runLater(() -> {
                        if (!closed && version == request) arrived(timeframe, request, snapshot.candles());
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

    private void arrived(Timeframe timeframe, long request, List<Candle> candles) {
        analysis.put(timeframe, candles);
        received(timeframe);
        tellTrend();
        updateLevels(timeframe, request);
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
            StyleSwitch.choose(change, percent >= 0 ? "price-up" : "price-down", "price-up", "price-down");
            toggle.getTooltip().setText(timeframe.label() + "  " + text + coverageNote(timeframe));
        }, () -> change.setText(""));
        chart.setPlaceholder(analysis.isEmpty() ? "Keine Daten für dieses Wertpapier" : "");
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
            show(instrument, listing);
        } else if (state == ConnectionController.State.DISCONNECTED) {
            retire();
            trend.selected(null);
            analysis.clear();
        levels = null;
        levelsSource = null;
        chart.setLevels(null);
        renderFigures();
            chart.setPlaceholder("Nicht verbunden");
            chart.refresh();
        }
    }

    private void retire() {
        version++;
        List<Subscription> previous = new ArrayList<>(subscriptions);
        subscriptions.clear();
        if (!previous.isEmpty()) executor.submit(() -> previous.forEach(Subscription::close));
        retireDay();
    }

    private void retireDay() {
        Subscription previous = dayStream;
        dayStream = null;
        if (previous != null) closeOffThread(previous);
    }

    private static void closeOffThread(Subscription subscription) {
        Thread cleanup = new Thread(subscription::close, "multi-timeframe-cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    @Override public void close() {
        closed = true;
        trend.close();
        connection.stateProperty().removeListener(connectionListener);
        retire();
        themeSubscription.close();
        preferenceSubscription.close();
        executor.shutdown();
    }
}
