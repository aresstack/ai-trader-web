package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Invented values for the tests of this package. */
public final class Watching {
    public static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** Wednesday evening in Berlin, New York trades. */
    public static final ZonedDateTime EVENING = ZonedDateTime.of(2026, 12, 16, 18, 30, 0, 0, BERLIN);
    public static final LocalDate TODAY = EVENING.toLocalDate();
    public static final String ISIN = "US0000DEMO10";
    public static final Listing NEW_YORK = new Listing(new ListingId("DEMO.NNM"), "DEMO", "NNM", "Nasdaq", "USD", null);
    public static final WatchlistEntry ENTRY = new WatchlistEntry("Demo Corp", NEW_YORK, "", ISIN, "DEMO10");

    private Watching() {
    }

    public static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    /** A price of the running session. */
    public static MarketDataSnapshot price(String last, String before) {
        return price(last, before, last, last, null, EVENING.toInstant());
    }

    public static MarketDataSnapshot price(String last, String before, String low, String high, String volume, Instant time) {
        return new MarketDataSnapshot(NEW_YORK, "realtime", Optional.of(new Quote(d(last), null, time)), null, null,
                Optional.of(d(before)), null, Optional.of(d(high)), Optional.of(d(low)),
                volume == null ? Optional.empty() : Optional.of(d(volume)), time);
    }

    /**
     * Daily bars of 13 months up to a day: they swing between 100 and 101 at the close, with one low of 80 and one high
     * of 130 in between.
     */
    static List<DailyBar> bars(LocalDate last) {
        List<DailyBar> bars = new ArrayList<>();
        int number = 0;
        for (LocalDate day = last.minusDays(395); !day.isAfter(last); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            BigDecimal close = number++ % 2 == 0 ? d("100") : d("101");
            BigDecimal low = day.equals(LocalDate.of(2026, 5, 4)) ? d("80") : d("99");
            BigDecimal high = day.equals(LocalDate.of(2026, 9, 1)) ? d("130") : d("102");
            bars.add(new DailyBar(day, close, high, low, close, d("1000000")));
        }
        return bars;
    }

    public static WatchFigures figures(LocalDate last) {
        return WatchFigures.of(bars(last), List.of(), EVENING.toInstant()).orElseThrow();
    }

    public static Watched watched(MarketDataSnapshot price) {
        return new Watched(ENTRY, price, figures(TODAY.minusDays(1)), null, List.of(), EVENING);
    }

    static List<String> texts(List<WatchHint> hints) {
        return hints.stream().map(WatchHint::text).toList();
    }
}
