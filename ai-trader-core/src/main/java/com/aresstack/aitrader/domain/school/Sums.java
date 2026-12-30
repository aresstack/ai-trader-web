package com.aresstack.aitrader.domain.school;

import java.math.BigDecimal;
import java.math.MathContext;

/** What the small calculators share. Their messages are read by the user, right below the field they typed into. */
final class Sums {
    static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    static final MathContext EXACT = MathContext.DECIMAL64;

    private Sums() {
    }

    static void positive(BigDecimal value, String name) {
        if (value.signum() <= 0) throw new IllegalArgumentException(name + " muss größer als null sein.");
    }

    static void notNegative(BigDecimal value, String name) {
        if (value.signum() < 0) throw new IllegalArgumentException(name + " kann nicht unter null liegen.");
    }
}
