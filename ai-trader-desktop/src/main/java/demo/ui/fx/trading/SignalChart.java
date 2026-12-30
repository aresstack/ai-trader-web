package demo.ui.fx.trading;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.drawing.LineDash;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.chart.ChartPlot;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntConsumer;

/**
 * The past of one security with what a strategy did in it: every purchase as a line to its sale,
 * green or red by what came of it, and the signals as the hollow diamonds they are in the big chart.
 * Far out the price is a line, close up it is candles.
 */
final class SignalChart extends StackPane implements AutoCloseable {
    /** More candles than this are only a blur, so the price is drawn as a line. */
    private static final int MOST_CANDLES = 330;
    /** Days shown before and after a purchase that was picked. */
    private static final int AROUND = 25;
    /** So many purchases an advisor gets named at once; it finds the older ones by their day. */
    private static final int MOST_NAMED = 30;
    private static final String PURCHASE = "purchase-";
    private static final double AIR = 14;

    private final CandleChart chart = new CandleChart();
    private final PurchaseTool purchases = new PurchaseTool();
    private final Subscription theme;
    private List<Candle> candles = List.of();
    private int from;
    private List<ReviewTrade> trades = List.of();
    private int picked = -1;
    private IntConsumer onPicked = index -> { };

    SignalChart(String id) {
        setId(id);
        chart.setId(id + "-canvas");
        chart.setShowVolume(false);
        // The line with open, high, low and close says nothing here; the picture gets its room.
        chart.setOnReadout(readout -> { });
        chart.setPeriod(AggregationPeriod.ONE_DAY);
        chart.setDark(ThemeManager.get().dark());
        chart.drawings().tools().register(purchases);
        // Nothing here can be moved or deleted: whatever the keyboard or the mouse did to a line is undone.
        chart.drawings().setOnChange(changed -> draw());
        theme = ThemeManager.get().onChange(changed -> {
            chart.setDark(changed.dark());
            draw();
        });
        chart.setOnTimeView(view -> {
            ChartStyle style = view.count() > MOST_CANDLES ? ChartStyle.LINE : ChartStyle.CANDLESTICK;
            if (chart.style() != style) Platform.runLater(() -> chart.setStyle(style));
        });
        addEventHandler(MouseEvent.MOUSE_RELEASED, event -> pickedByMouse());
        setMinSize(120, 90);
        getChildren().add(chart);
    }

    /** Another series, seen from the candle {@code first} to the end; a list that is the same keeps the view. */
    void show(List<Candle> series, int first) {
        boolean same = series.equals(candles) && first == from;
        candles = List.copyOf(series);
        from = first;
        if (same) return;
        if (!candles.isEmpty()) chart.setCandles(List.of());
        chart.setCandles(candles);
        showAll();
    }

    void placeholder(String text) {
        chart.setPlaceholder(text);
    }

    void purchases(List<ReviewTrade> made) {
        trades = List.copyOf(made);
        picked = -1;
        draw();
    }

    void signals(List<CandleChart.SignalMark> marks) {
        chart.setSignalMarks(marks);
    }

    /** Called with the place of a purchase in the list when the user clicks its line, -1 when he clicks beside all of them. */
    void setOnPicked(IntConsumer listener) {
        onPicked = listener == null ? index -> { } : listener;
    }

    /** Mark a purchase and bring it into view close up; -1 shows the whole period again. */
    void pick(int index) {
        if (index == picked) return;
        picked = index;
        chart.drawings().select(index < 0 ? null : name(index));
        if (index < 0 || index >= trades.size()) {
            showAll();
            return;
        }
        ReviewTrade trade = trades.get(index);
        int start = place(trade.boughtAt()), end = trade.open() ? candles.size() - 1 : place(trade.soldAt());
        int slots = Math.max(end - start + 2 * AROUND, 3 * AROUND);
        chart.showWindow(Math.max(0, (start + end - slots) / 2), slots);
    }

    void showAll() {
        if (candles.isEmpty()) return;
        int shown = candles.size() - from;
        chart.showWindow(from, shown + Math.max(2, shown / 40));
    }

