package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.application.ideas.TypicalProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TypicalCosts;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Finds what a plan can be carried out with: the share itself, and the warrants, knock-outs or certificates that
 * fit its prices and its time. Until a real product is found a typical one is worked out, so the plan shows at
 * once what such a product would do.
 */
public final class PlanProducts {
    /** Certificates that say something about a plan with a target; the others are for quiet or very long times. */
    private static final List<ProductFamily> CERTIFICATES = List.of(ProductFamily.DISCOUNT, ProductFamily.BONUS, ProductFamily.RANGE, ProductFamily.OUTPERFORMANCE);
    /** Issuers sell fluctuation dearer than it was; without this a calculated warrant would look too good. */
    private static final double SURCHARGE = 1.15;
    /** Products known from earlier that are looked at when the search has none. */
    private static final int KNOWN = 8;
    /** When the search counts in another currency than the plan its prices differ by more than this. */
    private static final double SAME_PRICE = 0.02;

    /**
     * What is looked for.
     *
     * @param limits what one trade may lose and tie up
     * @param kept   the product the plan already names; {@code null} for none
     * @param terms  its terms as the plan knows them; may be {@code null}
     */
    public record Wish(PlanBasis basis, TraderProfile.Product kind, PlanLevels levels, int holdingDays, TraderProfile limits, InstrumentRef kept,
                       DerivativeTerms terms) {
        public Wish {
            Objects.requireNonNull(basis, "basis");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(levels, "levels");
            Objects.requireNonNull(limits, "limits");
        }
    }

    /**
     * What there is, the best first.
     *
     * @param products of the wanted kind; the product the plan names first, a calculated one only while there is no real one
     * @param share    the share itself; {@code null} for an index, which nobody can buy
     * @param message  why there is nothing better, a sentence for the user; empty when there is nothing to say
     */
    public record Offer(List<PlanProduct> products, PlanProduct share, boolean searching, String message) {
        public Offer {
            products = List.copyOf(products);
            message = message == null ? "" : message;
        }

        /** What is taken as long as the user has not decided. */
        public Optional<PlanProduct> suggestion() {
            return products.stream().findFirst().or(() -> Optional.ofNullable(share));
        }
    }

    private final TradingDesk desk;
    private final Supplier<FittingProducts> search;
    private final Supplier<ProductLinks> links;

    /** The two services are asked for at every search, because they may arrive after this one. */
    public PlanProducts(TradingDesk desk, Supplier<FittingProducts> search, Supplier<ProductLinks> links) {
        this.desk = Objects.requireNonNull(desk, "desk");
        this.search = Objects.requireNonNull(search, "search");
        this.links = Objects.requireNonNull(links, "links");
    }

    /**
     * Returns at once. The listener is called on a background thread: soon with what is known, again with every
     * further find, and last with a finished offer.
     */
    public Subscription find(Wish wish, Consumer<Offer> listener) {
        Running running = new Running(wish, listener);
        desk.environment().worker().execute(running::start);
        return running;
    }

    private final class Running implements Subscription {
        private final Wish wish;
        private final Consumer<Offer> listener;
        private PlanProduct share;
        private PlanProduct kept;
        private List<PlanProduct> stopgap = List.of();
        private Subscription searching;
        /** Counts the searches: the first one, and the one in the search's own currency. */
        private int round;
        private boolean closed;

        Running(Wish wish, Consumer<Offer> listener) {
            this.wish = wish;
            this.listener = Objects.requireNonNull(listener, "listener");
        }

        void start() {
            synchronized (this) {
                if (closed) return;
                share = share(wish.basis()).orElse(null);
                if (!wish.kind().derivative()) {
                    tell(List.of(), false, share == null ? "Einen Index kann man nicht kaufen, nur Papiere darauf." : "");
                    return;
                }
                kept = wish.kept() == null ? null : named(wish.basis(), wish.kept(), wish.terms()).filter(product -> product.kind() == wish.kind()).orElse(null);
                stopgap = typical(wish).map(List::of).orElseGet(List::of);
                tell(stopgap, true, "");
            }
            begin(1, wish.levels().target(), wish.levels().stop());
        }

        private void begin(int number, BigDecimal target, BigDecimal stop) {
            LocalDate until = wish.basis().until(wish.holdingDays());
            Expectation expectation = new Expectation(Expectation.View.RISES, target, wish.basis().daysTo(until), wish.limits().stakePerTrade(),
                    wish.limits().lossPerTrade(), stop);
            FittingProducts.Request request = FittingProducts.Request.of(wish.basis().share(), expectation).of(families(wish.kind()));
            synchronized (this) {
                if (closed) return;
                round = number;
            }
            Subscription started = search.get().search(request, result -> heard(number, result));
            synchronized (this) {
                if (closed || round != number) started.close();
                else searching = started;
            }
        }

