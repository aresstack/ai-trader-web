package com.aresstack.aitrader.domain.journal;

import com.aresstack.aitrader.domain.journal.JournalExecution.Kind;
import com.aresstack.aitrader.domain.journal.JournalTrade.StopOutcome;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JournalTradesTest {
    private static void amount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> expected + " but " + actual);
    }

    @Test void oneTradeLastsUntilNoPieceIsLeft() {
        JournalTrade trade = new Ledger().fee("5").buy("DEMO1", "2026-01-05T10:00", 10, "100").buy("DEMO1", "2026-01-06T10:00", 10, "90")
                .sell("DEMO1", "2026-01-07T10:00", 5, "110").sell("DEMO1", "2026-01-09T10:00", 15, "100").trades().getFirst();
        // 550 + 1500 - 10 fees, against 1000 + 900 + 10 fees
        amount("130", trade.result());
        amount("1910", trade.cost());
        amount("20", trade.fees());
        amount("6.81", trade.percent());
        amount("95", trade.entry());
        amount("102.5", trade.exit());
        assertEquals(Duration.ofDays(4), trade.held(Ledger.at("2026-03-01T10:00")));
        assertTrue(trade.averagedDown());
        assertEquals("book/DEMO1/2026-01-05", trade.id());
    }

    @Test void aSecondPurchaseAfterTheLastPieceIsANewTrade() {
        List<JournalTrade> trades = new Ledger().buy("DEMO1", "2026-01-05T10:00", 10, "100").sell("DEMO1", "2026-01-05T11:00", 10, "101")
                .buy("DEMO1", "2026-01-05T12:00", 10, "100").trades();
        assertEquals(List.of("book/DEMO1/2026-01-05/2", "book/DEMO1/2026-01-05"), trades.stream().map(JournalTrade::id).toList());
        assertFalse(trades.getFirst().closed());
        assertNull(trades.getFirst().result(), "nothing has been sold of it");
        assertTrue(trades.getLast().counted());
    }

    @Test void partOfAPositionHasAResultButIsNotCounted() {
        JournalTrade trade = new Ledger().buy("DEMO1", "2026-01-05", 10, "100").sell("DEMO1", "2026-01-07", 4, "110").trades().getFirst();
        amount("40", trade.result());
        amount("6", trade.open());
        assertFalse(trade.counted());
    }

    @Test void onADayWithoutTimesPurchasesComeFirst() {
        JournalTrades trades = JournalTrades.of(new Ledger().sell("DEMO1", "2026-01-05", 10, "101").buy("DEMO1", "2026-01-05", 10, "100").lines());
        assertEquals(List.of(), trades.unmatched());
        amount("10", trades.trades().getFirst().result());
    }

    @Test void aSaleWithoutItsPurchaseIsNoTrade() {
        JournalTrades trades = JournalTrades.of(new Ledger().sell("DEMO1", "2026-01-05", 10, "101").buy("DEMO2", "2026-01-05", 10, "100")
                .sell("DEMO2", "2026-01-06", 15, "110").lines());
        assertEquals(2, trades.unmatched().size());
        assertEquals(1, trades.trades().size());
        amount("100", trades.trades().getFirst().result());
        amount("10", trades.trades().getFirst().last().quantity());
    }

    @Test void whatBecameOfTheStop() {
        Ledger ledger = new Ledger().plan("9", "12").buy("DEMO1", "2026-01-05", 100, "10").sell("DEMO1", "2026-01-06", 100, "8")
                .buy("DEMO2", "2026-01-05", 100, "10").line(Kind.STOP, "DEMO2", "2026-01-07", 100, "8.7").buy("DEMO3", "2026-01-05", 100, "10")
                .sell("DEMO3", "2026-01-08", 100, "12").plan(null, null).buy("DEMO4", "2026-01-05", 100, "10").line(Kind.KNOCK_OUT, "DEMO4", "2026-01-09", 100, "0");
        List<JournalTrade> trades = ledger.trades().reversed();
        assertEquals(List.of(StopOutcome.BROKEN, StopOutcome.KEPT, StopOutcome.NOT_NEEDED, StopOutcome.NONE), trades.stream().map(JournalTrade::stopOutcome).toList());
        amount("100", trades.getFirst().risk());
        amount("100", trades.getFirst().beyondStop());
        amount("-2", trades.getFirst().perRisk());
        amount("2", trades.get(2).perRisk());
        assertNull(trades.get(3).perRisk());
        amount("0", trades.get(1).beyondStop());
    }

    @Test void theReasonIsReadFromTheSentence() {
        assertEquals(JournalReason.PULLBACK, JournalReason.in("Idee: Rücksetzer"));
        assertEquals(JournalReason.BREAKOUT, JournalReason.in("Neues Hoch nach guten Zahlen"));
        assertEquals(JournalReason.REPORT, JournalReason.in("Die Quartalszahlen waren stark"));
        assertNull(JournalReason.in("Diplom bestanden"));
        assertNull(JournalReason.in(null));
        JournalTrade trade = new Ledger().origin("Idee: Rücksetzer").buy("DEMO1", "2026-01-05", 1, "10").trades().getFirst();
        assertEquals(JournalReason.PULLBACK, trade.reason());
        assertEquals(JournalReason.TIP, trade.with(JournalNote.EMPTY.why("Tipp von einem Freund")).reason());
        assertEquals(JournalReason.NEWS, trade.with(JournalNote.EMPTY.why("Tipp von einem Freund").reason(JournalReason.NEWS)).reason());
    }
}
