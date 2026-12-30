package demo.ui.fx.chart;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.chart.Comparison;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.InstrumentText;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The prices of the securities beside one chart: over the range and in the interval of the chart's own candles
 * and live like them, together with the close of the day before, where a whole day is measured from.
 *
 * <p>What is on screen stays there while the same range is asked for again or the connection is gone; another
 * range or another security in the chart starts anew, as the candles do. A line appears once everything it is
 * reckoned from is there, so it never jumps.
 *
 * <p>Belongs to the JavaFX thread. The broker is asked on threads of its own, which end when nothing is asked.
 */
final class ComparisonFeed implements AutoCloseable {
    enum Phase {
        /** Nothing is asked for: no security in the chart, no connection yet, or hidden. */
        WAITING, LOADING, SHOWN,
        /** There is nothing to show; the reason says why. */
        MISSING
    }

    /** How one comparison stands; the target is null until it is found. */
    record Standing(Phase phase, ComparisonSource.Target target, String reason) {
        static final Standing WAITING = new Standing(Phase.WAITING, null, "");
    }

    private static final int THREADS = 4;
    /** Lists arrive every second for each line; the picture follows them a little slower and all at once. */
    private static final Duration PACE = Duration.millis(400);
    /** Far enough back to hold a trading day before the first candle, also after a week of holidays. */
    private static final int DAYS_BEFORE = 14;
    private static final int DAYS_BEFORE_LEAST = 7;
    private static final Duration AGAIN = Duration.seconds(1);

    private record Question(Instrument instrument, Listing listing, HistoryRequest request) {
    }

    private record Days(LocalDate from, LocalDate readOn, List<Candle> candles) {
    }

    private static final class Entry {
        private ComparisonSpec spec;
        private Standing standing = Standing.WAITING;
        private List<Candle> candles = List.of();
        private AggregationPeriod period;
        private List<Candle> daily = List.of();
        private Subscription stream;
        /** Answers to an earlier question are dropped. */
        private long version;
        /** Chosen just now, so the price axis has to make room for it once. */
        private boolean fresh = true;

        private Entry(ComparisonSpec spec) {
            this.spec = spec;
        }
    }

    private final MarketOverview overview;
    private final ComparisonSource source;
    private final ZoneId zone;
    /** Told when lines or standings changed; true when the price axis has to make room for a new line. */
    private final Consumer<Boolean> onChange;
    private final ThreadPoolExecutor workers;
    private final Map<String, Days> days = new ConcurrentHashMap<>();
    private final List<Entry> entries = new ArrayList<>();
    private final PauseTransition pace = new PauseTransition(PACE);
    private final PauseTransition again = new PauseTransition(AGAIN);
    private final Subscription news;
    private Question question;
    private boolean connected = true;
    private long ownVersion;
    private List<Candle> ownDaily = List.of();
    private boolean ownKnown;
    private LocalDate firstDay;
    private boolean closed;

