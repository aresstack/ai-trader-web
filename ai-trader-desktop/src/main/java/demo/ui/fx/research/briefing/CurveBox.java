package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.StockBriefing;
import com.aresstack.aitrader.application.chart.DayWindow;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The small chart in the head of the page with its period. Months and years come from the daily prices kept on this
 * computer, so they are there at once and without a connection; the running day needs the broker.
 */
final class CurveBox extends VBox implements AutoCloseable {
    /** The course of a day is asked for again after this time; in between the running price goes on with it. */
    private static final long FRESH_SECONDS = 300;
    /** With the first price of a new day the line of the day before is over; the new one is looked for this often. */
    private static final long NEW_DAY_SECONDS = 30;

    private record Kept(PriceCurve.Course course, Instant at) {
    }

    private final BriefingDesk desk;
    private final ZoneId zone;
    private final ChoiceMenu<CurvePeriod> period = new ChoiceMenu<>("Zeitraum");
    private final Label change = Bits.move(null);
    private final Label empty = Bits.text("", "small");
    private final PriceCurve curve;
    private final Map<String, Kept> kept = new HashMap<>();
    private VenueHours hours;
    private final ChangeListener<BriefingFiles.View> arranged;
    private final ChangeListener<ConnectionController.State> connected = (property, before, state) -> offer();
    private Listing listing;
    private StockBriefing briefing;
    private MarketDataSnapshot newest;
    private String loading = "";
    private boolean closed;

    CurveBox(BriefingDesk desk) {
        this.desk = desk;
        zone = desk.clock().getZone();
        curve = new PriceCurve(zone);
        getStyleClass().add("curve-box");
        period.setId("briefing-period");
        for (CurvePeriod each : CurvePeriod.values()) period.add(each, each.label());
        period.setWanted(CurvePeriod.named(desk.viewProperty().get().period()));
        period.setOnChosen(chosen -> {
            // The wish counts, also when something else is shown while it is not available.
            desk.choosePeriod(period.wanted().name());
            draw();
        });
        arranged = (property, before, view) -> {
            CurvePeriod wanted = CurvePeriod.named(view.period());
            if (wanted == period.wanted()) return;
            period.setWanted(wanted);
            draw();
        };
        desk.viewProperty().addListener(arranged);
        desk.context().connection().stateProperty().addListener(connected);
        change.setTooltip(Card.tip("Veränderung im gewählten Zeitraum"));
        HBox line = Bits.line(6, period, change);
        StackPane plot = new StackPane(curve, empty);
        VBox.setVgrow(plot, Priority.ALWAYS);
        plot.setMinSize(0, 0);
        getChildren().addAll(line, plot);
        setSpacing(2);
        offer();
    }

    private boolean online() {
        return desk.context().connection().state() == ConnectionController.State.CONNECTED;
    }

    /** Without a connection only what is kept on this computer can be chosen. */
    private void offer() {
        String reason = online() ? "" : "braucht die Verbindung zur comdirect";
        for (CurvePeriod each : CurvePeriod.values()) if (!each.daily()) period.setAvailable(each, online() || kept.containsKey(key(each)), each.label(), reason);
        draw();
    }

    /** @param next the listing the price in the head belongs to; null shows nothing */
    void follow(Listing next) {
        if (next == null ? listing == null : next.equals(listing)) return;
        listing = next;
        hours = VenueHours.of(null, next);
        newest = null;
        loading = "";
        offer();
    }

    void show(StockBriefing next) {
        briefing = next;
        draw();
    }

    /** The running price goes on with the line of the day. */
    void price(MarketDataSnapshot snapshot) {
        newest = snapshot;
        if (period.value() != null && !period.value().daily()) draw();
    }

    private String key(CurvePeriod wanted) {
        return listing == null ? "" : listing.id() + "|" + wanted;
    }

    private void draw() {
        CurvePeriod wanted = period.value();
        if (listing == null || wanted == null) {
            put(PriceCurve.Course.NONE, "");
            return;
        }
        if (wanted.daily() && home() && !briefing.bars().isEmpty()) {
            put(daily(briefing.bars(), wanted), "");
            return;
        }
        Kept known = kept.get(key(wanted));
        long good = wanted.daily() ? 6 * 3600 : wanted == CurvePeriod.DAY && known != null && over(known.course()) ? NEW_DAY_SECONDS : FRESH_SECONDS;
        boolean old = known == null || known.at().plusSeconds(good).isBefore(desk.clock().instant());
        if (old && online()) load(wanted);
        if (known != null) put(live(known.course(), wanted), "Kein Kurs in diesem Zeitraum");
        else if (!online()) put(PriceCurve.Course.NONE, "Braucht die Verbindung zur comdirect");
        else put(PriceCurve.Course.NONE, loading.isEmpty() ? "Kein Kurs in diesem Zeitraum" : "Wird geladen …");
    }

    private boolean home() {
        return briefing != null && briefing.subject().atHome() && listing.equals(briefing.subject().listing());
    }

