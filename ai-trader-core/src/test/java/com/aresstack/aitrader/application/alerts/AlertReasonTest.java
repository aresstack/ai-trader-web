package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.news.story.NewsReport;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryWeight;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AlertReasonTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instrument DEMO = new Instrument("demo-a", "Demo Industrie AG", "Demo", "EUR", "DEMO00000001", "DEMO01", BigDecimal.ONE, List.of());
    /** A Monday, half past ten in Berlin. */
    private static final Instant NOW = Instant.parse("2027-03-08T09:30:00Z");

    private static String reason(EventKind kind, String day, MarketPhase phase) {
        return reason(kind, day, phase, NOW);
    }

    private static String reason(EventKind kind, String day, MarketPhase phase, Instant now) {
        EventCalendar calendar = new EventCalendar(Clock.fixed(now, BERLIN));
        calendar.record(List.of(event(kind, EventTiming.on(LocalDate.parse(day), phase, BERLIN))));
        AlertReason reason = AlertReason.of(calendar, DEMO, now);
        return reason.text() + " | " + reason.spoken();
    }

    private static MarketEvent event(EventKind kind, EventTiming timing) {
        return MarketEvent.of(kind, EventSubject.ofIsin(DEMO.isin()), timing, EventStatus.CONFIRMED, EventSource.of("Demo", NOW));
    }

    @Test void figuresOfThisMorning() {
        assertEquals("nach den Zahlen von heute Morgen | seit den Zahlen von heute Morgen",
                reason(EventKind.EARNINGS_RELEASE, "2027-03-08", MarketPhase.BEFORE_OPEN));
    }

    @Test void figuresAfterTheLastCloseCountOverTheWeekendToo() {
        assertEquals("nach den Zahlen von Freitagabend | seit den Zahlen von Freitagabend",
                reason(EventKind.EARNINGS_RELEASE, "2027-03-05", MarketPhase.AFTER_CLOSE));
        assertEquals("nach den Zahlen von gestern Abend | seit den Zahlen von gestern Abend",
                reason(EventKind.EARNINGS_RELEASE, "2027-03-08", MarketPhase.AFTER_CLOSE, Instant.parse("2027-03-09T09:30:00Z")));
    }

    @Test void whatIsNotOutYetOrWasKnownAtTheLastCloseIsNoReason() {
        assertEquals(" | ", reason(EventKind.EARNINGS_RELEASE, "2027-03-08", MarketPhase.AFTER_CLOSE));
        assertEquals(" | ", reason(EventKind.EARNINGS_RELEASE, "2027-03-08", MarketPhase.UNKNOWN), "nobody knows whether they are out");
        assertEquals(" | ", reason(EventKind.EARNINGS_RELEASE, "2027-03-05", MarketPhase.BEFORE_OPEN));
        assertEquals(" | ", reason(EventKind.GENERAL_MEETING, "2027-03-08", MarketPhase.BEFORE_OPEN));
    }

    @Test void onlyADateThatHoldsOrAPublishedFigureCounts() {
        EventTiming today = EventTiming.on(LocalDate.parse("2027-03-08"), MarketPhase.UNKNOWN, BERLIN);
        MarketEvent reported = event(EventKind.EARNINGS_RELEASE, today)
                .withDetails(new EventDetails.Earnings(null, new BigDecimal("1.20"), null, null, "EUR"));
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, BERLIN));
        calendar.record(List.of(reported));
        assertEquals("nach den Zahlen von heute", AlertReason.of(calendar, DEMO, NOW).text());

        EventCalendar guessed = new EventCalendar(Clock.fixed(NOW, BERLIN));
        guessed.record(List.of(MarketEvent.earnings(EventSubject.ofIsin(DEMO.isin()), today.withPhase(MarketPhase.BEFORE_OPEN),
                EventStatus.ESTIMATED, EventSource.of("Demo", NOW))));
        assertEquals(AlertReason.NONE, AlertReason.of(guessed, DEMO, NOW));
    }

    @Test void theDayWithoutTheDividend() {
        assertEquals("heute ohne Dividende gehandelt | heute wird ohne Dividende gehandelt",
                reason(EventKind.EX_DIVIDEND, "2027-03-08", MarketPhase.UNKNOWN));
    }

    @Test void withoutACalendarThereIsNone() {
        assertEquals(AlertReason.NONE, AlertReason.of(null, DEMO, NOW));
    }

    private static final Instant LAST_CLOSE = Instant.parse("2027-03-05T16:35:00Z");

    private static NewsStory story(String title, String time, boolean rumour, int weight, String... about) {
        NewsReport report = new NewsReport(title, title, "", "", Instant.parse(time), NewsTimePrecision.EXACT, NOW, NewsKind.NEWS, List.of(), List.of(), List.of(), List.of());
        return new NewsStory(title, List.of(report), report, report.time(), "", rumour, Set.of(), Set.of(), List.of(), Set.of(about), Set.of(), weight, List.of());
    }

    private static AlertReason reported(NewsStory... stories) {
        return AlertReason.of(List.of(stories), DEMO, LAST_CLOSE, NOW, BERLIN);
    }

    @Test void theWeightiestReportSinceTheLastClose() {
        AlertReason reason = reported(story("Demo Industrie eröffnet ein Büro", "2027-03-08T08:00:00Z", false, StoryWeight.IMPORTANT - 1, DEMO.isin()),
                story("Demo Industrie senkt die Prognose", "2027-03-08T05:35:00Z", false, StoryWeight.IMPORTANT + 2, DEMO.id()),
                story("Demo Industrie: Vorstand geht", "2027-03-08T07:00:00Z", false, StoryWeight.IMPORTANT, DEMO.isin()),
                story("Demo Handel vor der Pleite", "2027-03-08T07:10:00Z", false, StoryWeight.IMPORTANT + 9, "DEMO00000002"));
        assertEquals("06:35 gemeldet: Demo Industrie senkt die Prognose", reason.line(headline -> headline));
        assertEquals("06:35 gemeldet: DEMO INDUSTRIE SENKT DIE PROGNOSE", reason.line(headline -> headline.toUpperCase(java.util.Locale.ROOT)));
        assertEquals("", reason.text(), "that it is the reason is nobody's to say");
        assertEquals("dazu gibt es eine Meldung", reason.spoken());
    }

    @Test void whatWasKnownAtTheLastCloseOrIsUnimportantIsNotNamed() {
        assertEquals(AlertReason.NONE, reported(story("Demo Industrie senkt die Prognose", "2027-03-05T16:00:00Z", false, StoryWeight.IMPORTANT + 2, DEMO.isin()),
                story("Demo Industrie eröffnet ein Büro", "2027-03-08T08:00:00Z", false, StoryWeight.IMPORTANT - 1, DEMO.isin())));
        assertEquals("", AlertReason.NONE.line(headline -> headline));
        assertEquals("Fr 18:10 gemeldet: Demo Industrie senkt die Prognose",
                reported(story("Demo Industrie senkt die Prognose", "2027-03-05T17:10:00Z", false, StoryWeight.IMPORTANT, DEMO.isin())).line(headline -> headline));
    }

    @Test void aRumourIsCalledOne() {
        assertEquals("06:35 als Gerücht gemeldet: Käufer für Demo Industrie",
                reported(story("Käufer für Demo Industrie", "2027-03-08T05:35:00Z", true, StoryWeight.IMPORTANT, DEMO.isin())).line(headline -> headline));
    }

    @Test void theCalendarNamesTheReasonAndTheHeadlinePutsItIntoWords() {
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, BERLIN));
        calendar.record(List.of(event(EventKind.EARNINGS_RELEASE, EventTiming.on(LocalDate.parse("2027-03-08"), MarketPhase.BEFORE_OPEN, BERLIN))));
        AlertReason report = reported(story("Demo Industrie verdient weniger", "2027-03-08T05:35:00Z", false, StoryWeight.IMPORTANT, DEMO.isin()));
        AlertReason both = AlertReason.of(calendar, DEMO, NOW).with(report);
        assertEquals("nach den Zahlen von heute Morgen", both.text());
        assertEquals("seit den Zahlen von heute Morgen", both.spoken());
        assertEquals("06:35 gemeldet: Demo Industrie verdient weniger", both.line(headline -> headline));
        assertEquals(report, AlertReason.NONE.with(report));
        assertEquals("", AlertReason.of(calendar, DEMO, NOW).with(AlertReason.NONE).line(headline -> headline));
    }
}
