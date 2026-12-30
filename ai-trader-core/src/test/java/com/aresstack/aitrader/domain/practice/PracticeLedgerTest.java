package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.trading.FifoLots;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PracticeLedgerTest {
    private static final Instant NOON = Instant.parse("2026-03-02T11:00:00Z");

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static PracticeBooking line(String id, PracticeBooking.Kind kind, String quantity, String cash, String fee) {
        return new PracticeBooking(id, kind, NOON, "DEMO-A", "", d(quantity), null, "EUR", null, d(cash), d(fee), false, false, "");
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, d(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @Test void resultsAreAfterFeesAndTheOldestPiecesGoFirst() {
        PracticeLedger ledger = PracticeLedger.of(List.of(
                PracticeBooking.start("1", NOON, d("10000")),
                line("2", PracticeBooking.Kind.BUY, "10", "-1010", "10"),
                line("3", PracticeBooking.Kind.BUY, "10", "-1210", "10"),
                line("4", PracticeBooking.Kind.SELL, "10", "1090", "10")));
        same("80", ledger.resultOf("4"));
        same("80", ledger.realised());
        same("8870", ledger.cash());
        same("30", ledger.fees());
        PracticeLedger.Holding rest = ledger.holdings().get("DEMO-A");
        same("10", rest.quantity());
        same("1210", rest.cost());
        assertNull(ledger.resultOf("2"));
    }

    @Test void aDividendIsAResultAndAKnockOutLosesTheWholeCost() {
        PracticeLedger ledger = PracticeLedger.of(List.of(
                PracticeBooking.start("1", NOON, d("1000")),
                line("2", PracticeBooking.Kind.BUY, "100", "-250", "5"),
                line("3", PracticeBooking.Kind.DIVIDEND, "100", "12.50", "0"),
                line("4", PracticeBooking.Kind.KNOCK_OUT, "100", "0", "0")));
        same("12.50", ledger.dividends());
        same("-250", ledger.resultOf("4"));
        same("-237.50", ledger.realised());
        assertTrue(ledger.holdings().isEmpty());
    }

    @Test void moreThanHeldCannotLeaveTheAccount() {
        PracticeLedger ledger = PracticeLedger.of(List.of(line("2", PracticeBooking.Kind.BUY, "5", "-50", "0")));
        assertThrows(FifoLots.InsufficientLotsException.class, () -> ledger.add(line("3", PracticeBooking.Kind.SELL, "6", "60", "0")));
        same("-50", ledger.cash());
    }

    @Test void theAssumedFeeStaysBetweenItsMinimumAndMaximum() {
        same("9.90", PracticeFees.USUAL.of(d("100")));
        same("14.90", PracticeFees.USUAL.of(d("4000")));
        same("59.90", PracticeFees.USUAL.of(d("100000")));
    }

    @Test void onlyTheOwnPrefixMakesAPracticeAccount() {
        assertTrue(PracticeAccounts.isPractice(PracticeAccounts.numbered(3)));
        assertEquals(3, PracticeAccounts.numberOf(PracticeAccounts.numbered(3)));
        assertFalse(PracticeAccounts.isPractice(new AccountId("DEMO-DEPOT-1")));
        assertFalse(PracticeAccounts.isPractice((AccountId) null));
        assertEquals(0, PracticeAccounts.numberOf(new AccountId("1234567")));
    }
}
