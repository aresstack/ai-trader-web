package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/** What a run asks about the few securities that stand out. Every answer may take a moment and may be missing. */
public interface IdeaFacts {
    /**
     * The price right now.
     *
     * @param last the newest trade; {@code null} when unknown
     * @param bid  {@code null} while nobody quotes one
     * @param ask  {@code null} while nobody quotes one
     */
    record Quote(BigDecimal last, BigDecimal bid, BigDecimal ask, String venue, Instant at) {
        /** The gap between bid and ask in percent of the ask; empty without both. */
        public OptionalDouble spreadPercent() {
            if (bid == null || ask == null || bid.signum() <= 0 || ask.signum() <= 0 || ask.compareTo(bid) < 0) return OptionalDouble.empty();
            return OptionalDouble.of((ask.doubleValue() - bid.doubleValue()) / ask.doubleValue() * 100);
        }
    }

    /**
     * What the calendar knows about a stretch of time.
     *
     * @param nextReport day of the next quarterly report; {@code null} when it is not known
     */
    record Dates(List<IdeaDate> dates, LocalDate nextReport) {
        public Dates {
            dates = List.copyOf(dates);
        }

        public static Dates none() {
            return new Dates(List.of(), null);
        }
    }

    default Optional<Quote> quote(IdeaSecurity security) {
        return Optional.empty();
    }

    default Dates dates(IdeaSecurity security, LocalDate from, LocalDate to) {
        return Dates.none();
    }

    /** What one unit of a currency costs in euros; empty when no rate is known. */
    default OptionalDouble euros(String currency) {
        return "EUR".equals(currency) ? OptionalDouble.of(1) : OptionalDouble.empty();
    }

    /** What money in this currency earns in a year without risk, as a fraction; empty when no reference rate is known. */
    default OptionalDouble rate(String currency, int days) {
        return OptionalDouble.empty();
    }

    /** How much the price of a share fluctuates, now and over the last twelve months; empty while too few days are known. */
    default Optional<VolatilityProfile> fluctuation(IdeaSecurity security) {
        return Optional.empty();
    }

    /** Knows nothing; everything that depends on it is then stated as unknown. */
    static IdeaFacts none() {
        return new IdeaFacts() {
        };
    }
}
