package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.marketdata.LinearProduct;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Calculates the underlying back from linear products: middle of the product's bid and ask,
 * divided by the ratio, converted with the exchange rate where the product is not currency-hedged,
 * plus the left-out amount of a knock-out product. The result is in the underlying's currency
 * and is never tradable.
 */
final class LinearProductSource implements PriceSource {
    private static final MathContext MC = MathContext.DECIMAL64;
    private final TradingData data;

    LinearProductSource(TradingData data) {
        this.data = data;
    }

    @Override public String id() {
        return "linear";
    }

    @Override public List<PriceCandidate> candidates(UnderlyingRequest request) {
        List<PriceCandidate> result = new ArrayList<>();
        for (LinearProduct product : request.linearProducts()) {
            if (product.underlying().equals(request.underlying())) result.add(candidate(product));
        }
        return result;
    }

    private PriceCandidate candidate(LinearProduct product) {
        PriceKind kind = product.approximate() ? PriceKind.DERIVED_APPROXIMATE : PriceKind.DERIVED_LINEAR;
        String id = "linear:" + product.product().key();
        String label = product.product().label() + (product.issuer().isEmpty() ? "" : " (" + product.issuer() + ")");
        Optional<QuoteSnapshot> best = data.listings(product.product()).stream()
                .filter(listing -> product.productCurrency().isEmpty() || listing.currency().isEmpty()
                        || listing.currency().equalsIgnoreCase(product.productCurrency()))
                .map(data::quote)
                .filter(quote -> quote.bid().available() && quote.ask().available() && quote.bid().value().signum() > 0)
                .min(Comparator.comparing((QuoteSnapshot quote) -> VenueQuoteSource.worse(quote.bid().quality(), quote.ask().quality()))
                        // Newest first: a tight but old quote must not hide a current one.
                        .thenComparing(quote -> VenueQuoteSource.older(quote.bid().asOf(), quote.ask().asOf()),
                                Comparator.nullsLast(Comparator.<java.time.Instant>reverseOrder()))
                        .thenComparing(quote -> quote.spread().orElse(BigDecimal.ZERO)));
        if (best.isEmpty()) {
            return PriceCandidate.unavailable(id, label, kind, product.product(), "Keine beidseitige Quote des Produkts.");
        }
        return derive(product, best.get(), product.needsFx() ? data.fxRate(product.productCurrency(), product.underlyingCurrency()) : null);
    }

    /**
     * @param fx underlying currency units per unit of the product currency; {@code null} when none is needed
     */
    static PriceCandidate derive(LinearProduct product, QuoteSnapshot quote, Sourced<BigDecimal> fx) {
        PriceKind kind = product.approximate() ? PriceKind.DERIVED_APPROXIMATE : PriceKind.DERIVED_LINEAR;
        String id = "linear:" + product.product().key();
        String label = product.product().label() + (product.issuer().isEmpty() ? "" : " (" + product.issuer() + ")");
        Listing listing = quote.listing();
        Sourced<BigDecimal> bid = quote.bid();
        Sourced<BigDecimal> ask = quote.ask();
        if (!bid.available() || !ask.available() || bid.value().signum() <= 0) {
            return PriceCandidate.unavailable(id, label, kind, product.product(), "Keine beidseitige Quote des Produkts.");
        }
        if (product.needsFx() && (fx == null || !fx.available() || fx.value().signum() <= 0)) {
            return PriceCandidate.unavailable(id, label, kind, product.product(),
                    "Wechselkurs " + product.productCurrency() + "/" + product.underlyingCurrency() + " fehlt.");
        }
        BigDecimal mid = bid.value().add(ask.value()).divide(BigDecimal.valueOf(2), MC);
        BigDecimal value = mid.divide(product.ratio(), MC);
        StringBuilder how = new StringBuilder(plain(mid)).append(' ').append(listing.currency()).append(" ÷ ").append(plain(product.ratio()));
        DataQuality quality = VenueQuoteSource.worse(bid.quality(), ask.quality());
        java.time.Instant asOf = VenueQuoteSource.older(bid.asOf(), ask.asOf());
        java.time.Duration delay = VenueQuoteSource.longer(bid.delay(), ask.delay());
        if (product.needsFx()) {
            value = value.multiply(fx.value(), MC);
            how.append(" × ").append(plain(fx.value())).append(' ').append(product.underlyingCurrency()).append('/').append(product.productCurrency());
            quality = VenueQuoteSource.worse(quality, fx.quality());
            if (fx.asOf() != null && asOf != null && fx.asOf().isBefore(asOf)) asOf = fx.asOf();
        }
        if (product.offset().signum() != 0) {
            value = value.add(product.offset(), MC);
            how.append(" + ").append(plain(product.offset()));
        }
        String note = product.approximate() ? "Aufgeld des Produkts nicht berücksichtigt; der Wert liegt tendenziell zu hoch."
                : product.verified() ? "" : "Produktbedingungen nicht bestätigt (Gebühren, Bonus oder Anpassungen möglich).";
        String currency = product.underlyingCurrency().isEmpty() ? listing.currency() : product.underlyingCurrency();
        return new PriceCandidate(id, label, kind, value.stripTrailingZeros().scale() < 0 ? value.setScale(0) : value.stripTrailingZeros(),
                null, null, currency, asOf, quality, delay, false, product.product(), how + " (" + listing + ")", product.verified(), note);
    }

    private static String plain(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return (stripped.scale() < 0 ? stripped.setScale(0) : stripped).toPlainString().replace('.', ',');
    }
}
