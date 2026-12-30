package com.aresstack.aitrader.domain.pullback;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PullbackTypesTest {
    @Test
    void americaFromTheOpeningUntilTheNextMorningGermanyInBetween() {
        // Wednesday, 11 March 2026: New York opens at 14:30 in Berlin, because its clocks have changed already.
        assertEquals(PullbackUniverse.USA, PullbackUniverse.byClock(Instant.parse("2026-03-11T05:00:00Z")), "06:00 in Berlin");
        assertEquals(PullbackUniverse.GERMANY, PullbackUniverse.byClock(Instant.parse("2026-03-11T08:00:00Z")), "09:00 in Berlin");
        assertEquals(PullbackUniverse.GERMANY, PullbackUniverse.byClock(Instant.parse("2026-03-11T13:29:00Z")));
        assertEquals(PullbackUniverse.USA, PullbackUniverse.byClock(Instant.parse("2026-03-11T13:30:00Z")));
        assertEquals(PullbackUniverse.USA, PullbackUniverse.byClock(Instant.parse("2026-03-11T22:30:00Z")), "23:30 in Berlin");
        // In winter New York opens at 15:30 in Berlin.
        assertEquals(PullbackUniverse.GERMANY, PullbackUniverse.byClock(Instant.parse("2026-01-14T14:29:00Z")));
        assertEquals(PullbackUniverse.USA, PullbackUniverse.byClock(Instant.parse("2026-01-14T14:30:00Z")));
        assertEquals(PullbackUniverse.USA, PullbackUniverse.byClock(Instant.parse("2026-03-14T11:00:00Z")), "Saturday");
    }

    @Test
    void universesAndSpansAreFoundByWhatOneWouldSay() {
        assertEquals("sp500", PullbackUniverse.of("S&P 500").orElseThrow().id());
        assertEquals(PullbackUniverse.USA, PullbackUniverse.of("USA").orElseThrow());
        assertEquals(PullbackUniverse.MINE, PullbackUniverse.of("Watchlist").orElseThrow());
        assertTrue(PullbackUniverse.of("Mond").isEmpty());
        assertEquals(PullbackSpan.WEEK, PullbackSpan.of("Woche").orElseThrow());
        assertEquals(PullbackSpan.HIGH, PullbackSpan.of("seit dem 52-Wochen-Hoch").orElseThrow());
        assertTrue(PullbackSpan.of("").isEmpty());
    }

    @Test
    void everyKindOfReasonHasAKeyOfItsOwnAndAShortName() {
        CauseKind[] kinds = CauseKind.values();
        assertEquals(kinds.length, Arrays.stream(kinds).map(CauseKind::id).distinct().count());
        assertEquals(kinds.length, Arrays.stream(kinds).map(CauseKind::label).distinct().count());
        for (CauseKind kind : kinds) {
            assertTrue(kind.label().length() <= 28, kind.label() + " has to fit into the column of a narrow window");
            if (kind.grave()) assertEquals(CauseKind.Reach.LASTING, kind.reach());
        }
    }

    @Test
    void theNatureFollowsFromTheLargestPart() {
        assertEquals(PullbackNature.ALONE, new PullbackParts(-8, -1, "", -2.0, "", -5, 1).nature());
        assertEquals(PullbackNature.WITH_MARKET, new PullbackParts(-3, -2.5, "", 0.1, "", -0.6, 1).nature());
        assertEquals(PullbackNature.WITH_SECTOR, new PullbackParts(-6, -1, "", -4.0, "", -1, 1).nature());
        assertEquals(PullbackNature.MIXED, new PullbackParts(-6, -1.2, "", -1.8, "", -3, 1).nature());
        // The market rose, so all of it is the company's own fall.
        PullbackParts against = new PullbackParts(-5, 1, "", null, "", -6, 1);
        assertEquals(PullbackNature.ALONE, against.nature());
        assertEquals(0, against.share(against.market()));
        assertEquals(1, against.share(against.company()));
    }

    @Test
    void aDividendOnlyExcusesAFallOfItsOwnSize() {
        PriceAdjustment dividend = new PriceAdjustment(PriceAdjustment.Kind.DIVIDEND, LocalDate.of(2026, 3, 10), -2.4, "1,20 €", true);
        assertTrue(dividend.explains(-2.9));
        assertFalse(dividend.explains(-7));
        assertFalse(dividend.explains(1));
    }

    @Test
    void whoAsksWhyAStockHasFallenMeansTheSpanOverWhichItDid() {
        assertEquals(PullbackSpan.TODAY, PullbackSpan.notable(Map.of(PullbackSpan.TODAY, -4.0, PullbackSpan.WEEK, -9.0)));
        assertEquals(PullbackSpan.WEEK, PullbackSpan.notable(Map.of(PullbackSpan.TODAY, -0.4, PullbackSpan.THREE_DAYS, -3.0, PullbackSpan.WEEK, -7.0, PullbackSpan.MONTH, -12.0)));
        assertEquals(PullbackSpan.HIGH, PullbackSpan.notable(Map.of(PullbackSpan.TODAY, 0.4, PullbackSpan.MONTH, 2.0, PullbackSpan.HIGH, -30.0)));
        assertEquals(PullbackSpan.TODAY, PullbackSpan.notable(Map.of(PullbackSpan.TODAY, 0.4, PullbackSpan.HIGH, -3.0)));
        assertEquals(PullbackSpan.TODAY, PullbackSpan.notable(Map.of()));
        assertTrue(PullbackSpan.TODAY.slight(-0.9) && !PullbackSpan.TODAY.slight(-1.1));
        assertTrue(PullbackSpan.MONTH.slight(-2.9) && !PullbackSpan.MONTH.slight(-3.1), "what is much in a day is little in a month");
    }

    @Test
    void whatIsNoLargerThanUsualIsNotWorthTheWay() {
        assertTrue(PullbackSpan.TODAY.notable(-3));
        assertFalse(PullbackSpan.TODAY.notable(-2.9));
        assertTrue(PullbackSpan.MONTH.notable(-9.4));
        assertFalse(PullbackSpan.MONTH.notable(4));
        assertTrue(PullbackSpan.TODAY.slight(-0.9), "between slight and notable a fall is shown, but nobody is led to it");
        assertFalse(PullbackSpan.TODAY.slight(-2));
        assertTrue(PullbackSpan.TODAY.clear(-2) && !PullbackSpan.TODAY.clear(-1.9), "smaller ones come behind it");
        assertTrue(PullbackSpan.WEEK.clear(-4) && !PullbackSpan.WEEK.clear(-3.9));
    }

    @Test
    void aWeakReportIsReadAsOneAndNotAsTheReason() {
        CauseReport sale = report("Vorstand verkauft Aktien"), figures = report("Quartalszahlen enttäuschen"), other = report("Neues Werk eröffnet");
        PullbackCause insider = new PullbackCause(CauseKind.INSIDER, "", List.of(sale), 0.3), earnings = new PullbackCause(CauseKind.EARNINGS, "", List.of(figures), 0.9);
        PullbackCause market = new PullbackCause(CauseKind.MARKET, "", List.of(), 0.2);
        Instant at = Instant.parse("2026-03-16T21:00:00Z");

        CauseFinding both = CauseFinding.of(List.of(earnings, insider), List.of(other), List.of(), at).weighty(0.6);
        assertEquals(List.of(earnings), both.causes());
        assertEquals(List.of(sale, other), both.others());
        assertEquals(CauseFinding.State.FOUND, both.state());

        CauseFinding none = CauseFinding.of(List.of(insider), List.of(sale), List.of("Demo Wire: kein Schlüssel hinterlegt"), at).weighty(0.6);
        assertEquals(CauseFinding.State.NONE, none.state());
        assertEquals(List.of(sale), none.others(), "nothing is listed twice");
        assertEquals(List.of("Demo Wire: kein Schlüssel hinterlegt"), none.silent());

        CauseFinding withMarket = CauseFinding.of(List.of(insider, market), List.of(), List.of(), at).weighty(0.6);
        assertEquals(List.of(market), withMarket.causes(), "what the prices show needs no weight");
        CauseFinding strong = CauseFinding.of(List.of(earnings), List.of(), List.of(), at);
        assertSame(strong, strong.weighty(0.6));
    }

    private static CauseReport report(String headline) {
        return CauseReport.at("r-" + headline, headline, "Demo Wire", Instant.parse("2026-03-16T07:30:00Z"), ZoneId.of("Europe/Berlin"), "", "de", true);
    }
}
