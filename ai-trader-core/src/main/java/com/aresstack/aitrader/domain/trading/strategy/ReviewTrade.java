package com.aresstack.aitrader.domain.trading.strategy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One purchase a strategy would have made in the past, and how it ended.
 *
 * @param signalAt   close of the day that gave the buy signal
 * @param boughtAt   the next trading day, at whose opening price it is bought
 * @param soldAt     day of the sale; {@code null} while nothing has said to sell yet
 * @param sellPrice  price of the sale, or the last known price while the purchase is still open
 * @param result     in percent of the money put in, after costs
 * @param buyReason  what the rule saw
 * @param sellReason why it was sold; empty while it is open
 */
public record ReviewTrade(Instant signalAt, Instant boughtAt, BigDecimal buyPrice, Instant soldAt, BigDecimal sellPrice, double result,
                          String buyReason, String sellReason) {
    public ReviewTrade {
        Objects.requireNonNull(signalAt, "signalAt");
        Objects.requireNonNull(boughtAt, "boughtAt");
        Objects.requireNonNull(buyPrice, "buyPrice");
        Objects.requireNonNull(sellPrice, "sellPrice");
        buyReason = buyReason == null ? "" : buyReason;
        sellReason = sellReason == null ? "" : sellReason;
    }

    public boolean open() {
        return soldAt == null;
    }

    public boolean won() {
        return result > 0;
    }
}
