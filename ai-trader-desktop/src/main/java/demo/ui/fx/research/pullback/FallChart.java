package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingShape;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCase;
import com.aresstack.aitrader.domain.pullback.PullbackDay;
import com.aresstack.aitrader.domain.pullback.PullbackPlan;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * The daily prices around a fall: the fall itself shaded, the days of the reports by the numbers they have in the
 * list of reasons, the average of 200 days, and where an entry and a stop would lie.
 */
final class FallChart extends StackPane implements AutoCloseable {
    /** More candles than this are only a blur, so the price is drawn as a line. */
    private static final int MOST_CANDLES = 330;
    /** Trading days shown for a short, a medium and a long fall. */
    private static final int SHORT = 66, MEDIUM = 126, LONG = 265;
    private static final int BEFORE = 10;
    private static final int AVERAGE = 200;
    /** Room for the names of the lines and for the prices on the axis, in pixels. */
    private static final double LABELS = 112, AXIS = 82;
    /** Share of the height that stays free above the highest candle. */
    private static final double HEAD = 0.1;
    private static final LocalTime AMERICAN_CLOSE = LocalTime.of(16, 0), EUROPEAN_CLOSE = LocalTime.of(17, 30);
    private static final String FALL = "fall", ZONE = "zone", NUMBER = "report-";

    /** Where a report stands in the picture. */
    record Placed(int number, CauseReport report, int candle, double high, int level) {
    }

    private final CandleChart chart = new CandleChart();
    private final FallTool marks = new FallTool();
    private final Subscription theme;
    private final Tooltip tip = PullbackUi.tip("");
    private final ZoneId zone = ZoneId.systemDefault();
    private final Items items = new Items();
    private List<Candle> candles = List.of();
    private PullbackCase shown;
    private List<Placed> placed = List.of();
    private String view = "";
    private int first, slots;
    private double fittedTo;
    private IntConsumer onReport = number -> { };
    private IntFunction<String> naming = number -> "";
    private boolean tipped;