        private void heard(int number, FittingProducts.Result result) {
            synchronized (this) {
                if (closed || round != number) return;
                double other = number == 1 && result.inputs() != null && wish.basis().price() != null
                        ? result.inputs().underlyingPrice().known().map(price -> price.doubleValue() / wish.basis().price().doubleValue()).orElse(1.0) : 1;
                if (Math.abs(other - 1) > SAME_PRICE && !result.currency().equalsIgnoreCase(wish.basis().currency())) {
                    // The search counts in dollars, the plan in euros: it is asked again in its own currency.
                    round = 2;
                    if (searching != null) searching.close();
                    BigDecimal target = times(wish.levels().target(), other), stop = times(wish.levels().stop(), other);
                    desk.environment().worker().execute(() -> begin(2, target, stop));
                    return;
                }
                List<PlanProduct> found = result.all().stream().flatMap(product -> found(wish, product, result.inputs()).stream()).toList();
                if (found.isEmpty() && result.finished()) found = known(wish);
                String message = !result.finished() ? "" : !found.isEmpty() || kept != null ? "" : !result.message().isBlank() ? result.message()
                        : "Zu diesen Kursen gibt es kein passendes Papier.";
                tell(found.isEmpty() && kept == null ? stopgap : found, !result.finished(), message);
            }
        }

        private void tell(List<PlanProduct> products, boolean more, String message) {
            List<PlanProduct> all = new ArrayList<>();
            if (kept != null) all.add(products.stream().filter(kept::same).findFirst().orElse(kept));
            products.stream().filter(product -> kept == null || product.real() && !product.same(kept)).forEach(all::add);
            listener.accept(new Offer(all, share, more, message));
        }

        @Override public synchronized void close() {
            closed = true;
            if (searching != null) searching.close();
        }
    }

    private static ProductFamily[] families(TraderProfile.Product kind) {
        List<ProductFamily> families = switch (kind) {
            case WARRANT -> List.of(ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT);
            case KNOCK_OUT -> List.of(ProductFamily.KNOCK_OUT);
            default -> CERTIFICATES;
        };
        return families.toArray(ProductFamily[]::new);
    }

    private static BigDecimal times(BigDecimal price, double factor) {
        return PlanMarks.price(price.doubleValue() * factor);
    }

    // ---- one product ----

    /** The share itself; empty for an index and while its currency has no rate. */
    public Optional<PlanProduct> share(PlanBasis basis) {
        if (basis.share().isIndex() || basis.price() == null || basis.euros() == null) return Optional.empty();
        String group = ProductType.tariffGroupOf(basis.share().type());
        return Optional.of(new PlanProduct(PlanProduct.Source.SHARE, TraderProfile.Product.SHARE, InstrumentRef.of(basis.share()), basis.share().name(), null, basis.price(),
                basis.currency(), 1, List.of(), PlanOutlook.Piece.share(basis.euros()), fees(basis.listing().exchangeId(), "", group.isEmpty() ? TypicalCosts.SHARE : group)));
    }

    /** What one would look for, worked out for these prices; empty while the share has too short a past for it. */
    private Optional<PlanProduct> typical(Wish wish) {
        PlanBasis basis = wish.basis();
        if (basis.volatility().isEmpty()) return Optional.empty();
        try {
            PriceLevels levels = new PriceLevels(wish.levels().entry(), wish.levels().stop(), wish.levels().target());
            TypicalProducts.Need need = new TypicalProducts.Need(levels, basis.currency().isEmpty() ? TraderProfile.CURRENCY : basis.currency(), basis.today(),
                    basis.until(wish.holdingDays()), basis.volatility().getAsDouble() * SURCHARGE, basis.share().isIndex() ? Double.valueOf(1) : basis.euros(), 0);
            return TypicalProducts.of(wish.kind(), need).flatMap(product -> calculated(wish, product));
        } catch (IllegalArgumentException impossible) {
            return Optional.empty();
        }
    }

    private Optional<PlanProduct> calculated(Wish wish, IdeaProduct product) {
        if (product.euros() == null) return Optional.empty();
        BigDecimal ask = price(product.price()), bid = price(product.price() - product.spread());
        BigDecimal rate = BigDecimal.valueOf(1 / product.euros());
        MarketInputs inputs = inputs(wish.levels().entry(), rate);
        // It is bought with the share at the entry, so that is where it starts from.
        return priced(PlanProduct.Source.CALCULATED, wish.kind(), null, product.terms(), bid, ask, inputs, 1, List.of(), "");
    }

    private Optional<PlanProduct> found(Wish wish, FittingProduct product, MarketInputs inputs) {
        if (inputs == null || product.answer().ask() == null) return Optional.empty();
        List<String> concerns = product.broken().stream().map(ProductRules.Check::text).toList();
        return priced(PlanProduct.Source.FOUND, wish.kind(), product.product(), product.answer().terms(), product.answer().bid(), product.answer().ask(), inputs,
                perUnit(wish.basis(), inputs), concerns, "");
    }

    /** Products on this share somebody has looked at before. Blocking, reads a quote for each. */
    private List<PlanProduct> known(Wish wish) {
        List<PlanProduct> products = new ArrayList<>();
        for (ProductLink link : links.get().on(wish.basis().share())) {
            if (products.size() == KNOWN) break;
            if (link.terms().isEmpty() || !link.type().gainsWhenUnderlyingRises() || kind(link.type()) != wish.kind() || link.ended(wish.basis().today())) continue;
            named(wish.basis(), InstrumentRef.of(link.instrument()), link.terms().get()).ifPresent(products::add);
        }
        return products;
    }

