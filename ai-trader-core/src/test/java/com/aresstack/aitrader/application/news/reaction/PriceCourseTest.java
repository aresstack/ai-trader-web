package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an invented price made of a report. Monday is 14 December 2026, a week without holidays; times are German ones. */
class PriceCourseTest {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    static final Listing XETRA = new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Xetra", "EUR", BigDecimal.ONE);
    static final Listing NEW_YORK = new Listing(new ListingId("DEMO.NYSE"), "DEMO", "NYSE", "New York", "USD", BigDecimal.ONE);

    /** "14 09:35" is a time on Monday morning. */
    static Instant at(String time) {
        return LocalDateTime.parse("2026-12-" + time.replace(' ', 'T')).atZone(BERLIN).toInstant();
    }

    /** Candles over the given hours, each closing at the price of the moment it ends. */
    static List<Candle> candles(AggregationPeriod period, Instant until, Function<Instant, Double> price, String... hours) {
        List<Candle> candles = new ArrayList<>();
        for (String each : hours) {
            String[] parts = each.split("-");
            Instant end = at(parts[0].substring(0, 3) + parts[1]);
            for (Instant start = at(parts[0]); start.isBefore(end) && start.isBefore(until); start = start.plus(period.length())) {
                Instant closed = start.plus(period.length()).isAfter(until) ? until : start.plus(period.length());
                BigDecimal close = BigDecimal.valueOf(price.apply(closed));
                candles.add(new Candle(start, close, close, close, close, 1));
            }
        }
        return candles;
    }

    private static PriceCourse course(Listing listing, AggregationPeriod period, Instant now, Function<Instant, Double> price, String... hours) {
        return new PriceCourse(new HistoricalDataSnapshot(listing, period, candles(period, now, price, hours), null, null), VenueHours.of(null, listing), now);
    }

    /** 100 until this moment, then another price from each further moment on. */
    static Function<Instant, Double> steps(Object... steps) {
        return time -> {
            double price = 100;
            for (int k = 0; k < steps.length; k += 2) if (time.isAfter(at((String) steps[k]))) price = ((Number) steps[k + 1]).doubleValue();
            return price;
        };
    }

    private static final String[] WEEK = {"14 09:00-17:30", "15 09:00-17:30", "16 09:00-17:30"};

