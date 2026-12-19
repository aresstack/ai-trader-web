package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * What the provider actually delivered: count and time span of the loaded headlines.
 *
 * @param oldest null when nothing was delivered
 * @param newest null when nothing was delivered
 */
public record NewsCoverage(int total, Instant oldest, Instant newest, NewsHistoryMode mode) {
    public NewsCoverage {
        mode = mode == null ? NewsHistoryMode.SNAPSHOT : mode;
    }

    public static NewsCoverage of(List<NewsHeadline> headlines, NewsHistoryMode mode) {
        Instant oldest = headlines.stream().map(NewsHeadline::time).min(Comparator.naturalOrder()).orElse(null);
        Instant newest = headlines.stream().map(NewsHeadline::time).max(Comparator.naturalOrder()).orElse(null);
        return new NewsCoverage(headlines.size(), oldest, newest, mode);
    }

    public boolean empty() {
        return total == 0;
    }

    /** True when the period starts before the oldest delivered headline, i.e. it is not fully covered. */
    public boolean startsAfter(Instant periodStart) {
        return periodStart != null && oldest != null && periodStart.isBefore(oldest);
    }
}
