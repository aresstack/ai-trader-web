package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Everything the program knows at the moment a report is written. Plain data without a word of the report:
 * whatever is missing is missing, and {@code gaps} says why.
 *
 * @param now       the moment the data are from
 * @param zone      the zone the reader lives in; days and times are said in it
 * @param markets   indexes, the most important first
 * @param rates     interest rates and exchange rates
 * @param values    the securities in the depot and on the watchlists, each once
 * @param depot     how the depot as a whole moved; null when unknown
 * @param headlines news of the period the report covers, newest first
 * @param dates     dates of any kind, from a week back, because an evening looks up what came of them, to ten days ahead
 * @param ideas     what became of the program's trade ideas; empty when it has none
 * @param gaps      what could not be read and why, one line each
 */
public record DailyInputs(DailyKind kind, Instant now, ZoneId zone, List<Market> markets, List<Rate> rates, List<Value> values,
                          Depot depot, List<Headline> headlines, List<CalendarEntry> dates, List<Idea> ideas, List<String> gaps) {

    /**
     * How an index stands.
     *
     * @param country ISO code of its country
     * @param session the trading day of the last price
     * @param running true while that day is still going on
     * @param percent the move of that day; null when unknown
     * @param week    the move since the last close of the week before; null when unknown
     * @param ahead   where it is traded ahead of today's opening; null when it is not, or when it has opened
     */
    public record Market(String country, String name, String isin, LocalDate session, boolean running, BigDecimal level,
                         Double percent, Double week, Ahead ahead, String source, Instant at) {
    }

    /** What banks quote for an index before its exchange opens, against the last close. */
    public record Ahead(BigDecimal level, double percent, String source, Instant at) {
    }

    /**
     * A rate of interest or an exchange rate.
     *
     * @param id     e.g. "UST10Y" or {@link #EURO_DOLLAR}
     * @param before the value of the day before; null when unknown
     * @param week   the value a week before; null when unknown
     */
    public record Rate(String id, String name, double value, Double before, Double week, LocalDate day, String source) {
        /** The dollars one euro costs. */
        public static final String EURO_DOLLAR = "EURUSD";
    }

    /** Why a value moved, as far as a headline or a date says so. */
    public record Cause(String text, String source, String url, Instant at) {
    }

    /**
     * One of the user's securities.
     *
     * @param key        stable id of the security in the program
     * @param held       true when it is in the depot
     * @param industry   industry in plain German; empty when unknown
     * @param country    ISO code of its home market; empty when unknown
     * @param session    the trading day the move belongs to
     * @param running    true while that day is still going on
     * @param early      true when the price comes from a German exchange before the home market has opened
     * @param percent    the move of the day; null when unknown
     * @param week       the move of the week; null when unknown
     * @param usual      how much it moves on an ordinary day, in percent; null when unknown
     * @param low        the lowest price of a year; null when unknown
     * @param product    how it stands when it is a warrant or another derivative, with its terms and levels; null otherwise
     * @param underlying the security behind a derivative with its own move; null when there is none or it is unknown
     * @param advice     what is to do about a derivative, e.g. that a change is due; empty for nothing
     */
    public record Value(String key, String name, String isin, String symbol, String industry, String country, boolean held,
                        BigDecimal price, String currency, LocalDate session, boolean running, boolean early, Double percent, Double week,
                        Double usual, BigDecimal low, List<Cause> causes, ProductSituation product,
                        Value underlying, String advice, String source, Instant at) {
        public Value {
            Objects.requireNonNull(key, "key");
            name = name == null || name.isBlank() ? key : name.strip();
            isin = text(isin);
            symbol = text(symbol);
            industry = text(industry);
            country = text(country);
            currency = text(currency);
            causes = causes == null ? List.of() : List.copyOf(causes);
            advice = text(advice);
            source = text(source);
        }

        public boolean derivative() {
            return product != null;
        }

        ProductType type() {
            return product == null ? ProductType.UNKNOWN : product.link().type();
        }

        /** The last day of a derivative; null for one without end and for every other security. */
        LocalDate end() {
            return product == null ? null : product.lastDay().orElse(null);
        }

        /** How far the underlying may still move against a knock-out before it ends, in percent; null without such a level. */
        Double toKnockOut() {
            if (product == null || !type().hasBarrier()) return null;
            return product.barrier().map(ProductSituation.Level::move).map(move -> (type().gainsWhenUnderlyingRises() ? -1 : 1) * move.doubleValue() * 100).orElse(null);
        }

        /** The move that counts in a report: of the week on Saturday, of the day otherwise. */
        Double move(DailyKind kind) {
            return kind == DailyKind.WEEK ? week : percent;
        }
    }

    /** How the depot moved, in percent and in money. */
    public record Depot(double percent, BigDecimal amount, String currency) {
    }

    /**
     * @param countries ISO codes of the countries it names
     * @param company   true when it is about a single company
     */
    public record Headline(String id, Instant time, String text, boolean german, Set<String> countries, boolean company, String source,
                           String url) {
    }

    /**
     * One of the program's trade ideas.
     *
     * @param sentence what there is to say about it, as a whole sentence
     */
    public record Idea(String name, State state, String sentence) {
        public enum State {NEW, HELD, TARGET, STOP, EXPIRED}
    }

    public DailyInputs {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(zone, "zone");
        markets = copy(markets);
        rates = copy(rates);
        values = copy(values);
        headlines = copy(headlines);
        dates = copy(dates);
        ideas = copy(ideas);
        gaps = copy(gaps);
    }

    public LocalDate today() {
        return now.atZone(zone).toLocalDate();
    }

    private static <T> List<T> copy(List<T> list) {
        return list == null ? List.of() : List.copyOf(list);
    }

    private static String text(String text) {
        return text == null ? "" : text.strip();
    }
}
