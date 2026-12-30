package com.aresstack.aitrader.domain.school;

import java.math.BigDecimal;

/**
 * The price from which a trade earns something after all fees.
 *
 * @param price   sale price at which nothing is won or lost
 * @param percent how far the price must rise for it
 * @param costs   both fees together
 */
public record CostRecovery(BigDecimal price, BigDecimal percent, BigDecimal costs) {
    /**
     * @param pieces  how many
     * @param bought  purchase price per piece, as paid, so the spread is in it
     * @param buyFee  fee of the purchase
     * @param sellFee fee of the sale
     */
    public static CostRecovery of(BigDecimal pieces, BigDecimal bought, BigDecimal buyFee, BigDecimal sellFee) {
        Sums.positive(pieces, "Die Stückzahl");
        Sums.positive(bought, "Der Kaufkurs");
        Sums.notNegative(buyFee, "Die Gebühr");
        Sums.notNegative(sellFee, "Die Gebühr");
        BigDecimal costs = buyFee.add(sellFee);
        BigDecimal perPiece = costs.divide(pieces, Sums.EXACT);
        return new CostRecovery(bought.add(perPiece), perPiece.multiply(Sums.HUNDRED).divide(bought, Sums.EXACT), costs);
    }
}
