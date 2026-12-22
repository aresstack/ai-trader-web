package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.EarningsDate;

import java.util.Optional;

/**
 * The broker's own earnings date of a security. The screener only supplements what this port
 * does not know.
 */
public interface EarningsCalendarPort {
    /** Source name shown next to dates from this port. */
    String sourceName();

    /** The report date the broker lists for the security; empty when it lists none. */
    Optional<EarningsDate> earnings(String isin);

    /** A broker connection that lists no earnings dates. */
    static EarningsCalendarPort none(String sourceName) {
        return new EarningsCalendarPort() {
            @Override public String sourceName() {
                return sourceName;
            }

            @Override public Optional<EarningsDate> earnings(String isin) {
                return Optional.empty();
            }
        };
    }
}
