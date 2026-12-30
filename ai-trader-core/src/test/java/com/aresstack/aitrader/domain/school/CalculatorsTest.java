package com.aresstack.aitrader.domain.school;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CalculatorsTest {
    @Test void feesMoveThePriceFromWhichOneEarns() {
        CostRecovery recovery = CostRecovery.of(sum("100"), sum("10"), sum("12.50"), sum("12.50"));
        assertEquals("10.25", rounded(recovery.price(), 2));
        assertEquals("2.5", rounded(recovery.percent(), 1));
        assertEquals("25.00", recovery.costs().toPlainString());
    }

    @Test void aLossNeedsABiggerGain() {
        assertEquals("11.1", rounded(LossRecovery.gainNeeded(sum("10")), 1));
        assertEquals("100.0", rounded(LossRecovery.gainNeeded(sum("50")), 1));
        assertEquals("900.0", rounded(LossRecovery.gainNeeded(sum("90")), 1));
        assertThrows(IllegalArgumentException.class, () -> LossRecovery.gainNeeded(sum("100")));
    }

    @Test void theDeltaMakesTheLeverageReal() {
        Leverage leverage = Leverage.of(sum("200"), sum("2"), sum("0.1"), sum("0.5"));
        assertEquals("10.0", rounded(leverage.simple(), 1));
        assertEquals("5.0", rounded(leverage.omega(), 1));
        assertEquals("10.0", rounded(leverage.change(sum("2")), 1));
        assertEquals("-100.0", rounded(leverage.change(sum("-30")), 1), "Gone is gone.");
        assertThrows(IllegalArgumentException.class, () -> Leverage.of(sum("200"), sum("2"), sum("0.1"), sum("1.5")));
    }

    private static BigDecimal sum(String value) {
        return new BigDecimal(value);
    }

    private static String rounded(BigDecimal value, int places) {
        return value.setScale(places, RoundingMode.HALF_UP).toPlainString();
    }
}
