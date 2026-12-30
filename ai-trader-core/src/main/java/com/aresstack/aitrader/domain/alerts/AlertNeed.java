package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;

/** What a condition has to be told about; whoever keeps the alarms fetches exactly that, once for all of them. */
public sealed interface AlertNeed {
    /** The running price. */
    AlertNeed PRICE = new Price();
    /** A look every minute, for dates. */
    AlertNeed TIME = new Time();

    record Price() implements AlertNeed {
    }

    record Time() implements AlertNeed {
    }

    /**
     * Candles of the watched venue, the running one last.
     *
     * @param count how many finished ones the condition looks at
     */
    record Bars(AggregationPeriod period, int count) implements AlertNeed {
    }

    /**
     * Things that happen once: a headline, an insider's purchase, an execution.
     *
     * @param source names who reports them, see {@link Happening#source()}
     */
    record Happenings(String source) implements AlertNeed {
    }

    static AlertNeed bars(AggregationPeriod period, int count) {
        return new Bars(period, count);
    }

    static AlertNeed happenings(String source) {
        return new Happenings(source);
    }
}