    ComparisonFeed(MarketOverview overview, ComparisonSource source, ZoneId zone, Consumer<Boolean> onChange) {
        this.overview = overview;
        this.source = source;
        this.zone = zone;
        this.onChange = onChange;
        workers = new ThreadPoolExecutor(THREADS, THREADS, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, "chart-comparisons");
            thread.setDaemon(true);
            return thread;
        });
        workers.allowCoreThreadTimeOut(true);
        pace.setOnFinished(event -> onChange.accept(false));
        // Something that was missing may be known now, e.g. the share behind a warrant.
        again.setOnFinished(event -> {
            for (Entry entry : entries) if (entry.standing.phase() == Phase.MISSING) ask(entry);
        });
        news = source.onChange(() -> Platform.runLater(() -> {
            if (!closed && entries.stream().anyMatch(entry -> entry.standing.phase() == Phase.MISSING)) again.playFromStart();
        }));
    }

    // ── What the chart shows ───────────────────────────────────

    /**
     * The chart asks for its candles.
     *
     * @param anew whether its picture starts anew (another security, venue, range or interval); otherwise the lines
     *             stay until the answer replaces them, as the candles do
     */
    void ask(Instrument instrument, Listing listing, HistoryRequest request, boolean anew) {
        boolean start = anew || question == null || !question.listing().equals(listing);
        question = new Question(instrument, listing, request);
        connected = true;
        if (start) empty();
        for (Entry entry : entries) ask(entry);
        askOwn();
        if (start) onChange.accept(false);
    }

    /** No security in the chart any more. */
    void clear() {
        question = null;
        for (Entry entry : entries) retire(entry);
        empty();
        onChange.accept(false);
    }

    private void empty() {
        firstDay = null;
        ownVersion++;
        ownDaily = List.of();
        ownKnown = false;
        for (Entry entry : entries) {
            entry.candles = List.of();
            entry.daily = List.of();
            entry.standing = Standing.WAITING;
        }
    }

    /** The connection is gone: the lines stay as they are, nothing of the old session is awaited any more. */
    void disconnected() {
        connected = false;
        ownVersion++;
        for (Entry entry : entries) {
            retire(entry);
            if (entry.standing.phase() == Phase.LOADING) entry.standing = new Standing(Phase.WAITING, entry.standing.target(), "");
        }
        onChange.accept(false);
    }

    /** The trading day of the chart's first candle; the close before it is where a whole day is measured from. */
    void firstDay(LocalDate day) {
        if (java.util.Objects.equals(day, firstDay)) return;
        boolean later = firstDay != null && day != null && day.isAfter(firstDay);
        firstDay = day;
        if (entries.isEmpty()) return;
        if (later) {
            // A new trading day has begun: daily candles read while the day before ran do not know its close.
            days.clear();
            for (Entry entry : entries) ask(entry);
            askOwn();
        }
        onChange.accept(false);
    }

    /** What the user compares with. A line that is only recoloured or hidden keeps its prices. */
    void show(List<ComparisonSpec> specs) {
        List<Entry> next = new ArrayList<>();
        for (ComparisonSpec spec : specs) {
            Entry entry = entries.stream().filter(known -> known.spec.subject().equals(spec.subject())).findFirst().orElseGet(() -> new Entry(spec));
            boolean before = entry.spec.hidden();
            entry.spec = spec;
            next.add(entry);
            if (spec.hidden()) retire(entry);
            else if (before || entry.stream == null && entry.standing.phase() == Phase.WAITING) ask(entry);
        }
        for (Entry entry : entries) if (!next.contains(entry)) retire(entry);
        entries.clear();
        entries.addAll(next);
        askOwn();
    }

    // ── What is known ──────────────────────────────────────────

    Standing standing(String subject) {
        return entries.stream().filter(entry -> entry.spec.subject().equals(subject)).map(entry -> entry.standing).findFirst().orElse(Standing.WAITING);
    }

    /** Everything that can be drawn now, in the user's order. */
    ComparisonLayer.Group group(String own) {
        if (question == null || !ownKnown || entries.isEmpty()) return ComparisonLayer.Group.NONE;
        List<ComparisonLayer.Line> lines = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.spec.hidden() || entry.candles.isEmpty() || entry.standing.target() == null) continue;
            lines.add(new ComparisonLayer.Line(entry.spec.subject(), entry.standing.target().label(), entry.spec.colour(), entry.candles, entry.period,
                    before(entry.daily)));
        }
        if (lines.isEmpty()) return ComparisonLayer.Group.NONE;
        double before = before(ownDaily);
        return new ComparisonLayer.Group(own, before, Double.isNaN(before) ? null : dayBefore(ownDaily), lines);
    }

    private double before(List<Candle> daily) {
        return firstDay == null ? Double.NaN : Comparison.closeBefore(daily, firstDay, zone);
    }

    private LocalDate dayBefore(List<Candle> daily) {
        return daily.stream().map(candle -> candle.time().atZone(zone).toLocalDate()).filter(day -> day.isBefore(firstDay)).reduce((first, last) -> last).orElse(null);
    }

    // ── Asking ─────────────────────────────────────────────────

    private void ask(Entry entry) {
        retire(entry);
        if (closed || question == null || !connected || entry.spec.hidden()) return;
        if (entry.candles.isEmpty()) entry.standing = new Standing(Phase.LOADING, entry.standing.target(), "");
        long version = entry.version;
        Question asked = question;
        String subject = entry.spec.subject();
        workers.execute(() -> load(entry, version, subject, asked));
    }

    /** The charted security's own daily candles; only needed while something is compared over parts of days. */
    private void askOwn() {
        if (closed || question == null || !connected || entries.stream().allMatch(entry -> entry.spec.hidden())) return;
        if (question.request().period() == AggregationPeriod.ONE_DAY) {
            ownKnown = true;
            return;
        }
        long version = ++ownVersion;
        Question asked = question;
        workers.execute(() -> {
            List<Candle> daily = daily(asked.listing(), asked.request());
            Platform.runLater(() -> {
                if (closed || version != ownVersion) return;
                ownDaily = daily;
                ownKnown = true;
                publish();
            });
        });
    }

    private void load(Entry entry, long version, String subject, Question asked) {
        try {
            ComparisonSource.Found found = source.find(subject, asked.instrument(), asked.listing());
            if (found.target() == null) {
                later(entry, version, () -> missing(entry, null, found.reason()));
                return;
            }
            Listing listing = found.target().listing();
            List<Candle> daily = daily(listing, asked.request());
            later(entry, version, () -> found(entry, found.target(), daily));
            Subscription stream = overview.subscribeHistory(listing, asked.request(),
                    snapshot -> later(entry, version, () -> arrived(entry, snapshot)),
                    failure -> later(entry, version, () -> missing(entry, found.target(), InstrumentText.failure(failure))));
            Platform.runLater(() -> {
                if (closed || entry.version != version) closeLater(stream);
                else entry.stream = stream;
            });
        } catch (RuntimeException failure) {
            later(entry, version, () -> missing(entry, entry.standing.target(), InstrumentText.failure(failure)));
        }
    }

    /** Runs on the JavaFX thread, unless something else has been asked in the meantime. */
    private void later(Entry entry, long version, Runnable answer) {
        Platform.runLater(() -> {
            if (!closed && entry.version == version && entries.contains(entry)) answer.run();
        });
    }

    /** Daily candles around the start of the range, read once a day per venue; empty when there are none. */
    private List<Candle> daily(Listing listing, HistoryRequest request) {
        if (request.period() == AggregationPeriod.ONE_DAY) return List.of();
        String key = listing.id().value();
        LocalDate today = LocalDate.now(zone);
        Days known = days.get(key);
        if (known != null && known.readOn().equals(today) && !known.from().isAfter(request.startDate().minusDays(DAYS_BEFORE_LEAST))) return known.candles();
        LocalDate from = request.startDate().minusDays(DAYS_BEFORE);
        try {
            List<Candle> candles = overview.history(listing, new HistoryRequest(from, AggregationPeriod.ONE_DAY)).candles();
            if (!candles.isEmpty()) days.put(key, new Days(from, today, candles));
            return candles;
        } catch (RuntimeException unavailable) {
            // Without them everything is measured from the first candle, and the legend says so.
            return List.of();
        }
    }

    // ── Answers ────────────────────────────────────────────────

    private void found(Entry entry, ComparisonSource.Target target, List<Candle> daily) {
        ComparisonSource.Target before = entry.standing.target();
        // Another security under the same name, e.g. the index of the next share: its line starts anew.
        if (before != null && !before.listing().equals(target.listing())) entry.candles = List.of();
        entry.daily = daily;
        entry.standing = new Standing(entry.candles.isEmpty() ? Phase.LOADING : Phase.SHOWN, target, "");
        onChange.accept(false);
    }

    private void arrived(Entry entry, HistoricalDataSnapshot snapshot) {
        boolean first = entry.candles.isEmpty();
        if (snapshot.candles().isEmpty()) {
            if (first) missing(entry, entry.standing.target(), "Keine Kurse für diesen Zeitraum.");
            return;
        }
        entry.candles = snapshot.candles();
        entry.period = snapshot.period();
        entry.standing = new Standing(Phase.SHOWN, entry.standing.target(), "");
        if (first) publish();
        else if (pace.getStatus() != javafx.animation.Animation.Status.RUNNING) pace.playFromStart();
    }

    /** Nothing new came: what is drawn stays, and only a line that never came is missing. */
    private void missing(Entry entry, ComparisonSource.Target target, String reason) {
        if (target == null) entry.candles = List.of();
        entry.standing = new Standing(entry.candles.isEmpty() ? Phase.MISSING : Phase.SHOWN, target, reason);
        onChange.accept(false);
    }

    /** A new line makes the price axis fit once; from then on the user's zoom counts again. */
    private void publish() {
        boolean fit = false;
        for (Entry entry : entries) {
            if (!entry.fresh || !ownKnown || entry.candles.isEmpty()) continue;
            entry.fresh = false;
            fit = true;
        }
        onChange.accept(fit);
    }

    // ── Ending ─────────────────────────────────────────────────

    private void retire(Entry entry) {
        entry.version++;
        Subscription stream = entry.stream;
        entry.stream = null;
        if (stream != null) closeLater(stream);
    }

    private static void closeLater(Subscription stream) {
        Thread cleanup = new Thread(stream::close, "chart-comparison-cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    @Override public void close() {
        closed = true;
        news.close();
        pace.stop();
        again.stop();
        entries.forEach(this::retire);
        entries.clear();
        workers.shutdown();
    }
}
