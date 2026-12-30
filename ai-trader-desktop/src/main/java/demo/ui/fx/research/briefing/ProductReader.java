package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.ProductState;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.workspace.DesktopContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

/** Reads how a derivative stands: its terms, what it follows and what both cost right now. Blocking. */
final class ProductReader {
    private static final Duration PATIENCE = Duration.ofSeconds(25);
    private final DesktopContext context;

    ProductReader(DesktopContext context) {
        this.context = context;
    }

    /** Null when neither its terms nor its underlying are known. */
    ProductState read(Instrument product) {
        ProductLink link = context.research().findOr(ProductLinks.class, ProductLinks.none()).await(product, PATIENCE);
        DerivativeTerms terms = link.terms().orElse(null);
        Instrument underlying = link.underlying().map(found -> identified(context, found)).orElse(null);
        if (terms == null && underlying == null) return null;
        if (terms == null) {
            terms = new DerivativeTerms(InstrumentRef.of(product), null, null, underlying.currency(), product.currency(), null, null, null, null, null, null, null,
                    false, false, null, null, "", null);
        }
        // The barrier and the strike are only comparable with a price in their own currency.
        BigDecimal level = link.listing().map(this::price).orElse(null);
        if (level == null && underlying != null) level = price(underlying, terms.underlyingCurrency());
        return new ProductState(terms, underlying, level, price(product, terms.settlementCurrency()));
    }

    /** The underlying with its ISIN, without which its figures, ratings and reports cannot be found. Blocking. */
    static Instrument identified(DesktopContext context, Instrument underlying) {
        if (!underlying.isin().isBlank() || underlying.isIndex()) return underlying;
        try {
            return context.overview().instrument(underlying.id()).filter(found -> !found.isin().isBlank()).orElse(underlying);
        } catch (RuntimeException unavailable) {
            return underlying;
        }
    }

    /** The price where the security is quoted in the wanted currency, else where it is quoted first. */
    private BigDecimal price(Instrument instrument, String currency) {
        List<Listing> listings = context.overview().listings(instrument);
        if (listings.isEmpty()) return null;
        if (currency == null || currency.isBlank()) return price(listings.getFirst());
        return listings.stream().filter(listing -> listing.currency().equalsIgnoreCase(currency)).findFirst().map(this::price).orElse(null);
    }

    private BigDecimal price(Listing listing) {
        try {
            MarketDataSnapshot snapshot = context.overview().marketData(listing);
            return snapshot.last().map(MarketDataSnapshot.Quote::price).or(() -> snapshot.bid().map(MarketDataSnapshot.Quote::price)).orElse(snapshot.previousClose().orElse(null));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
}
