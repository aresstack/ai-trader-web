package demo.ui.fx.chart;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a line of a comparison is there, when it stays and when it has to go. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ComparisonFeedTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final LocalDate DAY = LocalDate.of(2026, 3, 4);
    private static final HistoryRequest REQUEST = new HistoryRequest(DAY, AggregationPeriod.FIVE_MINUTES);

    private static final class Stream {
        private final Listing listing;
        private final HistoryRequest request;
        private final Consumer<HistoricalDataSnapshot> answer;
        private final Consumer<Throwable> failure;
        private volatile boolean closed;

        private Stream(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> answer, Consumer<Throwable> failure) {
            this.listing = listing;
            this.request = request;
            this.answer = answer;
            this.failure = failure;
        }

        private void send(double... closes) {
            answer.accept(new HistoricalDataSnapshot(listing, request.period(), candles(DAY.atTime(9, 0).atZone(ZONE).toInstant(), 300, closes), null, null));
        }
    }

    /** Sends nothing by itself: the test decides when an answer comes. */
    private static final class Broker implements HistoricalDataPort {
        private final List<Stream> streams = new CopyOnWriteArrayList<>();
        private final List<String> dailyAsked = new CopyOnWriteArrayList<>();

        @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
            dailyAsked.add(listing.id().value());
            double close = listing.id().value().startsWith("OWN") ? 100 : 5000;
            return new HistoricalDataSnapshot(listing, request.period(), candles(DAY.minusDays(1).atStartOfDay(ZONE).toInstant(), 86_400, close, close * 1.5), null, null);
        }

        @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
            Stream stream = new Stream(listing, request, onSnapshot, onError);
            streams.add(stream);
            return () -> stream.closed = true;
        }

        private List<Stream> open() {
            return streams.stream().filter(stream -> !stream.closed).toList();
        }
    }

    private static final class Source implements ComparisonSource {
        private final Map<String, Found> answers = new ConcurrentHashMap<>();
        private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

        @Override public Found find(String subject, Instrument charted, Listing listing) {
            Found answer = answers.get(subject + "/" + charted.id());
            return answer != null ? answer : answers.getOrDefault(subject, Found.none("Gibt es nicht."));
        }

        @Override public List<Offer> natural(Instrument charted, Listing listing) {
            return List.of();
        }

        @Override public List<Offer> indexes(Instrument charted) {
            return List.of();
        }

        @Override public Hits search(String text) {
            return new Hits(List.of(), "");
        }

        @Override public Subscription onChange(Runnable listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }

    private static final Instrument SHARE = new Instrument("OWN", "Demo Bank AG", "Demo Xetra", "EUR");
    private static final Instrument NEXT = new Instrument("OWN2", "Demo Chemie AG", "Demo Xetra", "EUR");
    private final Broker broker = new Broker();
    private final Source source = new Source();
    private final List<Boolean> told = new ArrayList<>();
    private ComparisonFeed feed;

    @BeforeAll static void startToolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test class started it.
        }
    }

    @BeforeEach void open() throws Exception {
        source.answers.put("DEX", found("DEX"));
        source.answers.put("@index/OWN", found("DEX"));
        source.answers.put("@index/OWN2", found("MDEX"));
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), broker, null, List::of);
        feed = onFx(() -> new ComparisonFeed(overview, source, ZONE, told::add));
    }

    @AfterEach void close() throws Exception {
        onFx(() -> { feed.close(); return null; });
        await(() -> broker.open().isEmpty(), "no stream outlives the chart");
    }

    @Test void aLineAppearsOnceEverythingItIsReckonedFromIsThere() throws Exception {
        show(new ComparisonSpec("DEX", "Demo-Index", "1", false));
        assertEquals(ComparisonFeed.Phase.WAITING, onFx(() -> feed.standing("DEX").phase()), "nothing is asked for before the chart asks");
        begin(SHARE);
        assertEquals(ComparisonFeed.Phase.LOADING, onFx(() -> feed.standing("DEX").phase()));
        await(() -> broker.open().size() == 1, "the stream");
        assertEquals(REQUEST, broker.open().getFirst().request, "the same range and interval as the chart");
        assertTrue(onFx(() -> feed.group("Demo Bank").lines().isEmpty()));

        broker.open().getFirst().send(5000, 5050);
        await(() -> onFx(() -> feed.group("Demo Bank").lines().size() == 1), "the line");
        ComparisonLayer.Group group = onFx(() -> feed.group("Demo Bank"));
        assertEquals(100, group.before(), "the charted security's close of the day before");
        assertEquals(DAY.minusDays(1), group.beforeDay());
        assertEquals(5000, group.lines().getFirst().before(), "today's running daily candle is no close");
        assertEquals("Demo-Index", group.lines().getFirst().label());
        assertEquals(1, onFx(() -> told.stream().filter(fit -> fit).count()), "the price axis makes room for a new line once");
    }

    @Test void aLineStaysWhileTheSameRangeIsAskedForAgainAndGoesWithAnother() throws Exception {
        show(new ComparisonSpec("DEX", "Demo-Index", "1", false));
        begin(SHARE);
        await(() -> broker.open().size() == 1, "the stream");
        broker.open().getFirst().send(5000, 5050);
        await(() -> onFx(() -> !feed.group("").lines().isEmpty()), "the line");
        Stream first = broker.open().getFirst();

        onFx(() -> { feed.ask(SHARE, listing(SHARE), new HistoryRequest(DAY, AggregationPeriod.FIVE_MINUTES), false); return null; });
        assertEquals(1, onFx(() -> feed.group("").lines().size()), "kept until the answer is there");
        await(() -> first.closed && broker.open().size() == 1, "one stream in place of the other");
        first.send(1, 2);
        broker.open().getFirst().send(5000, 5050, 5100);
        await(() -> onFx(() -> feed.group("").lines().getFirst().candles().size() == 3), "the new answer");
        assertEquals(List.of("OWN@X", "DEX@X"), broker.dailyAsked.stream().distinct().sorted(java.util.Comparator.reverseOrder()).toList());
        assertEquals(2, broker.dailyAsked.size(), "the daily candles are read once a day");

        // Without a connection nothing goes.
        onFx(() -> { feed.disconnected(); return null; });
        await(() -> broker.open().isEmpty(), "the streams end");
        assertEquals(1, onFx(() -> feed.group("").lines().size()));

        begin(NEXT);
        assertTrue(onFx(() -> feed.group("").lines().isEmpty()), "another chart does not begin with an old line");
        await(() -> broker.open().size() == 1, "asked again");
    }

    @Test void aNewTradingDayIsMeasuredFromTheCloseOfTheOneThatEnded() throws Exception {
        show(new ComparisonSpec("DEX", "Demo-Index", "1", false));
        begin(SHARE);
        await(() -> broker.open().size() == 1, "the stream");
        broker.open().getFirst().send(5000, 5050);
        await(() -> onFx(() -> !feed.group("").lines().isEmpty()), "the line");
        assertEquals(2, broker.dailyAsked.size());

        // The chart stays open over night. What was read while the old day ran does not know its close.
        onFx(() -> { feed.firstDay(DAY.plusDays(1)); return null; });
        assertEquals(1, onFx(() -> feed.group("").lines().size()), "the line stays");
        await(() -> broker.dailyAsked.size() == 4 && broker.open().size() == 1, "the closes are read again");
        await(() -> onFx(() -> feed.group("").before() == 150 && feed.group("").lines().getFirst().before() == 7500), "measured from the day that ended");
        assertEquals(DAY, onFx(() -> feed.group("").beforeDay()));
    }

    @Test void whatFollowsTheChartIsLookedUpForEverySecurity() throws Exception {
        show(new ComparisonSpec(ComparisonSource.INDEX, "Index", "1", false));
        begin(SHARE);
        await(() -> broker.open().size() == 1, "the index of the first share");
        assertEquals("DEX@X", broker.open().getFirst().listing.id().value());
        begin(NEXT);
        await(() -> broker.open().size() == 1 && broker.open().getFirst().listing.id().value().equals("MDEX@X"), "the index of the next share");
    }

    @Test void whatIsMissingSaysWhyAndIsAskedForAgain() throws Exception {
        show(new ComparisonSpec("@sector", "Branche", "1", false));
        begin(SHARE);
        await(() -> onFx(() -> feed.standing("@sector").phase() == ComparisonFeed.Phase.MISSING), "the answer");
        assertEquals("Gibt es nicht.", onFx(() -> feed.standing("@sector").reason()));
        source.answers.put("@sector", found("SEC"));
        source.listeners.forEach(Runnable::run);
        await(() -> broker.open().size() == 1, "asked again when something new is known");
        broker.open().getFirst().failure.accept(new IllegalStateException("Kein Kursabo"));
        await(() -> onFx(() -> feed.standing("@sector").phase() == ComparisonFeed.Phase.MISSING), "a refused stream");
        assertEquals("Kein Kursabo", onFx(() -> feed.standing("@sector").reason()));
    }

    @Test void aHiddenLineCostsNothingAndIsBackAtOnce() throws Exception {
        ComparisonSpec spec = new ComparisonSpec("DEX", "Demo-Index", "1", false);
        show(spec);
        begin(SHARE);
        await(() -> broker.open().size() == 1, "the stream");
        broker.open().getFirst().send(5000, 5050);
        await(() -> onFx(() -> !feed.group("").lines().isEmpty()), "the line");
        show(spec.withHidden(true));
        assertTrue(onFx(() -> feed.group("").lines().isEmpty()));
        await(() -> broker.open().isEmpty(), "its stream ends");
        show(spec);
        assertEquals(1, onFx(() -> feed.group("").lines().size()), "drawn from what is known until the new answer is there");
        await(() -> broker.open().size() == 1, "and live again");
        show();
        assertTrue(onFx(() -> feed.group("").lines().isEmpty()));
    }

    // ── Helpers ────────────────────────────────────────────────

    private void show(ComparisonSpec... specs) throws Exception {
        onFx(() -> { feed.show(List.of(specs)); return null; });
    }

    private void begin(Instrument share) throws Exception {
        onFx(() -> {
            feed.ask(share, listing(share), REQUEST, true);
            feed.firstDay(DAY);
            return null;
        });
    }

    private static ComparisonSource.Found found(String id) {
        Instrument index = new Instrument(id, "Demo-Index", "Demo Xetra", "PKT");
        return ComparisonSource.Found.of(new ComparisonSource.Target(index, listing(index), "Demo-Index"));
    }

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + "@X"), instrument.id(), "X", "Demo Xetra", instrument.currency(), BigDecimal.ONE);
    }

    private static List<Candle> candles(Instant start, long step, double... closes) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            BigDecimal price = BigDecimal.valueOf(closes[i]);
            candles.add(new Candle(start.plusSeconds(i * step), price, price, price, price, 1L));
        }
        return candles;
    }

    private static void await(Callable<Boolean> condition, String what) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!condition.call()) {
            if (System.nanoTime() > deadline) throw new AssertionError("not in time: " + what);
            Thread.sleep(20);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
