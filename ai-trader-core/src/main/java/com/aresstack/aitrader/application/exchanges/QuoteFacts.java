package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.timesales.TradeText;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The few figures that place the price of a security at one venue, for the window "Kurse" and for the advisors: what it has
 * moved since the day before, where it lies between the lowest and the highest price of the day and of the last 52 weeks, and
 * whether more is traded than usual.
 *
 * @param price  what it is worth now, see {@link #of}; empty while nobody has traded or quoted it
 * @param traded whether somebody has traded at this price; otherwise it is the bid
 * @param at     when the price was made; empty when the venue does not say
 * @param before the close of the day before
 * @param day    of the day the price belongs to; empty where the venue does not say
 * @param year   empty where the venue has no candles
 * @param pieces traded on that day; empty where nobody has traded or the venue does not say
 * @param pace   behind the number of pieces, e.g. "doppelt so viel wie üblich"; empty when there is nothing to compare with
 */
public record QuoteFacts(Listing listing, Optional<BigDecimal> price, boolean traded, Optional<Instant> at, Optional<BigDecimal> before, Optional<BigDecimal> open,
                         Optional<Span> day, Optional<Span> year, Optional<BigDecimal> pieces, String pace) {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yy"), DAY = DateTimeFormatter.ofPattern("dd.MM."),
            SECONDS = DateTimeFormatter.ofPattern("HH:mm:ss"), MINUTES = DateTimeFormatter.ofPattern("HH:mm"), DAY_TIME = DateTimeFormatter.ofPattern("dd.MM., HH:mm");

    /**
     * The lowest and the highest price of a time, the price of now among them.
     *
     * @param name  what time it is, e.g. "Heute", "Freitag", "52 Wochen", or "Seit 12.10.25" for a security that is younger
     * @param words the same in a sentence or two, e.g. for a tooltip
     */
    public record Span(String name, BigDecimal low, BigDecimal high, String words) {
    }

    /**
     * @param product whether it follows another security. Hardly anybody trades it, so its last trade may be days old: it is worth
     *                what a sale brings now, the bid. Everything else is worth what was paid last.
     * @param history what the figures are measured by; {@link VenueHistory#NONE} while that is not known
     */
    public static QuoteFacts of(Instrument instrument, MarketDataSnapshot snapshot, boolean product, VenueHistory history, Instant now, ZoneId zone) {
        Listing listing = snapshot.listing();
        String currency = instrument.isIndex() ? "" : listing.currency();
        Optional<Quote> last = snapshot.last().filter(QuoteFacts::priced), bid = snapshot.bid().filter(QuoteFacts::priced);
        Optional<Quote> shown = product ? bid.or(() -> last) : last.or(() -> bid);
        boolean traded = last.isPresent() && !(product && bid.isPresent());
        Optional<BigDecimal> price = shown.map(Quote::price);
        Optional<Instant> at = shown.map(Quote::time);
        VenueHours hours = VenueHours.of(instrument, listing);
        // Until the first trade of a morning the figures are still those of the day before.
        LocalDate day = last.map(Quote::time).map(hours::dateOf).orElseGet(() -> hours.dayAt(now));
        LocalDate today = LocalDate.ofInstant(now, hours.zone());
        Optional<Span> ofDay = Optional.empty();
        if (snapshot.low().filter(value -> value.signum() > 0).isPresent() && snapshot.high().isPresent()) {
            BigDecimal low = price.map(snapshot.low().get()::min).orElse(snapshot.low().get()), high = price.map(snapshot.high().get()::max).orElse(snapshot.high().get());
            String name = TradeText.period(TimeAndSalesWindow.TODAY, day, now, zone);
            ofDay = Optional.of(new Span(name, low, high, name + " zwischen " + each(low, currency) + " und " + each(high, currency) + "."
                    + snapshot.open().filter(value -> value.signum() > 0).map(open -> " Eröffnet bei " + each(open, currency) + ".").orElse("")));
        }
        Optional<BigDecimal> dayLow = ofDay.map(Span::low), dayHigh = ofDay.map(Span::high);
        Optional<Span> ofYear = history.year().map(year -> price.map(value -> year.including(value, day)).orElse(year))
                .map(year -> dayLow.map(value -> year.including(value, day)).orElse(year)).map(year -> dayHigh.map(value -> year.including(value, day)).orElse(year))
                .map(year -> year(year, price, currency, today));
        Optional<BigDecimal> pieces = snapshot.dayVolume().filter(value -> value.signum() > 0);
        // Delayed prices tell of a market that was not as far yet.
        Instant reached = VenueQuote.delayed(snapshot.quality()) ? last.map(Quote::time).orElse(now) : now;
        OptionalDouble times = history.volume().map(usual -> usual.times(pieces.orElse(null), hours.over(day, now) ? null : reached)).orElse(OptionalDouble.empty());
        return new QuoteFacts(listing, price, traded, at, snapshot.previousClose().filter(value -> value.signum() > 0), snapshot.open().filter(value -> value.signum() > 0),
                ofDay, ofYear, pieces, times.isPresent() ? UsualVolume.words(times.getAsDouble()) : "");
    }

    private static boolean priced(Quote quote) {
        return quote.price().signum() > 0;
    }

    private static Span year(PriceRange year, Optional<BigDecimal> price, String currency, LocalDate today) {
        DateTimeFormatter days = year.since().getYear() == today.getYear() ? DAY : DATE;
        String name = year.wholeYear(today) ? "52 Wochen" : "Seit " + days.format(year.since());
        StringBuilder words = new StringBuilder("Am tiefsten " + each(year.low(), currency) + " am " + DATE.format(year.lowOn())
                + ", am höchsten " + each(year.high(), currency) + " am " + DATE.format(year.highOn()) + ".");
        price.ifPresent(value -> {
            long below = Math.round(year.belowHigh(value));
            words.append(below < 1 ? " So hoch wie nie in dieser Zeit." : " Gerade " + below + " % unter dem höchsten Kurs.");
        });
        return new Span(name, year.low(), year.high(), words.toString());
    }

    /** A price with its currency behind it; the points of an index stand alone. */
    private static String each(BigDecimal price, String currency) {
        return currency.isEmpty() ? QuoteText.price(price) : VenueText.each(price, currency);
    }

    /** What the price has moved since the close of the day before. */
    public Optional<BigDecimal> change() {
        return price.flatMap(value -> before.map(value::subtract));
    }

    /** The same in percent. */
    public Optional<BigDecimal> changePercent() {
        return change().map(change -> change.multiply(BigDecimal.valueOf(100)).divide(before.orElseThrow(), 4, RoundingMode.HALF_UP));
    }

    /**
     * How old the price is and whether it comes at once, e.g. "Echtzeit · Kurs von 12:34:05", "verzögert · Kurs von 12:19:40",
     * "Kurs von gestern, 17:35", "Kurs vom 29.12., 17:35".
     */
    public String age(String quality, Instant now, ZoneId zone) {
        String late = VenueQuote.delayed(quality) ? "verzögert" : live(quality) ? "Echtzeit" : "";
        String since = at.map(time -> "Kurs " + made(time.atZone(zone), LocalDate.ofInstant(now, zone))).orElse("");
        // A price of yesterday came at once, too, but nobody would call it that.
        if (at.filter(time -> Duration.between(time, now).toHours() >= 1).isPresent() && !late.equals("verzögert")) return since;
        return late.isEmpty() || since.isEmpty() ? late + since : late + " · " + since;
    }

    /** When a price was made, behind the word "Kurs": "von 12:34:05", "von gestern, 17:35", "vom 13.01., 17:35". */
    static String made(ZonedDateTime time, LocalDate today) {
        long days = ChronoUnit.DAYS.between(time.toLocalDate(), today);
        return days <= 0 ? "von " + SECONDS.format(time) : days >= 7 ? "vom " + DAY_TIME.format(time)
                : "von " + (days == 1 ? "gestern" : time.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN)) + ", " + MINUTES.format(time);
    }

    /** Whether a venue's prices come at once, by what the provider calls them. */
    static boolean live(String quality) {
        String text = quality == null ? "" : quality.toLowerCase(Locale.ROOT);
        return text.contains("real") || text.equals("rt") || text.equals("live") || text.contains("echtzeit");
    }
}
