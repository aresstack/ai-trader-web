package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** A market of four invented securities, one of them a warrant, for the tests of the advisors' tools. */
final class SmallMarket {
    static final Instrument CAR = instrument("DE0000000085", "DEMO85", "Demo Auto AG", "Aktie", "EUR");
    static final Instrument CHIP = instrument("US0000000010", "DEMO10", "Demo Chip Corp", "Aktie", "USD");
    static final Instrument INDEX = instrument("DE0000000093", "DEMO93", "Demo Index", "Index", "PKT");
    static final Instrument WARRANT = instrument("DE000DEMO018", "DEMO01", "Call Demo Chip 140 12/26", "Optionsschein", "EUR");

    private final Instant now;
    private final Map<String, Instrument> instruments = new LinkedHashMap<>();
    private final Map<String, List<Listing>> listings = new LinkedHashMap<>();
    private final Map<String, MarketDataSnapshot> prices = new LinkedHashMap<>();
    private final Map<String, MarketDepthUpdate> books = new LinkedHashMap<>();
    private final Map<String, ProductLink> products = new LinkedHashMap<>();
    /** Thrown by every request while it is set. */
    RuntimeException offline;
    /** Holds back the prices that are not known until it is counted down. */
    CountDownLatch slow;

    SmallMarket(Instant now) {
        this.now = now;
        for (Instrument instrument : List.of(CAR, CHIP, INDEX, WARRANT)) add(instrument);
    }

    static Instrument instrument(String isin, String wkn, String name, String type, String currency) {
        return new Instrument(isin, name, "", currency, isin, wkn, BigDecimal.ONE, List.of(), "", type, "");
    }

    void add(Instrument instrument) {
        instruments.put(instrument.id(), instrument);
    }

    void listed(Instrument instrument, String exchange, String venue, String currency) {
        listings.computeIfAbsent(instrument.id(), id -> new ArrayList<>())
                .add(new Listing(new ListingId(instrument.id() + "@" + exchange), instrument.id(), exchange, venue, currency, BigDecimal.ONE));
    }

    private Listing venue(Instrument instrument, String exchange) {
        return listings.get(instrument.id()).stream().filter(one -> one.exchangeId().equals(exchange)).findFirst().orElseThrow();
    }

