package com.aresstack.aitrader.adapter.local.derivative;

import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.trading.derivative.InterestRateSource;
import com.aresstack.aitrader.application.trading.derivative.RateTable;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Entry point of the interest rate supply for the composition root. */
public final class CarryStorage {
    private CarryStorage() {
    }

    /**
     * Reference rates for EUR and USD. In demo mode a fixed synthetic curve without network access;
     * otherwise the public publications, cached in {@code reference-rates.json} of the directory.
     *
     * @param euro   told how the requests to the European Central Bank went
     * @param dollar told how the requests to the U.S. Treasury went
     */
    public static InterestRateSource rates(Path directory, TradingEnvironment environment, RequestReport euro, RequestReport dollar) {
        if (environment.mode() == TradingMode.DEMO) return demo();
        return new ReferenceRates(directory, environment.clock(), environment.worker(), euro, dollar);
    }

    /** A flat synthetic curve: 2 % for EUR, 4 % for USD, valid from 2000 on. */
    static InterestRateSource demo() {
        LocalDate from = LocalDate.of(2000, 1, 1);
        return new RateTable(Map.of(
                "EUR", new RateTable.Series("Demo", RateTable.Convention.CONTINUOUS, flat(from, "2.0")),
                "USD", new RateTable.Series("Demo", RateTable.Convention.CONTINUOUS, flat(from, "4.0")))) {
            // Demo rates do not age.
            @Override public com.aresstack.aitrader.domain.trading.Sourced<BigDecimal> rate(String currency, LocalDate on, long tenorDays) {
                var rate = super.rate(currency, on, tenorDays);
                return rate.available() ? rate.withQuality(com.aresstack.aitrader.domain.trading.DataQuality.FIXTURE) : rate;
            }
        };
    }

    private static NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> flat(LocalDate from, String percent) {
        NavigableMap<LocalDate, NavigableMap<Integer, BigDecimal>> curves = new TreeMap<>();
        curves.put(from, new TreeMap<>(Map.of(1, new BigDecimal(percent))));
        return curves;
    }
}
