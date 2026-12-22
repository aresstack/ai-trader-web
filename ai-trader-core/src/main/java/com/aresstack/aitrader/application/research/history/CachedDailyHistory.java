package com.aresstack.aitrader.application.research.history;

import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * {@link DailyHistory} that reads each security completely once and afterwards only the days
 * since its last stored bar. The last days are always read again, because the newest stored bar
 * may have been taken during the session. When an earlier day no longer matches what is stored
 * (prices adjusted after a split), the whole series is read again.
 *
 * <p>A series read at a foreign venue for want of a home listing looks for the home listing again
 * at every top-up.
 *
 * <p>A series is reused without asking the source for {@code reuse}; a security the source does
 * not know is not asked for again during that time either.
 *
 * <p>May be called from several threads. Requests for the same security at the same market wait
 * for one another, so that it is read once and a request for few sessions never shortens a series
 * another request has just read.
 */
public final class CachedDailyHistory implements DailyHistory {
    /** Reads from the broker; blocking, may throw when the source is unreachable. */
    public interface Source {
        /** The security's instrument and the listing to read; empty when the source does not know the ISIN. */
        Optional<Target> resolve(String isin, String name, HomeMarket market);

        /** Daily bars of the listing from the given day on, in any order. */
        List<DailyBar> bars(Target target, LocalDate from, HomeMarket market);
    }

    /** @param home whether the listing belongs to the wanted market */
    public record Target(String instrumentId, String symbol, String name, String wkn, Listing listing, boolean home) { }

    /** Keeps series between sessions of the application. */
    public interface Store {
        Optional<DailySeries> load(String marketId, String isin);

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

    /** Days read again at every top-up. */
    static final int OVERLAP_DAYS = 7;
    /** A stored close that differs by more than this from the fresh one means adjusted prices. */
    private static final BigDecimal ADJUSTMENT_TOLERANCE = new BigDecimal("0.005");
    private static final int KEPT_BARS = 800;

    private final Source source;
    private final Store store;
    private final BooleanSupplier online;
    private final Clock clock;
    private final Duration reuse;
    private final Map<String, DailySeries> memory = new ConcurrentHashMap<>();
    private final Map<String, Instant> unknown = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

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

    @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
        String key = market.id() + "|" + isin.toUpperCase(Locale.ROOT);
        synchronized (locks.computeIfAbsent(key, k -> new Object())) {
            return read(key, isin, name, market, sessions);
        }
    }

    private Optional<DailySeries> read(String key, String isin, String name, HomeMarket market, int sessions) {
        Instant now = clock.instant();
        LocalDate today = LocalDate.now(clock.withZone(market.zone()));
        // Five sessions a week, plus room for holidays.
        LocalDate wanted = today.minusDays(sessions * 7L / 5 + 20);

        DailySeries cached = memory.get(key);
        if (cached == null) {
            cached = store.load(market.id(), isin).orElse(null);
            if (cached != null) memory.put(key, cached);
        }
        boolean covers = cached != null && !cached.since().isAfter(wanted);
        if (covers && Duration.between(cached.checkedAt(), now).compareTo(reuse) < 0) return Optional.of(cached);
        if (!online.getAsBoolean()) return Optional.ofNullable(cached);
        Instant missed = unknown.get(key);
        if (cached == null && missed != null && Duration.between(missed, now).compareTo(reuse) < 0) return Optional.empty();

        Target stored = cached == null ? null
                : new Target(cached.instrumentId(), cached.symbol(), cached.name(), cached.wkn(), cached.listing(), cached.homeListing());
        Target target = stored;
        // A complete new read never starts later than what is stored already.
        LocalDate reach = cached != null && cached.since().isBefore(wanted) ? cached.since() : wanted;
        // A stored foreign listing may only have been a stopgap while the home venue could not be
        // described; it is looked for again, and another listing means another series.
        if (stored == null || !stored.home()) {
            target = source.resolve(isin, name, market).orElse(stored);
            if (stored != null && !target.listing().id().equals(stored.listing().id())) {
                cached = null;
                covers = false;
            }
        }
        if (target == null) {
            unknown.put(key, now);
            return Optional.empty();
        }
        List<DailyBar> bars = null;
        LocalDate since = reach;
        if (covers && cached != null && cached.last().isPresent()) {
            LocalDate from = cached.last().get().session().minusDays(OVERLAP_DAYS);
            List<DailyBar> fresh = source.bars(target, from, market);
            if (consistent(cached.bars(), fresh)) {
                bars = merge(cached.bars(), fresh);
                since = cached.since();
            }
        }
        if (bars == null) bars = merge(List.of(), source.bars(target, reach, market));
        if (bars.size() > KEPT_BARS) bars = bars.subList(bars.size() - KEPT_BARS, bars.size());
        DailySeries series = new DailySeries(isin, target.instrumentId(), target.symbol(), target.name(), target.wkn(), target.listing(),
                target.home(), since, bars, now);
        memory.put(key, series);
        store.save(market.id(), series);
        return Optional.of(series);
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
