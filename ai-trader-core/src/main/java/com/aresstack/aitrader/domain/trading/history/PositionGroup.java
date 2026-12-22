package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * One trade idea in the history: all buys and sells of an instrument in an account from the first
 * piece until the position is back at zero. A sale alone is no complete idea.
 *
 * @param planId        plan the group belongs to, when several strategies trade one instrument
 * @param legs          the trades in order with their role
 * @param matches       FIFO assignment of sold pieces to purchase lots
 * @param openLots      lots still open; empty for a closed group
 * @param realised      turnover of the sales minus the FIFO cost of the pieces sold, from the file's amounts
 * @param reportedTaxResult sum of the tax results the file reports, kept separate
 * @param variants      results under each possible order when the order within a day is unclear
 */
public record PositionGroup(String id, String account, InstrumentRef instrument, Optional<PlanId> planId, List<Leg> legs,
                            List<FifoLots.Match> matches, List<FifoLots.Lot> openLots, BigDecimal openQuantity,
                            Money realised, Optional<Money> reportedTaxResult, List<Variant> variants,
                            List<Finding> findings) {
    /** What a trade did to the position. Without time or order reference the intent may stay unknown. */
    public enum Role {
        OPENING, PARTIAL_FILL_OF_SAME_ORDER, BUY_BELOW_COST, BUY_ABOVE_COST, REENTRY_AFTER_CLOSE, PARTIAL_SALE, CLOSING, UNKNOWN
    }

    public record Leg(ImportedTrade trade, Role role) {
    }

    /** The result under one assumed order of the trades of a day. */
    public record Variant(String assumption, Money realised) {
    }

    public PositionGroup {
        planId = planId == null ? Optional.empty() : planId;
        legs = legs == null ? List.of() : List.copyOf(legs);
        matches = matches == null ? List.of() : List.copyOf(matches);
        openLots = openLots == null ? List.of() : List.copyOf(openLots);
        reportedTaxResult = reportedTaxResult == null ? Optional.empty() : reportedTaxResult;
        variants = variants == null ? List.of() : List.copyOf(variants);
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public boolean closed() {
        return openQuantity.signum() == 0;
    }
}
