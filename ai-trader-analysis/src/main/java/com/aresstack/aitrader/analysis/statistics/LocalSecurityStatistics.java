package com.aresstack.aitrader.analysis.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.statistics.SecurityStatistics;
import com.aresstack.aitrader.domain.statistics.IndustryCourse;
import com.aresstack.aitrader.domain.statistics.MarketBeta;
import com.aresstack.aitrader.domain.statistics.SpanRisk;
import com.aresstack.aitrader.domain.statistics.VolatilityPoint;
import com.aresstack.aitrader.domain.statistics.VolatilityProfile;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * {@link SecurityStatistics} computed from the stored trading days. An answer rests on finished days only, so it changes
 * once a day and is kept for a quarter of an hour; that nothing was known is forgotten after a minute, because the days of
 * a market arrive in the background.
 */
public final class LocalSecurityStatistics implements SecurityStatistics {
    /** Where the days come from. Nothing here may ask the broker for a share. */
    public interface Source {
        /** The home market a security's stored days belong to; empty when nothing is stored. */
        Optional<HomeMarket> home(String isin);

        /** The newest finished days of a security, at least {@code sessions} of them when so many are stored. */
        Optional<PriceHistory> days(String isin, HomeMarket market, int sessions);

        /** The days of the index that stands for a market, under the name people know it by; may be read from the broker. */
        Optional<PriceHistory> index(HomeMarket market, int sessions);

        /** The companies a share is compared with; empty when its industry is not known. */
        Optional<Industry> industry(String isin, HomeMarket market);
    }

    /**
     * @param label  what the companies have in common, e.g. "Halbleiter"
     * @param others their ISINs without the share itself
     */
    public record Industry(String label, List<String> others) {
        public Industry {
            others = List.copyOf(others);
        }
    }

    private static final Duration KNOWN = Duration.ofMinutes(15);
    private static final Duration UNKNOWN = Duration.ofMinutes(1);

    private record Kept(Optional<?> answer, Instant until) {
    }

    private final Source source;
    private final Clock clock;
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();

    public LocalSecurityStatistics(Source source, Clock clock) {
        this.source = source;
        this.clock = clock;
    }

    @Override public Optional<HomeMarket> home(String isin) {
        return isin == null || isin.isBlank() ? Optional.empty() : keep("home", "", isin, () -> source.home(isin));
    }

    @Override public Optional<VolatilityProfile> volatility(String isin, HomeMarket market) {
        return keep("volatility", market.id(), isin, () -> source.days(isin, market, VolatilityMeasure.SESSIONS + 1).flatMap(VolatilityMeasure::of));
    }

    @Override public List<VolatilityPoint> volatilityCourse(String isin, HomeMarket market) {
        return keep("course", market.id(), isin, () -> source.days(isin, market, VolatilityMeasure.SESSIONS + 1).map(VolatilityMeasure::course)
                .filter(course -> !course.isEmpty())).orElse(List.of());
    }

    @Override public Optional<MarketBeta> beta(String isin, HomeMarket market) {
        return keep("beta", market.id(), isin, () -> index(market).flatMap(index -> index.isin().equalsIgnoreCase(isin) ? Optional.empty()
                : source.days(isin, market, BetaMeasure.SESSIONS + 1).flatMap(days -> BetaMeasure.of(days, index))));
    }

    /** Read once for all shares of the market; a few days more than a share needs, because the holidays differ. */
    private Optional<PriceHistory> index(HomeMarket market) {
        return keep("index", market.id(), "", () -> source.index(market, BetaMeasure.SESSIONS + 20));
    }

    @Override public List<SpanRisk> risks(String isin, HomeMarket market) {
        return keep("risks", market.id(), isin, () -> source.days(isin, market, SpanMeasure.SESSIONS + 1)
                .map(days -> SpanMeasure.of(days, fiveYears(market).filter(index -> !index.isin().equalsIgnoreCase(isin)).orElse(null)))).orElse(List.of());
    }

    /** Kept apart from {@link #index(HomeMarket)}: a year of days is enough for the lists, five years only serve a share somebody looks at. */
    private Optional<PriceHistory> fiveYears(HomeMarket market) {
        return keep("five years", market.id(), "", () -> source.index(market, SpanMeasure.SESSIONS + 60)).or(() -> index(market));
    }

    @Override public Optional<IndustryCourse> industry(String isin, HomeMarket market) {
        return keep("industry", market.id(), isin, () -> source.industry(isin, market).filter(industry -> industry.others().size() >= IndustryMeasure.FEWEST)
                .flatMap(industry -> source.days(isin, market, IndustryMeasure.SESSIONS + 1).flatMap(share -> {
                    List<PriceHistory> others = new ArrayList<>();
                    for (String other : industry.others()) source.days(other, market, IndustryMeasure.SESSIONS + 10).ifPresent(others::add);
                    return IndustryMeasure.of(share, industry.label(), others);
                })));
    }

    @SuppressWarnings("unchecked")
    private <T> Optional<T> keep(String kind, String market, String isin, Supplier<Optional<T>> compute) {
        String key = kind + '|' + market + '|' + isin.strip().toUpperCase(Locale.ROOT);
        Instant now = clock.instant();
        Kept known = kept.get(key);
        if (known != null && now.isBefore(known.until())) return (Optional<T>) known.answer();
        // Two callers may compute the same at once; that costs a moment and changes nothing.
        Optional<T> answer = compute.get();
        kept.put(key, new Kept(answer, now.plus(answer.isPresent() ? KNOWN : UNKNOWN)));
        return answer;
    }
}
