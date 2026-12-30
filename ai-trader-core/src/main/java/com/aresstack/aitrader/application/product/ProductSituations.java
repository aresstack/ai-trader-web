package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.SheetUnderlyings;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Tells how products stand, from their quotes, the price of what moves them and the exchange rate. The one
 * calculation for every window, notice, alarm and advisor; take it from {@code ResearchServices}.
 *
 * <p>Whoever shows a product uses {@link #follow}. {@link #now} is for callers that may wait and need one answer.
 */
public final class ProductSituations {
    /** Finding out what moves a product takes seconds when a page has to be read. */
    private static final Duration PATIENCE = Duration.ofSeconds(30);
    /** Quotes of a product and its underlying arrive one after the other; both belong into the first answer. */
    private static final Duration TOGETHER = Duration.ofMillis(100);
    private static final Duration PACE = Duration.ofSeconds(1);
    /** An older price of the underlying does not explain the price an issuer makes now. */
    private static final Duration CURRENT = Duration.ofMinutes(15);
    private static final Duration ELSEWHERE_LASTS = Duration.ofMinutes(1);
    private static final Sourced<BigDecimal> NO_PRICE = Sourced.unavailable("", "Kein Kurs.");

    private final ProductLinks links;
    private final TradingData data;
    private final DerivativeAnalysis derivatives;
    private final MarketDataAggregation markets;
    private final ListingPreference venues;
    private final TradingEnvironment environment;
    private final Map<String, Elsewhere> elsewhere = new ConcurrentHashMap<>();

    /**
     * @param markets finds a price of the underlying at another venue while its own is closed or delayed
     * @param venues  chooses the venue a product is quoted at
     */
    public ProductSituations(ProductLinks links, TradingData data, DerivativeAnalysis derivatives, MarketDataAggregation markets,
                             ListingPreference venues, TradingEnvironment environment) {
        this.links = Objects.requireNonNull(links, "links");
        this.data = Objects.requireNonNull(data, "data");
        this.derivatives = Objects.requireNonNull(derivatives, "derivatives");
        this.markets = Objects.requireNonNull(markets, "markets");
        this.venues = Objects.requireNonNull(venues, "venues");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    /** How the user's own holding of a product stands, or one piece bought now when there is none. Blocks. */
    public ProductSituation now(Instrument product) {
        return now(product, holding(product).orElse(null));
    }

    /**
     * How a product stands for a holding of any size. Blocks.
     *
     * @param holding null for one piece bought now
     */
    public ProductSituation now(Instrument product, Holding holding) {
        ProductLink link = links.await(product, PATIENCE);
        if (!link.known()) return situation(link, holding, null, null);
        return situation(link, holding, venue(link).map(data::quote).orElse(null), link.listing().map(data::quote).orElse(null));
    }

    /**
     * Tells how the user's own holding of a product stands, or one piece bought now when there is none: at once what
     * is known, then after changes of prices, terms or the depot, at most once a second. Never waits.
     *
     * @param listener called on a background thread, for a share too: its link says that it is no product
     */
    public Subscription follow(Instrument product, Consumer<ProductSituation> listener) {
        Following following = new Following(product, listener);
        environment.worker().execute(following::start);
        return following;
    }

    /** What the user holds of a security, as far as the depot is known. Never waits. */
    public Optional<Holding> holding(Instrument security) {
        return data.account().positions().stream()
                .filter(position -> position.instrumentId().equalsIgnoreCase(security.id()) || !security.isin().isEmpty() && position.instrumentId().equalsIgnoreCase(security.isin()))
                .findFirst().flatMap(Holding::of);
    }

    // ── One situation ───────────────────────────────────────────

    /** The quotes may be null. Waits for a rate and, when the underlying's own venue sleeps, for the others. */
    private ProductSituation situation(ProductLink link, Holding holding, QuoteSnapshot product, QuoteSnapshot underlying) {
        LocalDate today = LocalDate.now(environment.clock());
        BigDecimal ask = product == null ? null : price(product.ask()).orElse(null);
        BigDecimal bid = product == null ? null : price(product.bid()).or(() -> ask == null ? price(product.last()) : Optional.empty()).orElse(null);
        DerivativeTerms terms = link.terms().orElse(null);
        if (!link.known() || terms == null) return new ProductSituation(link, holding, new Prices(bid, ask, null, null), null, unknown(link), today);

        Sourced<BigDecimal> moving = underlying(link, terms, underlying);
        Prices prices = new Prices(bid, ask, price(moving).orElse(null), oldest(product, moving));
        if (link.ended(today)) return new ProductSituation(link, holding, prices, null, "Das Papier ist ausgelaufen.", today);
        if (bid == null && ask == null) return new ProductSituation(link, holding, prices, null, "Für das Papier gibt es gerade keinen Kurs.", today);
        if (prices.underlying() == null) return new ProductSituation(link, holding, prices, null, "Für " + link.subject().name() + " gibt es gerade keinen Kurs.", today);

        Sourced<BigDecimal> rate = terms.needsFx() ? data.fxRate(terms.settlementCurrency(), terms.underlyingCurrency()) : null;
        if (rate != null && !rate.available()) {
            return new ProductSituation(link, holding, prices, null, "Der Wechselkurs für " + terms.underlyingCurrency() + " fehlt gerade.", today);
        }
        MarketInputs inputs = new MarketInputs(moving, null, null, rate, environment.clock().instant());
        BigDecimal middle = bid == null ? ask : ask == null ? bid : bid.add(ask).divide(BigDecimal.TWO, MathContext.DECIMAL64);
        List<Finding> findings = new ArrayList<>();
        ProductCurve curve = derivatives.curve(derivatives.complete(terms, middle, inputs), bid, ask, inputs, findings).orElse(null);
        String gap = curve != null ? "" : findings.stream().filter(finding -> finding.severity() == Finding.Severity.BLOCKING).map(Finding::message)
                .findFirst().orElse("Das Papier lässt sich nicht berechnen.");
        return new ProductSituation(link, holding, prices, curve, gap, today);
    }

    private static String unknown(ProductLink link) {
        return switch (link.state()) {
            case ITSELF -> "Das Papier hat keinen Basiswert.";
            case SEARCHING -> "Der Basiswert wird noch gesucht.";
            case AMBIGUOUS -> "Mehrere Basiswerte kommen in Frage.";
            case UNKNOWN -> "Der Basiswert ist nicht bekannt.";
            case KNOWN -> "Die Bedingungen des Papiers sind noch nicht bekannt.";
        };
    }

    private Optional<Listing> venue(ProductLink link) {
        return venues.choose(link.instrument(), data.listings(InstrumentRef.of(link.instrument())));
    }

    private static Optional<BigDecimal> price(Sourced<BigDecimal> value) {
        return value.known().filter(price -> price.signum() > 0);
    }

    private static Instant oldest(QuoteSnapshot product, Sourced<BigDecimal> underlying) {
        Instant own = product == null ? null : product.bid().available() ? product.bid().asOf() : product.last().asOf();
        return own == null ? underlying.asOf() : underlying.asOf() == null || own.isBefore(underlying.asOf()) ? own : underlying.asOf();
    }

    // ── Price of the underlying ─────────────────────────────────

    /**
     * The price of the underlying in the currency of the strike. An issuer in Germany follows the German venues in
     * the morning while the last price of a share from New York is that of the evening before.
     */
    private Sourced<BigDecimal> underlying(ProductLink link, DerivativeTerms terms, QuoteSnapshot quote) {
        String currency = link.subject().isIndex() ? "" : terms.underlyingCurrency();
        Sourced<BigDecimal> home = quote == null ? NO_PRICE : converted(freshest(quote), quote.listing().currency(), currency);
        if (home.quality().fresh() && home.quality() != DataQuality.DELAYED && !old(home)) return home;
        String key = link.subject().id() + "|" + currency;
        Sourced<BigDecimal> other = elsewhere.computeIfAbsent(key, ignored -> new Elsewhere()).price(link, currency);
        return other.available() ? other : home;
    }

    /** The last trade, or the middle of the quotes when that one is older. */
    private Sourced<BigDecimal> freshest(QuoteSnapshot quote) {
        Sourced<BigDecimal> last = quote.last();
        if (price(quote.bid()).isEmpty() || price(quote.ask()).isEmpty()) return last;
        Sourced<BigDecimal> middle = quote.bid().map(bid -> bid.add(quote.ask().value()).divide(BigDecimal.TWO, MathContext.DECIMAL64));
        return price(last).isEmpty() || old(last) && !old(middle) ? middle : last;
    }

    private boolean old(Sourced<BigDecimal> price) {
        return price.asOf() != null && Duration.between(price.asOf(), environment.clock().instant()).compareTo(CURRENT) > 0;
    }

    private Sourced<BigDecimal> converted(Sourced<BigDecimal> price, String from, String to) {
        if (!price.available() || from.isBlank() || to.isBlank() || from.equalsIgnoreCase(to)) return price;
        Sourced<BigDecimal> rate = data.fxRate(from, to);
        return rate.available() ? price.map(value -> value.multiply(rate.value(), MathContext.DECIMAL64)) : NO_PRICE;
    }

    /** What the other venues of an underlying say; asked at most once a minute, whoever wants to know. */
    private final class Elsewhere {
        private Sourced<BigDecimal> price = NO_PRICE;
        private Instant readAt = Instant.MIN;

        synchronized Sourced<BigDecimal> price(ProductLink link, String currency) {
            Instant now = environment.clock().instant();
            if (readAt.isAfter(now.minus(ELSEWHERE_LASTS))) return price;
            InstrumentRef subject = InstrumentRef.of(link.subject());
            UnderlyingRequest request = UnderlyingRequest.of(SheetUnderlyings.idOf(subject), subject)
                    .in(currency, link.listing().map(Listing::exchangeId).orElse("")).withProducts(List.of(InstrumentRef.of(link.instrument())));
            price = markets.consolidate(request).price(PriceUse.ANALYSIS);
            readAt = now;
            return price;
        }
    }

    // ── Following ───────────────────────────────────────────────

    private final class Following implements Subscription {
        private final InstrumentRef asked;
        private final Instrument product;
        private final Consumer<ProductSituation> listener;
        private final AtomicBoolean waiting = new AtomicBoolean();
        private final Object telling = new Object();
        private final List<Subscription> watches = new ArrayList<>();
        private Subscription ownQuotes;
        private Subscription underlyingQuotes;
        private Listing followed;
        private volatile ProductLink link;
        private volatile QuoteSnapshot own;
        private volatile QuoteSnapshot underlying;
        private volatile Instant told = Instant.EPOCH;
        private volatile boolean closed;

        Following(Instrument product, Consumer<ProductSituation> listener) {
            this.product = Objects.requireNonNull(product, "product");
            this.listener = Objects.requireNonNull(listener, "listener");
            this.asked = InstrumentRef.of(product);
        }

        void start() {
            synchronized (this) {
                if (closed) return;
                watches.add(links.onChange(changed -> {
                    if (!InstrumentRef.of(changed.instrument()).sameInstrument(asked)) return;
                    link = changed;
                    environment.worker().execute(this::connect);
                }));
                watches.add(data.followAccount(state -> due()));
            }
            link = links.focus(product);
            tell();
            connect();
        }

        /** Follows the quotes the link leads to. Opening a stream may block, so never on a caller's thread. */
        private synchronized void connect() {
            ProductLink now = link;
            if (closed) return;
            if (now.known()) {
                if (ownQuotes == null) {
                    ownQuotes = venue(now).map(venue -> data.followQuote(venue, quote -> {
                        own = quote;
                        due();
                    }, failure -> { })).orElse(null);
                }
                Listing venue = now.listing().orElse(null);
                if (!Objects.equals(venue, followed)) {
                    end(underlyingQuotes);
                    underlying = null;
                    followed = venue;
                    underlyingQuotes = venue == null ? null : data.followQuote(venue, quote -> {
                        if (!quote.listing().equals(followed)) return;
                        underlying = quote;
                        due();
                    }, failure -> { });
                }
            }
            due();
        }

        /** Something has changed: tells it soon, but not more often than anybody can read. */
        private void due() {
            if (closed || link == null || !waiting.compareAndSet(false, true)) return;
            Duration pause = PACE.minus(Duration.between(told, environment.clock().instant()));
            CompletableFuture.delayedExecutor(Math.max(TOGETHER.toMillis(), Math.min(PACE.toMillis(), pause.toMillis())), TimeUnit.MILLISECONDS, environment.worker())
                    .execute(this::tell);
        }

        private void tell() {
            synchronized (telling) {
                waiting.set(false);
                if (closed) return;
                told = environment.clock().instant();
                ProductSituation situation = situation(link, holding(product).orElse(null), own, underlying);
                if (!closed) listener.accept(situation);
            }
        }

        /** Returns at once; the streams are closed in the background. */
        @Override public void close() {
            closed = true;
            try {
                environment.worker().execute(this::release);
            } catch (RejectedExecutionException programEnds) {
                // The streams end with the connection.
            }
        }

        private synchronized void release() {
            watches.forEach(ProductSituations::end);
            watches.clear();
            end(ownQuotes);
            end(underlyingQuotes);
            ownQuotes = null;
            underlyingQuotes = null;
        }
    }

    private static void end(Subscription subscription) {
        if (subscription == null) return;
        try {
            subscription.close();
        } catch (RuntimeException ignored) {
            // Nothing more arrives either way.
        }
    }
}