    FallChart() {
        setId("pullback-chart");
        chart.setId("pullback-chart-canvas");
        chart.setShowVolume(false);
        // The line with open, high, low and close says nothing here; the picture gets its room.
        chart.setOnReadout(readout -> { });
        chart.setPeriod(AggregationPeriod.ONE_DAY);
        chart.setDark(ThemeManager.get().dark());
        chart.drawings().tools().register(marks);
        // Nothing here can be moved or deleted: whatever the keyboard did to a mark is undone.
        chart.drawings().setOnChange(changed -> draw());
        theme = ThemeManager.get().onChange(changed -> {
            chart.setDark(changed.dark());
            draw();
        });
        chart.setOnTimeView(now -> {
            ChartStyle style = now.count() > MOST_CANDLES ? ChartStyle.LINE : ChartStyle.CANDLESTICK;
            if (chart.style() != style) Platform.runLater(() -> chart.setStyle(style));
        });
        addEventFilter(MouseEvent.ANY, event -> {
            marks.out(true);
            // Also when the chart keeps the event for itself.
            Platform.runLater(() -> marks.out(false));
        });
        addEventHandler(MouseEvent.ANY, event -> marks.out(false));
        addEventHandler(MouseEvent.MOUSE_MOVED, event -> point(at(event.getX(), event.getY()).orElse(null)));
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> point(null));
        addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.isStillSincePress()) at(event.getX(), event.getY()).ifPresent(report -> onReport.accept(report.number()));
        });
        tip.setShowDelay(javafx.util.Duration.millis(120));
        widthProperty().addListener(observable -> {
            if (Math.abs(getWidth() - fittedTo) > 30 && untouched()) showAll();
        });
        setMinSize(160, 130);
        setPrefHeight(230);
        getChildren().add(chart);
    }

    /** Called with the number of a report the user clicks in the picture. */
    void setOnReport(IntConsumer listener) {
        onReport = listener;
    }

    /** What stands in the tooltip of a number. */
    void setNaming(IntFunction<String> names) {
        naming = names;
    }

    /** A stock whose prices are not there yet. */
    void clear(String placeholder) {
        shown = null;
        candles = List.of();
        placed = List.of();
        view = "";
        chart.setCandles(List.of());
        chart.setIndicators(List.of());
        chart.setPriceLines(List.of());
        chart.setPlaceholder(placeholder);
        draw();
    }

    /** @param reports the reports in the order of their numbers, beginning with 1 */
    void show(PullbackCase found, List<CauseReport> reports) {
        PullbackCase before = shown;
        shown = found;
        if (before == null || !before.days().equals(found.days())) {
            boolean another = before == null || !before.pullback().isin().equals(found.pullback().isin());
            candles = found.days().stream().map(this::candle).toList();
            if (another) chart.setCandles(List.of());
            chart.setPlaceholder("Keine Tageskurse vorhanden.");
            chart.setCandles(candles);
            chart.setIndicators(average(found.days()));
        }
        placed = place(found, reports);
        PullbackPlan plan = found.plan();
        chart.setPriceLines(plan == null || found.pullback().noLoss() ? List.of() : lines(plan));
        draw();
        String wanted = found.pullback().isin() + "/" + found.pullback().span().id();
        // Another price of the same fall leaves the picture as the user has it.
        if (!wanted.equals(view)) {
            view = wanted;
            showAll();
        }
    }

    private Candle candle(PullbackDay day) {
        // Noon, so that every time zone reads the same day off it.
        Instant time = day.day().atTime(12, 0).atZone(zone).toInstant();
        return new Candle(time, BigDecimal.valueOf(day.open()), BigDecimal.valueOf(day.high()), BigDecimal.valueOf(day.low()), BigDecimal.valueOf(day.close()),
                BigDecimal.valueOf(Math.max(0, day.volume())));
    }

    private static List<IndicatorResult> average(List<PullbackDay> days) {
        double[] values = days.stream().mapToDouble(PullbackDay::average200).toArray();
        int warmUp = 0;
        while (warmUp < values.length && Double.isNaN(values[warmUp])) warmUp++;
        if (warmUp == values.length) return List.of();
        IndicatorSpec spec = IndicatorSpec.of(IndicatorType.SMA).with("period", AVERAGE);
        return List.of(new IndicatorResult(spec, List.of(new IndicatorLine("value", spec.label(), values, IndicatorLine.Style.LINE)), warmUp));
    }

    private static List<PriceLines.Shown> lines(PullbackPlan plan) {
        PriceLines.Source source = (instrument, listing) -> List.of();
        List<PriceLines.Shown> lines = new ArrayList<>();
        lines.add(new PriceLines.Shown(source, new PriceLines.Line("stop", PriceLines.Kind.STOP, price(plan.stop()), "Stopp", false)));
        if (plan.trigger() > plan.entryHigh()) lines.add(new PriceLines.Shown(source, new PriceLines.Line("trigger", PriceLines.Kind.IDEA, price(plan.trigger()), "Warten bis " + PullbackText.price(plan.trigger()), false)));
        return lines;
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(Math.abs(value) >= 1 ? 2 : 4, RoundingMode.HALF_UP);
    }

    // ---- the reports in time

    /** Every report at the day whose price could react to it: what comes after the close belongs to the next trading day. */
    static List<Placed> place(PullbackCase found, List<CauseReport> reports) {
        List<Placed> places = new ArrayList<>();
        Map<Integer, Integer> stacked = new LinkedHashMap<>();
        List<PullbackDay> days = found.days();
        for (int i = 0; i < reports.size(); i++) {
            int candle = reacting(days, reports.get(i), found.pullback().stock().market());
            if (candle < 0) continue;
            int level = stacked.merge(candle, 1, Integer::sum) - 1;
            places.add(new Placed(i + 1, reports.get(i), candle, days.get(candle).high(), level));
        }
        return places;
    }

    static int reacting(List<PullbackDay> days, CauseReport report, String market) {
        if (days.isEmpty()) return -1;
        LocalDate day = report.day();
        if (report.at() != null) {
            boolean american = market.equals(HomeMarket.US.id());
            ZonedDateTime there = report.at().atZone((american ? HomeMarket.US : HomeMarket.GERMANY).zone());
            day = there.toLocalTime().isBefore(american ? AMERICAN_CLOSE : EUROPEAN_CLOSE) ? there.toLocalDate() : there.toLocalDate().plusDays(1);
        } else if (report.phase() == com.aresstack.aitrader.domain.events.MarketPhase.AFTER_CLOSE) {
            day = day.plusDays(1);
        }
        if (day.isBefore(days.getFirst().day())) return -1;
        for (int i = 0; i < days.size(); i++) if (!days.get(i).day().isBefore(day)) return i;
        return days.size() - 1;
    }

    private Optional<Placed> at(double x, double y) {
        ChartProjection place = placed.isEmpty() ? null : chart.projection();
        if (place == null) return Optional.empty();
        return placed.stream().filter(report -> {
            DrawingShape.Point centre = FallTool.place(report.candle(), report.high(), report.level(), place);
            return Math.hypot(centre.x() - x, centre.y() - y) <= FallTool.DISC + 2;
        }).findFirst();
    }

    private void point(Placed report) {
        setCursor(report == null ? null : javafx.scene.Cursor.HAND);
        String text = report == null ? "" : naming.apply(report.number());
        boolean wanted = !text.isBlank();
        if (wanted) tip.setText(text);
        if (wanted == tipped) return;
        tipped = wanted;
        if (wanted) Tooltip.install(this, tip);
        else Tooltip.uninstall(this, tip);
    }

    // ---- drawing

    private void draw() {
        marks.clear();
        List<Drawing> drawings = new ArrayList<>();
        if (shown != null && !candles.isEmpty()) {
            boolean dark = ThemeManager.get().dark();
            Pullback pullback = shown.pullback();
            int from = index(pullback.drop().since()), to = index(pullback.drop().until());
            // Red belongs to losses; a paid dividend is none.
            String colour = pullback.noLoss() || pullback.drop().percent() >= 0 ? "" : dark ? "#e06464" : "#d7433d";
            put(drawings, FALL, FallTool.fall(from, to, pullback.drop().before(), pullback.drop().price(), PullbackText.percent(pullback.drop().percent()),
                    placed.stream().collect(java.util.stream.Collectors.toMap(Placed::candle, report -> 1, Integer::sum))), colour);
            PullbackPlan plan = shown.plan();
            if (plan != null && !pullback.noLoss()) put(drawings, ZONE, FallTool.band(to, plan.entryLow(), plan.entryHigh(), pullback.drop().price(), "Einstieg"), dark ? "#6fa8dc" : "#2f6ea8");
            for (Placed report : placed) put(drawings, NUMBER + report.number(), FallTool.number(report.candle(), report.high(), report.level(), String.valueOf(report.number())), "");
        }
        chart.drawings().setDrawings(drawings);
        chart.refresh();
    }

    private void put(List<Drawing> drawings, String id, FallTool.Mark mark, String colour) {
        marks.put(id, mark);
        // The anchor only has to exist; the mark itself knows where it lies.
        drawings.add(new Drawing(id, FallTool.ID, List.of(new ChartPoint(candles.getFirst().time(), 1)), new DrawingStyle(colour, 1.2, null), null));
    }

    private int index(LocalDate day) {
        List<PullbackDay> days = shown.days();
        int found = 0;
        for (int i = 0; i < days.size() && !days.get(i).day().isAfter(day); i++) found = i;
        return found;
    }

    /** The fall with what came before it. */
    void showAll() {
        if (shown == null || candles.isEmpty()) return;
        PullbackSpan span = shown.pullback().span();
        int wanted = span == PullbackSpan.HIGH ? LONG : span == PullbackSpan.MONTH ? MEDIUM : SHORT;
        first = Math.max(0, Math.min(candles.size() - wanted, index(shown.pullback().drop().since()) - BEFORE));
        int count = candles.size() - first;
        makeRoom();
        // The names of the lines stand beside the newest candle, not on it.
        double room = getWidth() - AXIS, share = shown.plan() == null || shown.pullback().noLoss() || room <= 0 ? 0 : Math.min(0.4, LABELS / room);
        slots = Math.max(count + 4, (int) Math.ceil(count / (1 - share)));
        chart.showWindow(first, slots);
        chart.setPriceAutomatic(true);
        fittedTo = getWidth();
    }

    /** The prices the plan names are always in the picture, and above the highest candle the name of the average has its line. */
    private void makeRoom() {
        PullbackPlan plan = shown.pullback().noLoss() ? null : shown.plan();
        List<Double> prices = new ArrayList<>(plan == null ? List.of() : List.of(plan.stop(), plan.entryLow(), plan.trigger()));
        List<PullbackDay> days = shown.days().subList(first, shown.days().size());
        double high = Math.max(days.stream().mapToDouble(PullbackDay::high).max().orElse(0), prices.stream().mapToDouble(Double::doubleValue).max().orElse(0));
        double low = Math.min(days.stream().mapToDouble(PullbackDay::low).min().orElse(0), prices.stream().mapToDouble(Double::doubleValue).min().orElse(Double.MAX_VALUE));
        prices.add(high + (high - low) * HEAD);
        chart.includePrices(prices.stream().mapToDouble(Double::doubleValue).toArray());
    }

    /** Whether the picture is still the one shown at first, so that a wider window may show it anew. */
    private boolean untouched() {
        return chart.firstVisible() == first && chart.visibleSlots() == slots;
    }

    /** Price at a height of the picture; empty where there is none. */
    Optional<BigDecimal> priceAt(double y) {
        ChartProjection place = chart.projection();
        if (place == null || y < place.top() || y > place.bottom()) return Optional.empty();
        double price = place.price(y);
        return price > 0 ? Optional.of(price(price)) : Optional.empty();
    }

    CandleChart chart() {
        return chart;
    }

    List<Placed> placed() {
        return placed;
    }

    /** What an advisor can name and point at in this picture. */
    Presentable presentation() {
        return items;
    }

    private final class Items implements Presentable {
        private static final double AROUND = 14;

        @Override public String heading() {
            return "Im Chart markiert";
        }

        @Override public List<Item> items() {
            if (shown == null) return List.of();
            Pullback pullback = shown.pullback();
            List<Item> found = new ArrayList<>();
            found.add(new Item(FALL, "Rückgang " + PullbackText.percent(pullback.drop().percent()) + " " + PullbackText.way(pullback.drop(), pullback.stock().currency())
                    + ", " + PullbackText.day(pullback.drop().since()) + " bis " + PullbackText.day(pullback.drop().until())));
            PullbackPlan plan = shown.plan();
            if (plan != null && !pullback.noLoss()) {
                found.add(new Item(ZONE, "Einstiegszone " + PullbackText.price(plan.entryLow()) + " bis " + PullbackText.price(plan.entryHigh(), pullback.stock().currency())));
                found.add(new Item("stop", "Stopp " + PullbackText.price(plan.stop(), pullback.stock().currency())));
            }
            for (Placed report : placed) found.add(new Item(NUMBER + report.number(), "Meldung " + report.number() + ": " + naming.apply(report.number()).replace('\n', ' ')));
            return found;
        }

        @Override public Optional<Spot> show(String id) {
            if (shown == null) return Optional.empty();
            showAll();
            Pullback pullback = shown.pullback();
            PullbackPlan plan = shown.plan();
            if (id.equals(FALL)) return Optional.of(new Spot(chart, () -> area(index(pullback.drop().since()), index(pullback.drop().until()), pullback.drop().before(), pullback.drop().price())));
            if (id.equals(ZONE) && plan != null) return Optional.of(new Spot(chart, () -> area(index(pullback.drop().until()), candles.size() + 3, plan.entryHigh(), plan.entryLow())));
            if (id.equals("stop") && plan != null) return Optional.of(new Spot(chart, () -> area(index(pullback.drop().until()), candles.size() + 3, plan.stop(), plan.stop())));
            return placed.stream().filter(report -> id.equals(NUMBER + report.number())).findFirst().map(report -> new Spot(chart, () -> {
                ChartProjection place = chart.projection();
                if (place == null) return null;
                DrawingShape.Point at = FallTool.place(report.candle(), report.high(), report.level(), place);
                return new BoundingBox(at.x() - AROUND, at.y() - AROUND, 2 * AROUND, 2 * AROUND);
            }));
        }

        /** Around a stretch of days and prices, in the coordinates of the chart; null while it is not drawn. */
        private Bounds area(int from, int to, double top, double bottom) {
            ChartProjection place = chart.projection();
            if (place == null) return null;
            double left = place.xOfIndex(from) - AROUND, right = Math.min(place.right(), place.xOfIndex(to) + AROUND);
            double above = place.y(top) - AROUND, below = place.y(bottom) + AROUND;
            return new BoundingBox(left, above, Math.max(1, right - left), Math.max(1, below - above));
        }

        @Override public void release() {
            chart.refresh();
        }
    }

    @Override public void close() {
        theme.close();
    }
}
