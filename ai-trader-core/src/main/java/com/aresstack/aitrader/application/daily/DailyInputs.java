package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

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
 * @param world     what was reported about the world in the period of the report; null when nothing could be read
 * @param dates     dates of any kind, from a week back, because an evening looks up what came of them, to ten days ahead
 * @param ideas     what became of the program's trade ideas; empty when it has none
 * @param gaps      what could not be read and why, one line each
 */
public record DailyInputs(DailyKind kind, Instant now, ZoneId zone, List<Market> markets, List<Rate> rates, List<Value> values,
                          Depot depot, World world, List<Appointment> dates, List<Idea> ideas, List<String> gaps) {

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

    /** What is paid for an index before its exchange opens, against the last close. */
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

    /**
     * Why a value moved, as far as a headline or a date says so.
     *
     * @param headline true when the text is a headline somebody else wrote, false for the program's own words
     */
    public record Cause(String text, boolean headline, String source, String url, Instant at) {
    }

    /**
     * One of the user's securities.
     *
     * @param key        stable id of the security in the program
     * @param held       true when it is in the depot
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
    public record Value(String key, String name, String isin, String symbol, String country, boolean held, BigDecimal price, String currency,
                        LocalDate session, boolean running, boolean early, Double percent, Double week, Double usual, BigDecimal low,
                        List<Cause> causes, ProductSituation product, Value underlying, String advice, String source, Instant at) {
        public Value {
            Objects.requireNonNull(key, "key");
            name = name == null || name.isBlank() ? key : name.strip();
            isin = text(isin);
            symbol = text(symbol);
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

    /**
     * What everything in the depot together won or lost, counted with the pieces held now.
     *
     * @param practice true for the practice account
     * @param day      the day it happened on; what did not trade then counts as unchanged. For a week its last day
     * @param amount   the same in money; null where only the percentage is worth telling
     * @param without  names of what has no price and is left out; empty when the figures cover everything
     */
    public record Depot(boolean practice, LocalDate day, double percent, BigDecimal amount, String currency, List<String> without) {
        public Depot {
            currency = text(currency);
            without = copy(without);
        }
    }

    /**
     * World affairs of the period.
     *
     * @param reports how many headlines were read, those about single companies included
     * @param affairs the events they tell of, the most important first
     */
    public record World(int reports, List<Affair> affairs) {
        public World {
            affairs = copy(affairs);
        }
    }

    /**
     * An event in the world that was reported about in the period, with what usually follows from it.
     *
     * @param id        the event's id in the world situation
     * @param title     e.g. "Zinspolitik der Fed"
     * @param reports   how many headlines of the period belong to it
     * @param occasion  what the calendar had for it that day, in the evening; null for nothing
     * @param course    the direction the consequences are told for, in the event's own words, e.g. "Zinsen sinken"
     * @param reported  true when that is where the headlines point, false when it is only assumed
     * @param headlines the best of them
     * @param effects   which industries feel it, the surest first
     * @param own       which of the user's securities it reaches, the surest first
     */
    public record Affair(String id, String title, int reports, Occasion occasion, String course, boolean reported, List<Headline> headlines,
                         List<Effect> effects, List<Effect> own) {
        public Affair {
            title = text(title);
            course = text(course);
            headlines = copy(headlines);
            effects = copy(effects);
            own = copy(own);
        }
    }

    /**
     * A date that has come and for which the calendar has no figure to compare: a summit, an election, some releases.
     *
     * @param source who named the day
     */
    public record Occasion(String title, String source, String url) {
    }

    public record Headline(String id, Instant time, String text, boolean german, String source, String url) {
    }

    /**
     * What an event means for an industry or a company.
     *
     * @param who    e.g. "Autohersteller außerhalb der USA", or the company's name
     * @param isin   the company's ISIN; empty for an industry
     * @param helps  true when it gains, false when it suffers
     * @param guess  true when the connection is plausible and nothing more
     * @param reason in whole sentences
     * @param source where the reason was read; empty for a guess
     */
    public record Effect(String who, String isin, boolean helps, boolean guess, String reason, String source, String url) {
        public Effect {
            who = text(who);
            isin = text(isin);
            reason = text(reason);
            source = text(source);
            url = text(url);
        }
    }

    /**
     * A date of the calendar.
     *
     * @param usual how far the price usually jumps after the company's results, in percent; null when unknown
     */
    public record Appointment(CalendarItem item, Double usual) {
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
