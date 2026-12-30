package com.aresstack.aitrader.application.company;

import com.aresstack.aitrader.application.events.PastFigures;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Former quarters of a company: what it reported itself with the true last day of each quarter, and next to it what
 * had been expected where a provider knows that.
 *
 * <p>The two sources are joined by the number of the fiscal quarter, because a provider's date can be the end of a
 * calendar quarter while the company's quarter ended a month or two earlier. A provider that counts the fiscal years
 * differently would put an expectation next to the wrong quarter; the results tell, and then its figures stay out.
 */
public final class QuarterResults implements PastFigures {
    /** Results come once a quarter; the calendar asks for the same companies again and again. */
    private static final Duration FRESH = Duration.ofHours(12);
    /** What a company calls its profit and what analysts count differ by one-off items, seldom by more than this. */
    private static final double SAME_RESULT = 0.35;
    private static final int KEPT = 300;

    /**
     * A quarter as the company reported it.
     *
     * @param year fiscal year in the company's own counting
     */
    public record Reported(int year, int quarter, LocalDate end, BigDecimal earningsPerShare, BigDecimal revenue, String currency) {
        public Reported {
            Objects.requireNonNull(end, "end");
        }
    }

    /** What had been expected for a fiscal quarter, and the result as the same provider counts it. */
    public record Expected(int year, int quarter, BigDecimal estimate, BigDecimal actual) {
    }

    private record Kept(Instant read, List<Quarter> quarters) {
    }

    private final Function<String, List<Reported>> reported;
    private final Function<String, List<Expected>> expected;
    private final Clock clock;
    private final Map<String, Kept> kept = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Kept> eldest) {
            return size() > KEPT;
        }
    };

    /**
     * @param reported the company's own quarters by its US ticker symbol; empty when it files none
     * @param expected the expectations of a provider; empty without access to it
     */
    public QuarterResults(Function<String, List<Reported>> reported, Function<String, List<Expected>> expected, Clock clock) {
        this.reported = Objects.requireNonNull(reported, "reported");
        this.expected = expected == null ? symbol -> List.of() : expected;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public List<Quarter> of(String symbol, int most) {
        String ticker = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
        if (ticker.isEmpty() || most < 1) return List.of();
        Instant now = clock.instant();
        synchronized (kept) {
            Kept known = kept.get(ticker);
            if (known != null && now.isBefore(known.read().plus(FRESH))) return known.quarters().stream().limit(most).toList();
        }
        List<Reported> own = reported.apply(ticker);
        List<Quarter> quarters = own.isEmpty() ? List.of() : joined(own, expectations(ticker));
        synchronized (kept) {
            kept.put(ticker, new Kept(now, quarters));
        }
        return quarters.stream().limit(most).toList();
    }

    /** The company's own figures stand without the provider's. */
    private List<Expected> expectations(String ticker) {
        try {
            return expected.apply(ticker);
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    static List<Quarter> joined(List<Reported> own, List<Expected> foreign) {
        List<Expected> usable = sameCounting(own, foreign) ? foreign : List.of();
        List<Quarter> quarters = new ArrayList<>();
        for (Reported quarter : own) {
            Expected match = usable.stream().filter(entry -> entry.year() == quarter.year() && entry.quarter() == quarter.quarter()
                    && entry.estimate() != null && entry.actual() != null).findFirst().orElse(null);
            // An expectation is only to be compared with the result the same provider counts.
            quarters.add(new Quarter(quarter.end(), null, match == null ? null : match.estimate(), match == null ? quarter.earningsPerShare() : match.actual(),
                    null, quarter.revenue(), quarter.currency()));
        }
        quarters.sort(Comparator.comparing(Quarter::periodEnd).reversed());
        return List.copyOf(quarters);
    }

    /** Whether the results agree with the company's own best when the years mean the same, not when they are a year apart. */
    private static boolean sameCounting(List<Reported> own, List<Expected> foreign) {
        double same = distance(own, foreign, 0);
        return same <= SAME_RESULT && same <= distance(own, foreign, 1) && same <= distance(own, foreign, -1);
    }

    /** How far apart the results are on average, as a part of them; infinite when nothing can be compared. */
    private static double distance(List<Reported> own, List<Expected> foreign, int years) {
        double sum = 0;
        int count = 0;
        for (Expected entry : foreign) {
            if (entry.actual() == null) continue;
            for (Reported quarter : own) {
                if (quarter.earningsPerShare() == null || quarter.quarter() != entry.quarter() || quarter.year() != entry.year() + years) continue;
                double mine = quarter.earningsPerShare().doubleValue();
                double other = entry.actual().doubleValue();
                double size = Math.max(Math.max(Math.abs(mine), Math.abs(other)), 0.05);
                sum += Math.abs(mine - other) / size;
                count++;
            }
        }
        return count == 0 ? Double.POSITIVE_INFINITY : sum / count;
    }
}
