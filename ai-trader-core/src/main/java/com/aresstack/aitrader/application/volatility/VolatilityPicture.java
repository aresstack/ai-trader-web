package com.aresstack.aitrader.application.volatility;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.statistics.VolatilityComparison;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * How much a security fluctuates, and how much the market expects it to.
 *
 * @param instrument     what was asked for, maybe a warrant
 * @param subject        what fluctuates: the underlying of a warrant, else the security itself
 * @param actual         what the price did, from daily closes
 * @param actualCourse   the fluctuation of the last month as it stood on every day of the last year
 * @param expectedCourse the same for what was expected; short or empty while it is only being collected
 * @param own            what the price of the warrant asked for contains
 * @param close          last daily close of the subject, in {@code currency}; empty when unknown
 * @param loadingActual  daily prices are on their way
 * @param searching      warrants are being looked for
 */
public record VolatilityPicture(Instrument instrument, Instrument subject, Optional<VolatilityProfile> actual, List<VolatilityPoint> actualCourse,
                                Optional<ExpectedVolatility> expected, List<VolatilityPoint> expectedCourse, Optional<Own> own,
                                OptionalDouble close, String currency, boolean loadingActual, boolean searching) {
    /** Values of a course from which on it can tell what is much and what is little. */
    private static final int COMPARABLE = VolatilityProfile.COMPARABLE;
    /** How many times as high as that of comparable products the volatility in a price may be. */
    private static final double DEAR = com.aresstack.aitrader.domain.finder.ProductRules.DEAREST_VOLATILITY;

    /**
     * @param volatility what the price of the warrant contains
     * @param peers      what comparable ones contain; empty without enough of them
     */
    public record Own(double volatility, OptionalDouble peers) {
        /** Clearly dearer than comparable ones, by the rule of thumb that holds everywhere in the program. */
        public boolean dear() {
            return peers.isPresent() && volatility > peers.getAsDouble() * DEAR;
        }
    }

    public VolatilityPicture {
        actualCourse = List.copyOf(actualCourse);
        expectedCourse = List.copyOf(expectedCourse);
        currency = currency == null ? "" : currency;
    }

    /** Whether the warrants are dear, usual or cheap for what the price did in the last twelve months. */
    public Optional<VolatilityComparison> comparison() {
        return expected.flatMap(now -> actual.flatMap(past -> past.compare(now.value(), now.days())));
    }

    /** The share of the days of the last year that were calmer than now, 0 to 1; by what was expected when enough of that is known. */
    public OptionalDouble rank() {
        if (rankedByExpected()) {
            double now = expected.orElseThrow().value();
            return OptionalDouble.of((double) expectedCourse.stream().filter(point -> point.volatility() < now).count() / expectedCourse.size());
        }
        return actual.map(profile -> profile.spans().get(0)).filter(VolatilityProfile.Span::comparable)
                .map(span -> OptionalDouble.of(span.rank())).orElse(OptionalDouble.empty());
    }

    public boolean rankedByExpected() {
        return expected.isPresent() && expectedCourse.size() >= COMPARABLE;
    }

    /** What a usual day moves the price, as a fraction of it: by what is expected, else by what there was. */
    public OptionalDouble usualDay() {
        OptionalDouble yearly = expected.map(now -> OptionalDouble.of(now.value()))
                .orElseGet(() -> actual.map(past -> OptionalDouble.of(past.recent())).orElse(OptionalDouble.empty()));
        return yearly.isEmpty() ? yearly : OptionalDouble.of(yearly.getAsDouble() / Math.sqrt(VolatilityProfile.YEAR));
    }

    /** The same in the currency of the price. */
    public OptionalDouble usualDayAmount() {
        OptionalDouble day = usualDay();
        return day.isEmpty() || close.isEmpty() ? OptionalDouble.empty() : OptionalDouble.of(day.getAsDouble() * close.getAsDouble());
    }

    public boolean empty() {
        return actual.isEmpty() && expected.isEmpty() && own.isEmpty();
    }
}
