package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import com.aresstack.aitrader.domain.trading.marketdata.LinearProduct;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Builds the request for whatever the user has selected: an underlying itself or a product on one. */
public final class UnderlyingRequests {
    private UnderlyingRequests() {
    }

    /**
     * For a product with a unique underlying the request prices that underlying and uses the
     * product's page (issuer indication) and, where its terms are linear, the product itself.
     * Anything else is priced as its own underlying. May block.
     *
     * @param derivatives interprets product pages into terms; {@code null} skips the linear check
     */
    public static UnderlyingRequest forInstrument(TradingData data, DerivativeAnalysis derivatives, InstrumentRef selected) {
        UnderlyingLink link;
        try {
            link = data.underlying(selected);
        } catch (RuntimeException e) {
            link = UnderlyingLink.unknown(selected, "");
        }
        // An underlying without a broker instrument (an index) is still the thing to price: through the product.
        if (link.resolution() != UnderlyingLink.Resolution.UNIQUE || link.candidates().isEmpty()
                || (link.candidates().get(0).instrument() != null && link.candidates().get(0).instrument().sameInstrument(selected))) {
            return UnderlyingRequest.of(new UnderlyingId(selected.key()), selected);
        }
        UnderlyingLink.Candidate underlying = link.candidates().get(0);
        List<LinearProduct> linear = new ArrayList<>();
        if (derivatives != null) {
            try {
                Optional<ProductSheet> sheet = data.productSheet(selected);
                sheet.map(derivatives::terms).map(LinearProduct::fromTerms).flatMap(LinearProduct.Qualification::product)
                        .filter(product -> product.underlying().equals(underlying.id())).ifPresent(linear::add);
            } catch (RuntimeException ignored) {
                // Unreadable terms simply leave the product out of the reconstruction.
            }
        }
        return new UnderlyingRequest(underlying.id(), underlying.instrument(), "", "", List.of(selected), linear);
    }
}
