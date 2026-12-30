package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventExposure;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.ExDividendEffect;
import com.aresstack.aitrader.domain.events.HoldingPeriod;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Acceptance tests of the shared event calendar (S8): T03, T04, T05, T14 and the report column rules of S6. Synthetic data only. */
class EventCalendarTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final EventSubject TESTCO = EventSubject.company("TESTA", "", "Test AG").withClassification("Technologie", "Testbranche");
    private static final LocalDate REPORT_DAY = LocalDate.of(2027, 1, 20);

    private Instant now = berlin(2027, 1, 18, 12, 0);
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return BERLIN; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };

    private static Instant berlin(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, BERLIN).toInstant();
    }

    private EventSource source(String name) {
        return EventSource.of(name, now);
    }

    private MarketEvent report(EventSubject subject, LocalDate day, MarketPhase phase, String sourceName) {
        return MarketEvent.earnings(subject, EventTiming.us(day, phase), EventStatus.UNKNOWN, source(sourceName));
    }

    // --- T03 -----------------------------------------------------------------------------------

    @Test void t03_reportAfterTheCloseIsOutsideWhenTheExitIsTheEveningBefore() {
        EventTiming report = EventTiming.us(REPORT_DAY, MarketPhase.AFTER_CLOSE);
        HoldingPeriod exitEveningBefore = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 19, 21, 30));
        assertEquals(EventExposure.OUTSIDE, EventExposure.of(report, exitEveningBefore));
    }

    @Test void t03_exitOnTheReportDayBeforeTheUsCloseIsOutsideAlthoughItIsEveningInGermany() {
        EventTiming report = EventTiming.us(REPORT_DAY, MarketPhase.AFTER_CLOSE);
        // 21:30 in Berlin is 15:30 in New York: half an hour before the close after which the report comes.
        HoldingPeriod exit = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 20, 21, 30));
        assertEquals(EventExposure.OUTSIDE, EventExposure.of(report, exit));
    }

    @Test void t03_unclearExitOnTheSameEveningStaysUncertain() {
        EventTiming report = EventTiming.us(REPORT_DAY, MarketPhase.AFTER_CLOSE);
        HoldingPeriod someTimeThatEvening = HoldingPeriod.exitBetween(berlin(2027, 1, 18, 16, 0),
                berlin(2027, 1, 20, 20, 0), berlin(2027, 1, 20, 23, 0));
        assertEquals(EventExposure.POSSIBLY, EventExposure.of(report, someTimeThatEvening));
    }

    @Test void t03_holdingOverTheNightOfTheReportIsInside() {
        EventTiming report = EventTiming.us(REPORT_DAY, MarketPhase.AFTER_CLOSE);
        HoldingPeriod overnight = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 21, 16, 0));
        assertEquals(EventExposure.INSIDE, EventExposure.of(report, overnight));
    }

    @Test void t03_reportBeforeTheOpenIsOverWhenTheEntryIsAtTheOpen() {
        EventTiming report = EventTiming.us(REPORT_DAY, MarketPhase.BEFORE_OPEN);
        // 15:30 in Berlin is the US open at 9:30.
        HoldingPeriod entryAtOpen = HoldingPeriod.until(berlin(2027, 1, 20, 15, 30), berlin(2027, 1, 20, 21, 0));
        assertEquals(EventExposure.OUTSIDE, EventExposure.of(report, entryAtOpen));
    }

    @Test void t03_withoutDateOrWithoutPlannedExitTheAnswerIsUnknown() {
        HoldingPeriod period = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 21, 16, 0));
        assertEquals(EventExposure.UNKNOWN, EventExposure.of(EventTiming.undated("Jan 20/a"), period));
        assertEquals(EventExposure.UNKNOWN, EventExposure.of(EventTiming.us(REPORT_DAY, MarketPhase.AFTER_CLOSE),
                HoldingPeriod.open(berlin(2027, 1, 18, 16, 0))));
    }

    @Test void t03_aDayWithoutMarketPhaseIsOnlyPossiblyInsideWhenTheExitIsOnThatDay() {
        EventTiming report = EventTiming.us(REPORT_DAY, MarketPhase.UNKNOWN);
        HoldingPeriod exitThatDay = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 20, 17, 0));
        assertEquals(EventExposure.POSSIBLY, EventExposure.of(report, exitThatDay));
    }

    @Test void exactTimesAreShownInBerlinAndNoTimeIsInventedWithoutOne() {
        EventTiming call = EventTiming.at(REPORT_DAY, LocalTime.of(9, 30), MarketSession.NEW_YORK);
        assertEquals(LocalTime.of(15, 30), call.exactIn(BERLIN).orElseThrow().toLocalTime());
        assertEquals(MarketPhase.DURING_SESSION, call.phase());
        EventTiming report = EventTiming.us(REPORT_DAY, MarketPhase.BEFORE_OPEN);
        assertTrue(report.exactAt().isEmpty());
        assertTrue(report.exactIn(BERLIN).isEmpty());
    }

    @Test void reportAndConferenceCallAreSeparateEvents() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.BEFORE_OPEN, "Finviz"),
                new MarketEvent(EventKind.EARNINGS_CALL, TESTCO, EventTiming.at(REPORT_DAY, LocalTime.of(9, 30), MarketSession.NEW_YORK),
                        EventStatus.CONFIRMED, source("Unternehmen"), "", EventDetails.NONE)));
        List<CalendarEntry> entries = calendar.entries(EventQuery.day(REPORT_DAY));
        assertEquals(2, entries.size());
        assertEquals(Set.of(EventKind.EARNINGS_RELEASE, EventKind.EARNINGS_CALL),
                Set.of(entries.get(0).kind(), entries.get(1).kind()));
    }

    // --- T04 -----------------------------------------------------------------------------------

    @Test void t04_postponedDateChangesTheWarningExactlyOnceAndThePlanKeepsItsOriginalAssessment() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        EventWatch watch = new EventWatch(calendar);
        HoldingPeriod holding = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 21, 16, 0));
        List<EventNotice> heard = new ArrayList<>();
        watch.onNotice(heard::add);
        EventAssessment original = watch.watch("PLAN-1", TESTCO, holding);
        assertEquals(EventExposure.INSIDE, original.reportExposure());

        now = berlin(2027, 1, 19, 9, 0);
        LocalDate moved = REPORT_DAY.plusDays(7);
        calendar.record(List.of(report(TESTCO, moved, MarketPhase.AFTER_CLOSE, "Finviz")));
        // The same observation again, as after a reconnect or a second retrieval.
        calendar.record(List.of(report(TESTCO, moved, MarketPhase.AFTER_CLOSE, "Finviz")));
        now = berlin(2027, 1, 19, 10, 0);
        calendar.record(List.of(report(TESTCO, moved, MarketPhase.AFTER_CLOSE, "Finviz")));

        assertEquals(1, heard.size());
        List<EventNotice> notices = watch.takeNotices();
        assertEquals(1, notices.size());
        EventNotice notice = notices.get(0);
        assertEquals(EventChange.Type.RESCHEDULED, notice.change().type());
        assertEquals(EventExposure.INSIDE, notice.before());
        assertEquals(EventExposure.OUTSIDE, notice.after());
        assertTrue(watch.takeNotices().isEmpty());

        // The historical plan is untouched, the current view shows the new date.
        EventAssessment kept = watch.original("PLAN-1").orElseThrow();
        assertEquals(REPORT_DAY, kept.events().get(0).timing().date());
        assertEquals(EventExposure.INSIDE, kept.reportExposure());
        assertEquals(berlin(2027, 1, 18, 12, 0), kept.takenAt());
        EventAssessment current = watch.current("PLAN-1").orElseThrow();
        assertEquals(moved, current.events().get(0).timing().date());
        assertEquals(EventExposure.OUTSIDE, current.reportExposure());
        assertTrue(current.events().get(0).revision() > kept.events().get(0).revision());

        CalendarEntry entry = calendar.entries(EventQuery.day(moved)).get(0);
        assertEquals(EventStatus.POSTPONED, entry.status());
        assertEquals(REPORT_DAY, entry.previous().date());
        assertEquals(REPORT_DAY, entry.firstKnown().date());
        assertTrue(calendar.entries(EventQuery.day(REPORT_DAY)).isEmpty());
    }

    @Test void t04_aSecondPostponementGivesASecondNotice() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        EventWatch watch = new EventWatch(calendar);
        watch.watch("PLAN-1", TESTCO, HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 22, 16, 0)));
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(7), MarketPhase.AFTER_CLOSE, "Finviz")));
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(1), MarketPhase.AFTER_CLOSE, "Finviz")));
        List<EventNotice> notices = watch.takeNotices();
        assertEquals(2, notices.size());
        assertEquals(EventExposure.INSIDE, notices.get(1).after());
    }

    /** Finviz names tickers, a plan knows the ISIN: without the ticker of the ISIN no plan on an American share would hear of its report. */
    @Test void aPlanKnownByIsinHearsOfWhatASourceNamesByTicker() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.setTickerOfIsin(isin -> isin.equals("US000DEMO018") ? java.util.Optional.of("TESTA") : java.util.Optional.empty());
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        EventWatch watch = new EventWatch(calendar);
        HoldingPeriod holding = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 22, 16, 0));
        assertEquals(EventExposure.INSIDE, watch.watch("PLAN-1", EventSubject.company("", "US000DEMO018", "Test AG"), holding).reportExposure());
        watch.watch("PLAN-2", EventSubject.company("", "US000DEMO026", "Andere AG"), holding);

        now = berlin(2027, 1, 19, 9, 0);
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(7), MarketPhase.AFTER_CLOSE, "Finviz")));
        assertEquals(List.of("PLAN-1"), watch.takeNotices().stream().map(EventNotice::watchId).toList());
        assertEquals(EventExposure.OUTSIDE, watch.current("PLAN-1").orElseThrow().reportExposure());
    }

    @Test void aGuessedReportLiesOnlyPossiblyInTheHoldingTimeAndAnotherGuessIsNoNews() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(guess(REPORT_DAY)));
        EventWatch watch = new EventWatch(calendar);
        assertEquals(EventExposure.POSSIBLY, watch.watch("PLAN-1", TESTCO, HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 28, 16, 0))).reportExposure());
        assertEquals(EventExposure.POSSIBLY, watch.assess(TESTCO, HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 1, 19, 16, 0))).reportExposure(),
                "it may come earlier");
        assertEquals(EventExposure.OUTSIDE, watch.assess(TESTCO, HoldingPeriod.until(berlin(2027, 1, 31, 16, 0), berlin(2027, 2, 5, 16, 0))).reportExposure());

        now = now.plusSeconds(3600);
        calendar.record(List.of(guess(REPORT_DAY.plusDays(2))));
        assertTrue(watch.takeNotices().isEmpty());
        now = now.plusSeconds(3600);
        calendar.record(List.of(MarketEvent.earnings(TESTCO, EventTiming.us(REPORT_DAY.plusDays(9), MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, source("Finviz"))));
        List<EventNotice> notices = watch.takeNotices();
        assertEquals(1, notices.size());
        assertEquals(EventChange.Type.CORRECTED, notices.getFirst().change().type());
        assertEquals("TESTA: Quartalszahlen am 29.01.2027 nach Handelsschluss, bisher war der Tag nur geschätzt, zum Haltezeitraum jetzt außerhalb (zuvor möglicherweise).",
                notices.getFirst().text());
    }

    @Test void whereNoSourceNamesTheNextReportAPlanReckonsWithTheEstimate() {
        EventCalendar calendar = new EventCalendar(clock);
        EventWatch watch = new EventWatch(calendar);
        HoldingPeriod holding = HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 3, 1, 16, 0));
        assertEquals(EventExposure.UNKNOWN, watch.assess(TESTCO, holding).reportExposure());
        CalendarEntry estimate = GuessedReport.of(LocalDate.of(2027, 2, 24), LocalDate.of(2027, 2, 24), 0).entry().orElseThrow();
        watch.setForecast(company -> company.sameAs(TESTCO) ? java.util.Optional.of(estimate) : java.util.Optional.empty());
        assertEquals(EventExposure.POSSIBLY, watch.assess(TESTCO, holding).reportExposure());
        assertEquals(EventExposure.OUTSIDE, watch.assess(TESTCO, HoldingPeriod.until(berlin(2027, 1, 18, 16, 0), berlin(2027, 2, 5, 16, 0))).reportExposure());
        assertEquals(EventExposure.UNKNOWN, watch.assess(EventSubject.ofSymbol("ANDERE"), holding).reportExposure());
    }

    @Test void theNextQuarterAfterAReportIsANewEventNotAPostponement() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        now = berlin(2027, 1, 25, 12, 0);
        calendar.record(List.of(report(TESTCO, LocalDate.of(2027, 2, 24), MarketPhase.AFTER_CLOSE, "Finviz")));
        EarningsOutlook outlook = calendar.earnings("TESTA");
        assertEquals(LocalDate.of(2027, 2, 24), outlook.next().orElseThrow().timing().date());
        assertEquals(REPORT_DAY, outlook.last().orElseThrow().timing().date());
        assertEquals(EventStatus.UNKNOWN, outlook.next().orElseThrow().status());
    }

    // --- T05 -----------------------------------------------------------------------------------

    @Test void t05_exDayAndPaymentDayAreTwoEvents() {
        EventCalendar calendar = new EventCalendar(clock);
        var dividend = new EventDetails.Dividend(new BigDecimal("0.50"), "USD");
        LocalDate exDay = LocalDate.of(2027, 1, 19);
        LocalDate payDay = LocalDate.of(2027, 2, 2);
        calendar.record(List.of(
                MarketEvent.of(EventKind.EX_DIVIDEND, TESTCO, EventTiming.us(exDay, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, source("Import")).withDetails(dividend),
                MarketEvent.of(EventKind.DIVIDEND_PAYMENT, TESTCO, EventTiming.us(payDay, MarketPhase.UNKNOWN), EventStatus.CONFIRMED, source("Import")).withDetails(dividend)));
        List<CalendarEntry> ex = calendar.entries(EventQuery.day(exDay));
        List<CalendarEntry> pay = calendar.entries(EventQuery.day(payDay));
        assertEquals(1, ex.size());
        assertEquals(EventKind.EX_DIVIDEND, ex.get(0).kind());
        assertEquals(1, pay.size());
        assertEquals(EventKind.DIVIDEND_PAYMENT, pay.get(0).kind());
        assertFalse(ex.get(0).id().equals(pay.get(0).id()));
        assertTrue(calendar.entries(EventQuery.between(exDay, payDay).ofKinds(Set.of(EventKind.EX_DIVIDEND))).stream()
                .allMatch(entry -> entry.timing().date().equals(exDay)));
    }

    @Test void t05_unadjustedDropOnTheExDayIsShownNextToTheDividend() {
        ExDividendEffect effect = ExDividendEffect.of(new BigDecimal("100.00"), new BigDecimal("97.00"), new BigDecimal("1.00"), "USD",
                ExDividendEffect.PriceBasis.UNADJUSTED);
        assertEquals(new BigDecimal("-3.00"), effect.changePercent());
        assertEquals(new BigDecimal("1.00"), effect.dividendPercent().orElseThrow());
        assertEquals(new BigDecimal("-2.00"), effect.changeExDividend().orElseThrow());
    }

    @Test void t05_adjustedPricesAreNotCorrectedASecondTime() {
        ExDividendEffect adjusted = ExDividendEffect.of(new BigDecimal("99.00"), new BigDecimal("97.00"), new BigDecimal("1.00"), "USD",
                ExDividendEffect.PriceBasis.ADJUSTED);
        assertTrue(adjusted.changeExDividend().isEmpty());
        assertTrue(adjusted.describe().contains("keine weitere Korrektur"));
        ExDividendEffect unknown = ExDividendEffect.of(new BigDecimal("100.00"), new BigDecimal("97.00"), new BigDecimal("1.00"), "USD", null);
        assertTrue(unknown.changeExDividend().isEmpty());
        // Without a dividend amount nothing is derived at all.
        assertTrue(ExDividendEffect.of(new BigDecimal("100.00"), new BigDecimal("97.00"), null, "USD",
                ExDividendEffect.PriceBasis.UNADJUSTED).changeExDividend().isEmpty());
    }

    // --- T14 -----------------------------------------------------------------------------------

    @Test void t14_aFailingSourceLeavesTheOtherSourcesAndTheEarlierStateUsable() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() { return "Finviz"; }
            @Override public EventFeed load(EventQuery query) { throw new IllegalStateException("Modul nicht erreichbar"); }
        });
        EventSubject other = EventSubject.company("TESTB", "", "Beispiel SE");
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() { return "comdirect"; }
            @Override public EventFeed load(EventQuery query) {
                return EventFeed.of(List.of(report(other, REPORT_DAY, MarketPhase.UNKNOWN, "comdirect")));
            }
        });
        List<SourceState> states = calendar.refresh(EventQuery.day(REPORT_DAY));
        assertEquals(SourceState.Status.FAILED, states.get(0).status());
        assertTrue(states.get(0).message().contains("letzte gültige Stand"));
        assertEquals(SourceState.Status.OK, states.get(1).status());
        assertEquals(2, calendar.entries(EventQuery.day(REPORT_DAY)).size());
    }

    /** A check of one provider leaves the others in peace and keeps their state. */
    @Test void onlyTheWantedProvidersAreAsked() {
        EventCalendar calendar = new EventCalendar(clock);
        List<String> asked = new java.util.ArrayList<>();
        for (String name : List.of("Finviz", "comdirect")) {
            calendar.addSource(new EventCalendarSource() {
                @Override public String name() { return name; }
                @Override public EventFeed load(EventQuery query) {
                    asked.add(name);
                    return EventFeed.of(List.of(report(TESTCO, REPORT_DAY, MarketPhase.UNKNOWN, name)));
                }
            });
        }
        assertEquals(1, calendar.refresh(EventQuery.day(REPORT_DAY), "comdirect"::equals).size());
        assertEquals(List.of("comdirect"), asked);
        assertTrue(calendar.sourceState("Finviz").isEmpty());
        assertEquals(2, calendar.refresh(EventQuery.day(REPORT_DAY)).size());
    }

    @Test void t14_anEmptyDeliveryKeepsTheLastValidStateAndWarns() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() { return "Finviz"; }
            @Override public EventFeed load(EventQuery query) { return EventFeed.of(List.of()); }
        });
        SourceState state = calendar.refresh(EventQuery.day(REPORT_DAY)).get(0);
        assertEquals(SourceState.Status.EMPTY_KEPT, state.status());
        assertTrue(state.warning());
        assertEquals(1, calendar.entries(EventQuery.day(REPORT_DAY)).size());
    }

    @Test void t14_aSourceThatAnswersWithNothingNewIsNotReportedAsEmpty() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() { return "Finviz"; }
            @Override public EventFeed load(EventQuery query) { return new EventFeed(List.of(), List.of(), List.of(), true, true); }
        });
        SourceState state = calendar.refresh(EventQuery.day(REPORT_DAY)).get(0);
        assertEquals(SourceState.Status.OK, state.status());
        assertEquals(false, state.warning());
        assertTrue(state.more());
        assertEquals(now, state.lastSuccess());
        assertEquals(1, calendar.entries(EventQuery.day(REPORT_DAY)).size());
    }

    @Test void t14_aDeliveryThatBrokeOffKeepsItsEventsAndWarns() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() { return "Finviz"; }
            @Override public EventFeed load(EventQuery query) {
                return new EventFeed(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")), List.of(), List.of(), false, false,
                        "Finviz lehnt den Abruf ab (HTTP 429).");
            }
        });
        SourceState state = calendar.refresh(EventQuery.day(REPORT_DAY)).get(0);
        assertEquals(SourceState.Status.INCOMPLETE, state.status());
        assertTrue(state.warning());
        assertTrue(state.message().contains("HTTP 429"));
        assertEquals(null, state.lastSuccess());
        assertEquals(1, calendar.entries(EventQuery.day(REPORT_DAY)).size());
    }

    @Test void anIsinFindsTickerOnlyEventsThroughACertainAssignmentAndNothingElse() {
        EventCalendar calendar = new EventCalendar(clock);
        String isin = "US0378331005";
        EventSubject withOtherIsin = EventSubject.company("TESTA", "DE0007164600", "Andere AG");
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz"),
                MarketEvent.of(EventKind.EX_DIVIDEND, withOtherIsin, EventTiming.us(REPORT_DAY.plusDays(1), MarketPhase.UNKNOWN),
                        EventStatus.CONFIRMED, source("comdirect"))));
        EventQuery byIsin = EventQuery.between(REPORT_DAY, REPORT_DAY.plusDays(2)).forSubjects(java.util.Set.of(isin));
        assertTrue(calendar.entries(byIsin).isEmpty(), "no assignment, no match");
        calendar.setTickerOfIsin(asked -> asked.equals(isin) ? java.util.Optional.of("testa") : java.util.Optional.empty());
        List<CalendarEntry> found = calendar.entries(byIsin);
        assertEquals(1, found.size(), "the event that carries another ISIN is not this company");
        assertEquals("TESTA", found.get(0).subject().symbol());
        assertTrue(calendar.earnings(isin).next().isPresent());
        assertTrue(calendar.earnings("US5949181045").next().isEmpty());
    }

    @Test void t14_readingTheSameSpanAgainReplacesTheEarlierCoverageClaim() {
        List<EventStore.Data> saved = new java.util.ArrayList<>();
        EventStore store = new EventStore() {
            @Override public Data load() { return new Data(List.of(), List.of()); }
            @Override public void save(Data data) { saved.add(data); }
        };
        EventCalendar calendar = new EventCalendar(clock, store);
        java.util.Set<EventKind> kinds = java.util.EnumSet.of(EventKind.EARNINGS_RELEASE);
        calendar.record(List.of(), List.of(new EventCoverage("Finviz", kinds, REPORT_DAY, REPORT_DAY, now)));
        now = now.plusSeconds(3600);
        calendar.record(List.of(), List.of(new EventCoverage("Finviz", kinds, REPORT_DAY, REPORT_DAY, now)));
        assertEquals(1, saved.get(saved.size() - 1).coverage().size());
        assertEquals(now, saved.get(saved.size() - 1).coverage().get(0).observedAt());
        assertTrue(calendar.covered(EventKind.EARNINGS_RELEASE, REPORT_DAY));
    }

    /** On crowded days a source shows only some of the companies; what it claimed before it knew that must not go on. */
    @Test void aDayThatWasNotReadToItsEndIsNoLongerClaimedAsCovered() {
        java.util.Set<EventKind> reports = java.util.EnumSet.of(EventKind.EARNINGS_RELEASE);
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(), List.of(new EventCoverage("Finviz", reports, REPORT_DAY, REPORT_DAY.plusDays(2), now),
                new EventCoverage("Finviz", reports, REPORT_DAY.plusDays(5), REPORT_DAY.plusDays(5), now),
                new EventCoverage("Finviz", java.util.EnumSet.of(EventKind.EX_DIVIDEND), REPORT_DAY, REPORT_DAY, now)));
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() { return "Finviz"; }
            @Override public EventFeed load(EventQuery query) {
                return new EventFeed(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")), List.of(),
                        List.of(new EventCoverage("Finviz", reports, REPORT_DAY, REPORT_DAY, now)), List.of(), true, false, "");
            }
        });
        calendar.refresh(EventQuery.day(REPORT_DAY));
        assertEquals(1, calendar.entries(EventQuery.day(REPORT_DAY)).size());
        assertEquals(false, calendar.covered(EventKind.EARNINGS_RELEASE, REPORT_DAY));
        assertTrue(calendar.covered(EventKind.EARNINGS_RELEASE, REPORT_DAY.plusDays(5)), "other days are not concerned");
        assertTrue(calendar.covered(EventKind.EX_DIVIDEND, REPORT_DAY), "nor are other kinds");
    }

    @Test void t14_aFailingStoreOrListenerDoesNotBreakRecording() {
        EventStore broken = new EventStore() {
            @Override public Data load() { throw new IllegalStateException("Datei beschädigt"); }
            @Override public void save(Data data) { throw new IllegalStateException("kein Platz"); }
        };
        EventCalendar calendar = new EventCalendar(clock, broken);
        calendar.onChange(changes -> { throw new IllegalStateException("Ansicht geschlossen"); });
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        assertEquals(1, calendar.entries(EventQuery.day(REPORT_DAY)).size());
    }

    // --- Report column shared with the screener (S6-04, S6-05) ------------------------------------

    @Test void brokerDateStaysAndTheOtherSourceAddsTheMarketPhaseWithItsName() {
        EventCalendar calendar = new EventCalendar(clock);
        EventSubject broker = EventSubject.company("TESTA", "DE000TEST001", "Test AG");
        calendar.record(List.of(report(broker, REPORT_DAY, MarketPhase.UNKNOWN, "comdirect")));
        calendar.record(List.of(MarketEvent.earnings(TESTCO, EventTiming.us(REPORT_DAY, MarketPhase.AFTER_CLOSE).withRawText("Jan 20/a"),
                EventStatus.UNKNOWN, source("Finviz"))));
        CalendarEntry entry = calendar.earnings("TESTA").next().orElseThrow();
        assertEquals(REPORT_DAY, entry.timing().date());
        assertEquals("comdirect", entry.source().name());
        assertEquals(MarketPhase.AFTER_CLOSE, entry.timing().phase());
        assertEquals("Finviz", entry.phaseSource());
        assertFalse(entry.conflicting());
        // Found by ISIN as well once one source knew it.
        assertEquals(entry.id(), calendar.earnings("DE000TEST001").next().orElseThrow().id());
        assertEquals("Testbranche", entry.subject().industry());
    }

    @Test void differentDaysOfTwoSourcesAreShownAsAConflictAndTheRankedSourceDecides() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(1), MarketPhase.AFTER_CLOSE, "Finviz")));
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.UNKNOWN, "comdirect")));
        CalendarEntry entry = calendar.earnings("TESTA").next().orElseThrow();
        assertEquals(REPORT_DAY, entry.timing().date());
        assertTrue(entry.conflicting());
        assertTrue(entry.conflict().contains("Finviz") && entry.conflict().contains("comdirect"));
        assertFalse(entry.conflict().contains("2027-"), entry.conflict());
        assertEquals(MarketPhase.UNKNOWN, entry.timing().phase());

        calendar.setSourcePriority(List.of("Finviz", "comdirect"));
        assertEquals(REPORT_DAY.plusDays(1), calendar.earnings("TESTA").next().orElseThrow().timing().date());
    }

    /** The first source is ranked higher, but it only derives the day from earlier years. */
    @Test void anAnnouncedDayComesBeforeAGuessedOneAndTheGuessIsNoContradiction() {
        EventCalendar calendar = new EventCalendar(clock);
        EventTiming guess = EventTiming.us(REPORT_DAY.plusDays(3), MarketPhase.UNKNOWN);
        calendar.record(List.of(MarketEvent.earnings(TESTCO, guess, EventStatus.ESTIMATED, source("comdirect"))));
        calendar.record(List.of(MarketEvent.earnings(TESTCO, EventTiming.us(REPORT_DAY, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, source("Finviz"))));
        CalendarEntry entry = calendar.earnings("TESTA").next().orElseThrow();
        assertEquals(REPORT_DAY, entry.timing().date());
        assertEquals(EventStatus.CONFIRMED, entry.status());
        assertEquals("Finviz", entry.source().name());
        assertFalse(entry.conflicting(), entry.conflict());

        // As soon as the first source knows it announced as well, its day counts and the two contradict each other.
        now = now.plusSeconds(3600);
        calendar.record(List.of(MarketEvent.earnings(TESTCO, guess, EventStatus.CONFIRMED, source("comdirect"))));
        entry = calendar.earnings("TESTA").next().orElseThrow();
        assertEquals(REPORT_DAY.plusDays(3), entry.timing().date());
        assertTrue(entry.conflicting());
    }

    private MarketEvent guess(LocalDate day) {
        return MarketEvent.earnings(TESTCO, EventTiming.us(day, MarketPhase.UNKNOWN), EventStatus.ESTIMATED, source("Finviz"))
                .withDetails(new EventDetails.Earnings(new BigDecimal("1.10"), null, null, null, "USD"));
    }

    private MarketEvent announced(LocalDate day) {
        return MarketEvent.earnings(TESTCO, EventTiming.us(day, MarketPhase.AFTER_CLOSE), EventStatus.CONFIRMED, source("Finviz"));
    }

    @Test void aGuessThatComesOutDifferentlyIsNoPostponementButAnAnnouncedDayThatMovesIs() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(guess(REPORT_DAY)));
        now = now.plusSeconds(3600);
        List<EventChange> changes = calendar.record(List.of(announced(REPORT_DAY.plusDays(20))));
        assertEquals(List.of(EventChange.Type.CORRECTED), changes.stream().map(EventChange::type).toList());
        CalendarEntry entry = calendar.earnings("TESTA").next().orElseThrow();
        assertEquals(EventStatus.CONFIRMED, entry.status());
        assertFalse(entry.rescheduled());

        now = now.plusSeconds(3600);
        changes = calendar.record(List.of(announced(REPORT_DAY.plusDays(22))));
        assertEquals(List.of(EventChange.Type.RESCHEDULED), changes.stream().map(EventChange::type).toList());
        entry = calendar.earnings("TESTA").next().orElseThrow();
        assertTrue(entry.rescheduled());
        assertEquals(REPORT_DAY.plusDays(20), entry.previous().date(), "the day that had been announced, not the one that had been guessed");
        now = now.plusSeconds(3600);
        calendar.record(List.of(announced(REPORT_DAY.plusDays(20))));
        assertFalse(calendar.earnings("TESTA").next().orElseThrow().rescheduled(), "back on its first day");
    }

    /** The screener's table gives the day of a hit and nothing else, under the name of the same source. */
    @Test void aTableThatOnlyNamesTheDayTakesNothingBack() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(guess(REPORT_DAY)));
        CalendarEntry before = calendar.earnings("TESTA").next().orElseThrow();
        now = now.plusSeconds(3600);
        assertTrue(calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz"))).isEmpty());
        assertEquals(before, calendar.earnings("TESTA").next().orElseThrow());

        // It names another day than the calendar did: that one had only been guessed, so nothing was postponed.
        now = now.plusSeconds(3600);
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(5), MarketPhase.AFTER_CLOSE, "Finviz")));
        CalendarEntry moved = calendar.earnings("TESTA").next().orElseThrow();
        assertEquals(REPORT_DAY.plusDays(5), moved.timing().date());
        assertEquals(EventStatus.UNKNOWN, moved.status());
        assertFalse(moved.rescheduled());

        now = now.plusSeconds(3600);
        calendar.record(List.of(announced(REPORT_DAY.plusDays(5)).withDetails(new EventDetails.Earnings(new BigDecimal("1.20"), null, null, null, "USD"))));
        now = now.plusSeconds(3600);
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(5), MarketPhase.UNKNOWN, "Finviz")));
        CalendarEntry known = calendar.earnings("TESTA").next().orElseThrow();
        assertEquals(EventStatus.CONFIRMED, known.status());
        assertEquals(MarketPhase.AFTER_CLOSE, known.timing().phase());
        assertEquals(new BigDecimal("1.20"), ((EventDetails.Earnings) known.details()).epsEstimate());
    }

    @Test void aGuessedDayThatPassedWithoutAResultIsNoReport() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(guess(REPORT_DAY)));
        now = berlin(2027, 1, 21, 9, 0);
        assertEquals(1, calendar.entries(EventQuery.day(REPORT_DAY)).size(), "the figures of last night may not have been read yet");
        now = berlin(2027, 1, 22, 9, 0);
        assertTrue(calendar.entries(EventQuery.day(REPORT_DAY)).isEmpty());
        assertTrue(calendar.earnings("TESTA").last().isEmpty());
        assertTrue(calendar.eventsOf(TESTCO).isEmpty());

        calendar.record(List.of(announced(REPORT_DAY).withDetails(new EventDetails.Earnings(new BigDecimal("1.10"), new BigDecimal("1.30"), null, null, "USD"))));
        assertEquals(REPORT_DAY, calendar.earnings("TESTA").last().orElseThrow().timing().date(), "it did come that day");
    }

    @Test void theDayNamedAfterAGuessCameToNothingIsThatOfTheSameReport() {
        EventCalendar calendar = new EventCalendar(clock);
        String id = calendar.record(List.of(guess(REPORT_DAY))).getFirst().eventId();
        now = berlin(2027, 1, 25, 9, 0);
        EventChange known = calendar.record(List.of(announced(REPORT_DAY.plusDays(20)))).getFirst();
        assertEquals(id, known.eventId(), "whoever noted the guess hears of the real day");
        assertEquals(EventChange.Type.CORRECTED, known.type());
        assertEquals(List.of(REPORT_DAY.plusDays(20)), calendar.eventsOf(TESTCO).stream().map(entry -> entry.timing().date()).toList());

        now = berlin(2027, 2, 12, 9, 0);
        EventChange next = calendar.record(List.of(announced(REPORT_DAY.plusDays(70)))).getFirst();
        assertNotEquals(id, next.eventId(), "an announced day that passed was a report, and the next one is another");
    }

    @Test void aPastDateIsNeverTheNextReport() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, LocalDate.of(2027, 1, 12), MarketPhase.AFTER_CLOSE, "Finviz")));
        EarningsOutlook outlook = calendar.earnings("TESTA");
        assertEquals(CalendarEntry.When.PAST, outlook.state());
        assertTrue(outlook.next().isEmpty());
        assertEquals(LocalDate.of(2027, 1, 12), outlook.last().orElseThrow().timing().date());
    }

    @Test void aDateWithoutYearStaysRawTextAndUnknownWithoutCompany() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(MarketEvent.earnings(TESTCO, EventTiming.undated("Jan 05/b"), EventStatus.UNKNOWN, source("Finviz"))));
        EarningsOutlook outlook = calendar.earnings("TESTA");
        assertEquals(CalendarEntry.When.UNKNOWN, outlook.state());
        assertTrue(outlook.next().isEmpty());
        assertEquals("Jan 05/b", outlook.undated().orElseThrow().timing().rawText());
        assertNull(outlook.undated().orElseThrow().timing().date());
        assertEquals(CalendarEntry.When.UNKNOWN, calendar.earnings("FEHLT").state());
    }

    @Test void todayIsDecidedInTheMarketsZone() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        // 03:00 in Berlin on the 21st is still the evening of the 20th in New York.
        assertEquals(CalendarEntry.When.TODAY, calendar.earnings("TESTA", berlin(2027, 1, 21, 3, 0)).state());
        assertEquals(CalendarEntry.When.PAST, calendar.earnings("TESTA", berlin(2027, 1, 21, 12, 0)).state());
    }

    // --- Calendar list -------------------------------------------------------------------------

    @Test void aDayIsSortedByMarketCapitalisationAndPeersAreSeparateFromOwnDates() {
        EventCalendar calendar = new EventCalendar(clock);
        EventSubject small = EventSubject.company("TESTS", "", "Klein AG").withClassification("Technologie", "Testbranche").withMarketCap(new BigDecimal("5000000000"), "USD");
        EventSubject large = EventSubject.company("TESTL", "", "Gross AG").withClassification("Technologie", "Testbranche").withMarketCap(new BigDecimal("90000000000"), "USD");
        EventSubject elsewhere = EventSubject.company("TESTX", "", "Andere AG").withClassification("Energie", "Andere Branche").withMarketCap(new BigDecimal("50000000000"), "USD");
        calendar.record(List.of(report(small, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Import"), report(TESTCO, REPORT_DAY.minusDays(1), MarketPhase.AFTER_CLOSE, "Import"),
                report(large, REPORT_DAY, MarketPhase.BEFORE_OPEN, "Import"), report(elsewhere, REPORT_DAY, MarketPhase.BEFORE_OPEN, "Import")));
        List<String> order = calendar.entries(EventQuery.between(REPORT_DAY.minusDays(1), REPORT_DAY)).stream().map(entry -> entry.subject().symbol()).toList();
        assertEquals(List.of("TESTA", "TESTL", "TESTX", "TESTS"), order);
        assertEquals(List.of("TESTL", "TESTS"), calendar.peerEarnings(EventSubject.ofSymbol("TESTA"), REPORT_DAY.minusDays(3), REPORT_DAY.plusDays(3))
                .stream().map(entry -> entry.subject().symbol()).toList());
        assertEquals(List.of("TESTS"), calendar.entries(EventQuery.day(REPORT_DAY).forSubjects(Set.of("tests"))).stream()
                .map(entry -> entry.subject().symbol()).toList());
        assertEquals(List.of(REPORT_DAY.plusDays(5), REPORT_DAY.plusDays(11)),
                List.of(EventQuery.weekAfter(REPORT_DAY).from(), EventQuery.weekAfter(REPORT_DAY).to()));
    }

    @Test void economicFiguresCompareOnlyLikeWithLikeAndOnlyAfterPublication() {
        var before = new EventDetails.Economic("Testindex", new EventDetails.Reading(new BigDecimal("3.1"), "%", "Nov"),
                new EventDetails.Reading(new BigDecimal("3.0"), "%", "Dez"), null);
        assertTrue(before.surprise().isEmpty());
        assertEquals("noch nicht veröffentlicht", before.surpriseHint());
        var published = new EventDetails.Economic("Testindex", before.previous(), before.consensus(), new EventDetails.Reading(new BigDecimal("3.4"), "%", "Dez"));
        assertEquals(new BigDecimal("0.4"), published.surprise().orElseThrow());
        var otherUnit = new EventDetails.Economic("Testindex", null, before.consensus(), new EventDetails.Reading(new BigDecimal("210"), "Tsd.", "Dez"));
        assertTrue(otherUnit.surprise().isEmpty());
        var otherPeriod = new EventDetails.Economic("Testindex", null, before.consensus(), new EventDetails.Reading(new BigDecimal("3.4"), "%", "Nov"));
        assertTrue(otherPeriod.surprise().isEmpty());
    }

    @Test void missingCoverageIsReportedInsteadOfAnEventFreeDay() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Import")),
                List.of(new EventCoverage("Import", Set.of(EventKind.EARNINGS_RELEASE), REPORT_DAY.minusDays(2), REPORT_DAY.plusDays(2), now)));
        EventQuery week = EventQuery.between(REPORT_DAY.minusDays(2), REPORT_DAY.plusDays(2));
        assertEquals(Set.of(EventKind.ECONOMIC_RELEASE), calendar.uncovered(week.ofKinds(Set.of(EventKind.EARNINGS_RELEASE, EventKind.ECONOMIC_RELEASE))));
        assertEquals(Set.of(EventKind.EARNINGS_RELEASE), calendar.uncovered(EventQuery.between(REPORT_DAY, REPORT_DAY.plusDays(3)).ofKinds(Set.of(EventKind.EARNINGS_RELEASE))));
    }

    @Test void twoMonthlyFiguresOfOneCountryStayTwoEvents() {
        EventCalendar calendar = new EventCalendar(clock);
        EventSubject land = EventSubject.country("US");
        var figure = new EventDetails.Economic("Testindex", null, null, null);
        var other = new EventDetails.Economic("Anderer Index", null, null, null);
        calendar.record(List.of(
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, land, EventTiming.at(REPORT_DAY, LocalTime.of(8, 30), MarketSession.NEW_YORK), EventStatus.CONFIRMED, source("Import")).withDetails(figure),
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, land, EventTiming.at(REPORT_DAY, LocalTime.of(8, 30), MarketSession.NEW_YORK), EventStatus.CONFIRMED, source("Import")).withDetails(other),
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, land, EventTiming.at(REPORT_DAY.plusDays(28), LocalTime.of(8, 30), MarketSession.NEW_YORK), EventStatus.CONFIRMED, source("Import")).withDetails(figure)));
        assertEquals(3, calendar.all().size());
    }

    @Test void theCalendarComesBackFromItsStoreWithItsHistory() {
        List<EventStore.Data> saved = new ArrayList<>();
        EventStore store = new EventStore() {
            @Override public Data load() { return saved.isEmpty() ? Data.empty() : saved.get(saved.size() - 1); }
            @Override public void save(Data data) { saved.add(new Data(data.observations(), data.coverage())); }
        };
        EventCalendar calendar = new EventCalendar(clock, store);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz")));
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(7), MarketPhase.AFTER_CLOSE, "Finviz")));
        EventCalendar restored = new EventCalendar(clock, store);
        CalendarEntry entry = restored.earnings("TESTA").next().orElseThrow();
        assertEquals(REPORT_DAY.plusDays(7), entry.timing().date());
        assertEquals(REPORT_DAY, entry.previous().date());
        assertEquals(EventStatus.POSTPONED, entry.status());
        assertEquals(1, entry.revision());
    }

    /** Expectations of thousands of companies change every day; a year of that must not pile up in the file. */
    @Test void ofADateThatStaysWhereItIsOnlyTheFirstAndTheLastWordAreKept() {
        List<EventStore.Data> saved = new ArrayList<>();
        EventStore store = new EventStore() {
            @Override public Data load() { return saved.isEmpty() ? Data.empty() : saved.get(saved.size() - 1); }
            @Override public void save(Data data) { saved.add(new Data(data.observations(), data.coverage())); }
        };
        EventCalendar calendar = new EventCalendar(clock, store);
        for (int cents = 100; cents < 110; cents++) expect(calendar, REPORT_DAY, cents);
        assertEquals(2, saved.get(saved.size() - 1).observations().size());
        // Moved: the days it stood on before are part of its history.
        for (int cents = 110; cents < 115; cents++) expect(calendar, REPORT_DAY.plusDays(7), cents);
        assertEquals(4, saved.get(saved.size() - 1).observations().size());
        CalendarEntry entry = new EventCalendar(clock, store).earnings("TESTA").next().orElseThrow();
        assertEquals(REPORT_DAY.plusDays(7), entry.timing().date());
        assertEquals(REPORT_DAY, entry.previous().date());
        assertEquals(new BigDecimal("1.14"), ((EventDetails.Earnings) entry.details()).epsEstimate());
    }

    private void expect(EventCalendar calendar, LocalDate day, int cents) {
        now = now.plusSeconds(3600);
        calendar.record(List.of(report(TESTCO, day, MarketPhase.AFTER_CLOSE, "Finviz")
                .withDetails(new EventDetails.Earnings(BigDecimal.valueOf(cents, 2), null, null, null, "USD"))));
    }

    // --- Review findings on the first version ---------------------------------------------------

    @Test void companiesWithoutAShareAreToldApartByTheirNames() {
        EventCalendar calendar = new EventCalendar(clock);
        LocalDate day = LocalDate.of(2027, 1, 25);
        for (String name : List.of("Demo Neuland AG", "Demo Neufeld AG", "DEMO NEULAND AG")) {
            calendar.record(List.of(MarketEvent.of(EventKind.LISTING, EventSubject.company("", "", name), EventTiming.on(day, MarketPhase.UNKNOWN, BERLIN),
                    EventStatus.CONFIRMED, source("comdirect"))));
        }
        assertEquals(List.of("Demo Neufeld AG", "Demo Neuland AG"), calendar.all().stream().map(entry -> entry.subject().display()).toList());
    }

    @Test void aSourceIsKnownByTheDatesItNamesFromTodayOn() {
        EventCalendar calendar = new EventCalendar(clock);
        LocalDate today = LocalDate.of(2027, 1, 18);
        EventSubject other = EventSubject.company("TESTB", "", "Test B AG"), third = EventSubject.company("TESTC", "", "Test C AG");
        calendar.record(List.of(report(TESTCO, today, MarketPhase.UNKNOWN, "comdirect"), report(other, today.plusDays(3), MarketPhase.UNKNOWN, "comdirect"),
                report(third, today.minusDays(1), MarketPhase.UNKNOWN, "comdirect"), report(TESTCO, today, MarketPhase.AFTER_CLOSE, "Finviz")));
        assertEquals(List.of(2, 1, 0), List.of("comdirect", "Finviz", "Nasdaq").stream().map(calendar::ahead).toList());
    }

    @Test void changingTheSourceOrderCountsAsAChangeOfDate() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(1), MarketPhase.AFTER_CLOSE, "Finviz")));
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.UNKNOWN, "comdirect")));
        List<EventChange> heard = new ArrayList<>();
        calendar.onChange(heard::addAll);
        int revision = calendar.earnings("TESTA").next().orElseThrow().revision();

        List<EventChange> changes = calendar.setSourcePriority(List.of("Finviz", "comdirect"));

        assertEquals(1, changes.size());
        assertEquals(EventChange.Type.RESCHEDULED, changes.get(0).type());
        assertEquals(changes, heard);
        assertEquals(revision + 1, calendar.earnings("TESTA").next().orElseThrow().revision());
        assertTrue(calendar.setSourcePriority(List.of("Finviz", "comdirect")).isEmpty());
    }

    @Test void aTimeFromAnotherZoneKeepsItsInstant() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.UNKNOWN, "comdirect")));
        calendar.record(List.of(MarketEvent.earnings(TESTCO, EventTiming.at(REPORT_DAY, LocalTime.of(22, 30), BERLIN), EventStatus.UNKNOWN, source("Finviz"))));
        EventTiming timing = calendar.earnings("TESTA").next().orElseThrow().timing();
        assertEquals(MarketSession.NEW_YORK, timing.marketZone());
        assertEquals(LocalTime.of(16, 30), timing.exactTime());
        assertEquals(MarketPhase.AFTER_CLOSE, timing.phase());
        assertEquals(berlin(2027, 1, 20, 22, 30), timing.exactAt().orElseThrow().toInstant());
    }

    @Test void aBarePhaseOrAnotherLocalDayFromAnotherZoneIsNotCarriedOver() {
        EventCalendar calendar = new EventCalendar(clock);
        calendar.record(List.of(report(TESTCO, REPORT_DAY, MarketPhase.UNKNOWN, "comdirect")));
        calendar.record(List.of(MarketEvent.earnings(TESTCO, EventTiming.on(REPORT_DAY, MarketPhase.AFTER_CLOSE, BERLIN), EventStatus.UNKNOWN, source("Finviz"))));
        assertEquals(MarketPhase.UNKNOWN, calendar.earnings("TESTA").next().orElseThrow().timing().phase());
        // 02:00 in Berlin is still the evening before in New York.
        calendar.record(List.of(MarketEvent.earnings(TESTCO, EventTiming.at(REPORT_DAY, LocalTime.of(2, 0), BERLIN), EventStatus.UNKNOWN, source("Finviz"))));
        EventTiming timing = calendar.earnings("TESTA").next().orElseThrow().timing();
        assertNull(timing.exactTime());
        assertEquals(MarketPhase.UNKNOWN, timing.phase());
    }

    @Test void anOlderReadingArrivingLateDoesNotUndoThePostponement() {
        EventCalendar calendar = new EventCalendar(clock);
        MarketEvent original = report(TESTCO, REPORT_DAY, MarketPhase.AFTER_CLOSE, "Finviz");
        calendar.record(List.of(original));
        now = berlin(2027, 1, 19, 9, 0);
        calendar.record(List.of(report(TESTCO, REPORT_DAY.plusDays(7), MarketPhase.AFTER_CLOSE, "Finviz")));

        assertTrue(calendar.record(List.of(original)).isEmpty());
        assertEquals(REPORT_DAY.plusDays(7), calendar.earnings("TESTA").next().orElseThrow().timing().date());
    }

    @Test void twoFiguresOfOneCountryAndPeriodStayTwoEvents() {
        EventCalendar calendar = new EventCalendar(clock);
        EventSubject country = EventSubject.country("Testland");
        EventTiming day = EventTiming.at(LocalDate.of(2027, 1, 21), LocalTime.of(8, 30), MarketSession.NEW_YORK);
        calendar.record(List.of(
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, country, day, EventStatus.CONFIRMED, source("Tabellenimport")).withPeriod("Dez 2026")
                        .withDetails(new EventDetails.Economic("Testindex", null, null, null)),
                MarketEvent.of(EventKind.ECONOMIC_RELEASE, country, day, EventStatus.CONFIRMED, source("Tabellenimport")).withPeriod("Dez 2026")
                        .withDetails(new EventDetails.Economic("Teststellen", null, null, null))));
        assertEquals(2, calendar.all().size());
    }
}
