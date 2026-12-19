package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.NewsCoverage;
import com.aresstack.aitrader.domain.NewsHeadline;

import java.time.Instant;
import java.util.List;

/**
 * Result of a {@link NewsFilter}: matching headlines plus what the provider delivered.
 *
 * @param periodStart          inclusive start of the selected period, null for all
 * @param sources              distinct sources present in the delivered headlines
 * @param countries            distinct country/region ids present in the delivered headlines
 * @param withoutSource        delivered headlines without source
 * @param withoutCountry       delivered headlines without country/region
 * @param instrumentTagsMissing an instrument filter is set but the provider tagged no headline
 */
public record NewsSelection(List<NewsHeadline> matches, NewsCoverage coverage, Instant periodStart,
                            List<String> sources, List<String> countries, int withoutSource, int withoutCountry,
                            boolean instrumentTagsMissing) {
    public NewsSelection {
        matches = List.copyOf(matches);
        sources = List.copyOf(sources);
        countries = List.copyOf(countries);
    }

    /** The period reaches further back than the delivered headlines; older news are not available here. */
    public boolean periodExceedsCoverage() {
        return coverage.startsAfter(periodStart);
    }
}
