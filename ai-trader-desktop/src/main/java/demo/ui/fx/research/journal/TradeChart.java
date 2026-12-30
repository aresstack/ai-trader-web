package demo.ui.fx.research.journal;

import com.aresstack.aitrader.analysis.drawing.ChartProjection;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.chart.TradeMarker;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.journal.JournalExecution;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.layout.StackPane;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The prices around a trade with every purchase and sale marked, and the stop and target it was planned with. */
final class TradeChart extends StackPane implements AutoCloseable {
    /** Candles left free on both sides, as a share of the trade itself, and at least so many. */
    private static final double AROUND = 0.6;
    private static final int LEAST = 12;
    private static final String STOP = "stop", TARGET = "target";

    private final DesktopContext context;
    private final CandleChart chart = new CandleChart();
    private final Subscription theme;
    private JournalTrade shown;
    private int asked;
    private boolean loading;
    private List<Candle> candles = List.of();

    TradeChart(DesktopContext context) {
        this.context = context;
        setId("journal-chart");
        chart.setId("journal-chart-canvas");
        chart.setShowVolume(false);
        chart.setOnReadout(readout -> { });
        chart.setMinSize(0, 0);
        chart.setDark(ThemeManager.get().dark());
        theme = ThemeManager.get().onChange(changed -> chart.setDark(changed.dark()));
        setMinSize(0, 130);
        setPrefHeight(210);
        getChildren().add(chart);
    }

    /** Shows a trade; the same one with a new note keeps the picture. */
    void show(JournalTrade trade, Instant now) {
        boolean same = shown != null && shown.id().equals(trade.id()) && shown.executions().equals(trade.executions());
        shown = trade;
        if (same) {
            marks();
            return;
        }
        candles = List.of();
        chart.setTradeMarkers(List.of());
        chart.setPriceLines(List.of());
        chart.setCandles(List.of());
        chart.setPlaceholder("Kurse werden geladen …");
        int mine = ++asked;
        loading = true;
        AggregationPeriod period = period(trade, now);
        context.worker().execute(() -> {
            List<Candle> loaded = load(trade, period, now);
            Platform.runLater(() -> {
                if (mine != asked) return;
                loading = false;
                candles = loaded;
                chart.setPeriod(period);
                chart.setPlaceholder("Für diese Zeit gibt es keine Kurse.");
                chart.setCandles(candles);
                marks();
                look();
            });
        });
    }

    /** Whether the prices of the present trade have arrived; for tests. */
    boolean filled() {
        return !candles.isEmpty();
    }

    CandleChart chart() {
        return chart;
    }

    /** Minutes for a trade within a day, hours for some days, else days. The bank keeps minutes for a few weeks only. */
    static AggregationPeriod period(JournalTrade trade, Instant now) {
        long hours = trade.held(now).toHours();
        long age = Duration.between(trade.opened(), now).toDays();
        if (!trade.timed() || age > 25 || hours > 24 * 5) return AggregationPeriod.ONE_DAY;
        return hours < 10 ? AggregationPeriod.FIVE_MINUTES : AggregationPeriod.THIRTY_MINUTES;
    }

    private List<Candle> load(JournalTrade trade, AggregationPeriod period, Instant now) {
        try {
            Instrument instrument = instrument(trade.instrument()).orElse(null);
            if (instrument == null) return List.of();
            List<Listing> venues = context.overview().listings(instrument);
            String currency = trade.first().currency();
            // A venue in the currency the trade was made in, else its prices would not lie on the candles.
            List<Listing> fitting = venues.stream().filter(listing -> listing.currency().equalsIgnoreCase(currency)).toList();
            Listing venue = context.listingPreference().choose(instrument, fitting.isEmpty() ? venues : fitting).orElse(null);
            if (venue == null) return List.of();
            Duration span = trade.held(now);
            boolean daily = period == AggregationPeriod.ONE_DAY;
            Duration before = daily ? max(Duration.ofDays(35), span) : max(Duration.ofDays(1), span);
            Instant from = trade.opened().minus(before), until = (trade.closed() ? trade.ended() : now).plus(before);
            List<Candle> all = context.overview().history(venue, new HistoryRequest(LocalDate.ofInstant(from, JournalUi.ZONE), period)).candles();
            return all.stream().filter(candle -> !candle.time().isBefore(from) && !candle.time().isAfter(until)).toList();
        } catch (RuntimeException unreachable) {
            return List.of();
        }
    }

    private static Duration max(Duration one, Duration other) {
        return one.compareTo(other) >= 0 ? one : other;
    }

    private Optional<Instrument> instrument(InstrumentRef paper) {
        if (!paper.instrumentId().isBlank()) {
            Optional<Instrument> known = context.overview().instrument(paper.instrumentId());
            if (known.isPresent()) return known;
        }
        return context.trading().data().instrument(paper);
    }

