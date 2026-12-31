package com.aresstack.aitrader.application.practice;

import java.math.BigDecimal;

/**
 * How many pieces of a purchase suit the user's own limits and the money in the account.
 *
 * @param pieces whole pieces; zero when not even one fits
 * @param limit  what kept the number from being larger
 */
public record PracticeSize(BigDecimal pieces, Limit limit) {
    public enum Limit {
        /** What one trade may lose down to its stop, fees included. */
        LOSS,
        /** What one trade may tie up. */
        STAKE,
        /** The free money. */
        MONEY
    }
}
