package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import com.aresstack.aitrader.domain.trading.marketdata.ProviderAccess;
import com.aresstack.aitrader.domain.trading.marketdata.ThresholdCheck;
import com.aresstack.aitrader.domain.trading.marketdata.UsePolicy;
import com.aresstack.aitrader.domain.trading.marketdata.VenueCoverage;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Prices of an underlying across sources: asks every source, converts to one currency, checks the
 * prices against each other and chooses the best one per use. It reads only; it sends nothing to
 * a broker and never turns an indication or a derived value into a tradable price.
 */
public interface MarketDataAggregation extends AutoCloseable {
    /** One consolidated picture now. May block; run it on a worker. */
    ConsolidatedPrice consolidate(UnderlyingRequest request);

    /** A fresh picture at every interval until the subscription is closed; runs on the environment's worker. */
    Subscription follow(UnderlyingRequest request, Duration interval, Consumer<ConsolidatedPrice> onPrice);

    /** What the running access delivers per listing of an instrument: real time, delayed or nothing. */
    List<VenueCoverage> coverage(InstrumentRef instrument);

    /** Whether a move against the previous close has reached a threshold, and how firm the evidence is. */
    ThresholdCheck threshold(ConsolidatedPrice price, BigDecimal previousClose, BigDecimal thresholdPercent);

    /** The requirements per use this service applies. */
    Map<PriceUse, UsePolicy> policies();

    /** The providers that were considered and whether a program may read them. */
    List<ProviderAccess> providers();

    /** Stops every running subscription. */
    @Override void close();

    /** A service that delivers nothing and says why. */
    static MarketDataAggregation unavailable(String reason) {
        return new MarketDataAggregation() {
            @Override public ConsolidatedPrice consolidate(UnderlyingRequest request) {
                return new ConsolidatedPrice(request.underlying(), request.name(), request.currency(), Instant.EPOCH, null, List.of(),
                        Map.of(), List.of(com.aresstack.aitrader.domain.trading.Finding.warning(ConsolidatedPrice.NO_SOURCE, reason)));
            }
            @Override public Subscription follow(UnderlyingRequest request, Duration interval, Consumer<ConsolidatedPrice> onPrice) {
                onPrice.accept(consolidate(request));
                return () -> { };
            }
            @Override public List<VenueCoverage> coverage(InstrumentRef instrument) { return List.of(); }
            @Override public ThresholdCheck threshold(ConsolidatedPrice price, BigDecimal previousClose, BigDecimal thresholdPercent) {
                return new ThresholdCheck(thresholdPercent, ThresholdCheck.Status.UNKNOWN, List.of());
            }
            @Override public Map<PriceUse, UsePolicy> policies() { return UsePolicy.defaults(); }
            @Override public List<ProviderAccess> providers() { return ProviderRegister.all(); }
            @Override public void close() { }
        };
    }
}
