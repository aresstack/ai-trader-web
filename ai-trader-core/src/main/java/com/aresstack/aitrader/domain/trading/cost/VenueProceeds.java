package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What selling a wanted quantity at one venue would actually bring: the bid, how much of the
 * quantity the shown bid size covers, the fee of that order and the net proceeds. A venue whose
 * bid, size or fee is not known keeps those figures empty; nothing is filled in.
 *
 * @param bid              the venue's bid with its provenance
 * @param bidSize          pieces shown at the bid
 * @param wanted           quantity to sell
 * @param coveredQuantity  pieces of the wanted quantity the shown bid size covers; empty without a known size
 * @param grossProceeds    wanted quantity times bid; empty without a fresh bid
 * @param fee              fee of an order over the wanted quantity at the bid
 * @param netProceeds      gross proceeds minus fee; empty unless bid and fee are known
 * @param rank             1 for the best venue; empty for a venue that cannot be compared
 */
public record VenueProceeds(Listing listing, Sourced<BigDecimal> bid, Sourced<BigDecimal> bidSize, BigDecimal wanted,
                            Optional<BigDecimal> coveredQuantity, Optional<Money> grossProceeds, FeeQuote fee,
                            Optional<Money> netProceeds, Coverage coverage, Optional<Integer> rank, List<Finding> findings) {
    /** How far the venue's shown bid volume carries the wanted quantity. */
    public enum Coverage {
        /** The shown bid size covers the whole quantity. */
        FULL("Menge gedeckt"),
        /** The shown bid size covers only part; the rest has no confirmed price. */
        PARTIAL("Menge nur teilweise gedeckt"),
        /** The venue shows a bid but no size. */
        SIZE_UNKNOWN("Geldvolumen unbekannt"),
        /** No fresh bid: nothing can be sold at a known price. */
        NO_BID("kein frischer Geldkurs");

        private final String label;

        Coverage(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public VenueProceeds {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(fee, "fee");
        Objects.requireNonNull(coverage, "coverage");
        coveredQuantity = coveredQuantity == null ? Optional.empty() : coveredQuantity;
        grossProceeds = grossProceeds == null ? Optional.empty() : grossProceeds;
        netProceeds = netProceeds == null ? Optional.empty() : netProceeds;
        rank = rank == null ? Optional.empty() : rank;
        findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Whether the venue is known to take the whole quantity at its bid with a known fee. */
    public boolean confirmed() {
        return coverage == Coverage.FULL && netProceeds.isPresent();
    }
}
