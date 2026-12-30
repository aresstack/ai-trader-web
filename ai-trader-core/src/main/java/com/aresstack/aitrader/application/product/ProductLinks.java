package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * The one place that knows what moves a product: the share behind a warrant, the index behind a knock-out. Whoever
 * shows a security asks here, whatever window it is, and nobody reads product pages on their own.
 *
 * <p>Every question is answered at once with what is known; what is missing is found out in the background and told
 * to {@link #onChange}. The underlying of a product never changes and is remembered for good; its terms are read
 * again from time to time. Take the service from {@code ResearchServices} with
 * {@code findOr(ProductLinks.class, ProductLinks.none())}.
 */
public interface ProductLinks {
    /** What is known about this security now. Never waits, so a table may ask for every row it paints. */
    ProductLink find(Instrument instrument);

    /** The same for a security of which only its identifiers are at hand, e.g. a depot position. */
    default ProductLink find(InstrumentRef reference) {
        return find(instrument(reference));
    }

    /** The same for a security of which only a venue is at hand, e.g. a chart. */
    default ProductLink find(Listing listing) {
        return find(new InstrumentRef(listing.instrumentId(), "", "", ""));
    }

    /** The same for what the user looks at right now: found out before everything else that is waiting. */
    default ProductLink focus(Instrument instrument) {
        return find(instrument);
    }

    /**
     * The same for a caller that may wait, e.g. an advisor's tool. Never call it on the user interface.
     *
     * @return what is known once the question is answered or the patience is over
     */
    default ProductLink await(Instrument instrument, Duration patience) {
        return focus(instrument);
    }

    /** The security it is about: the underlying of a product, otherwise the very instrument asked for. */
    default Instrument subject(Instrument instrument) {
        return instrument == null ? null : find(instrument).underlying().orElse(instrument);
    }

    /** Every product on this underlying that was ever looked up, e.g. to draw their strikes into its chart. */
    List<ProductLink> on(Instrument underlying);

    /** Called with every link of which something else is known than before, on any thread, until closed. */
    Subscription onChange(Consumer<ProductLink> listener);

    /**
     * Somebody knows the underlying for certain, e.g. the search that found the product on it. Spares the lookup.
     *
     * @param terms the terms the search showed, or null
     */
    void learn(Instrument product, Instrument underlying, DerivativeTerms terms);

    /** The user says what the product refers to. Asked once; no later lookup changes it. */
    void choose(Instrument product, Instrument underlying);

    /** An instrument that carries nothing but what a reference knows. */
    static Instrument instrument(InstrumentRef reference) {
        String id = reference.instrumentId().isBlank() ? reference.key() : reference.instrumentId();
        return new Instrument(id, reference.label(), "", "", reference.isin(), reference.wkn(), null, List.of());
    }

    /** For a program without this service: every security is about itself. */
    static ProductLinks none() {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) { return ProductLink.itself(instrument); }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }
}