    private void put(PriceCurve.Course course, String nothing) {
        // While something is on its way, what was there stays.
        curve.show(course);
        boolean drawn = course.points().size() > 1;
        empty.setText(drawn ? "" : nothing);
        Card.show(empty, !drawn);
        Bits.move(change, drawn ? course.change() : null);
        change.setVisible(drawn);
    }

    private PriceCurve.Course live(PriceCurve.Course course, CurvePeriod wanted) {
        if (newest == null || newest.last().isEmpty() || newest.last().get().time() == null || wanted == CurvePeriod.DAY && over(course)) return course;
        PriceCurve.Course measured = wanted != CurvePeriod.DAY || newest.previousClose().isEmpty() ? course
                : new PriceCurve.Course(course.points(), newest.previousClose().get().doubleValue(), course.currency(), false);
        MarketDataSnapshot.Quote last = newest.last().get();
        return wanted.daily() ? measured : measured.with(new PriceCurve.Point(last.time(), last.price().doubleValue()));
    }

    /** Whether the running price already belongs to a later trading day than this line. */
    private boolean over(PriceCurve.Course course) {
        if (newest == null || newest.last().isEmpty() || newest.last().get().time() == null || course.points().isEmpty()) return false;
        return hours.dateOf(newest.last().get().time()).isAfter(hours.dateOf(course.points().getLast().time()));
    }

    private PriceCurve.Course daily(List<DailyBar> bars, CurvePeriod wanted) {
        LocalDate from = wanted.from(briefing.today());
        List<PriceCurve.Point> points = new ArrayList<>();
        for (DailyBar bar : bars) if (!bar.session().isBefore(from)) points.add(new PriceCurve.Point(bar.session().atTime(LocalTime.NOON).atZone(zone).toInstant(), bar.close().doubleValue()));
        BigDecimal price = briefing.price();
        if (price != null && !points.isEmpty()) {
            LocalDate last = points.getLast().time().atZone(zone).toLocalDate(), today = briefing.today();
            PriceCurve.Point now = new PriceCurve.Point((last.isBefore(today) ? today : last).atTime(LocalTime.NOON).atZone(zone).toInstant(), price.doubleValue());
            boolean open = last.isBefore(today) && briefing.move().map(move -> move.session().equals(today)).orElse(false);
            if (open) points.add(now);
            else if (last.equals(today)) points.set(points.size() - 1, now);
        }
        return new PriceCurve.Course(points, null, briefing.currency(), true);
    }

    private void load(CurvePeriod wanted) {
        String key = key(wanted);
        if (key.equals(loading) || closed) return;
        loading = key;
        Listing target = listing;
        desk.context().worker().execute(() -> {
            PriceCurve.Course course = null;
            try {
                Instant now = desk.clock().instant();
                List<Candle> candles = wanted == CurvePeriod.DAY ? day(target, now) : read(target, wanted.range().request(now, zone, wanted.step()));
                course = course(candles, target, wanted);
            } catch (RuntimeException unavailable) {
                // The line stays as it was; the next look asks again.
            }
            PriceCurve.Course read = course;
            Platform.runLater(() -> {
                if (closed) return;
                if (read != null) kept.put(key, new Kept(read, desk.clock().instant()));
                if (!key.equals(loading)) return;
                loading = "";
                if (read != null) draw();
                else if (curve.course().points().size() < 2) put(PriceCurve.Course.NONE, "Gerade kein Kurs zu bekommen");
            });
        });
    }

    /** The running trading day of the venue; before it opens, on a weekend and on a holiday the last one, as in the chart window. */
    private List<Candle> day(Listing target, Instant now) {
        DayWindow window = DayWindow.of(VenueHours.of(null, target), now, CurvePeriod.DAY.step());
        List<Candle> candles = read(target, window.request());
        while (candles.size() < 2) {
            window = window.widened(candles).orElse(null);
            if (window == null) break;
            candles = window.cut(read(target, window.request()));
        }
        return candles;
    }

    private List<Candle> read(Listing target, HistoryRequest request) {
        return desk.context().overview().history(target, request).candles().stream()
                .filter(candle -> candle.time() != null && candle.close() != null && candle.close().signum() > 0).toList();
    }

    private static PriceCurve.Course course(List<Candle> candles, Listing target, CurvePeriod wanted) {
        List<PriceCurve.Point> points = candles.stream().map(candle -> new PriceCurve.Point(candle.time(), candle.close().doubleValue())).toList();
        return new PriceCurve.Course(wanted.cut(points, VenueHours.of(null, target)), null, target.currency(), wanted.daily());
    }

    ChoiceMenu<CurvePeriod> period() {
        return period;
    }

    PriceCurve curve() {
        return curve;
    }

    @Override public void close() {
        closed = true;
        desk.viewProperty().removeListener(arranged);
        desk.context().connection().stateProperty().removeListener(connected);
    }
}
