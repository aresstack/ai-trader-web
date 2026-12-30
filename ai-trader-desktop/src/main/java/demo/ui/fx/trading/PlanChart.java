package demo.ui.fx.trading;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.plan.PlanBasis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.ChartPlot;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.theme.ThemeManager;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/**
 * The prices of a plan where they belong: entry, stop and target as lines to drag, and beside the last candle what
 * there is to win and to lose for as long as the position is held. The areas lie on a pane above the chart that the
 * mouse does not notice.
 */
final class PlanChart extends Pane implements AutoCloseable {
    static final String ENTRY = "entry", STOP = "stop", TARGET = "target", EVEN = "even";
    /** The chart keeps this much at its right edge for the prices. */
    private static final double PRICES = 64;
    private static final int LEAST_DAYS = 40, MOST_DAYS = 300;
    /** Prices further away than this part of the present one would press the candles flat. */
    private static final double FAR = 0.6;

    private final CandleChart chart = new CandleChart();
    private final Canvas cover = new Canvas();
    private final PriceLines.Source own = (instrument, listing) -> List.of();
    private final Runnable afterLayout = this::coverAgain;
    private final Subscription theme;
    private final Items items = new Items();
    private BiConsumer<String, BigDecimal> onMoved = (line, price) -> { };
    private BooleanSupplier loading = () -> false;
    private PlanBasis basis;
    private PlanLevels levels;
    private BigDecimal breakEven;
    private int held = 1;
    private boolean movable;
    private String pointed;
    private ChartPlot covered;
    private boolean uncovered = true;
    private int first, slots;