    @Test void aReportDuringTradingIsMeasuredFromThePriceBeforeIt() {
        PriceReaction reaction = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("16 12:00"),
                steps("15 11:00", 98, "15 11:40", 96, "15 15:00", 95, "16 09:00", 97), WEEK).after(at("15 11:02"), true).orElseThrow();
        assertEquals(100, reaction.before());
        assertEquals(-4, reaction.hour(), 0.001);
        assertEquals(-5, reaction.day(), 0.001);
        assertEquals(-3, reaction.since(), 0.001);
        assertEquals(at("16 12:00"), reaction.at());
        assertTrue(reaction.traded());
        assertEquals(List.of("1. Stunde: −4 %", "1. Tag: −5 %", "Seitdem: −3 %"), ReactionText.moves(reaction, at("16 12:03"), BERLIN));
        assertEquals("Xetra, 12:00", ReactionText.place(reaction, at("16 12:03"), BERLIN));
    }

    @Test void aReportOverNightMeetsTheOpening() {
        Function<Instant, Double> price = steps("15 09:00", 104, "15 09:50", 106, "15 10:10", 103.5);
        PriceReaction reaction = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 14:00"), price, WEEK).after(at("15 07:12"), true).orElseThrow();
        assertEquals(6, reaction.hour(), 0.001);
        assertNull(reaction.day(), "the day still runs");
        assertEquals(3.5, reaction.first(), 0.001);
        assertEquals(List.of("1. Stunde: +6 %", "Seitdem: +3,5 %"), ReactionText.moves(reaction, at("15 14:00"), BERLIN));
        assertEquals(3.5, course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 18:00"), price, WEEK).after(at("15 07:12"), true).orElseThrow().day(), 0.001);
    }

    @Test void theFirstHourIsToldWhenItIsOver() {
        Function<Instant, Double> price = steps("15 10:00", 98);
        assertNull(course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 10:50"), price, WEEK).after(at("15 10:00"), true).orElseThrow().hour());
        assertEquals(-2, course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 11:00"), price, WEEK).after(at("15 10:00"), true).orElseThrow().hour(), 0.001);
    }

    @Test void nobodyHasTradedSinceTheReport() {
        PriceReaction reaction = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 21:00"), steps(), WEEK).after(at("15 19:30"), true).orElseThrow();
        assertFalse(reaction.traded());
        assertNull(reaction.hour());
        assertNull(reaction.day());
        assertEquals(at("16 09:00"), reaction.opens());
        assertEquals(reaction.line().prices().size() - 1, reaction.line().known());
        assertEquals(List.of("Handel ab morgen, 09:00"), ReactionText.moves(reaction, at("15 21:00"), BERLIN));
        assertEquals("Handel ab 09:00", ReactionText.opens(reaction, at("16 07:00"), BERLIN));
        assertEquals("Handel ab Mittwoch, 09:00", ReactionText.opens(reaction, at("13 12:00"), BERLIN));
        assertEquals("Noch kein Handel", ReactionText.opens(reaction, at("16 09:10"), BERLIN));
    }

    @Test void aReportShortlyBeforeTheCloseIsAnsweredTheNextMorning() {
        Function<Instant, Double> price = steps("16 09:00", 93, "16 11:00", 95);
        assertNull(course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 20:00"), price, WEEK).after(at("15 17:22"), true).orElseThrow().hour());
        PriceReaction reaction = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("16 14:00"), price, WEEK).after(at("15 17:22"), true).orElseThrow();
        assertEquals(-7, reaction.hour(), 0.001);
    }

    @Test void figuresAfterTheCloseInNewYorkBelongToTheNextDay() {
        String[] hours = {"14 15:30-22:00", "15 15:30-23:59", "16 15:30-22:00"};
        // Traded after the close as well: this counts at once, and with the next day goes on until its end.
        PriceCourse evening = course(NEW_YORK, AggregationPeriod.FIVE_MINUTES, at("15 23:30"), steps("15 22:05", 92), hours);
        assertEquals(-8, evening.after(at("15 22:05"), true).orElseThrow().first(), 0.001);
        PriceCourse nextDay = course(NEW_YORK, AggregationPeriod.FIVE_MINUTES, at("17 08:00"), steps("15 22:05", 92, "16 15:30", 90), hours);
        PriceReaction reaction = nextDay.after(at("15 22:05"), true).orElseThrow();
        assertEquals(-8, reaction.hour(), 0.001);
        assertEquals(-10, reaction.day(), 0.001);
    }

    @Test void dailyPricesTellTheDayButNoHour() {
        List<Candle> days = new ArrayList<>();
        double[] closes = {100, 101, 94, 95};
        for (int k = 0; k < closes.length; k++) {
            BigDecimal close = BigDecimal.valueOf(closes[k]);
            days.add(new Candle(LocalDate.of(2026, 12, 14 + k).atStartOfDay(BERLIN).toInstant(), close, close, close, close, 1));
        }
        PriceCourse course = new PriceCourse(new HistoricalDataSnapshot(XETRA, AggregationPeriod.ONE_DAY, days, null, null), VenueHours.of(null, XETRA), at("17 18:00"));
        PriceReaction reaction = course.after(at("16 10:00"), true).orElseThrow();
        assertEquals(101, reaction.before());
        assertNull(reaction.hour());
        assertEquals(100 * (94 / 101.0 - 1), reaction.day(), 0.001);
        assertEquals(100 * (95 / 101.0 - 1), reaction.since(), 0.001);
        // Reported after the close: the day has nothing to do with it any more.
        assertEquals(94, course.after(at("16 18:00"), true).orElseThrow().before());
    }

    @Test void onlyTheDayIsKnown() {
        PriceReaction reaction = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 14:00"), steps("15 11:00", 97), WEEK).after(at("15 00:00"), false).orElseThrow();
        assertNull(reaction.hour());
        assertEquals(-3, reaction.first(), 0.001);
    }

    @Test void withoutAPriceBeforeTheReportThereIsNoAnswer() {
        assertTrue(course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 14:00"), steps(), "15 09:00-17:30").after(at("15 08:00"), true).isEmpty());
    }

    @Test void theLineShowsWhatTheReportMet() {
        PriceReaction.Line line = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 14:00"), steps("15 13:00", 96), WEEK).after(at("15 13:00"), true).orElseThrow().line();
        assertEquals(24, line.known());
        assertEquals(24 + 1 + 12, line.prices().size());
        assertEquals(100, line.prices().get(line.known()));
        assertEquals(96, line.prices().get(line.known() + 1));
    }

    @Test void theShortestCandlesThatReachThePriceBeforeTheReportAreAskedFor() {
        VenueHours hours = VenueHours.of(null, XETRA);
        Instant thursday = at("17 12:00");
        assertEquals(AggregationPeriod.FIVE_MINUTES, PriceCourse.periods(at("17 08:00"), hours, thursday).getFirst());
        assertEquals(AggregationPeriod.FIVE_MINUTES, PriceCourse.periods(at("14 14:00"), hours, thursday).getFirst());
        // The price before Monday's opening is Friday's, and five minutes do not reach back that far.
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, PriceCourse.periods(at("14 08:00"), hours, thursday).getFirst());
        assertEquals(AggregationPeriod.ONE_HOUR, PriceCourse.periods(at("04 12:00"), hours, thursday).getFirst());
        assertEquals(List.of(AggregationPeriod.ONE_DAY), PriceCourse.periods(at("01 12:00"), hours, thursday));
    }

    @Test void pricesAreReadAgainOnlyWhileThereMayBeNewOnes() {
        PriceCourse evening = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 19:00"), steps(), WEEK);
        assertFalse(evening.outdated(at("15 23:00"), Duration.ofMinutes(5)));
        assertFalse(evening.outdated(at("16 07:00"), Duration.ofMinutes(5)));
        assertTrue(evening.outdated(at("16 09:05"), Duration.ofMinutes(5)));
        assertTrue(evening.outdated(at("16 19:00"), Duration.ofMinutes(5)));
        PriceCourse noon = course(XETRA, AggregationPeriod.FIVE_MINUTES, at("15 12:00"), steps(), WEEK);
        assertFalse(noon.outdated(at("15 12:04"), Duration.ofMinutes(5)));
        assertTrue(noon.outdated(at("15 12:05"), Duration.ofMinutes(5)));
        assertTrue(noon.outdated(at("15 22:00"), Duration.ofMinutes(5)));
    }
}
