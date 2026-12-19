package com.aresstack.aitrader.domain.livetrading;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What the broker offers for quote requests on one listing: the trading partners, the sides
 * and the quantity range. Bounds are optional because not every broker publishes them.
 */
public record QuoteCapabilities(Listing listing, List<QuotePartner> partners, Set<OrderDraft.Side> sides,
                                BigDecimal minQuantity, BigDecimal maxQuantity) {
    public QuoteCapabilities {
        Objects.requireNonNull(listing, "listing");
        partners = partners == null ? List.of() : List.copyOf(partners);
        sides = sides == null ? Set.of() : Set.copyOf(sides);
        if (minQuantity != null && maxQuantity != null && minQuantity.compareTo(maxQuantity) > 0) {
            throw new IllegalArgumentException("Minimum quantity exceeds maximum quantity.");
        }
    }

    /** No LiveTrading for this listing. */
    public static QuoteCapabilities none(Listing listing) {
        return new QuoteCapabilities(listing, List.of(), Set.of(), null, null);
    }

    public boolean available() {
        return !partners.isEmpty() && !sides.isEmpty();
    }

    /** Reason why a request with these values cannot be sent, or empty when it is allowed. */
    public Optional<String> violation(QuotePartner partner, OrderDraft.Side side, BigDecimal quantity) {
        if (!available()) return Optional.of("Für diesen Handelsplatz ist kein LiveTrading verfügbar.");
        if (partner == null || !partners.contains(partner)) return Optional.of("Handelspartner auswählen.");
        if (side == null || !sides.contains(side)) {
            return Optional.of(side == OrderDraft.Side.SELL ? "Verkauf per Preisanfrage nicht möglich."
                    : "Kauf per Preisanfrage nicht möglich.");
        }
        if (quantity == null || quantity.signum() <= 0) return Optional.of("Menge angeben.");
        if (minQuantity != null && quantity.compareTo(minQuantity) < 0) {
            return Optional.of("Menge unter der Mindestmenge " + minQuantity.stripTrailingZeros().toPlainString() + ".");
        }
        if (maxQuantity != null && quantity.compareTo(maxQuantity) > 0) {
            return Optional.of("Menge über der Höchstmenge " + maxQuantity.stripTrailingZeros().toPlainString() + ".");
        }
        return Optional.empty();
    }
}