    PlanChart(String id) {
        setId(id);
        getStyleClass().add("plan-chart");
        cover.setMouseTransparent(true);
        cover.setManaged(false);
        chart.setId(id + "-canvas");
        chart.setPeriod(AggregationPeriod.ONE_DAY);
        chart.setShowVolume(false);
        // Open, high, low and close of a day say nothing about a plan; the picture gets their room.
        chart.setOnReadout(readout -> { });
        chart.setPlaceholder("");
        chart.setDark(ThemeManager.get().dark());
        chart.setOnPriceLineMoved((line, price) -> onMoved.accept(line.line().id(), price));
        theme = ThemeManager.get().onChange(changed -> {
            chart.setDark(changed.dark());
            repaint();
        });
        getChildren().addAll(chart, cover);
        chart.setMinSize(0, 0);
        setMinSize(120, 120);
        chart.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getClickCount() == 2) frame();
        });
        sceneProperty().addListener((observable, before, now) -> {
            if (before != null) before.removePostLayoutPulseListener(afterLayout);
            if (now != null) now.addPostLayoutPulseListener(afterLayout);
        });
    }

    /** Hears which line was let go at which price; whoever hears it answers with {@link #prices}. */
    void setOnMoved(BiConsumer<String, BigDecimal> handler) {
        onMoved = handler;
    }

    /** @param reading whether the picture is still about to change */
    void setLoading(BooleanSupplier reading) {
        loading = reading;
    }

    /** The course of another security, or the same one with a newer price. */
    void course(PlanBasis now) {
        boolean other = basis == null || now == null || !basis.share().equals(now.share()) || !basis.listing().equals(now.listing());
        boolean moved = !other && moved();
        basis = now;
        if (now == null) {
            levels = null;
            chart.setPriceLines(List.of());
        }
        if (other) chart.setCandles(List.of());
        chart.setCandles(now == null ? List.of() : now.candles());
        if (!moved) frame();
        repaint();
    }

    void placeholder(String text) {
        chart.setPlaceholder(text);
    }

    /**
     * @param prices  {@code null} while there are none
     * @param even    price of the share from which on the plan wins, or {@code null}
     * @param days    trading days the position is held
     * @param canMove whether the lines may be dragged
     */
    void prices(PlanLevels prices, BigDecimal even, int days, boolean canMove) {
        boolean longer = held != days;
        levels = prices;
        breakEven = even;
        held = Math.max(1, days);
        movable = canMove;
        List<PriceLines.Shown> lines = new ArrayList<>();
        if (prices != null) {
            lines.add(line(ENTRY, PriceLines.Kind.ENTRY, prices.entry(), "Einstieg"));
            lines.add(line(STOP, PriceLines.Kind.STOP, prices.stop(), "Stopp"));
            lines.add(line(TARGET, PriceLines.Kind.TARGET, prices.target(), "Ziel"));
            double now = basis == null || basis.price() == null ? prices.entry().doubleValue() : basis.price().doubleValue();
            chart.includePrices(lines.stream().mapToDouble(shown -> shown.line().price().doubleValue()).filter(price -> Math.abs(price / now - 1) < FAR).toArray());
        } else {
            chart.includePrices();
        }
        chart.setPriceLines(lines);
        if (longer && !moved()) frame();
        repaint();
    }

    private PriceLines.Shown line(String id, PriceLines.Kind kind, BigDecimal price, String name) {
        return new PriceLines.Shown(own, new PriceLines.Line(id, kind, price, name, movable));
    }

    /** As many days of the past as the picture has room for, and the days to come beside them. */
    private void frame() {
        if (basis == null || basis.candles().isEmpty() || getWidth() <= PRICES) return;
        double perDay = held <= 10 ? 9 : held <= 45 ? 6.5 : 4;
        int days = (int) Math.max(LEAST_DAYS, Math.min(MOST_DAYS, (getWidth() - PRICES) / perDay));
        int room = Math.min(Math.max(held + 2, days / 8), days / 3);
        slots = days;
        first = basis.candles().size() - (days - room);
        chart.showWindow(first, slots);
        repaint();
    }

    /** Whether the user has moved or zoomed the picture. */
    private boolean moved() {
        return slots > 0 && (chart.visibleSlots() != slots || chart.firstVisible() != Math.max(0, first));
    }

    @Override protected void layoutChildren() {
        boolean wider = Math.abs(chart.getWidth() - getWidth()) > 0.5;
        boolean follow = wider && basis != null && (chart.getWidth() <= 0 || !moved());
        chart.resizeRelocate(0, 0, getWidth(), getHeight());
        if (cover.getWidth() != getWidth() || cover.getHeight() != getHeight()) {
            cover.setWidth(getWidth());
            cover.setHeight(getHeight());
            uncovered = true;
        }
        if (follow) frame();
    }

    private void repaint() {
        uncovered = true;
        requestLayout();
    }

    // ---- what lies above the chart

    /** Follows the chart: it has just painted, or not, and what lies above has to fit in the same frame. */
    private void coverAgain() {
        ChartPlot plot = basis == null || levels == null ? null : chart.plotted();
        if (!uncovered && Objects.equals(plot, covered)) return;
        covered = plot;
        uncovered = false;
        GraphicsContext graphics = cover.getGraphicsContext2D();
        graphics.clearRect(0, 0, cover.getWidth(), cover.getHeight());
        if (plot == null) return;
        graphics.save();
        graphics.beginPath();
        graphics.rect(plot.left(), plot.top(), plot.right() - plot.left(), plot.priceBottom() - plot.top());
        graphics.clip();
        paint(graphics, plot);
        graphics.restore();
    }

    private void paint(GraphicsContext graphics, ChartPlot plot) {
        double from = plot.x(basis.candles().size() - 1) + plot.step() / 2;
        double to = Math.min(plot.right(), from + held * plot.step());
        double entry = plot.y(levels.entry().doubleValue()), stop = plot.y(levels.stop().doubleValue()), target = plot.y(levels.target().doubleValue());
        if (to <= from) return;
        graphics.setFill(tint(plot, true, TARGET.equals(pointed)));
        graphics.fillRect(from, target, to - from, entry - target);
        graphics.setFill(tint(plot, false, STOP.equals(pointed)));
        graphics.fillRect(from, entry, to - from, stop - entry);
        if (breakEven != null && breakEven.compareTo(levels.entry()) > 0 && breakEven.compareTo(levels.target()) < 0) {
            double even = ChartPlot.snap(plot.y(breakEven.doubleValue()));
            graphics.setStroke(plot.colours().text().deriveColor(0, 1, 1, EVEN.equals(pointed) ? 1 : 0.55));
            graphics.setLineWidth(EVEN.equals(pointed) ? 2 : 1);
            graphics.setLineDashes(2, 3);
            graphics.strokeLine(from, even, to, even);
            graphics.setLineDashes((double[]) null);
        }
        double bought = levels.entry().doubleValue(), even = breakEven == null ? Double.NaN : plot.y(breakEven.doubleValue());
        double upper = Math.max(target, plot.top()), lower = Math.min(stop, plot.priceBottom());
        if (to - from < 48) return;
        size(graphics, plot, from, upper, entry, (levels.target().doubleValue() / bought - 1) * 100, even, upper + 10, entry - 10);
        size(graphics, plot, from, entry, lower, (levels.stop().doubleValue() / bought - 1) * 100, even, lower - 10, entry + 10);
    }

    /** How far it is, written into the area beside the line it is about, where no other line runs through it. */
    private static void size(GraphicsContext graphics, ChartPlot plot, double left, double top, double bottom, double percent, double line, double... places) {
        if (bottom - top < 18) return;
        for (double place : places) {
            if (Math.abs(place - line) < 9) continue;
            graphics.setFont(Font.font("System", 11));
            graphics.setTextBaseline(VPos.CENTER);
            graphics.setFill(plot.colours().text().deriveColor(0, 1, 1, 0.8));
            graphics.fillText(TradingText.signedPercent(percent), left + 6, place);
            graphics.setTextBaseline(VPos.BASELINE);
            return;
        }
    }

    /** The colours of the lines they reach to, as a wash. */
    private static Color tint(ChartPlot plot, boolean target, boolean strong) {
        Color colour = Color.web(target ? plot.dark() ? "#5fb3c9" : "#1f7f99" : plot.dark() ? "#d98a5b" : "#b3591f");
        return colour.deriveColor(0, 1, 1, (plot.dark() ? 0.17 : 0.13) * (strong ? 2 : 1));
    }

    CandleChart chart() {
        return chart;
    }

    /** The prices in the picture, for an advisor to name and to point at. */
    Presentable presentation() {
        return items;
    }

    private final class Items implements Presentable {
        @Override public String heading() {
            return "Preise des Plans im Chart";
        }

        @Override public List<Item> items() {
            if (levels == null) return List.of();
            List<Item> found = new ArrayList<>();
            double entry = levels.entry().doubleValue();
            found.add(new Item(ENTRY, "Einstieg bei " + TradingText.price(levels.entry())));
            found.add(new Item(STOP, "Stopp bei " + TradingText.price(levels.stop()) + " (" + TradingText.signedPercent((levels.stop().doubleValue() / entry - 1) * 100) + ")"));
            found.add(new Item(TARGET, "Ziel bei " + TradingText.price(levels.target()) + " (" + TradingText.signedPercent((levels.target().doubleValue() / entry - 1) * 100) + ")"));
            if (breakEven != null) found.add(new Item(EVEN, "Gewinnschwelle bei " + TradingText.price(breakEven)));
            return found;
        }

        @Override public Optional<Spot> show(String id) {
            BigDecimal price = levels == null ? null : switch (id) {
                case ENTRY -> levels.entry();
                case STOP -> levels.stop();
                case TARGET -> levels.target();
                case EVEN -> breakEven;
                default -> null;
            };
            if (price == null) return Optional.empty();
            pointed = id;
            frame();
            return Optional.of(new Spot(chart, () -> area(id, price)));
        }

        private Bounds area(String id, BigDecimal price) {
            Bounds tag = chart.priceLineTag(id);
            if (tag != null) return tag;
            ChartPlot plot = chart.plotted();
            if (plot == null || basis == null) return null;
            double from = plot.x(basis.candles().size() - 1);
            return new BoundingBox(from, plot.y(price.doubleValue()) - 8, Math.max(20, plot.right() - from), 16);
        }

        @Override public void release() {
            pointed = null;
            repaint();
        }

        @Override public boolean loading() {
            return loading.getAsBoolean();
        }
    }

    @Override public void close() {
        theme.close();
    }
}
