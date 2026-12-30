package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Function;

/**
 * One security as a run looks at it: its finished trading days and its newest price. The running day is never
 * among the bars, so no rule can take a price for a close that is none.
 *
 * <p>Several idea sources look at the same security one after the other; what one of them computed from the
 * bars, such as moving averages, is kept with {@link #derive} for the next.
 */
public final class IdeaStock {
    private static final int USUAL_DAYS = 14;

    private final IdeaSecurity security;
    private final List<DailyBar> bars;
    private final DailyBar running;
    private final boolean homeVolume;
    private final LocalDate today;
    private final Map<Class<?>, Object> derived = new HashMap<>();

    private IdeaStock(IdeaSecurity security, List<DailyBar> bars, DailyBar running, boolean homeVolume, LocalDate today) {
        this.security = Objects.requireNonNull(security, "security");
        this.bars = bars;
        this.running = running;
        this.homeVolume = homeVolume;
        this.today = today;
    }

    /**
     * @param all        daily bars, oldest first; the last one may belong to the running day
     * @param homeVolume whether the volume is that of the home market
     * @param now        decides which days are finished; later days are ignored
     */
    public static IdeaStock of(IdeaSecurity security, List<DailyBar> all, boolean homeVolume, Instant now) {
        String market = security.market();
        int finished = all.size();
        while (finished > 0 && !MarketDays.finished(market, all.get(finished - 1).session(), now)) finished--;
        DailyBar running = finished < all.size() && !MarketDays.ahead(market, all.get(finished).session(), now) ? all.get(finished) : null;
        return new IdeaStock(security, List.copyOf(all.subList(0, finished)), running, homeVolume, MarketDays.today(market, now));
    }

    public IdeaSecurity security() {
        return security;
    }

    /** The finished trading days, oldest first. */
    public List<DailyBar> bars() {
        return bars;
    }

    public int size() {
        return bars.size();
    }

    public Optional<DailyBar> last() {
        return bars.isEmpty() ? Optional.empty() : Optional.of(bars.get(bars.size() - 1));
    }

    /** The newest known price: that of the running day, else the last close. */
    public Optional<BigDecimal> price() {
        return running != null ? Optional.of(running.close()) : last().map(DailyBar::close);
    }

    /** The day of {@link #price}. */
    public Optional<LocalDate> priceDay() {
        return running != null ? Optional.of(running.session()) : last().map(DailyBar::session);
    }

    /** The day it is at the home market, whether anything was traded yet or not. */
    public LocalDate today() {
        return today;
    }

    /** The running day as far as it is known; empty outside trading hours. */
    public Optional<DailyBar> running() {
        return Optional.ofNullable(running);
    }

    /**
     * What is traded on an average day of the last three months, in the currency of the prices; empty when the
     * bars carry no volume or only that of a foreign venue.
     */
    public Optional<Double> turnover() {
        if (!homeVolume) return Optional.empty();
        double sum = 0;
        int days = 0;
        for (DailyBar bar : bars.subList(Math.max(0, bars.size() - 63), bars.size())) {
            if (bar.volume() == null) continue;
            sum += bar.volume().doubleValue() * bar.close().doubleValue();
            days++;
        }
        return days < 20 || sum == 0 ? Optional.empty() : Optional.of(sum / days);
    }

    /**
     * How far the price moves on an ordinary day, from the high to the low and including the gap to the day before:
     * Wilder's average true range of 14 days, which begins with the plain average of the first 14, in the currency of the
     * prices. Empty with too short a history.
     */
    public OptionalDouble usualDay() {
        if (bars.size() < USUAL_DAYS) return OptionalDouble.empty();
        double usual = 0;
        for (int i = 0; i < bars.size(); i++) {
            double high = bars.get(i).high().doubleValue(), low = bars.get(i).low().doubleValue();
            double before = bars.get(Math.max(0, i - 1)).close().doubleValue();
            double range = i == 0 ? high - low : Math.max(high, before) - Math.min(low, before);
            usual += i < USUAL_DAYS ? range / USUAL_DAYS : (range - usual) / USUAL_DAYS;
        }
        return OptionalDouble.of(usual);
    }

    /** Something computed from this security once and shared by everybody who looks at it in this run. */
    public synchronized <T> T derive(Class<T> type, Function<IdeaStock, T> compute) {
        Object known = derived.get(type);
        if (known == null) {
            known = compute.apply(this);
            derived.put(type, known);
        }
        return type.cast(known);
    }
}
