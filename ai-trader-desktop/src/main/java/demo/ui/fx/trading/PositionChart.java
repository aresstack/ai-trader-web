package demo.ui.fx.trading;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLines;
import com.aresstack.aitrader.application.trading.position.PositionRange;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.workspace.DesktopContext;
import javafx.geometry.Bounds;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The last months of what moves a position, with its purchase, stop and target in them. These are the lines of the big
 * chart: one that can be dragged there can be dragged here, and whoever it belongs to hears of it.
 */
final class PositionChart extends StackPane implements AutoCloseable {
    private static final int MOST_DAYS = 120, LEAST_DAYS = 40, PAST = 260, AHEAD = 4;
    /** Room for a day's candle, and for the prices at the right edge. */
    private static final double DAY_WIDTH = 6.5, PRICES = 64;
    private static final Duration FRESH = Duration.ofMinutes(20);
    /** Prices further away than this part of the present one would press the candles flat. */
    private static final double FAR = 0.6;
    private static final String NO_PRICES = "Für diesen Wert gibt es keine Tageskurse.";
    private static final String ENTRY = "position-entry", STOP = "position-stop", TARGET = "position-target";

    private record Course(List<Candle> days, Instant read) {
    }

    private final DesktopContext context;
    private final Async reading;
    private final CandleChart chart = new CandleChart();
    private final PriceLines lines;
    private final PriceLines.Source own = (instrument, listing) -> List.of();
    private final Map<String, Course> known = new HashMap<>();
    private final Subscription changes;
    private final Subscription theme;
    private final Subscription login;
    private final Marks marks = new Marks();
    private WatchedPosition held;
    private Instrument about;
    private Listing venue;
    private int slots, first;
    private boolean loading;

