package com.aresstack.aitrader.application.trader;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PositionSizeTest {
    private static final BigDecimal EURO = BigDecimal.ONE;
    /** Loses 100 euro at most and ties up 2,000. */
    private final TraderProfile profile = TraderProfile.standard();

    @Test void theLossDownToTheStopLimitsTheNumber() {
        PositionSize size = PositionSize.of(profile, price("40"), price("36"), EURO, null);
        assertEquals("25", size.quantity().toPlainString());
        assertTrue(size.loss().sameValue(Money.eur("100")));
        assertTrue(size.stake().sameValue(Money.eur("1000")));
        assertEquals(PositionSize.Limit.LOSS, size.limit());
    }

    @Test void aCloseStopIsLimitedByTheMoneyTiedUp() {
        PositionSize size = PositionSize.of(profile, price("40"), price("39.5"), EURO, null);
        assertEquals("50", size.quantity().toPlainString());
        assertTrue(size.stake().sameValue(Money.eur("2000")));
        assertTrue(size.loss().sameValue(Money.eur("25")));
        assertEquals(PositionSize.Limit.STAKE, size.limit());
    }

    @Test void costsArePartOfTheLoss() {
        PositionSize size = PositionSize.of(profile, price("40"), price("36"), EURO, Money.eur("20"));
        assertEquals("20", size.quantity().toPlainString());
        assertTrue(size.loss().sameValue(Money.eur("100")));
    }

    @Test void pricesInDollarsAreConverted() {
        PositionSize size = PositionSize.of(profile, price("50"), price("45"), price("0.8"), null);
        // 5 dollars are 4 euro of risk per piece.
        assertEquals("25", size.quantity().toPlainString());
        assertTrue(size.stake().sameValue(Money.eur("1000")));
    }

    @Test void aFallingTradeHasItsStopAbove() {
        assertEquals("25", PositionSize.of(profile, price("40"), price("44"), EURO, null).quantity().toPlainString());
    }

    @Test void anOptionMayExpireWorthless() {
        PositionSize size = PositionSize.of(profile, price("0.30"), BigDecimal.ZERO, EURO, null);
        assertEquals("333", size.quantity().toPlainString());
        assertTrue(size.loss().compareTo(Money.eur("100")) <= 0);
    }

    @Test void notEvenOnePieceFits() {
        PositionSize tooDear = PositionSize.of(profile, price("3000"), price("2990"), EURO, null);
        assertTrue(tooDear.none());
        assertEquals(PositionSize.Limit.STAKE, tooDear.limit());
        assertEquals(0, tooDear.loss().signum());
        PositionSize onlyFees = PositionSize.of(profile, price("40"), price("36"), EURO, Money.eur("120"));
        assertTrue(onlyFees.none());
        assertEquals(PositionSize.Limit.LOSS, onlyFees.limit());
    }

    @Test void impossiblePricesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> PositionSize.of(profile, price("40"), price("40"), EURO, null));
        assertThrows(IllegalArgumentException.class, () -> PositionSize.of(profile, BigDecimal.ZERO, price("40"), EURO, null));
        assertThrows(IllegalArgumentException.class, () -> PositionSize.of(profile, price("40"), null, EURO, null));
        assertThrows(IllegalArgumentException.class, () -> PositionSize.of(profile, price("40"), price("36"), EURO, Money.of("5", "USD")));
    }

    private static BigDecimal price(String value) {
        return new BigDecimal(value);
    }
}
