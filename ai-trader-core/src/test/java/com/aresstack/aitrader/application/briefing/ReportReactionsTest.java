package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.briefing.ReportDays.ReportDay;
import com.aresstack.aitrader.application.briefing.ReportReactions.Release;
import com.aresstack.aitrader.application.briefing.ReportReactions.Surprise;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.aresstack.aitrader.application.briefing.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

class ReportReactionsTest {
    /** Thursday, and the sessions around it: Tue 100, Wed 100, Thu 102, Fri 91.8, Mon 90. */
    private static final LocalDate REPORT = LocalDate.of(2026, 2, 5);
    private static final List<DailyBar> BARS = bars(LocalDate.of(2026, 2, 9), 100, 100, 102, 91.8, 90);

    @Test void aReportAfterTheCloseIsAnsweredTheNextDay() {
        var reaction = one(MarketPhase.AFTER_CLOSE);
        assertEquals(LocalDate.of(2026, 2, 6), reaction.session());
        assertEquals(-10, reaction.percent(), 1e-9);
        assertFalse(reaction.twoDays());
    }

    @Test void aReportBeforeTheOpenIsAnsweredTheSameDay() {
        var reaction = one(MarketPhase.BEFORE_OPEN);
        assertEquals(REPORT, reaction.session());
        assertEquals(2, reaction.percent(), 1e-9);
    }

    @Test void withoutATimeBothDaysAreTaken() {
        var reaction = one(MarketPhase.UNKNOWN);
        assertTrue(reaction.twoDays());
        assertEquals(LocalDate.of(2026, 2, 6), reaction.session());
        assertEquals(-8.2, reaction.percent(), 1e-9);
    }

    @Test void aReportOnAWeekendIsAnsweredOnMonday() {
        var reaction = ReportReactions.of(List.of(release(LocalDate.of(2026, 2, 7), MarketPhase.AFTER_CLOSE)), BARS, 8).reactions().getFirst();
        assertEquals(LocalDate.of(2026, 2, 9), reaction.session());
        assertEquals((90 / 91.8 - 1) * 100, reaction.percent(), 1e-9);
    }

    @Test void aReportNobodyTradedYetHasNoReaction() {
        assertTrue(ReportReactions.of(List.of(release(LocalDate.of(2026, 2, 9), MarketPhase.AFTER_CLOSE)), BARS, 8).isEmpty());
        assertTrue(ReportReactions.of(List.of(release(LocalDate.of(2020, 2, 9), MarketPhase.AFTER_CLOSE)), BARS, 8).isEmpty());
    }

    private static ReportReactions.Reaction one(MarketPhase phase) {
        return ReportReactions.of(List.of(release(REPORT, phase)), BARS, 8).reactions().getFirst();
    }

    private static Release release(LocalDate day, MarketPhase phase) {
        return new Release(day, phase, "", Surprise.UNKNOWN, "");
    }

    @Test void directoryAndCalendarDescribeTheSameReportOnce() {
        var releases = ReportReactions.releases(
                List.of(new ReportDay(Instant.parse("2026-02-05T21:20:00Z"), "8-K", "https://example.org/a"),
                        new ReportDay(Instant.parse("2025-11-06T12:00:00Z"), "8-K", "https://example.org/b")),
                List.of(entry(EventKind.EARNINGS_RELEASE, LocalDate.of(2026, 2, 6), MarketPhase.UNKNOWN, EventStatus.CONFIRMED, earnings("1.00", "1.20")),
                        entry(EventKind.EARNINGS_RELEASE, LocalDate.of(2026, 5, 7), MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, null),
                        entry(EventKind.EX_DIVIDEND, LocalDate.of(2026, 1, 7), MarketPhase.UNKNOWN, EventStatus.CONFIRMED, null)),
                MarketSession.US_EQUITIES, TODAY);
        assertEquals(2, releases.size(), "the report to come and the dividend are no past reports");
        Release newest = releases.getFirst();
        assertEquals(LocalDate.of(2026, 2, 5), newest.date(), "the directory knows the day to the minute");
        assertEquals(MarketPhase.AFTER_CLOSE, newest.phase());
        assertEquals("https://example.org/a", newest.link());
        assertEquals("Q4 2025", newest.period());
        assertEquals(Surprise.BETTER, newest.surprise());
        assertEquals(MarketPhase.BEFORE_OPEN, releases.get(1).phase());
        assertEquals(Surprise.UNKNOWN, releases.get(1).surprise());
    }

    @Test void whatIsKnownStaysWhereTheCalendarSaysLess() {
        Release known = new Release(REPORT, MarketPhase.AFTER_CLOSE, "Q4 2025", Surprise.BETTER, "https://example.org/a");
        assertEquals(List.of(known), ReportReactions.join(List.of(known),
                List.of(entry(EventKind.EARNINGS_RELEASE, REPORT.plusDays(1), MarketPhase.UNKNOWN, EventStatus.CONFIRMED, null)), TODAY));
    }

    @Test void anEstimatedDayThatPassedWithoutAResultWasAGuess() {
        assertTrue(ReportReactions.join(List.of(), List.of(entry(EventKind.EARNINGS_RELEASE, REPORT, MarketPhase.AFTER_CLOSE, EventStatus.ESTIMATED, earnings("1.00", null))), TODAY).isEmpty());
        assertEquals(1, ReportReactions.join(List.of(), List.of(entry(EventKind.EARNINGS_RELEASE, REPORT, MarketPhase.AFTER_CLOSE, EventStatus.ESTIMATED, earnings("1.00", "1.10"))), TODAY).size());
    }

