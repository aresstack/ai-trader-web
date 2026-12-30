package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.SheetUnderlyings;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataAggregation;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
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
    /** Whoever looks at a product sees something by then; when the prices take longer, what is known without them. */
    private static final Duration SOON = Duration.ofMillis(400);
    private static final Duration LATE = Duration.ofSeconds(5);
    /** A venue that could not be found, because the connection was not there yet, is looked for again. */
    private static final Duration AGAIN = Duration.ofSeconds(10);
    /** An older price of the underlying does not explain the price an issuer makes now. */
    private static final Duration CURRENT = Duration.ofMinutes(15);
    private static final Duration ELSEWHERE_LASTS = Duration.ofMinutes(1);
    private static final Sourced<BigDecimal> NO_PRICE = Sourced.unavailable("", "Kein Kurs.");

    private final ProductLinks links;
    private final Holdings holdings;
    private final TradingData data;
    private final DerivativeAnalysis derivatives;
    private final MarketDataAggregation markets;
    private final ListingPreference venues;
    private final TradingEnvironment environment;
    private final Duration late;
    private final Map<String, Elsewhere> elsewhere = new ConcurrentHashMap<>();
    private final ProductLog log = new ProductLog();

    /**
     * @param markets finds a price of the underlying at another venue while its own is closed or delayed
     * @param venues  chooses the venue a product is quoted at
     */
    public ProductSituations(ProductLinks links, Holdings holdings, TradingData data, DerivativeAnalysis derivatives,
                             MarketDataAggregation markets, ListingPreference venues, TradingEnvironment environment) {
        this(links, holdings, data, derivatives, markets, venues, environment, LATE);
    }

    /** @param late a quote that has not arrived by then is missing */
    ProductSituations(ProductLinks links, Holdings holdings, TradingData data, DerivativeAnalysis derivatives,
                      MarketDataAggregation markets, ListingPreference venues, TradingEnvironment environment, Duration late) {
        this.links = Objects.requireNonNull(links, "links");
        this.holdings = Objects.requireNonNull(holdings, "holdings");
        this.data = Objects.requireNonNull(data, "data");
        this.derivatives = Objects.requireNonNull(derivatives, "derivatives");
        this.markets = Objects.requireNonNull(markets, "markets");
        this.venues = Objects.requireNonNull(venues, "venues");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.late = Objects.requireNonNull(late, "late");
    }

    /** How the user's own holding of a product stands, or one piece bought now when there is none. Blocks. */
    public ProductSituation now(Instrument product) {
        return now(product, holdings.of(product).orElse(null));
    }

    /**
     * How a product stands for a holding of any size. Blocks.
     *
     * @param holding null for one piece bought now
     */
    public ProductSituation now(Instrument product, Holding holding) {
        ProductLink link = links.await(product, PATIENCE);
        if (!quoted(link)) return situation(link, holding, null, null);
        return situation(link, holding, venue(link).map(data::quote).orElse(null), link.listing().map(data::quote).orElse(null));
    }

    /**
     * Tells how the user's own holding of a product stands, or one piece bought now when there is none: as soon as its
     * prices are there, and before that what is known without them when they take longer. Then after changes of prices,
     * terms or the depot, at most once a second. Never waits.
     *
     * @param listener called on a background thread, for a share too: its link says that it is no product
     */
    public Subscription follow(Instrument product, Consumer<ProductSituation> listener) {
        Following following = new Following(product, listener);
        environment.worker().execute(following::start);
        return following;
    }

    /** The venue a product is quoted at, the one the user prefers. Blocks. */
    public Optional<Listing> venue(ProductLink link) {
        return venues.choose(link.instrument(), data.listings(InstrumentRef.of(link.instrument())));
    }

    // ── One situation ───────────────────────────────────────────

    private LocalDate today() {
        return LocalDate.now(environment.clock());
    }

    /** Whether there are prices to be had. */
    private boolean quoted(ProductLink link) {
        return link.known() && !link.ended(today());
    }

    /** The quotes may be null. Waits for a rate and, when the underlying's own venue sleeps, for the others. */
    private ProductSituation situation(ProductLink link, Holding holding, QuoteSnapshot product, QuoteSnapshot underlying) {
        LocalDate today = today();
        BigDecimal ask = product == null ? null : price(product.ask()).orElse(null);
        BigDecimal bid = product == null ? null : price(product.bid()).or(() -> ask == null ? price(product.last()) : Optional.empty()).orElse(null);
        DerivativeTerms terms = link.terms().orElse(null);
        if (!link.known() || terms == null) return new ProductSituation(link, holding, new Prices(bid, ask, null, null), null, unknown(link), today);
        if (link.ended(today)) return new ProductSituation(link, holding, new Prices(bid, ask, null, null), null, "Das Papier ist ausgelaufen.", today);

        Sourced<BigDecimal> moving = underlying(link, terms, underlying);
        Prices prices = new Prices(bid, ask, price(moving).orElse(null), oldest(product, moving));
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
        // A window that remembers a venue may not know its currency.
        String stated = link.listing().map(Listing::currency).filter(code -> !code.isBlank()).orElse(quote == null ? "" : quote.listing().currency());
        Sourced<BigDecimal> home = quote == null ? NO_PRICE : converted(freshest(quote), stated, currency);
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
            long begun = System.nanoTime();
            InstrumentRef subject = InstrumentRef.of(link.subject());
            String home = link.listing().map(Listing::exchangeId).orElse("");
            price = markets.consolidate(UnderlyingRequest.of(SheetUnderlyings.idOf(subject), subject).in(currency, home)).price(PriceUse.ANALYSIS);
            // The page of the product names a price as well, but reading it takes many seconds: only where no venue knows any.
            if (!price.available()) {
                price = markets.consolidate(UnderlyingRequest.of(SheetUnderlyings.idOf(subject), null).in(currency, home)
                        .withProducts(List.of(InstrumentRef.of(link.instrument())))).price(PriceUse.ANALYSIS);
            }
            readAt = now;
            log.elsewhere(link.subject(), price, since(begun));
            return price;
        }
    }

    // ── Following ───────────────────────────────────────────────

    private final class Following implements Subscription {
        private final InstrumentRef asked;
        private final Instrument product;
        private final Consumer<ProductSituation> listener;
        private final AtomicBoolean waiting = new AtomicBoolean();
        private final long begun = System.nanoTime();
        /** One answer is worked out at a time, which may mean waiting for other venues. */
        private final Object answering = new Object();
        /** The listener hears one thing after the other. */
        private final Object telling = new Object();
        private final List<Subscription> watches = new ArrayList<>();
        private Subscription ownQuotes;
        private Subscription underlyingQuotes;
        private ListingId followed;
        private Instant soughtAt = Instant.MIN;
        private volatile ProductLink link;
        private volatile QuoteSnapshot own;
        private volatile QuoteSnapshot underlying;
        /** No venue of the product is known, so nothing comes from there. */
        private volatile boolean nowhere;
        /** The quotes had their time; what is still missing is told as missing. */
        private volatile boolean waitedEnough;
        /** Counts how often quotes were waited for. */
        private volatile int round;
        private volatile Instant told = Instant.EPOCH;
        private volatile boolean closed;
        /** The link the last full answer was about. */
        private volatile ProductLink answered;

        Following(Instrument product, Consumer<ProductSituation> listener) {
            this.product = Objects.requireNonNull(product, "product");
            this.listener = Objects.requireNonNull(listener, "listener");
            this.asked = InstrumentRef.of(product);
        }

        void start() {
            synchronized (this) {
                if (closed) return;
                watches.add(links.onChange(changed -> {
                    if (InstrumentRef.of(changed.instrument()).sameInstrument(asked)) environment.worker().execute(this::connect);
                }));
                watches.add(holdings.onChange(this::due));
            }
            links.focus(product);
            connect();
        }

        /** Follows the quotes the link leads to. Opening a stream may block, so never on a caller's thread. */
        private synchronized void connect() {
            if (closed) return;
            ProductLink now = links.find(product);
            link = now;
            if (quoted(now)) {
                Listing venue = now.listing().orElse(null);
                boolean another = !Objects.equals(venue == null ? null : venue.id(), followed);
                if (another || ownQuotes == null) expectQuotes();
                // The venue of the underlying is known; that of the product has to be looked up first.
                if (another) {
                    end(underlyingQuotes);
                    underlying = null;
                    followed = venue == null ? null : venue.id();
                    underlyingQuotes = venue == null ? null : data.followQuote(venue, quote -> {
                        if (!quote.listing().id().equals(followed)) return;
                        underlying = quote;
                        due();
                    }, failure -> { });
                }
                if (ownQuotes == null) {
                    soughtAt = environment.clock().instant();
                    ownQuotes = venue(now).map(found -> data.followQuote(found, quote -> {
                        own = quote;
                        due();
                    }, failure -> { })).orElse(null);
                    nowhere = ownQuotes == null;
                }
            }
            due();
        }

        /** Both quotes usually arrive within a second. Until they have had their time nothing is told as missing. */
        private void expectQuotes() {
            int current = ++round;
            waitedEnough = false;
            after(SOON, () -> announce(current));
            after(late, () -> {
                if (current != round) return;
                waitedEnough = true;
                due();
            });
        }

        /** Whether a quote the link leads to is still on its way. */
        private boolean awaited(ProductLink now) {
            return !waitedEnough && quoted(now) && (own == null && !nowhere || now.listing().isPresent() && behind(now) == null);
        }

        /** The last quote of what is behind the product now; a link that has just changed may lead to another venue. */
        private QuoteSnapshot behind(ProductLink now) {
            QuoteSnapshot quote = underlying;
            return quote != null && now.listing().filter(venue -> venue.id().equals(quote.listing().id())).isPresent() ? quote : null;
        }

        /** Something has changed: tells it soon, but new prices not more often than anybody can read. */
        private void due() {
            ProductLink now = link;
            if (closed || now == null || awaited(now) || !waiting.compareAndSet(false, true)) return;
            Duration pause = now.equals(answered) ? PACE.minus(Duration.between(told, environment.clock().instant())) : TOGETHER;
            after(Duration.ofMillis(Math.max(TOGETHER.toMillis(), Math.min(PACE.toMillis(), pause.toMillis()))), this::tell);
        }

        private void after(Duration pause, Runnable next) {
            CompletableFuture.delayedExecutor(pause.toMillis(), TimeUnit.MILLISECONDS, environment.worker()).execute(next);
        }

        private void tell() {
            synchronized (answering) {
                waiting.set(false);
                ProductLink now = link;
                if (closed || awaited(now)) return;
                told = environment.clock().instant();
                ProductSituation situation = situation(now, holdings.of(product).orElse(null), own, behind(now));
                boolean first = answered == null;
                synchronized (telling) {
                    // While other venues were asked the link may have changed; what is behind it now is told next.
                    if (closed || now != link) return;
                    answered = now;
                    listener.accept(situation);
                }
                log.valued(situation, first ? since(begun) : null);
            }
            if (nowhere) environment.worker().execute(this::seek);
        }

        /** The prices take longer than usual, or another venue has to be asked: what is known without them is told already. */
        private void announce(int current) {
            ProductLink now = link;
            synchronized (telling) {
                if (closed || current != round || !quoted(now) || now.equals(answered)) return;
                listener.accept(ProductSituation.loading(now, holdings.of(product).orElse(null), today()));
            }
        }

        /** Looks again for the venue of the product, at most every few seconds. */
        private synchronized void seek() {
            if (ownQuotes == null && soughtAt.isBefore(environment.clock().instant().minus(AGAIN))) connect();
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

    private static Duration since(long begun) {
        return Duration.ofNanos(System.nanoTime() - begun);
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
