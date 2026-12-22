package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.EarningsDate.Phase;
import com.aresstack.aitrader.domain.research.screener.EarningsDate.Status;
import com.aresstack.aitrader.domain.research.screener.EarningsInfo;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class EarningsMergeTest {
    private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);

    private static EarningsInfo merge(EarningsDate broker, EarningsDate screener) {
        return EarningsMerge.merge(Optional.ofNullable(broker), "comdirect", screener, "Finviz", TODAY);
    }

    /** S6-04: the broker has the date, the screener adds the market phase for the same report. */
    @Test void brokerDateStaysAndTheScreenerAddsThePhaseWithItsSource() {
        EarningsInfo info = merge(EarningsDate.of(LocalDate.of(2031, 3, 12), Phase.UNKNOWN),
                new EarningsDate("Mar 12/a", LocalDate.of(2031, 3, 12), Phase.AFTER_CLOSE, false));
        assertEquals(LocalDate.of(2031, 3, 12), info.date());
        assertEquals("comdirect", info.dateSource());
        assertEquals(Phase.AFTER_CLOSE, info.phase());
        assertEquals("Finviz", info.phaseSource());
        assertTrue(info.nextReport());
        assertFalse(info.conflicting());
        assertEquals("12.03.31 · nach US-Handelsschluss · in 2 Tagen · comdirect, Phase: Finviz", EarningsMerge.describe(info, TODAY));
    }

    @Test void missingBrokerDateIsFilledFromTheScreener() {
        EarningsInfo info = merge(null, new EarningsDate("Mar 10/b", TODAY, Phase.BEFORE_OPEN, false));
        assertEquals("Finviz", info.dateSource());
        assertEquals(Status.TODAY, info.status());
        assertEquals("10.03.31 · vor US-Handelsbeginn · heute · Finviz", EarningsMerge.describe(info, TODAY));
    }

    /** S6-05: a past date, an unclear year and an empty field never count as the next report. */
    @Test void pastUnclearAndEmptyDatesAreNeverTheNextReport() {
        EarningsInfo past = merge(null, new EarningsDate("Feb 20/a", LocalDate.of(2031, 2, 20), Phase.AFTER_CLOSE, false));
        assertEquals(Status.PAST, past.status());
        assertFalse(past.nextReport());
        assertTrue(EarningsMerge.describe(past, TODAY).contains("vergangen"));
        assertTrue(EarningsMerge.explain(past, TODAY).contains("nächste Bericht ist nicht bekannt"));

        EarningsInfo unclear = merge(null, new EarningsDate("Sep 08/b", null, Phase.BEFORE_OPEN, true));
        assertEquals(Status.UNKNOWN, unclear.status());
        assertFalse(unclear.nextReport());
        assertNull(unclear.daysFrom(TODAY));
        assertEquals("Sep 08/b (Jahr unklar)", EarningsMerge.describe(unclear, TODAY));

        EarningsInfo empty = merge(null, new EarningsDate("-", null, Phase.UNKNOWN, false));
        assertFalse(empty.nextReport());
        assertEquals("–", EarningsMerge.describe(empty, TODAY));
    }

    @Test void contradictingStatementsAboutTheSameReportAreShown() {
        EarningsInfo days = merge(EarningsDate.of(LocalDate.of(2031, 3, 12), Phase.UNKNOWN),
                new EarningsDate("Mar 13/b", LocalDate.of(2031, 3, 13), Phase.BEFORE_OPEN, false));
        assertTrue(days.conflicting());
        assertEquals(LocalDate.of(2031, 3, 12), days.date(), "the broker's date stays");
        assertEquals(Phase.UNKNOWN, days.phase(), "the phase of another day is not taken over");
        assertTrue(EarningsMerge.describe(days, TODAY).startsWith("⚠ "));

        EarningsInfo phases = merge(EarningsDate.of(LocalDate.of(2031, 3, 12), Phase.BEFORE_OPEN),
                new EarningsDate("Mar 12/a", LocalDate.of(2031, 3, 12), Phase.AFTER_CLOSE, false));
        assertTrue(phases.conflicting());
        assertEquals(Phase.BEFORE_OPEN, phases.phase());
    }

    @Test void aPastScreenerDateNextToAComingBrokerDateIsAnotherReport() {
        EarningsInfo info = merge(EarningsDate.of(LocalDate.of(2031, 4, 22), Phase.UNKNOWN),
                new EarningsDate("Jan 21/a", LocalDate.of(2031, 1, 21), Phase.AFTER_CLOSE, false));
        assertFalse(info.conflicting());
        assertEquals(LocalDate.of(2031, 4, 22), info.date());
        assertEquals(Phase.UNKNOWN, info.phase());
        assertTrue(info.nextReport());
    }
}