    @Test void theSurpriseIsMeasuredAgainstTheExpectation() {
        assertEquals(Surprise.WORSE, ReportReactions.surprise(earnings("1.00", "0.90")));
        assertEquals(Surprise.AS_EXPECTED, ReportReactions.surprise(earnings("1.00", "1.005")));
        assertEquals(Surprise.BETTER, ReportReactions.surprise(earnings("-0.40", "-0.10")), "a smaller loss is better than expected");
        assertEquals(Surprise.UNKNOWN, ReportReactions.surprise(earnings("1.00", null)));
    }

    @Test void theUsualMoveCountsBothWays() {
        List<DailyBar> bars = bars(TODAY, 100, 106, 100, 95, 100, 107);
        List<Release> releases = List.of(before(bars.get(5)), before(bars.get(3)), before(bars.get(1)));
        ReportReactions reactions = ReportReactions.of(releases, bars, 8);
        assertEquals(6, reactions.usual().orElseThrow(), 1e-9);
        assertEquals(2, reactions.rises());
        assertEquals("Üblich nach Zahlen: ±6 %, 2 von 3 Mal nach oben", reactions.text());
        assertEquals(2, ReportReactions.of(releases, bars, 2).reactions().size());
        assertEquals("", ReportReactions.of(releases, bars, 2).text(), "two reports say nothing about what is usual");
    }

    private static Release before(DailyBar bar) {
        return release(bar.session(), MarketPhase.BEFORE_OPEN);
    }

    @Test void theNextReportIsEstimatedFromTheRhythmOfTheLastYears() {
        List<Release> past = List.of(release(LocalDate.of(2026, 2, 5), MarketPhase.AFTER_CLOSE), release(LocalDate.of(2025, 11, 6), MarketPhase.AFTER_CLOSE),
                release(LocalDate.of(2025, 8, 7), MarketPhase.AFTER_CLOSE), release(LocalDate.of(2025, 5, 8), MarketPhase.AFTER_CLOSE));
        var dates = UpcomingDates.of(List.of(), past, TODAY);
        var report = dates.of(EventKind.EARNINGS_RELEASE).orElseThrow();
        assertEquals(LocalDate.of(2026, 5, 7), report.day());
        assertTrue(report.estimated());
        assertEquals("voraussichtlich um den 7. Mai", report.when(TODAY));
        assertTrue(UpcomingDates.of(List.of(), past.subList(0, 1), TODAY).isEmpty(), "one report is no rhythm");
    }

    @Test void aReportThatIsDueIsNotPushedToTheNextQuarter() {
        List<Release> past = java.util.stream.Stream.of("2026-10-29", "2026-07-30", "2026-04-30", "2026-01-29", "2025-10-30", "2025-07-31")
                .map(LocalDate::parse).map(day -> release(day, MarketPhase.AFTER_CLOSE)).toList();
        assertEquals(LocalDate.of(2027, 1, 28), next(past, LocalDate.of(2027, 1, 11)));
        assertEquals(LocalDate.of(2027, 2, 1), next(past, LocalDate.of(2027, 2, 1)), "a year ago they had come by now, so they can come any day");
        List<Release> gap = past.stream().filter(release -> release.date().getMonthValue() != 1).toList();
        assertEquals(null, next(gap, LocalDate.of(2027, 1, 11)), "a missing January report must not make April look like the next one");
    }

    private static LocalDate next(List<Release> past, LocalDate today) {
        return UpcomingDates.of(List.of(), past, today).of(EventKind.EARNINGS_RELEASE).map(UpcomingDates.Date::day).orElse(null);
    }

    @Test void anAnnouncedDayBeatsTheEstimate() {
        var dates = UpcomingDates.of(List.of(
                entry(EventKind.EARNINGS_RELEASE, LocalDate.of(2026, 5, 12), MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, earnings("1.10", null)),
                entry(EventKind.EARNINGS_RELEASE, LocalDate.of(2026, 2, 5), MarketPhase.AFTER_CLOSE, EventStatus.CONFIRMED, null),
                entry(EventKind.EX_DIVIDEND, LocalDate.of(2026, 3, 13), MarketPhase.UNKNOWN, EventStatus.CONFIRMED,
                        new com.aresstack.aitrader.domain.events.EventDetails.Dividend(number("0.25"), "USD")),
                entry(EventKind.DIVIDEND_PAYMENT, LocalDate.of(2026, 3, 27), MarketPhase.UNKNOWN, EventStatus.CONFIRMED, null)),
                List.of(), TODAY);
        assertEquals(List.of(EventKind.EX_DIVIDEND, EventKind.EARNINGS_RELEASE), dates.dates().stream().map(UpcomingDates.Date::kind).toList());
        assertEquals("0,25 $ je Aktie", dates.dates().getFirst().detail());
        assertEquals("12. Mai, nach Handelsschluss", dates.dates().getLast().when(TODAY));
        assertEquals("erwartet: 1,10 $ Gewinn je Aktie", dates.dates().getLast().detail());
    }
}
