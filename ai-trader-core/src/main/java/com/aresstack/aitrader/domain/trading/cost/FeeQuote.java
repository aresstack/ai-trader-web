package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The fee of one order or execution with its certainty. With {@link FeeStatus#UNKNOWN} both
 * amounts are empty and every net figure built on the quote stays unknown; it is never shown as
 * free of charge.
 *
 * @param brokerFee     the broker's own fee
 * @param thirdParty    venue and other external costs; empty when the source does not state them
 * @param tariffVersion version of the tariff that produced the quote; empty for a broker or manual figure
 * @param ruleId        rule that applied; empty when none or several did
 * @param notes         hints, e.g. a promotion ending before the order's validity or a manual figure
 */
public record FeeQuote(FeeStatus status, Optional<Money> brokerFee, Optional<Money> thirdParty, String tariffVersion,
                       String ruleId, List<Finding> notes) {
    public FeeQuote {
        Objects.requireNonNull(status, "status");
        brokerFee = brokerFee == null ? Optional.empty() : brokerFee;
        thirdParty = thirdParty == null ? Optional.empty() : thirdParty;
        tariffVersion = tariffVersion == null ? "" : tariffVersion;
        ruleId = ruleId == null ? "" : ruleId;
        notes = notes == null ? List.of() : List.copyOf(notes);
        if (status == FeeStatus.UNKNOWN && (brokerFee.isPresent() || thirdParty.isPresent())) {
            throw new IllegalArgumentException("An unknown fee must not carry amounts.");
        }
        if (status != FeeStatus.UNKNOWN && brokerFee.isEmpty()) {
            throw new IllegalArgumentException("A known fee needs the broker fee.");
        }
    }

    public static FeeQuote unknown(String tariffVersion, String reason) {
        return new FeeQuote(FeeStatus.UNKNOWN, Optional.empty(), Optional.empty(), tariffVersion, "",
                List.of(Finding.warning(Finding.Codes.FEE_UNKNOWN, reason)));
    }

    public static FeeQuote estimated(Money fee, String tariffVersion, String ruleId) {
        return new FeeQuote(FeeStatus.ESTIMATED, Optional.of(fee), Optional.empty(), tariffVersion, ruleId, List.of());
    }

    /** Broker fee plus external costs; empty when the fee is unknown. Missing external costs count as not stated, see {@link #complete()}. */
    public Optional<Money> total() {
        return brokerFee.map(fee -> thirdParty.map(fee::plus).orElse(fee));
    }

    /** Whether the quote states every cost part, so a net result may be called complete. */
    public boolean complete() {
        return status != FeeStatus.UNKNOWN && thirdParty.isPresent();
    }
}
