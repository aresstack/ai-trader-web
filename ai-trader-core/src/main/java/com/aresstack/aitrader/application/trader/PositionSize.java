package com.aresstack.aitrader.application.trader;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * How many pieces fit the user: down to the stop the trade loses no more than one trade may lose, and it
 * ties up no more than one trade may tie up. Whole pieces, rounded down.
 *
 * <p>A calculation, not a promise: a price can jump over the stop.
 *
 * @param quantity whole pieces, zero when not even one fits
 * @param stake    price of these pieces in euro, without costs
 * @param loss     loss down to the stop in euro, costs included; zero for no pieces
 * @param limit    what kept the number from being larger
 */
public record PositionSize(BigDecimal quantity, Money stake, Money loss, Limit limit) {
    public enum Limit {
        /** The loss down to the stop. */
        LOSS,
        /** The money tied up. */
        STAKE
    }

    /**
     * @param entry       price the position is opened at, in the currency of the listing
     * @param stop        price it is closed at when it goes wrong; must differ from the entry
     * @param euroPerUnit euros for one unit of the listing's currency; one for prices in euro
     * @param costs       fees for buying and selling together in euro; {@code null} when not known
     * @throws IllegalArgumentException for prices that are missing, not positive or equal
     */
    public static PositionSize of(TraderProfile profile, BigDecimal entry, BigDecimal stop, BigDecimal euroPerUnit, Money costs) {
        Objects.requireNonNull(profile, "profile");
        positive(entry, "entry");
        positive(euroPerUnit, "euroPerUnit");
        // A stop at zero is a real case: an option that may expire worthless.
        if (stop == null || stop.signum() < 0) throw new IllegalArgumentException("stop must not be negative.");
        BigDecimal risk = entry.subtract(stop).abs().multiply(euroPerUnit);
        if (risk.signum() == 0) throw new IllegalArgumentException("Entry and stop are the same.");
        BigDecimal price = entry.multiply(euroPerUnit);
        BigDecimal fees = costs == null ? BigDecimal.ZERO : euro(costs);
        BigDecimal byLoss = euro(profile.lossPerTrade()).subtract(fees).max(BigDecimal.ZERO).divide(risk, MathContext.DECIMAL64);
        BigDecimal byStake = euro(profile.stakePerTrade()).divide(price, MathContext.DECIMAL64);
        Limit limit = byLoss.compareTo(byStake) <= 0 ? Limit.LOSS : Limit.STAKE;
        BigDecimal pieces = byLoss.min(byStake).setScale(0, RoundingMode.FLOOR);
        boolean none = pieces.signum() == 0;
        return new PositionSize(pieces, new Money(pieces.multiply(price), TraderProfile.CURRENCY),
                none ? Money.zero(TraderProfile.CURRENCY) : new Money(pieces.multiply(risk).add(fees), TraderProfile.CURRENCY), limit);
    }

    /** Not even one piece fits; the text beside it should say why, see {@link #limit()}. */
    public boolean none() {
        return quantity.signum() == 0;
    }

    private static void positive(BigDecimal value, String name) {
        if (value == null || value.signum() <= 0) throw new IllegalArgumentException(name + " must be positive.");
    }

    private static BigDecimal euro(Money amount) {
        if (!TraderProfile.CURRENCY.equals(amount.currency())) throw new IllegalArgumentException("An amount in euro is needed.");
        return amount.amount();
    }
}
