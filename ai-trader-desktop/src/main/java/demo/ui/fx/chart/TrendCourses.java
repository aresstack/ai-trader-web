package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.reference.TrendCourse;
import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.InstrumentText;
import javafx.application.Platform;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The daily closes the trends are told from: eight years of them, read once per venue and trading day and shared by all
 * charts of it. They are never urgent, so only few are read at a time; what the user waits for are the candles.
 *
 * <p>Belongs to the JavaFX thread.
 */
final class TrendCourses {
    private static final System.Logger LOG = System.getLogger(TrendCourses.class.getName());
    private static final int THREADS = 2;
    /** So many venues are kept; the one asked for longest ago goes first. */
    private static final int KEPT = 60;
    /** So many of the newest candles stay whole for whoever needs more than the closes: well over a year. */
    private static final int WHOLE = 300;
    /** From the longest on: a provider that answers a long question in weeks is asked for less. */
    private static final List<Timeframe> SPANS = List.of(Timeframe.EIGHT_YEARS, Timeframe.FOUR_YEARS, Timeframe.TWO_YEARS, Timeframe.ONE_YEAR);
    /** One for each source of prices: the program has one, every test its own. */
    private static final Map<MarketOverview, TrendCourses> ALL = new WeakHashMap<>();
    private static final ThreadPoolExecutor READING = new ThreadPoolExecutor(THREADS, THREADS, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
        Thread thread = new Thread(task, "chart-trend");
        thread.setDaemon(true);
        return thread;
    });

    static {
        READING.allowCoreThreadTimeOut(true);
    }

    /** @param readOn a list read while a day ran does not know that day's close, so it is read again on the next one */
    private record Key(Listing listing, LocalDate readOn) {
    }

    /** @param since from this day on the newest candles are complete */
    private record Read(TrendCourse course, List<Candle> newest, LocalDate since) {
        static final Read NOTHING = new Read(TrendCourse.EMPTY, List.of(), LocalDate.MAX);

        static Read of(List<Candle> daily) {
            boolean all = daily.size() <= WHOLE;
            List<Candle> newest = List.copyOf(all ? daily : daily.subList(daily.size() - WHOLE, daily.size()));
            return new Read(TrendCourse.of(daily, ZoneId.systemDefault()), newest,
                    all ? LocalDate.MIN : newest.getFirst().time().atZone(ZoneId.systemDefault()).toLocalDate());
        }
    }

    private final Map<Key, Read> known = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Key, Read> eldest) {
            return size() > KEPT;
        }
    };
    private final Map<Key, List<Consumer<TrendCourse>>> waiting = new HashMap<>();

    private TrendCourses() {
    }

    /**
     * @param readOn the trading day of the venue it is now
     * @param to     told at once where the closes are known, else when they have come; null when they could not be read
     */
    static void ask(MarketOverview overview, Listing listing, LocalDate readOn, Consumer<TrendCourse> to) {
        TrendCourses courses = ALL.computeIfAbsent(overview, key -> new TrendCourses());
        Key key = new Key(listing, readOn);
        Read there = courses.known.get(key);
        if (there != null) {
            to.accept(there.course());
            return;
        }
        List<Consumer<TrendCourse>> others = courses.waiting.get(key);
        if (others != null) {
            others.add(to);
            return;
        }
        courses.waiting.put(key, new ArrayList<>(List.of(to)));
        READING.execute(() -> {
            Read read = read(overview, listing, readOn);
            Platform.runLater(() -> {
                if (read != null) courses.known.put(key, read);
                courses.waiting.remove(key).forEach(one -> one.accept(read == null ? null : read.course()));
            });
        });
    }

    /**
     * The daily candles themselves, where they are here already: the same days need not be asked for once more.
     *
     * @return at least all from a day on, oldest first; empty where they are not known or do not reach that far back
     */
    static List<Candle> candles(MarketOverview overview, Listing listing, LocalDate readOn, LocalDate from) {
        TrendCourses courses = ALL.get(overview);
        Read there = courses == null ? null : courses.known.get(new Key(listing, readOn));
        return there == null || from.isBefore(there.since()) ? List.of() : there.newest();
    }

    private static Read read(MarketOverview overview, Listing listing, LocalDate day) {
        try {
            for (Timeframe span : SPANS) {
                HistoricalDataSnapshot answer = overview.history(listing, span.request(day));
                if (answer.period() == AggregationPeriod.ONE_DAY) return Read.of(answer.candles());
            }
            return Read.NOTHING;
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.INFO, "No daily prices for the trend of {0}: {1}", listing.id().value(), InstrumentText.failure(failure));
            return null;
        }
    }
}
