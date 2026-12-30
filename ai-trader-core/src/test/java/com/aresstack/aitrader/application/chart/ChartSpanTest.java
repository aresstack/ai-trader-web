package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.chart.ChartSpan.Reach;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChartSpanTest {
    private static final ZoneId HERE = ZoneId.systemDefault();
    private static final Listing NEW_YORK = VenueHoursTest.listing("NYS", "NYSE");
    private static final VenueHours NYSE = VenueHours.of(VenueHoursTest.share("US0000000001"), NEW_YORK);
    private static final VenueHours XETRA = VenueHours.of(VenueHoursTest.share("DE0000000001"), VenueHoursTest.listing("XTR", "Xetra"));
    private static final VenueHours TRADEGATE = VenueHours.of(VenueHoursTest.share("DE0000000001"), VenueHoursTest.listing("TDG", "Tradegate"));
    private static final VenueHours CURRENCIES = VenueHours.of(null, VenueHoursTest.listing("FX", "FX"));
    private static final AggregationPeriod MINUTE = AggregationPeriod.ONE_MINUTE;
    private static final AggregationPeriod QUARTER = AggregationPeriod.FIFTEEN_MINUTES;
    private static final AggregationPeriod DAY = AggregationPeriod.ONE_DAY;

    private static Instant at(String text) {
        return Instant.parse(text);
    }

    private static List<Candle> candles(String start, AggregationPeriod period, int count) {
        List<Candle> candles = new ArrayList<>();
        for (int i = 0; i < count; i++) candles.add(candle(at(start).plus(period.length().multipliedBy(i))));
        return candles;
    }

    private static Candle candle(Instant time) {
        return new Candle(time, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, 1L);
    }

    /** One daily candle for every day given, at its beginning here as the broker sends them. */
    private static List<Candle> days(String... days) {
        return Stream.of(days).map(day -> candle(LocalDate.parse(day).atStartOfDay(HERE).toInstant())).toList();
    }

    @SafeVarargs
    private static List<Candle> join(List<Candle>... parts) {
        return Stream.of(parts).flatMap(Collection::stream).toList();
    }

    private static ChartSpan today(VenueHours hours, String now) {
        return ChartSpan.of(ChartRange.TODAY, MINUTE, hours, at(now));
    }

    // ── One day ─────────────────────────────────────────────────

    @Test void atNightOneDayIsTheOneThatEnded() {
        ChartSpan span = today(NYSE, "2026-12-30T03:00:00Z");
        assertEquals(at("2026-12-29T05:00:00Z"), span.request().startInstant(HERE), "midnight in New York");
        List<Candle> answer = candles("2026-12-29T14:30:00Z", MINUTE, 390);
        assertSame(answer, span.shown(answer, MINUTE));
        assertTrue(span.over(answer, MINUTE, at("2026-12-30T03:00:00Z")));
        assertTrue(span.widened(answer, MINUTE, null).isEmpty());
    }

    @Test void afterMidnightHereAGermanPaperStillShowsYesterday() {
        Instant night = at("2026-12-29T23:30:00Z");
        ChartSpan span = ChartSpan.of(ChartRange.TODAY, MINUTE, TRADEGATE, night);
        assertEquals(at("2026-12-29T06:00:00Z"), span.start(), "half an hour before the venue opens, to stay below a day");
        List<Candle> yesterday = candles("2026-12-29T06:30:00Z", MINUTE, 870);
        assertEquals(yesterday, span.shown(yesterday, MINUTE));
        assertTrue(span.over(yesterday, MINUTE, night));
    }

    @Test void theFirstPriceOfTheNewDayTakesTheOldOneAway() {
        ChartSpan span = today(TRADEGATE, "2026-12-30T03:00:00Z");
        List<Candle> yesterday = candles("2026-12-29T06:30:00Z", MINUTE, 870);
        assertEquals(870, span.shown(yesterday, MINUTE).size());
        List<Candle> begun = join(yesterday, candles("2026-12-30T07:01:00Z", MINUTE, 1));
        assertEquals(candles("2026-12-30T07:01:00Z", MINUTE, 1), span.shown(begun, MINUTE), "written from its beginning");
        assertFalse(span.over(span.shown(begun, MINUTE), MINUTE, at("2026-12-30T07:01:30Z")));
        assertTrue(span.widened(begun, MINUTE, null).isEmpty(), "a single price is enough");
        assertEquals(yesterday, span.curve(begun, MINUTE), "a line needs a second one");
        assertEquals(2, span.curve(join(yesterday, candles("2026-12-30T07:01:00Z", MINUTE, 2)), MINUTE).size());
        assertEquals(1, span.curve(candles("2026-12-30T07:01:00Z", MINUTE, 1), MINUTE).size(), "there is nothing else");
    }

    @Test void onASundayOneDayIsFriday() {
        ChartSpan span = today(XETRA, "2026-12-13T12:00:00Z");
        assertEquals(at("2026-12-11T07:30:00Z"), span.start());
        List<Candle> friday = candles("2026-12-11T08:00:00Z", MINUTE, 510);
        assertEquals(friday, span.shown(friday, MINUTE));
        assertTrue(span.over(friday, MINUTE, at("2026-12-13T12:00:00Z")));
    }

    @Test void onNewYearsDayOneDayIsTheLastOfDecember() {
        assertEquals(at("2026-12-31T06:00:00Z"), today(TRADEGATE, "2027-01-01T12:00:00Z").start(), "Silvester counts until it turns out empty");
        ChartSpan span = today(XETRA, "2027-01-01T12:00:00Z");
        assertEquals(at("2026-12-30T07:30:00Z"), span.start());
    }

    @Test void whileTheVenueTradesItIsTheRunningDay() {
        ChartSpan span = today(XETRA, "2026-12-29T11:00:00Z");
        assertEquals(at("2026-12-28T23:00:00Z"), span.request().startInstant(HERE), "midnight here");
        assertFalse(span.over(candles("2026-12-29T08:00:00Z", MINUTE, 180), MINUTE, at("2026-12-29T11:00:00Z")));
    }

    @Test void rightAfterTheOpeningTheDayBeforeComesAlong() {
        ChartSpan span = today(XETRA, "2026-12-29T08:03:00Z");
        List<Candle> monday = candles("2026-12-28T08:00:00Z", MINUTE, 510);
        assertFalse(span.start().isAfter(monday.getFirst().time()));
        assertEquals(monday, span.shown(monday, MINUTE), "nobody has traded yet");
        List<Candle> begun = candles("2026-12-29T08:00:00Z", MINUTE, 3);
        assertEquals(begun, span.shown(join(monday, begun), MINUTE));
    }

    @Test void aDayWithoutPricesLeadsBackToTheLastOneThatHasSome() {
        Instant monday = at("2026-12-14T11:30:00Z");
        ChartSpan span = ChartSpan.of(ChartRange.TODAY, MINUTE, VenueHours.unknown(HERE), monday);
        assertEquals(LocalDate.of(2026, 12, 14), span.request().startDate());
        ChartSpan more = span.widened(List.of(), MINUTE, null).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 11), more.request().startDate(), "Friday");
        ChartSpan widest = more.widened(List.of(), MINUTE, null).orElseThrow();
        assertEquals(Reach.WIDEST, widest.reach());
        assertTrue(Duration.between(widest.start(), monday).compareTo(Duration.ofDays(5)) < 0, "longer comes back in quarter hours");
        List<Candle> thursday = candles("2026-12-10T09:00:00Z", MINUTE, 60);
        List<Candle> friday = candles("2026-12-11T09:00:00Z", MINUTE, 60);
        assertEquals(friday, widest.shown(join(thursday, friday), MINUTE), "only the latest day with prices");
        assertTrue(widest.over(friday, MINUTE, monday));
        ChartSpan fortnight = widest.widened(List.of(), MINUTE, null).orElseThrow();
        assertEquals(monday.minus(Duration.ofDays(14)), fortnight.start(), "no price for days: coarser candles of the last trades");
        ChartSpan year = fortnight.widened(List.of(), MINUTE, null).orElseThrow();
        assertEquals(Reach.YEAR, year.reach());
        assertTrue(year.widened(List.of(), DAY, null).isEmpty());
        assertEquals(days("2026-10-02"), year.shown(days("2026-09-30", "2026-10-02"), DAY), "a day is a day, however coarse the answer");
    }

    @Test void afterALongWeekendTheStartStaysWithinWhatTheProviderServes() {
        // Xetra is closed from Thursday the 24th to Sunday the 27th.
        Instant monday = at("2026-12-28T07:59:00Z");
        ChartSpan minute = ChartSpan.of(ChartRange.TODAY, MINUTE, XETRA, monday);
        assertEquals(monday.minus(HistoryReach.longest(MINUTE)), minute.start());
        ChartSpan five = ChartSpan.of(ChartRange.TODAY, AggregationPeriod.FIVE_MINUTES, XETRA, monday);
        assertEquals(at("2026-12-23T07:30:00Z"), five.start(), "coarser candles are better than an empty chart");
    }

    // ── Several days ────────────────────────────────────────────

    @Test void fiveDaysOnASundayAreMondayToFriday() {
        ChartSpan span = ChartSpan.of(ChartRange.FIVE_DAYS, QUARTER, XETRA, at("2026-12-13T12:00:00Z"));
        assertEquals(LocalDate.of(2026, 12, 7), span.request().startDate());
        List<Candle> week = new ArrayList<>();
        for (int day = 7; day <= 11; day++) week.addAll(candles("2026-12-%02dT08:00:00Z".formatted(day), QUARTER, 34));
        assertSame(week, span.shown(week, QUARTER));
        assertTrue(span.widened(week, QUARTER, null).isEmpty());
        assertTrue(span.over(week, QUARTER, at("2026-12-13T12:00:00Z")));
    }

    @Test void theFirstPriceOnMondayMovesTheFiveDaysOn() {
        ChartSpan span = ChartSpan.of(ChartRange.FIVE_DAYS, QUARTER, XETRA, at("2026-12-13T12:00:00Z"));
        List<Candle> all = new ArrayList<>();
        for (int day : new int[] {7, 8, 9, 10, 11}) all.addAll(candles("2026-12-%02dT08:00:00Z".formatted(day), QUARTER, 34));
        all.addAll(candles("2026-12-14T08:00:00Z", QUARTER, 1));
        List<Candle> shown = span.shown(all, QUARTER);
        assertEquals(at("2026-12-08T08:00:00Z"), shown.getFirst().time(), "Tuesday");
        assertEquals(4 * 34 + 1, shown.size());
    }

    @Test void aMissingDayIsAskedForAtTheOtherEnd() {
        ChartSpan span = ChartSpan.of(ChartRange.THREE_DAYS, AggregationPeriod.FIVE_MINUTES, TRADEGATE, at("2026-12-29T12:00:00Z"));
        assertEquals(LocalDate.of(2026, 12, 24), span.request().startDate(), "Heiligabend counts until it turns out empty");
        List<Candle> two = join(candles("2026-12-28T07:00:00Z", AggregationPeriod.FIVE_MINUTES, 50),
                candles("2026-12-29T07:00:00Z", AggregationPeriod.FIVE_MINUTES, 50));
        ChartSpan more = span.widened(two, AggregationPeriod.FIVE_MINUTES, null).orElseThrow();
        assertEquals(LocalDate.of(2026, 12, 23), more.request().startDate());
        // A paper that has only these two days is shown with them.
        assertTrue(more.widened(two, AggregationPeriod.FIVE_MINUTES, null).isEmpty());
    }

    @Test void daysInDailyCandlesAreTradingDaysAsWell() {
        ChartSpan span = ChartSpan.of(ChartRange.FIVE_DAYS, DAY, XETRA, at("2026-12-13T12:00:00Z"));
        assertEquals(LocalDate.of(2026, 12, 7), span.request().startDate());
        List<Candle> answer = days("2026-12-04", "2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10", "2026-12-11");
        assertEquals(answer.subList(1, 6), span.shown(answer, DAY));
    }

    // ── Months and years ────────────────────────────────────────

    @Test void aMonthBeginsAMonthBeforeTheLastTradingDay() {
        ChartSpan span = ChartSpan.of(ChartRange.THIRTY_DAYS, DAY, XETRA, at("2027-01-01T12:00:00Z"));
        assertEquals(LocalDate.of(2026, 11, 30), span.request().startDate(), "the 30th of December is the last trading day");
        List<Candle> answer = days("2026-11-30", "2026-12-01", "2026-12-30");
        assertSame(answer, span.shown(answer, DAY));
        assertEquals(days("2026-12-04", "2026-12-30", "2027-01-04"), span.shown(days("2026-11-30", "2026-12-04", "2026-12-30", "2027-01-04"), DAY),
                "it moves on with the first price of the new year");
        assertEquals(LocalDate.of(2025, 12, 30), ChartSpan.of(ChartRange.ONE_YEAR, DAY, XETRA, at("2027-01-01T12:00:00Z")).request().startDate());
    }

    @Test void aPaperNobodyTradedForMonthsShowsItsLastMonth() {
        ChartSpan span = ChartSpan.of(ChartRange.THIRTY_DAYS, DAY, XETRA, at("2026-12-14T12:00:00Z"));
        ChartSpan year = span.widened(List.of(), DAY, null).orElseThrow();
        assertEquals(Reach.YEAR, year.reach());
        List<Candle> answer = days("2026-02-02", "2026-06-01", "2026-06-20", "2026-07-01");
        assertEquals(answer.subList(1, 4), year.shown(answer, DAY));
    }

    // ── Currencies ──────────────────────────────────────────────

    @Test void aCurrencyPairBeginsANewDayInTheEvening() {
        Instant evening = at("2026-12-29T22:30:00Z");
        ChartSpan span = ChartSpan.of(ChartRange.TODAY, MINUTE, CURRENCIES, evening);
        List<Candle> before = candles("2026-12-28T22:00:00Z", MINUTE, 1440);
        List<Candle> after = candles("2026-12-29T22:00:00Z", MINUTE, 30);
        assertEquals(after, span.shown(join(before, after), MINUTE));
        assertEquals(before, span.shown(before, MINUTE));
        ChartSpan sunday = ChartSpan.of(ChartRange.TODAY, MINUTE, CURRENCIES, at("2026-12-13T12:00:00Z"));
        assertEquals(at("2026-12-10T22:00:00Z"), sunday.start(), "Friday begins on Thursday evening");
    }

    // ── Seconds ─────────────────────────────────────────────────

    @Test void secondsBeginCloseToTheEndOfTheDay() {
        assertEquals(at("2026-12-29T20:30:00Z"), ChartSpan.of(ChartRange.TODAY, AggregationPeriod.ONE_SECOND, NYSE, at("2026-12-30T03:00:00Z")).start());
        ChartSpan noon = ChartSpan.of(ChartRange.TODAY, AggregationPeriod.ONE_SECOND, XETRA, at("2026-12-29T11:00:00Z"));
        assertEquals(at("2026-12-29T10:30:00Z"), noon.start(), "the provider delivers only the oldest 4000 second candles of a range");
        assertTrue(HistoryReach.SECONDS.plus(HistoryReach.SECONDS_RENEWAL).getSeconds() < 4000);
        ChartSpan traded = noon.widened(List.of(), AggregationPeriod.ONE_SECOND, at("2026-12-29T09:00:05Z")).orElseThrow();
        assertEquals(at("2026-12-29T08:30:06Z"), traded.start(), "around the last trade, where its time is known");
        ChartSpan yesterday = noon.widened(List.of(), AggregationPeriod.ONE_SECOND, null).orElseThrow();
        assertEquals(at("2026-12-28T16:06:00Z"), yesterday.start(), "else before the last close");
        assertTrue(yesterday.widened(List.of(), AggregationPeriod.ONE_SECOND, null).isEmpty());
    }

    // ── Left open, and read once ────────────────────────────────

    @Test void aChartLeftOpenAsksAnewOnceANewDayRuns() {
        ChartSpan night = today(XETRA, "2026-12-15T03:00:00Z");
        List<Candle> monday = candles("2026-12-14T08:00:00Z", MINUTE, 510);
        assertFalse(night.outgrown(monday, MINUTE, at("2026-12-15T07:00:00Z")), "nothing new yet");
        List<Candle> begun = join(monday, candles("2026-12-15T08:00:00Z", MINUTE, 5));
        assertFalse(night.outgrown(begun, MINUTE, at("2026-12-15T08:05:00Z")), "the provider may not have the day yet");
        assertTrue(night.outgrown(begun, MINUTE, at("2026-12-15T09:00:00Z")));
        ChartSpan morning = today(XETRA, "2026-12-15T09:00:00Z");
        assertFalse(morning.outgrown(candles("2026-12-15T08:00:00Z", MINUTE, 60), MINUTE, at("2026-12-15T09:00:00Z")));
        assertFalse(morning.outgrown(join(monday, candles("2026-12-15T08:00:00Z", MINUTE, 60)), MINUTE, at("2026-12-15T10:00:00Z")),
                "asked during the day, it is not asked again");
    }

    @Test void readingOnceWaitsForTheDaysOfTheRange() {
        List<HistoryRequest> asked = new ArrayList<>();
        List<Candle> friday = candles("2026-12-11T08:00:00Z", MINUTE, 510);
        HistoricalDataSnapshot read = ChartSpan.load(ChartRange.TODAY, MINUTE, XETRA, at("2026-12-14T09:30:00Z"), request -> {
            asked.add(request);
            List<Candle> answer = friday.stream().filter(candle -> !candle.time().isBefore(request.startInstant(HERE))).toList();
            return new HistoricalDataSnapshot(NEW_YORK, MINUTE, answer, null, null);
        });
        assertEquals(friday, read.candles(), "nobody has traded on Monday yet");
        assertEquals(2, asked.size());
        HistoricalDataSnapshot nothing = ChartSpan.load(ChartRange.TODAY, MINUTE, XETRA, at("2026-12-14T09:30:00Z"),
                request -> new HistoricalDataSnapshot(NEW_YORK, MINUTE, List.of(), null, null));
        assertTrue(nothing.candles().isEmpty());
    }
}
