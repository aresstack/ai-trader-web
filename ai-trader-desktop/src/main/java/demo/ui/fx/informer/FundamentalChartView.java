package demo.ui.fx.informer;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.prefs.Preferences;

/**
 * The fiscal-year figures of a company over time, under its price on one time axis; part of the window "Unternehmen".
 * The figures are chosen from a dropdown grouped like the overview; a figure without a series of
 * years is listed but cannot be chosen. Every year is one bar in the middle of that year, exactly as the
 * provider stated it: reported years solid, the provider's estimates pale and dashed, missing
 * years empty. Nothing is interpolated and no ratio is calculated from the price.
 */
public final class FundamentalChartView extends BorderPane implements AutoCloseable {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String PREFERENCE = "fundamentalChartFigures";
    private static final double AXIS_WIDTH = 72;
    private static final double LEFT = 10;
    private static final double TIME_HEIGHT = 20;
    /** A bar is a mark, no area: it does not grow wider than this. */
    private static final double WIDEST_BAR = 28;
    private static final Color[] SERIES_COLOURS = {Color.web("#4a90e2"), Color.web("#f5b700"), Color.web("#9b6bff"),
            Color.web("#1fc7b0"), Color.web("#e07a5f"), Color.web("#7fb069")};

    private record Close(Instant time, double value) { }

    private final DesktopContext context;
    private final Clock clock;
    private final SecurityInformation information;
    private final MenuButton figures = new MenuButton("Zahlen wählen");
    private final Canvas canvas = new Canvas();
    private final Pane plot = new Pane(canvas);
    private final StackPane content = new StackPane();
    private final Label status = new Label();
    private final Subscription events;
    private final Subscription themeChanges;
    private final javafx.beans.value.ChangeListener<ConnectionController.State> connectionListener =
            (observable, before, now) -> connectionChanged(now);
    /** What the user ticked, kept across instruments and sessions. */
    private final Set<String> wanted = new LinkedHashSet<>();
    private Instrument instrument;
    private Listing listing;
    private String isin = "";
    private FundamentalHistory history = FundamentalHistory.empty();
    private List<Close> closes = List.of();
    private String priceCurrency = "";
    private int priceFromYear = Integer.MAX_VALUE;
    private long priceRequest;
    private boolean loading;
    private boolean closed;
    private String lastFailure;
    private String baseStatus = "";
    private int hoverYear = Integer.MIN_VALUE;