    PositionChart(DesktopContext context) {
        this.context = context;
        reading = new Async(context.worker());
        lines = context.research().find(PriceLines.class).orElse(null);
        setId("position-chart");
        getStyleClass().add("plan-chart");
        chart.setId("position-chart-canvas");
        chart.setPeriod(AggregationPeriod.ONE_DAY);
        chart.setShowVolume(false);
        chart.setOnReadout(readout -> { });
        chart.setMinSize(0, 0);
        chart.setDark(ThemeManager.get().dark());
        chart.setOnPriceLineMoved((shown, price) -> {
            shown.source().moved(shown.line(), about, venue, price);
            // It stands where its owner has it now, also when it did not follow.
            mark();
        });
        theme = ThemeManager.get().onChange(changed -> chart.setDark(changed.dark()));
        changes = lines == null ? () -> { } : lines.listen(() -> Async.onFx(this::mark));
        // Nothing was known only because nobody was logged in.
        login = Offline.follow(context.connection(), () -> {
            if (known.values().removeIf(course -> course.days().isEmpty()) && held != null) show(held);
        });
        getChildren().add(chart);
        setMinSize(0, 190);
        setPrefHeight(210);
        chart.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getClickCount() == 2) frame();
        });
        widthProperty().addListener((observable, before, now) -> {
            if (before.doubleValue() <= 0 || !moved()) frame();
        });
    }

    /** Shows a position; the same one with a newer price keeps the picture. */
    void show(WatchedPosition now) {
        boolean behind = now.link().product() && now.link().known();
        Instrument next = behind ? now.link().subject() : now.position().instrument();
        Listing where = behind ? now.link().listing().orElse(null) : now.position().listing();
        boolean other = !next.equals(about) || where == null || !where.equals(venue);
        held = now;
        about = next;
        venue = where;
        if (other) {
            chart.setPriceLines(List.of());
            chart.setCandles(List.of());
        }
        Course course = where == null ? null : known.get(where.id().value());
        if (course != null) fill(course, other);
        if (where == null) chart.setPlaceholder(NO_PRICES);
        else if (course == null || course.read().plus(FRESH).isBefore(now())) read(where, other || course == null);
    }

    private Instant now() {
        return context.trading().environment().clock().instant();
    }

    private void read(Listing where, boolean other) {
        if (loading && !other) return;
        loading = true;
        if (chart.candles().isEmpty()) chart.setPlaceholder("Kurse werden geladen …");
        LocalDate from = LocalDate.ofInstant(now(), ZoneId.systemDefault()).minusDays(PAST);
        reading.run(() -> context.trading().data().bars(where, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).candles(), days -> {
            loading = false;
            boolean empty = chart.candles().isEmpty();
            Course course = new Course(days, now());
            known.put(where.id().value(), course);
            chart.setPlaceholder(noPrices());
            fill(course, empty);
        }, failure -> {
            loading = false;
            chart.setPlaceholder(noPrices());
        });
    }

    private String noPrices() {
        return Offline.is(context.connection()) ? Offline.after("Tageskurse") : NO_PRICES;
    }

    private void fill(Course course, boolean frame) {
        List<Candle> days = course.days();
        BigDecimal price = sameMoney() ? held.range().now() : null;
        // The running day goes along with the price.
        if (price != null && !days.isEmpty() && price.compareTo(days.getLast().close()) != 0) {
            Candle day = days.getLast();
            days = new ArrayList<>(days);
            days.set(days.size() - 1, new Candle(day.time(), day.open(), day.high().max(price), day.low().min(price), price, day.volume()));
        }
        chart.setCandles(days);
        mark();
        if (frame) frame();
    }

    /** Whether the prices of the range are those of this chart. */
    private boolean sameMoney() {
        return held != null && venue != null && (held.range().currency().isBlank() || held.range().currency().equalsIgnoreCase(venue.currency()));
    }

    // ── The lines ───────────────────────────────────────────────

    private void mark() {
        if (held == null || about == null || chart.candles().isEmpty()) {
            chart.setPriceLines(List.of());
            return;
        }
        PositionRange range = held.range();
        BigDecimal stop = sameMoney() && range.stop() != null ? range.stop().price() : null, target = sameMoney() && range.target() != null ? range.target().price() : null;
        BigDecimal entry = sameMoney() ? range.entry() : null;
        List<PriceLines.Shown> all = new ArrayList<>();
        Set<BigDecimal> drawn = new HashSet<>();
        // Two parts of the program may mark the same price; the first that lets itself be moved stands for both.
        List<PriceLines.Shown> shared = new ArrayList<>(lines == null ? List.of() : lines.lines(about, venue));
        shared.sort(Comparator.comparing(shown -> !shown.line().movable()));
        for (PriceLines.Shown shown : shared) {
            PriceLines.Line line = shown.line();
            // Of the products on the share only the one that is held, so none has to say which it is.
            boolean product = shown.source() instanceof ProductLines;
            if (product && !ProductLines.about(line, held.position().instrument())) continue;
            if (!drawn.add(line.price().stripTrailingZeros())) continue;
            boolean isStop = same(line.price(), stop), isTarget = same(line.price(), target);
            String label = isStop ? "Stopp" : isTarget ? "Ziel" : product ? line.label().substring(line.label().indexOf(": ") + 1).strip() : line.label();
            all.add(new PriceLines.Shown(shown.source(), new PriceLines.Line(line.id(), isStop ? PriceLines.Kind.STOP : isTarget ? PriceLines.Kind.TARGET : line.kind(),
                    line.price(), label, line.movable())));
        }
        own(all, drawn, STOP, PriceLines.Kind.STOP, stop, "Stopp");
        own(all, drawn, TARGET, PriceLines.Kind.TARGET, target, "Ziel");
        own(all, drawn, ENTRY, PriceLines.Kind.ENTRY, entry, "Kauf");
        chart.setPriceLines(all);
        double now = chart.candles().getLast().close().doubleValue();
        chart.includePrices(all.stream().mapToDouble(shown -> shown.line().price().doubleValue()).filter(price -> Math.abs(price / now - 1) < FAR).toArray());
    }

    private void own(List<PriceLines.Shown> all, Set<BigDecimal> drawn, String id, PriceLines.Kind kind, BigDecimal price, String name) {
        if (price != null && drawn.add(price.stripTrailingZeros())) all.add(new PriceLines.Shown(own, new PriceLines.Line(id, kind, price, name, false)));
    }

    private static boolean same(BigDecimal one, BigDecimal other) {
        return one != null && other != null && one.compareTo(other) == 0;
    }

    // ── What is in the picture ──────────────────────────────────

    /** As many days as there is room for, and a little to the right for the prices to come. */
    private void frame() {
        if (chart.candles().isEmpty() || getWidth() <= PRICES) return;
        slots = (int) Math.max(LEAST_DAYS, Math.min(MOST_DAYS, (getWidth() - PRICES) / DAY_WIDTH));
        first = chart.candles().size() - (slots - AHEAD);
        chart.showWindow(first, slots);
    }

    /** Whether the user has moved or zoomed the picture. */
    private boolean moved() {
        return slots > 0 && (chart.visibleSlots() != slots || chart.firstVisible() != Math.max(0, first));
    }

    CandleChart chart() {
        return chart;
    }

    /** The marked prices, for an advisor to name and to point at. */
    Presentable presentation() {
        return marks;
    }

    private final class Marks implements Presentable {
        @Override public String heading() {
            return "Marken im Chart der Position";
        }

        @Override public List<Item> items() {
            return chart.priceLines().stream().map(PriceLines.Shown::line)
                    .map(line -> new Item(line.id(), (line.label().isBlank() ? "Marke" : line.label()) + " bei " + TradingText.price(line.price()))).toList();
        }

        @Override public Optional<Spot> show(String id) {
            if (chart.priceLines().stream().noneMatch(shown -> shown.line().id().equals(id))) return Optional.empty();
            return Optional.of(new Spot(chart, () -> area(id)));
        }

        private Bounds area(String id) {
            return chart.priceLineTag(id);
        }

        @Override public void release() {
        }

        @Override public boolean loading() {
            return loading;
        }
    }

    @Override public void close() {
        reading.close();
        changes.close();
        theme.close();
        login.close();
    }
}
