package com.aresstack.aitrader.adapter.local.currency;

import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Entry point of the exchange rates for the composition root. */
public final class CurrencyStorage {
    /** Invented rates of the demo per euro; the dollar as in the demo market. */
    private static final Map<String, Double> DEMO = Map.ofEntries(Map.entry("USD", 1.25), Map.entry("GBP", 0.85), Map.entry("CHF", 0.95),
            Map.entry("JPY", 160.0), Map.entry("CAD", 1.6), Map.entry("AUD", 1.75), Map.entry("SEK", 11.5), Map.entry("NOK", 11.8),
            Map.entry("DKK", 7.46), Map.entry("HKD", 9.75), Map.entry("CNY", 8.8), Map.entry("INR", 108.0), Map.entry("KRW", 1600.0),
            Map.entry("SGD", 1.65), Map.entry("PLN", 4.3), Map.entry("CZK", 25.0), Map.entry("HUF", 390.0), Map.entry("ZAR", 22.0),
            Map.entry("BRL", 6.4), Map.entry("MXN", 23.0), Map.entry("TRY", 48.0), Map.entry("ILS", 4.2), Map.entry("NZD", 1.95));
    private static final int DEMO_YEARS = 11;

    private CurrencyStorage() {
    }

    /**
     * The service without a connection; {@link SharedCurrencyRates#complete} adds the pairs a connection
     * quotes. In demo mode an invented course without network access; otherwise the reference rates of the
     * European Central Bank, kept in the directory.
     *
     * @param bank told how every request to the bank went
     */
    public static SharedCurrencyRates rates(Path directory, TradingEnvironment environment, RequestReport bank) {
        ReferenceRateSource references = environment.mode() == TradingMode.DEMO ? demo(LocalDate.now(environment.clock()))
                : new EcbExchangeRates(directory, environment.clock(), environment.worker(), bank);
        return new SharedCurrencyRates(references, environment.clock(), environment.worker());
    }

    /** A quiet course of each currency that ends with the value of the demo on the given day. */
    static ReferenceRateSource demo(LocalDate today) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = today.minusYears(DEMO_YEARS); !day.isAfter(today); day = day.plusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) days.add(day);
        }
        Map<String, double[]> rows = new TreeMap<>();
        DEMO.forEach((currency, last) -> {
            double phase = currency.hashCode() % 7;
            double[] row = new double[days.size()];
            for (int i = 0; i < row.length; i++) {
                double back = today.toEpochDay() - days.get(i).toEpochDay();
                // The Danish krone is tied to the euro; the others swing by a few percent.
                double swing = currency.equals("DKK") ? 0.001 : 0.06;
                double wave = Math.sin(back / (180 + 20 * phase)) + 0.3 * Math.sin(back / 31);
                row[i] = Math.round(last * (1 + swing * wave) * 1e5) / 1e5;
            }
            rows.put(currency, row);
        });
        return ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs (Demo)", days, rows));
    }
}
