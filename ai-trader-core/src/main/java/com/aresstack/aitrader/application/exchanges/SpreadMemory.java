package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * How far bid and ask of a security usually lie apart at a venue, once while its home exchange trades and once while it is
 * closed. It learns from the prices the windows show anyway and fetches nothing. So a window can say that an issuer quotes
 * a warrant at nine cents this morning which costs four once New York has opened, instead of only warning in general.
 */
public final class SpreadMemory {
    /** Where the measurements are kept between two runs. */
    public interface Store {
        List<Kept> load();

        void save(List<Kept> kept);
    }

    /** The measurements of one day: their number and the sum of the spreads in percent of the price. */
    public record Day(LocalDate day, double sum, int count) {
        Day with(double percent) {
            return new Day(day, sum + percent, count + 1);
        }
    }

    /** Everything measured at one listing, the newest day last. */
    public record Kept(String listing, List<Day> open, List<Day> closed) {
        public Kept {
            open = List.copyOf(open);
            closed = List.copyOf(closed);
        }
    }

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final Duration APART = Duration.ofSeconds(30), SAVED = Duration.ofMinutes(2);
    /** Five measurements are two and a half minutes of watching; fewer may be a moment's nervousness. */
    private static final int ENOUGH = 5, DAYS = 10, LISTINGS = 400;

    private final Store store;
    private final Executor writer;
    private final Map<String, Kept> kept = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Kept> eldest) {
            return size() > LISTINGS;
        }
    };
    private final Map<String, Instant> latest = new LinkedHashMap<>();
    private Function<Listing, Optional<BigDecimal>> before = listing -> Optional.empty();
    private Instant saved = Instant.EPOCH;

    /** @param writer runs the saving, so that a price never waits for the disk */
    public SpreadMemory(Store store, Executor writer) {
        this.store = Objects.requireNonNull(store, "store");
        this.writer = Objects.requireNonNull(writer, "writer");
        for (Kept entry : store.load()) kept.put(entry.listing(), entry);
    }

    /** Keeps nothing beyond this run. */
    public static SpreadMemory fresh() {
        return new SpreadMemory(new Store() {
            @Override public List<Kept> load() { return List.of(); }
            @Override public void save(List<Kept> kept) { }
        }, Runnable::run);
    }

    /** The usual spread with an open home exchange, in percent, for listings nothing has been measured at yet; the demo knows it. */
    public synchronized void before(Function<Listing, Optional<BigDecimal>> known) {
        before = Objects.requireNonNull(known, "known");
    }

    /** Takes in the prices of a moment; more than two a minute are passed over. */
    public void observe(Listing listing, boolean homeOpen, Quote bid, Quote ask, Instant at) {
        Optional<BigDecimal> percent = percent(bid, ask);
        if (percent.isEmpty()) return;
        List<Kept> written = null;
        synchronized (this) {
            String id = listing.id().value();
            Instant last = latest.get(id);
            if (last != null && Duration.between(last, at).abs().compareTo(APART) < 0) return;
            latest.put(id, at);
            Kept old = kept.getOrDefault(id, new Kept(id, List.of(), List.of()));
            LocalDate day = LocalDate.ofInstant(at, ZONE);
            double value = percent.get().doubleValue();
            kept.put(id, homeOpen ? new Kept(id, with(old.open(), day, value), old.closed()) : new Kept(id, old.open(), with(old.closed(), day, value)));
            if (Duration.between(saved, at).abs().compareTo(SAVED) >= 0) {
                saved = at;
                written = new ArrayList<>(kept.values());
            }
        }
        if (written == null) return;
        List<Kept> all = written;
        writer.execute(() -> store.save(all));
    }

    /** The usual spread at a venue in percent of the price: the mean of the last days; empty until it was seen often enough. */
    public synchronized Optional<BigDecimal> usual(Listing listing, boolean homeOpen) {
        Kept entry = kept.get(listing.id().value());
        List<Day> days = entry == null ? List.of() : homeOpen ? entry.open() : entry.closed();
        int count = days.stream().mapToInt(Day::count).sum();
        if (count < ENOUGH) return homeOpen ? before.apply(listing) : Optional.empty();
        return Optional.of(BigDecimal.valueOf(days.stream().mapToDouble(Day::sum).sum() / count).setScale(4, RoundingMode.HALF_UP));
    }

    private static List<Day> with(List<Day> days, LocalDate day, double percent) {
        List<Day> changed = new ArrayList<>(days);
        if (!changed.isEmpty() && changed.getLast().day().equals(day)) changed.set(changed.size() - 1, changed.getLast().with(percent));
        else changed.add(new Day(day, percent, 1));
        return changed.size() > DAYS ? changed.subList(changed.size() - DAYS, changed.size()) : changed;
    }

    /** The gap between bid and ask in percent of the middle; empty when it cannot be one. */
    public static Optional<BigDecimal> percent(Quote bid, Quote ask) {
        return percent(bid.price(), ask.price());
    }

    static Optional<BigDecimal> percent(BigDecimal bid, BigDecimal ask) {
        BigDecimal sum = bid.add(ask), gap = ask.subtract(bid);
        if (bid.signum() <= 0 || gap.signum() < 0) return Optional.empty();
        return Optional.of(gap.multiply(BigDecimal.valueOf(200)).divide(sum, MathContext.DECIMAL64));
    }
}
