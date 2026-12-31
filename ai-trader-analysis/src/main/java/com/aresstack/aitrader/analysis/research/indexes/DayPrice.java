package com.aresstack.aitrader.analysis.research.indexes;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.today.cards.TodayQuotes;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * What a security costs and what it did on its trading day, by the rule that holds everywhere in the program
 * (docs/domain/boersentage.md): the last trading day stays until the next one has prices.
 *
 * @param price  NaN while nobody knows it
 * @param change against the close of the day before, in percent; NaN while nobody knows it
 * @param day    the trading day both belong to; null while nobody knows it
 * @param at     when the price was made; null for the close of a day that is over
 */
public record DayPrice(double price, double change, LocalDate day, Instant at) {
    public static final DayPrice NONE = new DayPrice(Double.NaN, Double.NaN, null, null);
    /** Up to this part of the price a change is as good as none. */
    private static final double STILL = 0.0005;
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    public boolean known() {
        return price > 0;
    }

    /** From the stored days alone. */
    public static DayPrice of(StockFacts stored) {
        if (stored == null || stored.size() == 0) return NONE;
        return new DayPrice(stored.close(0), stored.change(1, 0), stored.session(), stored.dayOver() ? null : stored.readAt());
    }

    /**
     * From a running price.
     *
     * @param day    the trading day the quote was made on, at its venue; null when the broker does not say when it was made
     * @param stored the days before; null while they are not known
     */
    public static DayPrice of(MarketDataSnapshot quote, LocalDate day, StockFacts stored) {
        DayPrice kept = of(stored);
        BigDecimal last = TodayQuotes.price(quote).orElse(null);
        // A quote of an earlier day than the newest one that is stored tells nothing new.
        if (last == null || day != null && kept.day() != null && day.isBefore(kept.day())) return kept;
        double price = last.doubleValue(), stated = quote.previousClose().map(BigDecimal::doubleValue).filter(close -> close > 0).orElse(Double.NaN);
        double before = day == null ? Double.NaN : before(day, stored);
        LocalDate of = day != null ? day : kept.day();
        Instant at = TodayQuotes.time(quote).orElse(null);
        // The broker's own figure stays as long as it means the same day, so every window shows the same change.
        if (before > 0) return new DayPrice(price, percent(price, Double.isNaN(stated) || Math.abs(stated - before) > Math.abs(stated - price) ? before : stated), of, at);
        // After its end the broker calls the close of the very day the previous one; against that nothing would have moved.
        boolean still = Double.isNaN(stated) || Math.abs(price / stated - 1) <= STILL;
        return new DayPrice(price, still ? Double.NaN : percent(price, stated), of, at);
    }

    /** The close of the trading day before; NaN when the stored days may lack the last ones. */
    private static double before(LocalDate day, StockFacts stored) {
        if (stored == null || stored.size() == 0 || stored.readAt().isBefore(day.atStartOfDay(BERLIN).toInstant())) return Double.NaN;
        return stored.close(stored.session().equals(day) ? 1 : 0);
    }

    private static double percent(double price, double before) {
        return (price / before - 1) * 100;
    }
}