    private void draw() {
        purchases.clear();
        List<Drawing> lines = new ArrayList<>();
        for (int i = 0; i < trades.size(); i++) {
            ReviewTrade trade = trades.get(i);
            Instant end = trade.open() ? candles.isEmpty() ? trade.boughtAt() : candles.get(candles.size() - 1).time() : trade.soldAt();
            ChartPoint bought = new ChartPoint(trade.boughtAt(), trade.buyPrice().doubleValue());
            ChartPoint sold = new ChartPoint(end, trade.sellPrice().doubleValue());
            purchases.put(name(i), bought, sold, TradingText.signedPercent(trade.result()));
            lines.add(new Drawing(name(i), PurchaseTool.ID, List.of(bought, sold),
                    new DrawingStyle(colour(trade.won()), 1.8, trade.open() ? LineDash.DASHED : LineDash.SOLID), null));
        }
        chart.drawings().setDrawings(lines);
        chart.drawings().select(picked < 0 ? null : name(picked));
        chart.refresh();
    }

    /** The colours the chart itself uses for rising and falling. */
    private static String colour(boolean gain) {
        boolean dark = ThemeManager.get().dark();
        return gain ? dark ? "#35b88a" : "#1f9d61" : dark ? "#e06464" : "#d7433d";
    }

    private static String name(int index) {
        return PURCHASE + index;
    }

    private int place(Instant moment) {
        int found = 0;
        for (int i = 0; i < candles.size() && !candles.get(i).time().isAfter(moment); i++) found = i;
        return found;
    }

    /** The purchases for an advisor: each with its days, its prices and what came of it. Showing one marks it as a click on its line does. */
    Presentable presentation(ZoneId zone) {
        return new Presentable() {
            @Override public String heading() {
                return "Käufe im Chart, der neueste zuerst";
            }

            @Override public List<Item> items() {
                List<Item> items = all();
                return items.size() <= MOST_NAMED ? items : items.subList(0, MOST_NAMED);
            }

            @Override public List<Item> all() {
                List<Item> items = new ArrayList<>();
                for (int i = trades.size() - 1; i >= 0; i--) {
                    ReviewTrade trade = trades.get(i);
                    items.add(new Item(name(i), "Kauf " + StrategyWords.longDay(trade.boughtAt(), zone) + " zu " + TradingText.price(trade.buyPrice())
                            + (trade.open() ? ", läuft noch, " : ", Verkauf " + StrategyWords.longDay(trade.soldAt(), zone) + " zu " + TradingText.price(trade.sellPrice()) + ", ")
                            + TradingText.signedPercent(trade.result())));
                }
                return items;
            }

            @Override public Optional<Spot> show(String id) {
                int index = !id.startsWith(PURCHASE) ? -1 : Integer.parseInt(id.substring(PURCHASE.length()));
                if (index < 0 || index >= trades.size()) return Optional.empty();
                pick(index);
                onPicked.accept(index);
                ReviewTrade trade = trades.get(index);
                return Optional.of(new Spot(chart, () -> area(trade)));
            }

            @Override public void release() {
                pick(-1);
                onPicked.accept(-1);
            }
        };
    }

    /** Where the line of a purchase lies in the picture on screen, with some air around it; null while it is not in view. */
    private Bounds area(ReviewTrade trade) {
        ChartPlot plot = chart.plotted();
        if (plot == null || candles.isEmpty()) return null;
        double left = plot.x(place(trade.boughtAt())), right = plot.x(trade.open() ? candles.size() - 1 : place(trade.soldAt()));
        double one = plot.y(trade.buyPrice().doubleValue()), two = plot.y(trade.sellPrice().doubleValue());
        double x = Math.max(plot.left(), left - AIR), y = Math.max(plot.top(), Math.min(one, two) - AIR);
        double width = Math.min(plot.right(), right + AIR) - x, height = Math.min(plot.priceBottom(), Math.max(one, two) + AIR) - y;
        return width <= 0 || height <= 0 ? null : new BoundingBox(x, y, width, height);
    }

    private void pickedByMouse() {
        int index = chart.drawings().selected().map(line -> Integer.parseInt(line.id().substring(PURCHASE.length()))).orElse(-1);
        if (index == picked) return;
        picked = index;
        onPicked.accept(index);
    }

    CandleChart chart() {
        return chart;
    }

    @Override public void close() {
        theme.close();
    }
}
