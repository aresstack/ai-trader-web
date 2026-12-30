package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook.Piece;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Risk, chance and break-even of a plan, for a share and for a product on it. */
class PlanOutlookTest {
    private static final PlanLevels LEVELS = new PlanLevels(new BigDecimal("100"), new BigDecimal("95"), new BigDecimal("112"), "USD", "", null, null);
    /** Ten euros an order, known from a tariff. */
    private static final PlanOutlook.Fees TEN = (side, pieces, volume) -> new TypicalCosts.Fee(Money.eur("10"), false);
    private static final TraderProfile LIMITS = TraderProfile.standard().withLossPerTrade(Money.eur("100")).withStakePerTrade(Money.eur("5000"));

    private static void assertMoney(String expected, Money actual) {
        assertTrue(Money.eur(expected).sameValue(actual.toCents()), () -> "expected " + expected + " but was " + actual);
    }

    @Test void theRiskDecidesTheNumberOfPieces() {
        // A dollar is 0.8 euro: 4 euros at risk per share, 80 of the 100 are left after the fees.
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, Piece.share(0.8), LIMITS, null, TEN);
        assertEquals(new BigDecimal("20"), outlook.quantity());
        assertFalse(outlook.own());
        assertEquals(PositionSize.Limit.LOSS, outlook.limit());
        assertMoney("1600", outlook.stake());
        assertMoney("100", outlook.risk());
        assertMoney("172", outlook.chance());
        assertMoney("20", outlook.costs());
        assertMoney("-20", outlook.still());
        assertEquals(1.72, outlook.chancePerRisk().orElseThrow(), 1e-9);
        // Twenty euros of fees on twenty shares are one euro a share, 1.25 dollars.
        assertEquals(new BigDecimal("101.25"), outlook.breakEven().orElseThrow());
        assertEquals(0.0625, outlook.riskPart(), 1e-9);
        assertEquals(0.1075, outlook.chancePart(), 1e-9);
    }

    @Test void theMoneyPutInLimitsItToo() {
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, Piece.share(1), LIMITS.withStakePerTrade(Money.eur("850")), null, TEN);
        assertEquals(new BigDecimal("8"), outlook.quantity());
        assertEquals(PositionSize.Limit.STAKE, outlook.limit());
    }

    @Test void aNumberTheUserChoseStays() {
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, Piece.share(1), LIMITS, new BigDecimal("50"), TEN);
        assertTrue(outlook.own());
        assertEquals(new BigDecimal("50"), outlook.quantity());
        assertMoney("270", outlook.risk());
        assertMoney("580", outlook.chance());
    }

    @Test void aRiskTooSmallForOnePieceSaysWhatOneNeeds() {
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, Piece.share(1), LIMITS.withLossPerTrade(Money.eur("22")), null, TEN);
        assertTrue(outlook.none());
        assertMoney("0", outlook.risk());
        assertMoney("25", outlook.onePiece());
        assertTrue(outlook.breakEven().isEmpty());
        assertTrue(outlook.chancePerRisk().isEmpty());
    }

    /** A warrant with a strike at 90: a tenth of the difference, and ten cents of time value that are gone at the end. */
    private static final Piece WARRANT = new Piece() {
        private double worth(double share, int day) {
            return Math.max(0, share - 90) * 0.1 + (day == 0 ? 0.10 : 0);
        }

        @Override public double buy(double share) { return worth(share, 0) + 0.01; }
        @Override public double sale(double share, int day) { return Math.max(0, worth(share, day) - 0.01); }
    };

    @Test void aWarrantIsCountedInWarrantsAndLosesTimeValue() {
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, WARRANT, LIMITS, null, TEN);
        assertEquals(new BigDecimal("1.1100"), outlook.buy());
        assertEquals(new BigDecimal("0.4900"), outlook.atStop(), "on the last day it is worth less than at once");
        assertEquals(new BigDecimal("2.1900"), outlook.atTarget());
        // 80 euros after fees at 62 cents of risk per piece.
        assertEquals(new BigDecimal("129"), outlook.quantity());
        assertMoney("99.98", outlook.risk());
        assertMoney("119.32", outlook.chance());
        // Bought at 1.11, 20 euros of fees on 129 pieces and a cent of spread: the share has to stand at 102.75.
        assertEquals(102.75, outlook.breakEven().orElseThrow().doubleValue(), 0.02);
        assertTrue(outlook.still().signum() < 0, "standing still costs the time value");
    }

    @Test void aProductThatIsSafeAtTheStopIsOnlyLimitedByTheMoneyPutIn() {
        Piece safe = new Piece() {
            @Override public double buy(double share) { return 90; }
            @Override public double sale(double share, int day) { return day == 0 ? 90 : Math.min(share, 100); }
        };
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, safe, LIMITS.withStakePerTrade(Money.eur("1000")), null, TEN);
        assertEquals(new BigDecimal("11"), outlook.quantity());
        assertEquals(PositionSize.Limit.STAKE, outlook.limit());
        assertMoney("20", outlook.risk());
    }

    @Test void whatCannotGainHasNoBreakEven() {
        Piece capped = new Piece() {
            @Override public double buy(double share) { return 10; }
            @Override public double sale(double share, int day) { return share >= 100 ? 9.9 : 5; }
        };
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, capped, LIMITS, null, TEN);
        assertTrue(outlook.breakEven().isEmpty());
        assertTrue(outlook.chance().signum() < 0);
    }

    @Test void feesThatDependOnTheSizeKeepTheLimit() {
        // A quarter percent, at least ten euros: the size decides the fee and the fee the size.
        PlanOutlook.Fees quarter = (side, pieces, volume) -> new TypicalCosts.Fee(new Money(volume.amount().multiply(new BigDecimal("0.0025"))
                .max(BigDecimal.TEN), "EUR"), true);
        PlanOutlook outlook = PlanOutlook.of(LEVELS, 28, Piece.share(1), LIMITS.withLossPerTrade(Money.eur("500")).withStakePerTrade(Money.eur("50000")), null, quarter);
        assertTrue(outlook.risk().compareTo(Money.eur("500")) <= 0, outlook.toString());
        PlanOutlook more = PlanOutlook.of(LEVELS, 28, Piece.share(1), LIMITS, outlook.quantity().add(BigDecimal.ONE), quarter);
        assertTrue(more.risk().compareTo(Money.eur("500")) > 0, "one piece more would be too many");
        assertTrue(outlook.costsAssumed());
    }
}
