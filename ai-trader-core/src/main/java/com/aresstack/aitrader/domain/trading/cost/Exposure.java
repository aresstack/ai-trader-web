package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.UnderlyingId;

import java.util.List;
import java.util.Optional;

/**
 * Capital at stake on one underlying and the verdict for one more buy draft.
 *
 * @param underlying   the underlying all parts resolve to; empty when a product's underlying is ambiguous
 * @param held         cost of the positions held, across all products on the underlying
 * @param reservedBuys volume of working buy orders
 * @param draft        volume of the checked draft
 * @param findings     a blocking finding refuses the buy draft; sales stay available
 */
public record Exposure(Optional<UnderlyingId> underlying, Money held, Money reservedBuys, Money draft,
                       Optional<Money> limit, List<Finding> findings) {
    public Exposure {
        underlying = underlying == null ? Optional.empty() : underlying;
        limit = limit == null ? Optional.empty() : limit;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    public Money total() {
        return held.plus(reservedBuys).plus(draft);
    }

    public boolean buyAllowed() {
        return !Finding.anyBlocks(findings);
    }
}
