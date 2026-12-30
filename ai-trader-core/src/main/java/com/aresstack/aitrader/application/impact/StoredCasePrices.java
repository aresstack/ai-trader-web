package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** Reads the closes from the daily bars the application collects for whole markets anyway. */
public final class StoredCasePrices implements CasePrices {
    /** The longest event plus the weeks before it that tell how restless a share usually is. */
    public static final int SESSIONS = 160;

    private static final HomeMarket EUROPE = IndexUniverses.defaults().stream()
            .filter(definition -> definition.code().equals("estoxx50")).findFirst().orElseThrow().market();

    private final Supplier<Optional<DailyHistory>> history;

    public StoredCasePrices(Supplier<Optional<DailyHistory>> history) {
        this.history = history;
    }

    /** The market whose listing carries a company's prices. */
    public static HomeMarket market(Company.Market market) {
        return switch (market) {
            case US -> HomeMarket.US;
            case DE -> HomeMarket.GERMANY;
            case EU -> EUROPE;
        };
    }

    @Override public Optional<Closes> closes(Company company) {
        DailyHistory bars = history.get().orElse(null);
        if (bars == null || company.isin().isEmpty()) return Optional.empty();
        Optional<DailySeries> series = bars.stored(company.isin(), market(company.market()), SESSIONS);
        // A foreign share on the own watchlist is usually read at its German listing.
        if (series.isEmpty() && company.market() != Company.Market.DE) series = bars.stored(company.isin(), HomeMarket.GERMANY, SESSIONS);
        return series.map(StoredCasePrices::newest).filter(closes -> !closes.isEmpty());
    }

    private static Closes newest(DailySeries series) {
        List<DailyBar> bars = series.recent(SESSIONS);
        long[] days = new long[bars.size()];
        double[] closes = new double[bars.size()];
        int used = 0;
        for (DailyBar bar : bars) {
            double close = bar.close().doubleValue();
            LocalDate day = bar.session();
            if (close <= 0) continue;
            days[used] = day.toEpochDay();
            closes[used++] = close;
        }
        String currency = series.listing().currency();
        return new Closes(currency, java.util.Arrays.copyOf(days, used), java.util.Arrays.copyOf(closes, used));
    }
}