    /**
     * A product somebody has named, with its present quote. Blocking.
     *
     * @param terms as they were read; {@code null} asks what is known about it
     * @return empty when it has no quote now or cannot be worked out
     */
    public Optional<PlanProduct> named(PlanBasis basis, InstrumentRef product, DerivativeTerms terms) {
        if (product.sameInstrument(InstrumentRef.of(basis.share()))) return share(basis);
        DerivativeTerms known = terms != null ? terms : links.get().find(product).terms().orElse(null);
        if (known == null || basis.price() == null || !known.type().gainsWhenUnderlyingRises()) return Optional.empty();
        Listing listing = desk.data().listings(product).stream().findFirst().orElse(null);
        if (listing == null) return Optional.empty();
        QuoteSnapshot quote = desk.data().quote(listing);
        BigDecimal ask = quote.ask().known().or(() -> quote.last().known()).filter(price -> price.signum() > 0).orElse(null);
        if (ask == null) return Optional.empty();
        BigDecimal bid = quote.bid().known().filter(price -> price.signum() > 0).orElse(ask);
        String strike = known.underlyingCurrency();
        double perUnit = basis.share().isIndex() || strike.isBlank() || strike.equalsIgnoreCase(basis.currency()) ? 1
                : basis.euros() == null ? 0 : basis.euros() / PlanBasis.euros(desk, strike).orElse(Double.NaN);
        if (!(perUnit > 0)) return Optional.empty();
        BigDecimal rate = !known.needsFx() ? null : desk.data().fxRate(known.settlementCurrency(), strike).known().orElse(null);
        return priced(PlanProduct.Source.KNOWN, kind(known.type()), product, known, bid, ask, inputs(times(basis.price(), perUnit), rate), perUnit, List.of(), listing.exchangeId());
    }

    /**
     * @param perUnit units of the currency its strike is in for one unit of the plan's currency
     */
    private Optional<PlanProduct> priced(PlanProduct.Source source, TraderProfile.Product kind, InstrumentRef product, DerivativeTerms terms, BigDecimal bid, BigDecimal ask,
                                         MarketInputs inputs, double perUnit, List<String> concerns, String exchangeId) {
        BigDecimal middle = bid == null ? ask : bid.add(ask).divide(BigDecimal.TWO, MathContext.DECIMAL64);
        DerivativeTerms complete = desk.derivatives().complete(terms, middle, inputs);
        Optional<ProductCurve> curve = desk.derivatives().curve(complete, bid, ask, inputs, new ArrayList<>());
        String currency = complete.settlementCurrency().isBlank() ? TraderProfile.CURRENCY : complete.settlementCurrency();
        Optional<Double> euros = PlanBasis.euros(desk, currency);
        if (curve.isEmpty() || euros.isEmpty()) return Optional.empty();
        ProductCurve worth = curve.get();
        double leverage = worth.price() <= 0 ? 0 : (worth.worth(worth.start() * 1.005, 0) - worth.worth(worth.start() * 0.995, 0)) / worth.price() * 100;
        return Optional.of(new PlanProduct(source, kind, product, PlanProduct.name(complete), complete, ask, currency, leverage, concerns,
                PlanOutlook.Piece.product(worth, perUnit, euros.get()), fees(exchangeId, complete.issuer(), complete.type().tariffGroup())));
    }

    static TraderProfile.Product kind(ProductType type) {
        return switch (type) {
            case CLASSIC_CALL, CLASSIC_PUT, DISCOUNT_CALL, DISCOUNT_PUT -> TraderProfile.Product.WARRANT;
            case TURBO_LONG, TURBO_SHORT -> TraderProfile.Product.KNOCK_OUT;
            case UNDERLYING -> TraderProfile.Product.SHARE;
            default -> TraderProfile.Product.CERTIFICATE;
        };
    }

    /** The share's price now in the search next to the plan's own: the difference is the currency. */
    private static double perUnit(PlanBasis basis, MarketInputs inputs) {
        double searched = inputs.underlyingPrice().known().map(BigDecimal::doubleValue).orElse(0.0);
        return basis.price() == null || searched <= 0 ? 1 : searched / basis.price().doubleValue();
    }

    private MarketInputs inputs(BigDecimal share, BigDecimal rate) {
        Instant now = desk.environment().clock().instant();
        return new MarketInputs(Sourced.of(share, now, "", DataQuality.MODEL), null, null, rate == null ? null : Sourced.of(rate, now, "", DataQuality.MODEL), now);
    }

    private PlanOutlook.Fees fees(String exchangeId, String issuer, String group) {
        Instant now = desk.environment().clock().instant();
        return (side, pieces, volume) -> TypicalCosts.fee(desk.costs(), exchangeId, issuer, group, side, pieces, volume, now);
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(4, java.math.RoundingMode.HALF_UP);
    }
}
