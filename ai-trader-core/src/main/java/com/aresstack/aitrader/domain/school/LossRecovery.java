package com.aresstack.aitrader.domain.school;

import java.math.BigDecimal;

/** What it takes to be back where one was before a loss. */
public final class LossRecovery {
    private LossRecovery() {
    }

    /**
     * @param lossPercent the loss, e.g. 50
     * @return the gain needed afterwards, in percent, e.g. 100
     */
    public static BigDecimal gainNeeded(BigDecimal lossPercent) {
        Sums.notNegative(lossPercent, "Der Verlust");
        BigDecimal left = Sums.HUNDRED.subtract(lossPercent);
        if (left.signum() <= 0) throw new IllegalArgumentException("Wer alles verloren hat, holt es nicht mehr auf.");
        return lossPercent.multiply(Sums.HUNDRED).divide(left, Sums.EXACT);
    }
}