    /** @param clock says where today is on the time axis */
    public FundamentalChartView(DesktopContext context, Clock clock) {
        this.context = context;
        this.clock = clock;
        this.information = context.securityInfo();
        String stored = preferences().get(PREFERENCE, "");
        for (String label : stored.split("\n")) if (!label.isBlank()) wanted.add(label);
        figures.setId("fundamental-chart-figures");
        figures.setFocusTraversable(false);
        figures.setMinWidth(Region.USE_PREF_SIZE);
        figures.setTooltip(new Tooltip("Welche Zahlen der Firma gezeichnet werden.\nJeder Balken ist ein Geschäftsjahr. Blass und gestrichelt ist, was Analysten erwarten.\n"
                + "Grau im Menü steht, wovon nur ein einzelnes Jahr bekannt ist."));
        Label heading = new Label("Geschäftszahlen");
        heading.getStyleClass().add("part-title");
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox head = new HBox(8, heading, grow, figures);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(0, 0, 6, 0));
        setTop(head);
        plot.setMinSize(0, 0);
        canvas.widthProperty().bind(plot.widthProperty());
        canvas.heightProperty().bind(plot.heightProperty());
        canvas.widthProperty().addListener(observable -> draw());
        canvas.heightProperty().addListener(observable -> draw());
        canvas.setOnMouseMoved(event -> hover(event.getX()));
        canvas.setOnMouseExited(event -> hover(Double.NaN));
        setCenter(content);
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);
        events = information == null ? () -> { } : information.observe(event -> Platform.runLater(() -> onEvent(event)));
        themeChanges = demo.ui.fx.theme.ThemeManager.get().onChange(theme -> Platform.runLater(this::draw));
        context.connection().stateProperty().addListener(connectionListener);
        show(null, null);
    }

    /** Follow the selection: stored figures at once, a read in the background when they are stale. */
    public void show(Instrument selected, Listing selectedListing) {
        instrument = selected;
        listing = selectedListing;
        isin = selected == null ? "" : selected.isin().strip().toUpperCase(Locale.ROOT);
        history = FundamentalHistory.empty();
        closes = List.of();
        priceCurrency = "";
        priceFromYear = Integer.MAX_VALUE;
        priceRequest++;
        lastFailure = null;
        loading = false;
        hoverYear = Integer.MIN_VALUE;
        if (information == null || selected == null || isin.isEmpty()) {
            render();
            return;
        }
        history = FundamentalHistory.of(information.fundamentalsHistory(isin));
        loading = information.fundamentalsStale(isin);
        render();
        if (loading) load(false);
    }

    /** Manual refresh: always reads, regardless of age. */
    public void refresh() {
        if (!isin.isEmpty() && information != null) load(true);
    }

    /** The labels drawn right now, in the order of their panes. */
    public List<String> shownFigures() {
        return selected().stream().map(FundamentalHistory.Series::label).toList();
    }

    /** Whether a price line is drawn above the figures. */
    public boolean priceShown() {
        return !closes.isEmpty() && !selected().isEmpty();
    }

    /** What the status line says for one fiscal year; empty when no drawn figure has that year. */
    public String readout(int year) {
        List<String> parts = new ArrayList<>();
        for (FundamentalHistory.Series series : selected()) {
            series.point(year).ifPresent(point -> parts.add(series.label() + " " + stated(series, point) + (point.estimate() ? " (erwartet)" : "")));
        }
        return parts.isEmpty() ? "" : "Geschäftsjahr " + year + " · " + String.join(" · ", parts);
    }

    /**
     * The fiscal years of the chart for an advisor: each year with the figures drawn for it. Showing a year
     * marks its column as the mouse does.
     */
    public demo.ui.fx.present.Presentable presentation() {
        return new demo.ui.fx.present.Presentable() {
            @Override public String heading() {
                return "Geschäftsjahre im Chart";
            }

            @Override public List<Item> items() {
                List<Item> items = new ArrayList<>();
                List<FundamentalHistory.Series> drawn = selected();
                if (drawn.isEmpty()) return items;
                for (int year = lastYear(drawn); year >= firstYear(drawn); year--) {
                    String text = readout(year);
                    if (!text.isEmpty()) items.add(new Item(String.valueOf(year), text));
                }
                return items;
            }

            @Override public java.util.Optional<Spot> show(String id) {
                List<FundamentalHistory.Series> drawn = selected();
                if (drawn.isEmpty() || !id.matches("-?\\d{1,5}")) return java.util.Optional.empty();
                int year = Integer.parseInt(id);
                if (year < firstYear(drawn) || year > lastYear(drawn)) return java.util.Optional.empty();
                hoverYear = year;
                draw();
                return java.util.Optional.of(new Spot(canvas, () -> {
                    List<FundamentalHistory.Series> now = selected();
                    if (now.isEmpty() || year < firstYear(now) || year > lastYear(now)) return null;
                    double width = canvas.getWidth() - LEFT - AXIS_WIDTH;
                    double yearWidth = width / (lastYear(now) - firstYear(now) + 1);
                    return new javafx.geometry.BoundingBox(LEFT + (year - firstYear(now)) * yearWidth, 0, yearWidth,
                            Math.max(0, canvas.getHeight() - TIME_HEIGHT));
                }));
            }

            @Override public void release() {
                hoverYear = Integer.MIN_VALUE;
                draw();
            }
        };
    }

    /** Forget the stored choice, e.g. between tests. */
    public static void resetPreferences() {
        preferences().remove(PREFERENCE);
    }

    private static Preferences preferences() {
        return Preferences.userNodeForPackage(FundamentalChartView.class);
    }

    // ── Loading ───────────────────────────────────────────────

    private void connectionChanged(ConnectionController.State state) {
        if (closed || isin.isEmpty() || information == null) return;
        if (state != ConnectionController.State.CONNECTED) return;
        if (information.fundamentalsStale(isin)) load(false);
        else if (closes.isEmpty()) loadPrices();
    }

    private void load(boolean forced) {
        String target = isin;
        loading = true;
        lastFailure = null;
        updateStatus();
        context.worker().execute(() -> {
            try {
                if (forced) information.refreshFundamentals(target);
                else information.ensureFundamentals(target);
            } catch (RuntimeException ignored) {
                // Reported through the Failed event.
            } finally {
                Platform.runLater(() -> {
                    if (closed || !target.equals(isin)) return;
                    loading = false;
                    history = FundamentalHistory.of(information.fundamentalsHistory(isin));
                    render();
                });
            }
        });
    }

    private void onEvent(SecurityInformation.Event event) {
        if (closed) return;
        switch (event) {
            case SecurityInformation.Event.FundamentalsUpdated updated -> {
                if (updated.snapshot().isin().equalsIgnoreCase(isin)) {
                    history = FundamentalHistory.of(information.fundamentalsHistory(isin));
                    render();
                }
            }
            case SecurityInformation.Event.Failed failed -> {
                if (failed.isin().equalsIgnoreCase(isin) && failed.what().startsWith("Fundamental")) {
                    lastFailure = failed.message();
                    updateStatus();
                }
            }
            case SecurityInformation.Event.Started ignored -> { }
            case SecurityInformation.Event.AnalystsUpdated ignored -> { }
        }
    }

    /** Daily closes from the first drawn year on; without a price source the figures stand alone. */
    private void loadPrices() {
        List<FundamentalHistory.Series> drawn = selected();
        if (drawn.isEmpty() || instrument == null) return;
        int from = firstYear(drawn);
        if (from >= priceFromYear) return;
        priceFromYear = from;
        long request = ++priceRequest;
        Instrument target = instrument;
        Listing known = listing;
        context.worker().execute(() -> {
            List<Close> loaded = new ArrayList<>();
            String currency = "";
            try {
                Optional<Listing> chosen = known != null ? Optional.of(known)
                        : context.listingPreference().choose(target, context.overview().listings(target));
                if (chosen.isPresent()) {
                    currency = chosen.get().currency() == null ? "" : chosen.get().currency();
                    HistoryRequest range = new HistoryRequest(LocalDate.of(from, 1, 1), AggregationPeriod.ONE_DAY);
                    for (Candle candle : context.overview().history(chosen.get(), range).candles()) {
                        if (candle.time() != null && candle.close() != null) loaded.add(new Close(candle.time(), candle.close().doubleValue()));
                    }
                }
            } catch (RuntimeException unavailable) {
                // No connection or no history for this listing: the price pane is left out.
            }
            String unit = currency;
            Platform.runLater(() -> {
                if (closed || request != priceRequest) return;
                closes = loaded;
                priceCurrency = unit;
                if (loaded.isEmpty()) priceFromYear = Integer.MAX_VALUE;
                updateStatus();
                draw();
            });
        });
    }

    // ── Selection ─────────────────────────────────────────────

    /** The ticked figures this security has as a series; with none of them, the first two it offers. */
    private List<FundamentalHistory.Series> selected() {
        List<FundamentalHistory.Series> chartable = history.series().stream().filter(FundamentalHistory.Series::chartable).toList();
        List<FundamentalHistory.Series> chosen = chartable.stream().filter(series -> wanted.contains(series.label())).toList();
        if (!chosen.isEmpty()) return chosen;
        List<FundamentalHistory.Series> preset = new ArrayList<>();
        chartable.stream().filter(series -> series.group() == FundamentalHistory.Group.EARNINGS).findFirst().ifPresent(preset::add);
        for (FundamentalHistory.Series series : chartable) {
            if (preset.size() >= 2) break;
            if (!preset.contains(series)) preset.add(series);
        }
        return preset;
    }

    private void toggle(String label, boolean on) {
        Set<String> now = new LinkedHashSet<>(shownFigures());
        if (on) now.add(label);
        else now.remove(label);
        // Labels ticked for other securities stay remembered; only this security's choice changes.
        Set<String> here = new LinkedHashSet<>();
        history.series().forEach(series -> here.add(series.label()));
        wanted.removeIf(here::contains);
        wanted.addAll(now);
        preferences().put(PREFERENCE, String.join("\n", wanted));
        render();
    }

    private void rebuildMenu() {
        figures.getItems().clear();
        Set<String> shown = new LinkedHashSet<>(shownFigures());
        for (FundamentalHistory.Group group : FundamentalHistory.Group.values()) {
            List<FundamentalHistory.Series> members = history.group(group);
            if (members.isEmpty()) continue;
            Menu menu = new Menu(group.label());
            for (FundamentalHistory.Series series : members) {
                CheckMenuItem item = new CheckMenuItem(series.unit().isEmpty() ? series.label() : series.label() + " (" + series.unit() + ")");
                item.setId("fundamental-figure-" + series.label());
                item.setSelected(shown.contains(series.label()));
                // A single year or mixed currencies is no series: listed, but not selectable.
                item.setDisable(!series.chartable());
                item.setOnAction(event -> toggle(series.label(), item.isSelected()));
                menu.getItems().add(item);
            }
            figures.getItems().add(menu);
        }
        figures.setDisable(figures.getItems().isEmpty());
    }

    // ── Rendering ─────────────────────────────────────────────

    private void render() {
        rebuildMenu();
        String empty = emptyText();
        if (empty != null) {
            content.getChildren().setAll(InformerUi.placeholder(empty));
        } else {
            if (content.getChildren().size() != 1 || content.getChildren().get(0) != plot) content.getChildren().setAll(plot);
            loadPrices();
        }
        updateStatus();
        draw();
    }

    /** Why nothing is drawn; null when there is a series to draw. */
    private String emptyText() {
        if (!selected().isEmpty()) return null;
        if (loading) return "Geschäftszahlen werden geladen …";
        return history.isEmpty() ? "Keine Geschäftszahlen bekannt" : "Von keiner Zahl sind mehrere Jahre bekannt";
    }

    private void updateStatus() {
        // Where the figures come from and how old they are, the window says for all of them.
        String text = loading ? "Wird geladen …" : lastFailure != null ? lastFailure : "";
        baseStatus = text;
        if (hoverYear == Integer.MIN_VALUE) InformerUi.status(status, text);
    }

    private void hover(double x) {
        List<FundamentalHistory.Series> drawn = selected();
        int year = Integer.MIN_VALUE;
        if (!Double.isNaN(x) && !drawn.isEmpty()) {
            int first = firstYear(drawn), last = lastYear(drawn);
            double width = canvas.getWidth() - LEFT - AXIS_WIDTH;
            if (width > 0 && x >= LEFT && x <= LEFT + width) {
                year = Math.min(last, first + (int) ((x - LEFT) / width * (last - first + 1)));
            }
        }
        if (year == hoverYear) return;
        hoverYear = year;
        String text = year == Integer.MIN_VALUE ? "" : readout(year);
        InformerUi.status(status, text.isEmpty() ? baseStatus : text);
        draw();
    }

    private static int firstYear(List<FundamentalHistory.Series> drawn) {
        return drawn.stream().mapToInt(series -> series.points().get(0).year()).min().orElse(0);
    }

    private static int lastYear(List<FundamentalHistory.Series> drawn) {
        return drawn.stream().mapToInt(series -> series.points().get(series.points().size() - 1).year()).max().orElse(0);
    }

    private void draw() {
        double width = canvas.getWidth(), height = canvas.getHeight();
        GraphicsContext graphics = canvas.getGraphicsContext2D();
        graphics.clearRect(0, 0, width, height);
        List<FundamentalHistory.Series> drawn = selected();
        if (drawn.isEmpty() || width < AXIS_WIDTH + 60 || height < 80) return;
        boolean dark = Theme.current().dark();
        Color background = dark ? Color.web("#252930") : Color.WHITE;
        Color text = dark ? Color.web("#e3e7ed") : Color.web("#1f2328");
        Color muted = dark ? Color.web("#989faa") : Color.web("#6c707e");
        Color grid = dark ? Color.web("#3a404a") : Color.web("#d5d9df");
        Color negative = dark ? Color.web("#ff6b5e") : Color.web("#e0503f");
        graphics.setFill(background);
        graphics.fillRect(0, 0, width, height);
        graphics.setFont(Font.font(11));
        graphics.setLineWidth(1);

        int first = firstYear(drawn), last = lastYear(drawn), years = last - first + 1;
        double plotWidth = width - LEFT - AXIS_WIDTH;
        double yearWidth = plotWidth / years;
        boolean price = !closes.isEmpty();
        double gap = 8, top = 6;
        double available = height - top - TIME_HEIGHT - gap * (drawn.size() - (price ? 0 : 1));
        double unitHeight = available / (drawn.size() + (price ? 1.6 : 0));
        if (unitHeight < 24) return;

        // Year columns, the hovered year and today's line run through every pane.
        double bottom = height - TIME_HEIGHT;
        if (hoverYear >= first && hoverYear <= last) {
            graphics.setFill(dark ? Color.web("#ffffff", 0.06) : Color.web("#000000", 0.05));
            graphics.fillRect(LEFT + (hoverYear - first) * yearWidth, top, yearWidth, bottom - top);
        }
        graphics.setStroke(grid);
        graphics.setTextBaseline(VPos.TOP);
        graphics.setTextAlign(TextAlignment.CENTER);
        int labelEvery = Math.max(1, (int) Math.ceil(36 / yearWidth));
        for (int i = 0; i <= years; i++) {
            double x = Math.round(LEFT + i * yearWidth) + 0.5;
            graphics.strokeLine(x, top, x, bottom);
            if (i < years && (years - 1 - i) % labelEvery == 0) {
                graphics.setFill(muted);
                graphics.fillText(first + i + (yearWidth >= 90 && expected(drawn, first + i) ? " erwartet" : ""), LEFT + (i + 0.5) * yearWidth, bottom + 4);
            }
        }
        long start = LocalDate.of(first, 1, 1).atStartOfDay(ZONE).toEpochSecond();
        long end = LocalDate.of(last + 1, 1, 1).atStartOfDay(ZONE).toEpochSecond();
        long now = clock.instant().getEpochSecond();

        double y = top;
        if (price) {
            double paneHeight = unitHeight * 1.6;
            drawPrice(graphics, y, paneHeight, plotWidth, start, end, text, muted, grid);
            y += paneHeight + gap;
        }
        for (int index = 0; index < drawn.size(); index++) {
            FundamentalHistory.Series series = drawn.get(index);
            Color colour = SERIES_COLOURS[index % SERIES_COLOURS.length];
            drawSeries(graphics, series, y, unitHeight, first, yearWidth, plotWidth, colour, negative, text, muted, grid);
            y += unitHeight + gap;
        }
        if (now > start && now < end) {
            double x = Math.round(LEFT + (now - start) / (double) (end - start) * plotWidth) + 0.5;
            graphics.setStroke(muted);
            graphics.setLineDashes(3, 3);
            graphics.strokeLine(x, top, x, bottom);
            graphics.setLineDashes();
        }
    }

    /** Whether a year is still ahead: everything drawn for it is an estimate. */
    private static boolean expected(List<FundamentalHistory.Series> drawn, int year) {
        List<FundamentalHistory.Point> points = drawn.stream().flatMap(series -> series.point(year).stream()).toList();
        return !points.isEmpty() && points.stream().allMatch(FundamentalHistory.Point::estimate);
    }

    private void drawPrice(GraphicsContext graphics, double top, double height, double plotWidth, long start, long end,
                           Color text, Color muted, Color grid) {
        double minimum = Double.MAX_VALUE, maximum = -Double.MAX_VALUE;
        for (Close close : closes) {
            minimum = Math.min(minimum, close.value());
            maximum = Math.max(maximum, close.value());
        }
        if (!(maximum > minimum)) {
            maximum = minimum + 1;
            minimum -= 1;
        }
        double pad = (maximum - minimum) * 0.08;
        double low = minimum - pad, high = maximum + pad;
        double inner = height - 16;
        double base = top + 16 + inner;
        axis(graphics, low, high, top + 16, inner, plotWidth, muted, grid);
        graphics.setStroke(text);
        graphics.setLineWidth(1.2);
        graphics.beginPath();
        boolean moved = false;
        for (Close close : closes) {
            long second = close.time().getEpochSecond();
            if (second < start || second > end) continue;
            double x = LEFT + (second - start) / (double) (end - start) * plotWidth;
            double y = base - (close.value() - low) / (high - low) * inner;
            if (moved) graphics.lineTo(x, y);
            else graphics.moveTo(x, y);
            moved = true;
        }
        graphics.stroke();
        graphics.setLineWidth(1);
        title(graphics, "Kurs" + unit(priceCurrency), top, text, text);
    }

    private void drawSeries(GraphicsContext graphics, FundamentalHistory.Series series, double top, double height, int first,
                            double yearWidth, double plotWidth, Color colour, Color negative, Color text, Color muted, Color grid) {
        double minimum = 0, maximum = 0;
        for (FundamentalHistory.Point point : series.points()) {
            minimum = Math.min(minimum, point.value().doubleValue());
            maximum = Math.max(maximum, point.value().doubleValue());
        }
        if (maximum == minimum) maximum = minimum + 1;
        double inner = height - 16;
        // Room for the value above the tallest bar and below the deepest one.
        double span = maximum - minimum;
        double room = span * 16 / Math.max(8, inner - (maximum > 0 ? 16 : 0) - (minimum < 0 ? 16 : 0));
        double high = maximum + (maximum > 0 ? room : 0), low = minimum - (minimum < 0 ? room : 0);
        double base = top + 16 + inner;
        axis(graphics, low, high, top + 16, inner, plotWidth, muted, grid);
        double zero = base - (0 - low) / (high - low) * inner;
        double barWidth = Math.min(WIDEST_BAR, yearWidth - 2 * Math.max(2, yearWidth * 0.18));
        graphics.setTextAlign(TextAlignment.CENTER);
        for (FundamentalHistory.Point point : series.points()) {
            double value = point.value().doubleValue();
            double x = LEFT + (point.year() - first + 0.5) * yearWidth - barWidth / 2;
            double y = base - (value - low) / (high - low) * inner;
            double barTop = Math.min(y, zero), barHeight = Math.max(1, Math.abs(zero - y));
            Color fill = value < 0 ? negative : colour;
            bar(graphics, Math.round(x) + 0.5, Math.round(barTop) + 0.5, Math.round(barWidth) - 1, Math.max(1, Math.round(barHeight) - 1), value < 0);
            if (point.estimate()) {
                graphics.setFill(fill.deriveColor(0, 1, 1, 0.22));
                graphics.fill();
                graphics.setStroke(fill);
                graphics.setLineDashes(4, 3);
                graphics.stroke();
                graphics.setLineDashes();
            } else {
                graphics.setFill(fill);
                graphics.fill();
            }
            if (yearWidth >= 52) {
                graphics.setFill(text);
                graphics.setTextBaseline(value < 0 ? VPos.TOP : VPos.BOTTOM);
                graphics.fillText(compact(value), x + barWidth / 2, value < 0 ? barTop + barHeight + 2 : barTop - 2);
            }
        }
        graphics.setStroke(muted);
        graphics.strokeLine(LEFT, Math.round(zero) + 0.5, LEFT + plotWidth, Math.round(zero) + 0.5);
        title(graphics, series.label() + unit(series.unit()), top, colour, text);
    }

    /** The outline of a bar: round at the end of the value, straight on the ground line. */
    private static void bar(GraphicsContext graphics, double x, double y, double width, double height, boolean below) {
        double round = Math.min(4, Math.min(width / 2, height));
        graphics.beginPath();
        if (below) {
            graphics.moveTo(x, y);
            graphics.lineTo(x, y + height - round);
            graphics.quadraticCurveTo(x, y + height, x + round, y + height);
            graphics.lineTo(x + width - round, y + height);
            graphics.quadraticCurveTo(x + width, y + height, x + width, y + height - round);
            graphics.lineTo(x + width, y);
        } else {
            graphics.moveTo(x, y + height);
            graphics.lineTo(x, y + round);
            graphics.quadraticCurveTo(x, y, x + round, y);
            graphics.lineTo(x + width - round, y);
            graphics.quadraticCurveTo(x + width, y, x + width, y + round);
            graphics.lineTo(x + width, y + height);
        }
        graphics.closePath();
    }

    private static String unit(String unit) {
        return unit.isEmpty() ? "" : " in " + BriefingText.sign(unit);
    }

    /** The name of a pane, with its colour as a small key before it. */
    private static void title(GraphicsContext graphics, String name, double top, Color colour, Color text) {
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.TOP);
        double at = LEFT + 4;
        if (!colour.equals(text)) {
            graphics.setFill(colour);
            graphics.fillRoundRect(at, top + 2, 9, 9, 3, 3);
            at += 14;
        }
        graphics.setFill(text);
        graphics.fillText(name, at, top);
    }

    /** Three or four round values on the right, with faint lines across the pane. */
    private static void axis(GraphicsContext graphics, double low, double high, double top, double height, double plotWidth,
                             Color muted, Color grid) {
        double raw = (high - low) / 3;
        double magnitude = Math.pow(10, Math.floor(Math.log10(raw)));
        double step = 10 * magnitude;
        for (double candidate : new double[]{1, 2, 2.5, 5, 10}) {
            if (candidate * magnitude >= raw) {
                step = candidate * magnitude;
                break;
            }
        }
        graphics.setTextAlign(TextAlignment.LEFT);
        graphics.setTextBaseline(VPos.CENTER);
        for (double value = Math.ceil(low / step) * step; value <= high + step * 1e-9; value += step) {
            double y = Math.round(top + height - (value - low) / (high - low) * height) + 0.5;
            if (y < top + 4) continue;
            graphics.setStroke(grid.deriveColor(0, 1, 1, 0.5));
            graphics.strokeLine(LEFT, y, LEFT + plotWidth, y);
            graphics.setFill(muted);
            graphics.fillText(compact(Math.abs(value) < step * 1e-9 ? 0 : value), LEFT + plotWidth + 6, y);
        }
    }

    /** "36,8 Mrd.", "900 Mio.", "2,68": short enough to stand above a bar. */
    static String compact(double value) {
        double size = Math.abs(value);
        for (Unit unit : Unit.values()) if (size >= unit.from) return number(value / unit.of) + unit.name;
        return number(value);
    }

    private enum Unit {
        TRILLION(1e12, 1e12, " Bio."), BILLION(1e9, 1e9, " Mrd."), MILLION(1e6, 1e6, " Mio."), THOUSAND(1e5, 1e3, " Tsd.");

        private final double from, of;
        private final String name;

        Unit(double from, double of, String name) {
            this.from = from;
            this.of = of;
            this.name = name;
        }
    }

    /** More digits than three nobody compares. */
    private static String number(double value) {
        double size = Math.abs(value);
        String pattern = size >= 100 ? "#,##0" : size >= 10 ? "#,##0.#" : "#,##0.##";
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    /**
     * The value as the provider wrote it, "34,2 Mrd. EUR". A cell with nothing but a number leaves out what it is counted
     * in, so "5506" of a row in millions reads "5,51 Mrd. EUR".
     */
    private static String stated(FundamentalHistory.Series series, FundamentalHistory.Point point) {
        boolean bare = point.rawText().codePoints().noneMatch(sign -> Character.isLetter(sign) || sign == '%');
        String text = bare ? compact(point.value().doubleValue()) : point.rawText();
        return series.unit().isEmpty() || text.contains(series.unit()) ? text : text + " " + series.unit();
    }

    @Override public void close() {
        closed = true;
        context.connection().stateProperty().removeListener(connectionListener);
        events.close();
        themeChanges.close();
    }
}
