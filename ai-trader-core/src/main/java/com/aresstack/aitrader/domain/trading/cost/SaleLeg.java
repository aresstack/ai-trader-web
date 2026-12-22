package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One sale of a plan, priced: either planned at a limit or a stress price, or already executed.
 * Planned figures are never realised ones; a chart touching the limit executes nothing.
 *
 * @param price               limit, stress price or execution price
 * @param grossVolume         quantity times price, unrounded
 * @param distanceToThreshold gross volume minus the tariff threshold; empty without a threshold
 * @param meetsTariff         whether the tariff's own threshold is met; empty without a threshold
 * @param meetsPersonalTarget whether the user's stricter planning rule is met; empty when none is set
 * @param costBasis           FIFO cost of the pieces sold
 * @param grossResult         gross volume minus cost basis
 * @param netResult           gross result minus fees; empty while the fee is unknown
 */
public record SaleLeg(State state, BigDecimal quantity, BigDecimal price, Money grossVolume,
                      Optional<Money> distanceToThreshold, Optional<Boolean> meetsTariff,
                      Optional<Boolean> meetsPersonalTarget, FeeQuote fee, Money costBasis, Money grossResult,
                      Optional<Money> netResult, List<Finding> findings) {
    public enum State {
        /** A limit that is planned or working; nothing is realised. */
        PLANNED,
        /** Valued at a chosen stress price, for the remainder. */
        STRESS,
        /** Confirmed by the broker or, in a simulation, by a virtual fill. */
        EXECUTED
    }

    public SaleLeg {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(fee, "fee");
        distanceToThreshold = distanceToThreshold == null ? Optional.empty() : distanceToThreshold;
        meetsTariff = meetsTariff == null ? Optional.empty() : meetsTariff;
        meetsPersonalTarget = meetsPersonalTarget == null ? Optional.empty() : meetsPersonalTarget;
        netResult = netResult == null ? Optional.empty() : netResult;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Gross result that counts as realised: zero unless the leg is executed. */
    public Money realisedGross() {
        return state == State.EXECUTED ? grossResult : Money.zero(grossResult.currency());
    }
}
