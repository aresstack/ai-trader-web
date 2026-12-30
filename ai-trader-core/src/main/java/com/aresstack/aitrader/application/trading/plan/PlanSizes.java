package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * What a kept plan comes to as things stand now, for whoever has no plan window at hand, e.g. when its stop is dragged
 * in a chart: the pieces it allows, and what one of them costs at its three prices. The calculation is that of the
 * window, see {@link PlanSizing}. Blocks.
 */
public final class PlanSizes {
    private final TradingDesk desk;
    private final Supplier<CurrencyRates> rates;
    private final Supplier<TraderProfile> profile;
    private final Supplier<Optional<ProductSituations>> products;

    /** @param products asked every time, for they may come later than this */
    public PlanSizes(TradingDesk desk, Supplier<CurrencyRates> rates, Supplier<TraderProfile> profile, Supplier<Optional<ProductSituations>> products) {
        this.desk = Objects.requireNonNull(desk, "desk");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.products = Objects.requireNonNull(products, "products");
    }

    /**
     * @param levels the prices to work with, for a plan whose prices are about to change
     * @throws IllegalStateException with a German sentence when the number cannot be told
     */
    public PlanSize of(TradePlan plan, PlanLevels levels) {
        PlanSizing sizing = new PlanSizing(desk.costs(), rates.get(), desk.environment().clock());
        PlanVersion now = plan.current();
        InstrumentRef share = plan.underlyingInstrument(), bought = now.product().orElse(share);
        if (bought.sameInstrument(share)) return sizing.share(levels, venue(desk.data().listings(share), levels).orElse(null), profile.get());
        ProductSituations situations = products.get().orElseThrow(() -> new IllegalStateException("Das Papier lässt sich gerade nicht berechnen."));
        Instrument product = desk.data().instrument(bought).orElseGet(() -> ProductLinks.instrument(bought));
        ProductSituation situation = situations.now(product);
        LocalDate until = now.thesis().deadline() == null ? situation.today() : now.thesis().deadline();
        return sizing.product(levels, situation, situations.venue(situation.link()).orElse(null), until, profile.get());
    }

    /** The venue the prices of a plan were read at, or at least another one in the same currency. */
    public static Optional<Listing> venue(List<Listing> listings, PlanLevels levels) {
        return listings.stream().filter(listing -> !levels.listingId().isEmpty()
                        && (listing.exchangeId().equals(levels.listingId()) || listing.id().value().equals(levels.listingId()))).findFirst()
                .or(() -> listings.stream().filter(listing -> listing.currency().equalsIgnoreCase(levels.currency())).findFirst());
    }
}
