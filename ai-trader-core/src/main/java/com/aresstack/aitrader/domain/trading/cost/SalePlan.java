package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * The priced exit of one position: its sales in order, the remainder valued at the current bid
 * and at the stress price, and what does not fit together. Conflicts are stated in euros; the
 * plan never tops up a position to reach a fee threshold.
 *
 * @param legs              planned and executed sales, in order
 * @param remainingQuantity pieces not covered by any leg
 * @param remainderAtBid    remainder valued at the executable bid; empty without a fresh bid
 * @param remainderAtStress remainder valued at the stress price; empty when none is set
 * @param realisedGross     sum of the executed legs only
 * @param totalGross        result if every leg executes as planned
 * @param totalNet          the same after fees; empty while any fee is unknown
 * @param targetGap         amount by which the plan misses the wanted net target; empty when met or unknown
 * @param missingQuantity   pieces lacking for a split that keeps both sales above the volume target; zero when feasible
 * @param alternatives      full sale and keeping the position, priced, when no valid split exists
 * @param tariffVersion     tariff the preview used; stored with the plan
 */
public record SalePlan(List<SaleLeg> legs, BigDecimal remainingQuantity, Optional<Money> remainderAtBid,
                       Optional<Money> remainderAtStress, Money realisedGross, Money totalGross,
                       Optional<Money> totalNet, Optional<Money> targetGap, BigDecimal missingQuantity,
                       List<Alternative> alternatives, List<Finding> findings, String tariffVersion) {
    /** Another way to exit, shown with its cost so the user decides. */
    public record Alternative(String label, List<SaleLeg> legs, Money totalGross, Optional<Money> totalNet) {
        public Alternative {
            legs = List.copyOf(legs);
            totalNet = totalNet == null ? Optional.empty() : totalNet;
        }
    }

    public SalePlan {
        legs = List.copyOf(legs);
        remainderAtBid = remainderAtBid == null ? Optional.empty() : remainderAtBid;
        remainderAtStress = remainderAtStress == null ? Optional.empty() : remainderAtStress;
        totalNet = totalNet == null ? Optional.empty() : totalNet;
        targetGap = targetGap == null ? Optional.empty() : targetGap;
        missingQuantity = missingQuantity == null ? BigDecimal.ZERO : missingQuantity;
        alternatives = alternatives == null ? List.of() : List.copyOf(alternatives);
        findings = findings == null ? List.of() : List.copyOf(findings);
        tariffVersion = tariffVersion == null ? "" : tariffVersion;
    }

    public boolean splitFeasible() {
        return missingQuantity.signum() == 0;
    }
}
