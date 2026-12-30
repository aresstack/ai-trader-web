package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/**
 * {@link DailyHistory} that reads each security completely once and afterwards only the days
 * since its last stored bar. The last days are always read again, because the newest stored bar
 * may have been taken during the session. When an earlier day no longer matches what is stored
 * (prices adjusted after a split), the whole series is read again.
 *
 * <p>Share splits the source has not worked into its older prices are worked in before anything is stored
 * ({@link SplitRepair}), so everybody who reads the bars sees one unbroken course.
 *
 * <p>A series read at a foreign venue for want of a home listing looks for the home listing again
 * at every top-up.
 *
 * <p>A series is reused without asking the source for {@code reuse}; a security the source does
 * not know is not asked for again during that time either.
 *
 * <p>The complete series live in the {@link Store}. In memory stay only the newest
 * {@value #RECENT_BARS} bars of the securities asked for last, so ten years of daily bars of
 * several hundred securities cost disk space and not memory.
 *
 * <p>May be called from several threads. Requests for the same security at the same market wait
 * for one another, so that it is read once and a request for few sessions never shortens a series
 * another request has just read. {@link #stored} waits for nobody.
 */
public final class CachedDailyHistory implements DailyHistory {
    /** Reads from the broker; blocking, may throw when the source is unreachable. */
    public interface Source {
        /** The security's instrument and the listing to read; empty when the source does not know the ISIN. */
        Optional<Target> resolve(String isin, String name, HomeMarket market);

        /** Daily bars of the listing from the given day on, in any order. */
        List<DailyBar> bars(Target target, LocalDate from, HomeMarket market);

        /**
         * The close before a trading day in the shares of that day, as its running quote states it. Asked for only after a
         * jump overnight, to tell a split from a crash; empty when no quote of that day says it.
         */
        default Optional<BigDecimal> previousClose(Target target, LocalDate day, HomeMarket market) {
            return Optional.empty();
        }
    }

    /** @param home whether the listing belongs to the wanted market */
    public record Target(String instrumentId, String symbol, String name, String wkn, Listing listing, boolean home) { }

    /** Keeps series between sessions of the application; may be used from several threads at once. */
    public interface Store {
        Optional<DailySeries> load(String marketId, String isin);

        /** The series with its newest bars only; a store that can stop reading early does so here. */
        default Optional<DailySeries> load(String marketId, String isin, int newest) {
            return load(marketId, isin).map(series -> series.newest(newest));
        }

        void save(String marketId, DailySeries series);

        static Store none() {
            return new Store() {
                @Override public Optional<DailySeries> load(String marketId, String isin) {
                    return Optional.empty();
                }

                @Override public void save(String marketId, DailySeries series) {
                }
            };
        }
    }

    /** What asking the source has changed about a stored series. */
    public enum Change {
        /** The source stated exactly what was stored. */
        NOTHING,
        /** Only the newest stored day differs, because it was taken during the session. */
        LAST_DAY,
        /** Trading days were added. */
        NEW_DAYS,
        /**
         * The series was read further back than before. Of the days already stored at most the newest
         * differs, so whatever was derived from the latest ones still holds.
         */
        EARLIER_DAYS,
        /**
         * The series was read completely: for the first time, at another listing, or because earlier
         * prices were adjusted. Whatever was derived from the old one is void.
         */
        REWRITTEN
    }

    /** Hears about every answer of the source, on the thread that asked. */
    @FunctionalInterface
    public interface Listener {
        void checked(HomeMarket market, DailySeries series, Change change);
    }

    /** Days read again at every top-up. */
    static final int OVERLAP_DAYS = 7;
    /** Bars that stay in memory: a year with room for the slowest indicators. */
    static final int RECENT_BARS = 300;
    /** Ten years of trading days. */
    static final int KEPT_BARS = 2_600;
    /** Securities whose newest bars stay in memory. */
    private static final int REMEMBERED = 160;
    /** A stored close that differs by more than this from the fresh one means adjusted prices. */
    private static final BigDecimal ADJUSTMENT_TOLERANCE = new BigDecimal("0.005");

