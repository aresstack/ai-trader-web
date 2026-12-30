package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** The barrier of a knock-out product as the program knows it today, with the venue of the underlying it is compared with. */
public final class ProductBarriers implements KnockOutCondition.Barriers {
    private final Supplier<ProductLinks> links;

    /** @param links asked for every time, because the feature that answers may come later */
    public ProductBarriers(Supplier<ProductLinks> links) {
        this.links = Objects.requireNonNull(links, "links");
    }

    @Override public Optional<KnockOutCondition.Barrier> barrier(Instrument product) {
        if (product == null) return Optional.empty();
        ProductLink link = links.get().find(product);
        BigDecimal level = link.terms().map(DerivativeTerms::barrier).orElse(null);
        // A bonus certificate only loses its bonus at its barrier; that is no knock-out.
        if (!link.known() || !link.type().hasBarrier() || level == null || level.signum() <= 0) return Optional.empty();
        return Optional.of(new KnockOutCondition.Barrier(link.listing().orElse(null), link.subject().name(), level,
                link.type().gainsWhenUnderlyingRises()));
    }
}
