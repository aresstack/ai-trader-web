package com.aresstack.aitrader.application.volatility;

import com.aresstack.aitrader.domain.statistics.VolatilityPoint;

import java.time.LocalDate;
import java.util.List;

/**
 * Keeps what the market expected on each day. Nobody delivers that for a share afterwards, so its course begins on the
 * day it was first looked at. Safe for several threads.
 */
public interface ExpectedDiary {
    /** The last value of a day counts. */
    void note(String isin, LocalDate day, double volatility);

    /** What was noted, the oldest day first. */
    List<VolatilityPoint> course(String isin);

    static ExpectedDiary none() {
        return new ExpectedDiary() {
            @Override public void note(String isin, LocalDate day, double volatility) {
            }

            @Override public List<VolatilityPoint> course(String isin) {
                return List.of();
            }
        };
    }
}