    private static final System.Logger LOG = System.getLogger(CachedDailyHistory.class.getName());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final Source source;
    private final Store store;
    private final BooleanSupplier online;
    private final Clock clock;
    private final Duration reuse;
    /** Newest bars of the securities asked for last, least recently used first; guarded by itself. */
    private final Map<String, DailySeries> memory = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, DailySeries> eldest) {
            return size() > REMEMBERED;
        }
    };
    private final Map<String, Instant> unknown = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Set<String> told = ConcurrentHashMap.newKeySet();
    /** Securities whose stand-in for the main venue was looked at again since the start. */
    private final Set<String> confirmed = ConcurrentHashMap.newKeySet();

    public CachedDailyHistory(Source source, Store store, BooleanSupplier online, Clock clock) {
        this(source, store, online, clock, Duration.ofMinutes(20));
    }

    public CachedDailyHistory(Source source, Store store, BooleanSupplier online, Clock clock, Duration reuse) {
        this.source = source;
        this.store = store;
        this.online = online;
        this.clock = clock;
        this.reuse = reuse;
    }

    public void onChecked(Listener listener) {
        listeners.add(listener);
    }

    @Override public Optional<DailySeries> stored(String isin, HomeMarket market) {
        return store.load(market.id(), isin);
    }

    @Override public Optional<DailySeries> stored(String isin, HomeMarket market, int newest) {
        return store.load(market.id(), isin, newest);
    }

    /** The head of what is stored: how far back it was read, when it was checked, and the newest bar. */
    Optional<DailySeries> head(String isin, HomeMarket market) {
        return store.load(market.id(), isin, 1);
    }

    @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
        String key = market.id() + "|" + isin.toUpperCase(Locale.ROOT);
        Answer answer;
        synchronized (locks.computeIfAbsent(key, k -> new Object())) {
            answer = read(key, isin, name, market, sessions);
        }
        if (answer.change() != null) {
            for (Listener listener : listeners) listener.checked(market, answer.series(), answer.change());
        }
        return Optional.ofNullable(answer.series());
    }

    /** @param change what asking the source changed; null when it was not asked */
    private record Answer(DailySeries series, Change change) { }

    private Answer read(String key, String isin, String name, HomeMarket market, int sessions) {
        Instant now = clock.instant();
        LocalDate wanted = firstDay(LocalDate.now(clock.withZone(market.zone())), sessions);

        DailySeries recent = remembered(key);
        if (recent == null) {
            recent = store.load(market.id(), isin, RECENT_BARS).orElse(null);
            if (recent != null) remember(key, recent);
        }
        boolean covers = recent != null && !recent.since().isAfter(wanted);
        boolean fresh = recent != null && Duration.between(recent.checkedAt(), now).compareTo(reuse) < 0;
        boolean reachable = online.getAsBoolean();
        if (recent != null && (covers && fresh || !reachable)) {
            if (sessions <= RECENT_BARS || recent.bars().size() < RECENT_BARS) return new Answer(recent, null);
            Optional<DailySeries> complete = store.load(market.id(), isin);
            // A store that lost the series is no reason to return less than it is said to hold.
            if (complete.isPresent() || !reachable) return new Answer(complete.orElse(recent), null);
            covers = false;
        }
        if (!reachable) return new Answer(null, null);
        Instant missed = unknown.get(key);
        if (recent == null && missed != null && Duration.between(missed, now).compareTo(reuse) < 0) return new Answer(null, null);

        DailySeries cached = null;
        if (recent != null) {
            Optional<DailySeries> complete = store.load(market.id(), isin);
            cached = complete.orElse(recent);
            // Memory holds the newest bars only: when the store lost the others, the series is read anew.
            if (complete.isEmpty() && recent.bars().size() >= RECENT_BARS) covers = false;
        }
        Target stored = cached == null ? null
                : new Target(cached.instrumentId(), cached.symbol(), cached.name(), cached.wkn(), cached.listing(), cached.homeListing());
        Target target = stored;
        // A complete new read never starts later than what is stored already.
        LocalDate reach = cached != null && cached.since().isBefore(wanted) ? cached.since() : wanted;
        // A stored foreign listing may only have been a stopgap while the home venue could not be
        // described; it is looked for again, and another listing means another series. So it is, once
        // a run, with one that stands in for the main venue, which may trade the security by now.
        if (stored == null || !stored.home() || market.standIn(stored.listing()) && confirmed.add(key)) {
            target = source.resolve(isin, name, market).orElse(stored);
            if (stored != null && !target.listing().id().equals(stored.listing().id())) {
                cached = null;
                covers = false;
            }
        }
        if (target == null) {
            unknown.put(key, now);
            return new Answer(null, null);
        }
        unknown.remove(key);
        List<DailyBar> bars = null;
        LocalDate since = reach;
        Change change = Change.REWRITTEN;
        LocalDate finished = SessionTimes.lastFinalDay(market, now);
        if (covers && cached != null && cached.last().isPresent()) {
            LocalDate from = cached.last().get().session().minusDays(OVERLAP_DAYS);
            List<DailyBar> fresher = merge(List.of(), source.bars(target, from, market));
            if (!consistent(cached.bars(), fresher)) fresher = SplitRepair.again(cached.bars(), fresher);
            if (consistent(cached.bars(), fresher)) {
                SplitRepair.Result merged = repaired(isin, target, market, merge(cached.bars(), fresher), finished);
                bars = merged.bars();
                since = cached.since();
                change = merged.splits().isEmpty() ? change(cached.bars(), bars) : Change.REWRITTEN;
            }
        }
        if (bars == null) {
            bars = repaired(isin, target, market, merge(List.of(), source.bars(target, reach, market)), finished).bars();
            if (cached != null && onlyEarlier(cached.bars(), bars)) change = Change.EARLIER_DAYS;
        }
        if (bars.size() > KEPT_BARS) bars = bars.subList(bars.size() - KEPT_BARS, bars.size());
        DailySeries series = new DailySeries(isin, target.instrumentId(), target.symbol(), target.name(), target.wkn(), target.listing(),
                target.home(), since, bars, now);
        remember(key, series.newest(RECENT_BARS));
        store.save(market.id(), series);
        return new Answer(series, change);
    }

    /** With every split worked in; each one is told once in the log, however often the series is read. */
    private SplitRepair.Result repaired(String isin, Target target, HomeMarket market, List<DailyBar> bars, LocalDate finished) {
        SplitRepair.Result result = SplitRepair.of(bars, finished);
        int newest = bars.size() - 1;
        if (newest > 0) {
            // Whether the newest day is a crash or the first one in new shares, its own prices cannot tell for sure.
            DailyBar day = result.bars().get(newest), before = result.bars().get(newest - 1);
            Optional<SplitRepair.Split> stated = !SplitRepair.jumped(before, day) ? Optional.empty()
                    : previousClose(target, day.session(), market).flatMap(close -> SplitRepair.between(day.session(), before.close(), close));
            if (stated.isPresent()) result = result.with(stated.get());
        }
        for (SplitRepair.Split split : result.splits()) {
            if (told.add(isin.toUpperCase(Locale.ROOT) + split.day())) {
                LOG.log(System.Logger.Level.INFO, "Aktiensplit " + split.ratio() + " bei " + target.name() + " (" + isin + ") am "
                        + DAY.format(split.day()) + ": Die gespeicherten Tageskurse davor sind umgerechnet.");
            }
        }
        return result;
    }

    private Optional<BigDecimal> previousClose(Target target, LocalDate day, HomeMarket market) {
        try {
            return source.previousClose(target, day, market).filter(close -> close.signum() > 0);
        } catch (RuntimeException unavailable) {
            LOG.log(System.Logger.Level.DEBUG, "No quote for " + target.listing(), unavailable);
            return Optional.empty();
        }
    }

    /** The first calendar day of a wish for so many sessions: five a week, plus room for holidays. */
    static LocalDate firstDay(LocalDate today, int sessions) {
        return today.minusDays(sessions * 7L / 5 + 20);
    }

    private DailySeries remembered(String key) {
        synchronized (memory) {
            return memory.get(key);
        }
    }

    private void remember(String key, DailySeries series) {
        synchronized (memory) {
            memory.put(key, series);
        }
    }

    private static Change change(List<DailyBar> before, List<DailyBar> after) {
        if (after.size() > before.size()) return Change.NEW_DAYS;
        DailyBar old = before.get(before.size() - 1), now = after.get(after.size() - 1);
        boolean same = same(old.close(), now.close()) && same(old.high(), now.high()) && same(old.low(), now.low())
                && same(old.volume(), now.volume());
        return same ? Change.NOTHING : Change.LAST_DAY;
    }

    /** Whether a complete read said nothing new about the days stored before: no later day, and every close but the newest as it was. */
    private static boolean onlyEarlier(List<DailyBar> before, List<DailyBar> after) {
        return !before.isEmpty() && !after.isEmpty() && after.get(after.size() - 1).session().equals(before.get(before.size() - 1).session())
                && after.size() >= before.size() && consistent(before, after);
    }

    private static boolean same(BigDecimal one, BigDecimal other) {
        return one == null ? other == null : other != null && one.compareTo(other) == 0;
    }

    /** Every stored day that was read again, except the newest stored one, must still have its close. */
    private static boolean consistent(List<DailyBar> stored, List<DailyBar> fresh) {
        if (stored.isEmpty()) return true;
        LocalDate newest = stored.get(stored.size() - 1).session();
        for (DailyBar bar : fresh) {
            if (!bar.session().isBefore(newest)) continue;
            for (int i = stored.size() - 1; i >= 0 && !stored.get(i).session().isBefore(bar.session()); i--) {
                DailyBar old = stored.get(i);
                if (!old.session().equals(bar.session()) || old.close().signum() == 0) continue;
                BigDecimal change = bar.close().subtract(old.close()).abs().divide(old.close().abs(), MathContext.DECIMAL64);
                if (change.compareTo(ADJUSTMENT_TOLERANCE) > 0) return false;
            }
        }
        return true;
    }

    /** Stored days before the first fresh day, then the fresh days; one bar per day, oldest first. */
    private static List<DailyBar> merge(List<DailyBar> stored, List<DailyBar> fresh) {
        Map<LocalDate, DailyBar> days = new java.util.TreeMap<>();
        for (DailyBar bar : stored) days.put(bar.session(), bar);
        for (DailyBar bar : fresh) if (bar.close().signum() > 0) days.put(bar.session(), bar);
        return new ArrayList<>(days.values());
    }
}