    private void marks() {
        List<TradeMarker> marks = new ArrayList<>();
        for (JournalExecution execution : shown.executions()) {
            int at = candle(execution.time());
            if (at >= 0 && execution.price() != null) marks.add(new TradeMarker(TradeMarker.Kind.EXECUTION,
                    execution.purchase() ? OrderDraft.Side.BUY : OrderDraft.Side.SELL, execution.price(), execution.quantity(), at, List.of(
                            new TradeActivity.Execution(null, "", "", execution.currency(), execution.purchase() ? OrderDraft.Side.BUY : OrderDraft.Side.SELL,
                                    execution.quantity(), execution.price(), execution.time(), null))));
        }
        chart.setTradeMarkers(marks);
        List<PriceLines.Shown> lines = new ArrayList<>();
        if (!candles.isEmpty()) {
            line(lines, STOP, PriceLines.Kind.STOP, shown.stop(), "Stopp");
            line(lines, TARGET, PriceLines.Kind.TARGET, shown.note().target(), "Ziel");
        }
        chart.setPriceLines(lines);
    }

    private static void line(List<PriceLines.Shown> lines, String id, PriceLines.Kind kind, BigDecimal price, String name) {
        if (price != null) lines.add(new PriceLines.Shown((instrument, listing) -> List.of(), new PriceLines.Line(id, kind, price, name, false)));
    }

    /** The candle a moment lies in; -1 before the first one. */
    private int candle(Instant time) {
        LocalDate day = LocalDate.ofInstant(time, JournalUi.ZONE);
        boolean daily = period(shown, time) == AggregationPeriod.ONE_DAY || candles.size() > 1
                && Duration.between(candles.get(0).time(), candles.get(1).time()).toHours() >= 20;
        int found = -1;
        for (int i = 0; i < candles.size(); i++) {
            Instant start = candles.get(i).time();
            if (daily ? LocalDate.ofInstant(start, JournalUi.ZONE).isAfter(day) : start.isAfter(time)) break;
            found = i;
        }
        return found;
    }

    private void look() {
        if (candles.isEmpty()) return;
        int from = Math.max(0, candle(shown.opened())), to = Math.max(from, candle(shown.closed() ? shown.ended() : candles.getLast().time()));
        int around = Math.max(LEAST, (int) Math.round((to - from) * AROUND));
        int first = Math.max(0, from - around);
        chart.showWindow(first, Math.min(candles.size() - 1, to + around) - first + 3);
    }

    // ── For an advisor ──────────────────────────────────────────

    /** The purchases and sales in the picture, its stop and its target, for an advisor to name and point at. */
    Presentable presentation() {
        return new Presentable() {
            @Override public String heading() {
                return shown == null ? "Chart des Trades" : "Im Chart des Trades mit " + shown.instrument().name();
            }

            @Override public List<Item> items() {
                if (shown == null || candles.isEmpty()) return List.of();
                List<Item> items = new ArrayList<>();
                for (int k = 0; k < shown.executions().size(); k++) {
                    JournalExecution done = shown.executions().get(k);
                    if (done.price() == null || candle(done.time()) < 0) continue;
                    items.add(new Item("trade-" + k, (done.purchase() ? "Kauf" : "Verkauf") + " von " + JournalUi.pieces(done.quantity()) + " zu "
                            + JournalUi.price(done.price(), done.currency()) + ", " + JournalUi.moment(done.time(), shown.timed())));
                }
                String currency = shown.first().currency();
                if (shown.stop() != null) items.add(new Item(STOP, "Stopp bei " + JournalUi.price(shown.stop(), currency)));
                if (shown.note().target() != null) items.add(new Item(TARGET, "Ziel bei " + JournalUi.price(shown.note().target(), currency)));
                return items;
            }

            @Override public Optional<Spot> show(String id) {
                if (items().stream().noneMatch(item -> item.id().equals(id))) return Optional.empty();
                look();
                if (id.equals(STOP) || id.equals(TARGET)) return Optional.of(new Spot(chart, () -> chart.priceLineTag(id)));
                JournalExecution done = shown.executions().get(Integer.parseInt(id.substring(id.indexOf('-') + 1)));
                return Optional.of(new Spot(chart, () -> area(candle(done.time()), done.price().doubleValue())));
            }

            @Override public void release() {
            }

            @Override public boolean loading() {
                return loading;
            }
        };
    }

    /** Around one marked trade; null while it is not in the picture. */
    private Bounds area(int candle, double price) {
        ChartProjection place = chart.projection();
        if (place == null || candle < 0) return null;
        double x = place.xOfIndex(candle), y = place.y(price);
        return new BoundingBox(x - 12, y - 14, 24, 28);
    }

    @Override public void close() {
        asked++;
        theme.close();
    }
}
