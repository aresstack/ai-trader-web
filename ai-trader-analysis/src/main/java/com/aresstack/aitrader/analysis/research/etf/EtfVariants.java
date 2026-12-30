package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The tradable variants of one share class: every listing the broker offers with its own ask,
 * bid and quote time, and the costs up to the exit for a budget. Quotes are read once per call;
 * a venue that does not answer keeps its row and says why. Slow; call from a worker thread.
 */
public final class EtfVariants {
    /**
     * What the user plans with, the same for every variant.
     *
     * @param budget            total budget including purchase costs
     * @param profitTargets     wanted results after trading costs
     * @param broker            broker name as the tariff uses it
     * @param depotModel        depot model as the tariff uses it; empty when not stated
     * @param manualPurchaseFee purchase costs entered by the user; {@code null} to use tariff and promotion
     * @param manualSaleFee     sale costs entered by the user; {@code null} to use the tariff
     */
    public record Plan(Money budget, List<BigDecimal> profitTargets, String broker, String depotModel, Money manualPurchaseFee,
                       Money manualSaleFee) {
        public Plan {
            java.util.Objects.requireNonNull(budget, "budget");
            profitTargets = profitTargets == null ? List.of() : List.copyOf(profitTargets);
            broker = broker == null ? "" : broker.strip();
            depotModel = depotModel == null ? "" : depotModel.strip();
        }
    }

    /**
     * @param snapshot what the venue delivered; empty when it did not answer
     * @param grid     the venue's price grid as far as it is confirmed
     * @param costs    the comparison; empty without an ask
     * @param note     why quote or comparison is missing; empty otherwise
     */
    public record Variant(Listing listing, Optional<MarketDataSnapshot> snapshot, PriceGrid grid, Optional<EtfCostComparison> costs, String note) {
        public Optional<BigDecimal> ask() {
            return snapshot.flatMap(MarketDataSnapshot::ask).map(MarketDataSnapshot.Quote::price);
        }

        public Optional<BigDecimal> bid() {
            return snapshot.flatMap(MarketDataSnapshot::bid).map(MarketDataSnapshot.Quote::price);
        }

        /** Newest time of bid and ask as the venue stated it; empty when it sent none. */
        public Optional<Instant> quoteTime() {
            return snapshot.flatMap(value -> Stream.of(value.bid(), value.ask()).flatMap(Optional::stream)
                    .map(MarketDataSnapshot.Quote::time).filter(java.util.Objects::nonNull).max(Instant::compareTo));
        }

        public String quality() {
            return snapshot.map(MarketDataSnapshot::quality).orElse("");
        }

        public Optional<BigDecimal> spread() {
            return ask().flatMap(ask -> bid().map(ask::subtract));
        }
    }

    private final Function<Instrument, List<Listing>> listings;
    private final Function<Listing, MarketDataSnapshot> quotes;
    private final OrderCapabilitiesPort capabilities;
    private final EtfTradeCosts costs;
    private final Clock clock;

    public EtfVariants(Function<Instrument, List<Listing>> listings, Function<Listing, MarketDataSnapshot> quotes,
                       OrderCapabilitiesPort capabilities, EtfTradeCosts costs, Clock clock) {
        this.listings = listings;
        this.quotes = quotes;
        this.capabilities = capabilities;
        this.costs = costs;
        this.clock = clock;
    }

    /** Read every listing's quote and price it; the order is the broker's listing order. */
    public List<Variant> load(EtfProduct product, Plan plan) {
        Instrument instrument = product.instrument().orElseThrow(() -> new IllegalStateException("Das Produkt wurde bei comdirect nicht gefunden."));
        List<Listing> venues = listings.apply(instrument);
        List<Variant> result = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Variant>> pending = new ArrayList<>();
            for (Listing listing : venues) pending.add(executor.submit(() -> read(product, listing, plan)));
            for (int i = 0; i < pending.size(); i++) {
                try {
                    result.add(pending.get(i).get());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Abruf abgebrochen.", interrupted);
                } catch (java.util.concurrent.ExecutionException failed) {
                    result.add(new Variant(venues.get(i), Optional.empty(), PriceGrid.unknown(), Optional.empty(), reason(failed.getCause())));
                }
            }
        }
        return result;
    }

    /** Price the same quotes again, e.g. for another budget, without asking the venues. */
    public List<Variant> reprice(EtfProduct product, List<Variant> variants, Plan plan) {
        return reprice(product, variants, plan, java.util.Map.of());
    }

    /**
     * Price the same quotes again and compare each purchase with the broker's own cost preview where one exists.
     *
     * @param previews the broker's preview by listing id; a listing without entry is not compared
     */
    public List<Variant> reprice(EtfProduct product, List<Variant> variants, Plan plan, java.util.Map<String, EtfOrderCostPreview.Answer> previews) {
        return variants.stream().map(variant -> price(product, variant.listing(), variant.snapshot(), variant.grid(), variant.note(), plan,
                previews.get(variant.listing().id().value()))).toList();
    }

    private Variant read(EtfProduct product, Listing listing, Plan plan) {
        MarketDataSnapshot snapshot;
        try {
            snapshot = quotes.apply(listing);
        } catch (RuntimeException failure) {
            return new Variant(listing, Optional.empty(), PriceGrid.unknown(), Optional.empty(), reason(failure));
        }
        PriceGrid grid = PriceGrid.unknown();
        try {
            OrderCapabilities known = capabilities.capabilities(listing);
            if (known != null && known.source() == OrderCapabilities.Source.CONFIRMED) grid = PriceGrid.of(known);
        } catch (RuntimeException unknown) {
            // The grid stays unknown; the comparison says so.
        }
        return price(product, listing, Optional.ofNullable(snapshot), grid, "", plan, null);
    }

    private Variant price(EtfProduct product, Listing listing, Optional<MarketDataSnapshot> snapshot, PriceGrid grid, String note, Plan plan,
                          EtfOrderCostPreview.Answer preview) {
        Optional<BigDecimal> ask = snapshot.flatMap(MarketDataSnapshot::ask).map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0);
        if (ask.isEmpty()) {
            return new Variant(listing, snapshot, grid, Optional.empty(), snapshot.isEmpty() ? (note.isEmpty() ? "Kein Kurs geliefert." : note) : "Kein Briefkurs.");
        }
        BigDecimal bid = snapshot.flatMap(MarketDataSnapshot::bid).map(MarketDataSnapshot.Quote::price).filter(price -> price.signum() > 0).orElse(null);
        EtfCostComparison comparison = costs.compare(new EtfTradeCosts.Request(product, listing, ask.get(), bid, plan.budget(), plan.profitTargets(),
                grid, plan.broker(), plan.depotModel(), clock.instant(), plan.manualPurchaseFee(), plan.manualSaleFee(), preview));
        return new Variant(listing, snapshot, grid, Optional.of(comparison), "");
    }

    private static String reason(Throwable failure) {
        return failure == null || failure.getMessage() == null || failure.getMessage().isBlank() ? "Kurs nicht verfügbar." : failure.getMessage();
    }
}
