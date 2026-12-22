package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.MarketPhase;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import com.aresstack.aitrader.domain.trading.marketdata.ProviderAccess;
import com.aresstack.aitrader.domain.trading.marketdata.ThresholdCheck;
import com.aresstack.aitrader.domain.trading.marketdata.UsePolicy;
import com.aresstack.aitrader.domain.trading.marketdata.VenueCoverage;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Entry point of the price aggregation for the composition root. It reads through the given data
 * supply only: venue quotes, product pages and exchange rates the session already delivers.
 */
public final class MarketDataModule {
    private MarketDataModule() {
    }

    /** The aggregation on the built-in sources with the default requirements. */
    public static MarketDataAggregation create(TradingEnvironment environment, TradingData data) {
        return create(environment, data, List.of(), UsePolicy.defaults());
    }

    /**
     * @param additional sources of other parts of the application, e.g. a screener's delayed values
     * @param policies   requirements per use; a missing use gets its default
     */
    public static MarketDataAggregation create(TradingEnvironment environment, TradingData data, List<PriceSource> additional,
                                               Map<PriceUse, UsePolicy> policies) {
        List<PriceSource> sources = new ArrayList<>();
        sources.add(new VenueQuoteSource(data));
        sources.add(new SheetIndicationSource(data, environment.clock(), Duration.ofMinutes(15)));
        sources.add(new LinearProductSource(data));
        sources.addAll(additional);
        Map<PriceUse, UsePolicy> all = new EnumMap<>(UsePolicy.defaults());
        all.putAll(policies);
        return new Default(environment, data, sources, all);
    }

    private static final class Default implements MarketDataAggregation {
        private final TradingEnvironment environment;
        private final TradingData data;
        private final List<PriceSource> sources;
        private final Map<PriceUse, UsePolicy> policies;
        private ScheduledExecutorService timer;

        Default(TradingEnvironment environment, TradingData data, List<PriceSource> sources, Map<PriceUse, UsePolicy> policies) {
            this.environment = environment;
            this.data = data;
            this.sources = List.copyOf(sources);
            this.policies = Map.copyOf(policies);
        }

        @Override public ConsolidatedPrice consolidate(UnderlyingRequest request) {
            List<PriceCandidate> candidates = new ArrayList<>();
            for (PriceSource source : sources) {
                try {
                    candidates.addAll(source.candidates(request));
                } catch (RuntimeException e) {
                    candidates.add(PriceCandidate.unavailable("source:" + source.id(), source.id(), PriceKind.THIRD_PARTY, null,
                            "Quelle nicht lesbar: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
                }
            }
            MarketPhase phase = request.referenceExchange().isEmpty() ? MarketPhase.UNKNOWN
                    : MarketPhase.of(data.calendar(request.referenceExchange()), environment.clock().instant());
            return PriceRater.rate(request, candidates, data::fxRate, policies, environment.clock().instant(), phase);
        }

        @Override public synchronized Subscription follow(UnderlyingRequest request, Duration interval, Consumer<ConsolidatedPrice> onPrice) {
            if (timer == null) {
                timer = Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "price-aggregation-timer");
                    thread.setDaemon(true);
                    return thread;
                });
            }
            AtomicBoolean closed = new AtomicBoolean();
            AtomicBoolean running = new AtomicBoolean();
            Runnable tick = () -> {
                // Skip a round while the previous one is still reading, so slow sources never pile up.
                if (closed.get() || !running.compareAndSet(false, true)) return;
                environment.worker().execute(() -> {
                    try {
                        if (!closed.get()) {
                            ConsolidatedPrice price = consolidate(request);
                            if (!closed.get()) onPrice.accept(price);
                        }
                    } finally {
                        running.set(false);
                    }
                });
            };
            long millis = Math.max(250, interval.toMillis());
            ScheduledFuture<?> future = timer.scheduleWithFixedDelay(tick, 0, millis, TimeUnit.MILLISECONDS);
            return () -> {
                closed.set(true);
                future.cancel(false);
            };
        }

        @Override public List<VenueCoverage> coverage(InstrumentRef instrument) {
            List<VenueCoverage> result = new ArrayList<>();
            for (Listing listing : data.listings(instrument)) {
                QuoteSnapshot quote = data.quote(listing);
                Sourced<BigDecimal> bid = quote.bid();
                Sourced<BigDecimal> ask = quote.ask();
                boolean sided = bid.available() || ask.available();
                Sourced<BigDecimal> best = !sided ? quote.last()
                        : !bid.available() ? ask : !ask.available() ? bid
                        : VenueQuoteSource.worse(bid.quality(), ask.quality()) == bid.quality() ? ask : bid;
                DataQuality quality = best.quality();
                String note = quality == DataQuality.UNAVAILABLE ? best.note()
                        : quality == DataQuality.DELAYED && best.delay() == null ? "Verzögerung von der Quelle nicht genannt." : best.note();
                result.add(new VenueCoverage(listing, quality, best.delay(), quote.tradable(), note));
            }
            return result;
        }

        @Override public ThresholdCheck threshold(ConsolidatedPrice price, BigDecimal previousClose, BigDecimal thresholdPercent) {
            return PriceRater.threshold(price, previousClose, thresholdPercent);
        }

        @Override public Map<PriceUse, UsePolicy> policies() {
            return policies;
        }

        @Override public List<ProviderAccess> providers() {
            return ProviderRegister.all();
        }

        @Override public synchronized void close() {
            if (timer != null) timer.shutdownNow();
            timer = null;
        }
    }
}
