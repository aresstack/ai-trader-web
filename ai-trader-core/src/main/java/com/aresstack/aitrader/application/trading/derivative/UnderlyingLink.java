package com.aresstack.aitrader.application.trading.derivative;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.util.Optional;

/**
 * Attaches the underlying to product terms read from a finder row. A finder row does not name its
 * underlying; the search it came from does. Without the link the valuation cannot look up
 * dividends, so every caller that knows the searched underlying passes it on here.
 */
public final class UnderlyingLink {
    private UnderlyingLink() {
    }

    /** The identifier of an instrument used as underlying, in the form the data package uses; empty when it has no key. */
    public static Optional<UnderlyingId> of(Instrument underlying) {
        if (underlying == null) return Optional.empty();
        if (underlying.isin() != null && !underlying.isin().isBlank()) return Optional.of(new UnderlyingId("ISIN:" + underlying.isin().strip()));
        if (underlying.wkn() != null && !underlying.wkn().isBlank()) return Optional.of(new UnderlyingId("WKN:" + underlying.wkn().strip()));
        if (underlying.id() != null && !underlying.id().isBlank()) return Optional.of(new UnderlyingId("ID:" + underlying.id().strip()));
        return Optional.empty();
    }

    /** The same terms with the underlying filled in; terms that already name one are returned unchanged. */
    public static DerivativeTerms attach(DerivativeTerms terms, Instrument underlying) {
        Optional<UnderlyingId> id = of(underlying);
        if (terms == null || terms.underlying().isPresent() || id.isEmpty()) return terms;
        return new DerivativeTerms(terms.product(), terms.type(), id, terms.underlyingCurrency(), terms.settlementCurrency(), terms.strike(),
                terms.cap(), terms.barrier(), terms.ratio(), terms.valuationDate(), terms.maturity(), terms.minimumAmount(), terms.quanto(),
                terms.adjusted(), terms.issuer(), terms.unverified(), terms.source(), terms.collectedAt());
    }
}