    /** Bid and ask with so many pieces on each side, from a while ago; the last trade was at the ask. */
    void quoted(Instrument instrument, String exchange, String bid, String ask, int pieces, Duration ago) {
        Listing listing = venue(instrument, exchange);
        Instant time = now.minus(ago);
        prices.put(listing.id().value(), new MarketDataSnapshot(listing, "realtime", at(ask, time),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(bid), BigDecimal.valueOf(pieces), time)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(ask), BigDecimal.valueOf(pieces), time)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now));
    }

    /** An order book; every line is "price pieces", the best one first. */
    void book(Instrument instrument, String exchange, List<String> bids, List<String> asks) {
        books.put(venue(instrument, exchange).id().value(), new MarketDepthUpdate.Snapshot(lines(BookSide.BID, bids), lines(BookSide.ASK, asks), "realtime", now));
    }

    private static List<BookEntry> lines(BookSide side, List<String> lines) {
        return lines.stream().map(line -> line.split(" ")).map(line -> BookEntry.priced(side, new BigDecimal(line[0]), new BigDecimal(line[1]))).toList();
    }

    void priced(Instrument instrument, String exchange, String last, String before, String bid, String ask) {
        Listing listing = venue(instrument, exchange);
        Instant time = now.minusSeconds(60);
        prices.put(listing.id().value(), new MarketDataSnapshot(listing, "realtime", at(last, time), at(bid, time), at(ask, time),
                Optional.of(new BigDecimal(before)), Optional.empty(), Optional.of(new BigDecimal("52.50")), Optional.of(new BigDecimal("49.50")),
                Optional.of(new BigDecimal("1234567")), now));
    }

    private static Optional<MarketDataSnapshot.Quote> at(String price, Instant time) {
        return Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.TEN, time));
    }

    /** The warrant is a call on the chip maker: ten for one share, strike 140 dollars, until December. */
    ProductLink callOnChips() {
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.of(WARRANT), ProductType.CLASSIC_CALL, Optional.empty(), "USD", "EUR", new BigDecimal("140"),
                null, null, new BigDecimal("0.1"), LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 18), null, false, false, "Demo Bank", Set.of(), "Demo", now);
        ProductLink link = new ProductLink(WARRANT, ProductLink.State.KNOWN, Optional.of(CHIP), Optional.empty(), List.of(), Optional.of(terms), Optional.empty(), false,
                Optional.of(now));
        products.put(WARRANT.id(), link);
        return link;
    }

    /**
     * How the warrant stands while the share costs 130 dollars: bid 1.19, ask 1.21. A dollar more of the share is worth
     * 5 cents, a day that passes costs 0.2 cents.
     */
    ProductSituation callNow(LocalDate today) {
        ProductLink link = callOnChips();
        DerivativeTerms terms = link.terms().orElseThrow();
        ProductCurve curve = new ProductCurve() {
            @Override public DerivativeTerms terms() { return terms; }
            @Override public double start() { return 130; }
            @Override public double price() { return 1.20; }
            @Override public double spread() { return 0.02; }
            @Override public OptionalInt days() { return OptionalInt.of((int) ChronoUnit.DAYS.between(today, terms.valuationDate())); }
            @Override public OptionalDouble volatility() { return OptionalDouble.of(0.4); }
            @Override public boolean volatilityFitted() { return true; }
            @Override public double worth(double underlying, int day, double volatilityShift, boolean touched) {
                return Math.max(0, 1.20 + 0.05 * (underlying - 130) - 0.002 * day);
            }
        };
        return new ProductSituation(link, null, new ProductSituation.Prices(new BigDecimal("1.19"), new BigDecimal("1.21"), new BigDecimal("130"), now), curve, "", today);
    }

    /** One dollar is 80 cents. */
    static CurrencyRates rates() {
        return new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) {
                if (from.equals(to)) return CurrencyRates.none().rate(from, to);
                String pair = from + to;
                String value = pair.equals("USDEUR") ? "0.8" : pair.equals("EURUSD") ? "1.25" : null;
                return value == null ? Optional.empty() : Optional.of(new ExchangeRate(from, to, new BigDecimal(value), ExchangeRate.Kind.REFERENCE, null, null, "Test", DataQuality.FIXTURE));
            }

            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
            @Override public String missing(String from, String to) { return "Kein Umrechnungskurs von " + from + " in " + to + "."; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
    }

    // ── What the tools are given ───────────────────────────────

    NamedSecurities securities() {
        return new NamedSecurities(overview(), new SecurityLookup(List.of(() -> List.of(new SecurityLookup.Security(CAR.isin(), CAR.wkn(), "", CAR.name()))), null));
    }

    ListingPreference preference() {
        return ListingPreference.exchange("FRA");
    }

    MarketOverview overview() {
        InstrumentSearchPort search = query -> {
            if (offline != null) throw offline;
            String asked = query.toLowerCase(Locale.ROOT);
            return instruments.values().stream().filter(instrument -> instrument.isin().equalsIgnoreCase(query) || instrument.wkn().equalsIgnoreCase(query)
                    || instrument.name().toLowerCase(Locale.ROOT).startsWith(asked)).toList();
        };
        return new MarketOverview(search, instrument -> {
            if (offline != null) throw offline;
            return listings.getOrDefault(instrument.id(), List.of());
        }, new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override public Subscription subscribe(Listing listing, HistoryRequest request, Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                throw new UnsupportedOperationException();
            }
        }, new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) {
                MarketDataSnapshot price = prices.get(listing.id().value());
                if (price == null && slow != null) await(slow);
                if (price == null) throw new IllegalStateException("Kein Kurs.");
                return price;
            }

            /** The price comes at once and does not change; a slow venue sends nothing. */
            @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                MarketDataSnapshot price = prices.get(listing.id().value());
                if (price != null) onSnapshot.accept(price);
                else if (slow == null) onError.accept(new IllegalStateException("Kein Kurs."));
                return () -> { };
            }

            @Override public Subscription subscribeDepth(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate, Consumer<Throwable> onError) {
                onUpdate.accept(books.getOrDefault(listing.id().value(), new MarketDepthUpdate.NotProvided("realtime", now)));
                return () -> { };
            }
        }, List::of);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    ProductLinks links() {
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) {
                return products.getOrDefault(instrument.id(), ProductLink.itself(instrument));
            }

            @Override public List<ProductLink> on(Instrument underlying) {
                return products.values().stream().filter(link -> link.underlying().map(Instrument::id).filter(underlying.id()::equals).isPresent()).toList();
            }

            @Override public Subscription onChange(Consumer<ProductLink> listener) {
                return () -> { };
            }

            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) {
            }

            @Override public void choose(Instrument product, Instrument underlying) {
            }
        };
    }
}
