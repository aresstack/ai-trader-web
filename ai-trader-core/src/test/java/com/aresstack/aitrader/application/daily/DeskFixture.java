package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.news.InventedNews;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * An invented broker around Tuesday, 3 March 2026, behind the services a report reads: prices, a depot and a list, all set
 * by hand. A test takes away or breaks what it is about.
 */
final class DeskFixture implements DailyHistory {
    static final LocalDate TUESDAY = DailyFixtures.TUESDAY, MONDAY = DailyFixtures.MONDAY, FRIDAY = MONDAY.minusDays(3), THURSDAY = MONDAY.minusDays(4);
    static final Instrument CHIP = share("US000DEMO111", "Demo Chip Corp", "DMC", "USD"), CAR = share("DE000DEMO042", "Demo Autobau AG", "DMA", "EUR");
    static final Instrument CALL = new Instrument("I-W1", "DEMO Call 100 19.06.26", "", "EUR", "DE000DEMOW11", "", BigDecimal.ONE, List.of(), "", "Optionsschein");

    final Map<String, DailySeries> series = new ConcurrentHashMap<>();
    /** By the id of the listing. */
    final Map<String, MarketDataSnapshot> quotes = new ConcurrentHashMap<>();
    final Map<String, List<Candle>> candles = new ConcurrentHashMap<>();
    final Map<String, Instrument> instruments = new ConcurrentHashMap<>();
    final Map<String, List<Listing>> listings = new ConcurrentHashMap<>();
    final Map<String, ProductLink> links = new ConcurrentHashMap<>();
    final Map<String, ExchangeRate> rates = new ConcurrentHashMap<>();
    final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    final ResearchServices services = new ResearchServices();
    List<Holdings.Held> held = new ArrayList<>();
    List<WatchlistEntry> watched = new ArrayList<>();
    final InventedNews news = new InventedNews();
    DailyDesk.Early early = DailyDesk.Early.none();
    MarketMap companies;
    boolean practising;
    boolean connected = true;
    volatile boolean depotRead = true;
    /** Told when the depot has changed; null while nobody waits for it. */
    volatile Runnable depotReader;

    DeskFixture() {
        services.provide(DailyHistory.class, this);
        services.provide(SecurityNews.class, news);
        services.provide(Holdings.class, new Holdings() {
            @Override public List<Held> all() { return List.copyOf(held); }
            @Override public Optional<String> account() { return depotRead ? Optional.of("DEMO") : Optional.empty(); }
            @Override public Subscription onChange(Runnable listener) {
                depotReader = listener;
                return () -> { };
            }
        });
        services.provide(ProductLinks.class, new Links());
        services.provide(CurrencyRates.class, new Rates());
    }

    static Instrument share(String isin, String name, String symbol, String currency) {
        return new Instrument("I-" + isin, name, "", currency, isin, "", BigDecimal.ONE, List.of(), symbol, "Aktie");
    }

    static Listing venue(Instrument of, String exchange, String currency) {
        return new Listing(new ListingId("L-" + of.id() + "-" + exchange), of.id(), exchange, exchange, currency, BigDecimal.ONE);
    }

    static DailyBar bar(LocalDate day, String close) {
        return new DailyBar(day, null, null, null, new BigDecimal(close), null);
    }

    /** Daily prices at the home exchange, last read at the moment given. */
    DeskFixture prices(Instrument of, Instant checked, DailyBar... bars) {
        HomeMarket home = of.isin().startsWith("US") ? HomeMarket.US : HomeMarket.GERMANY;
        Listing listing = venue(of, home == HomeMarket.US ? "NAS" : "ETR", home.currency());
        series.put(home.id() + "|" + of.isin(), new DailySeries(of.isin(), of.id(), of.symbol(), of.name(), "", listing, true, bars[0].session(), List.of(bars), checked));
        instruments.put(of.id(), of);
        return this;
    }

    void index(LeadIndex index, Instant checked, DailyBar... bars) {
        Instrument of = new Instrument("I-" + index.isin(), index.name(), "", "", index.isin(), "", BigDecimal.ONE, List.of(), "", "Index");
        series.put("index|" + index.isin(), new DailySeries(index.isin(), of.id(), "", index.name(), "", venue(of, "IDX", ""), true, bars[0].session(), List.of(bars), checked));
    }

    void quote(Instrument of, String exchange, String currency, String price, Instant at, String before) {
        Listing listing = venue(of, exchange, currency);
        listings.computeIfAbsent(of.id(), id -> new ArrayList<>()).add(listing);
        quotes.put(listing.id().value(), new MarketDataSnapshot(listing, "", Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), null, at)), null, null,
                Optional.ofNullable(before).map(BigDecimal::new), null, null, null, null, at));
    }

    /** A call on the invented chip maker with its last closes at the exchange for warrants. */
    void call(LocalDate last, String... closes) {
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.of(CALL), ProductType.CLASSIC_CALL, Optional.empty(), "USD", "EUR", new BigDecimal("100"), null, null, new BigDecimal("0.1"),
                LocalDate.of(2026, 6, 19), null, null, false, false, "Demo Bank", null, "Demo", DailyFixtures.at(MONDAY, 9, 0));
        links.put(CALL.id(), ProductLink.searching(CALL).withTerms(terms, Optional.empty(), DailyFixtures.at(MONDAY, 9, 0)).to(CHIP, Optional.empty()));
        instruments.put(CALL.id(), CALL);
        Listing venue = venue(CALL, "STU", "EUR");
        listings.put(CALL.id(), List.of(venue));
        List<Candle> days = new ArrayList<>();
        LocalDate day = last;
        for (int i = closes.length - 1; i >= 0; i--) {
            BigDecimal close = new BigDecimal(closes[i]);
            days.addFirst(new Candle(DailyFixtures.at(day, 0, 0), close, close, close, close, 0));
            do day = day.minusDays(1); while (day.getDayOfWeek().getValue() > 5);
        }
        candles.put(venue.id().value(), days);
    }

    void holds(Instrument security, String pieces) {
        held.add(new Holdings.Held(new InstrumentRef(security.id(), "", "", ""), new Holding(new BigDecimal(pieces), Optional.empty())));
    }

    void watches(Instrument security) {
        watched.add(new WatchlistEntry(security.name(), venue(security, "GAT", "EUR"), security.isin()));
    }

    void rate(String from, String to, String value, LocalDate day) {
        rates.put(from + to + (day == null ? "" : day), new ExchangeRate(from, to, new BigDecimal(value), day == null ? ExchangeRate.Kind.QUOTED : ExchangeRate.Kind.REFERENCE,
                day == null ? TUESDAY : day, null, "Demo", DataQuality.LIVE));
    }

    DailyDesk desk(List<LeadIndex> indexes) {
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return List.of(); }
            @Override public Optional<Instrument> resolve(String id) { return Optional.ofNullable(instruments.get(id)); }
        };
        MarketOverview overview = new MarketOverview(search, instrument -> listings.getOrDefault(instrument.id(), List.of()),
                (listing, request) -> new HistoricalDataSnapshot(listing, request.period(), candles.getOrDefault(listing.id().value(), List.of()), null, null),
                listing -> {
                    asked.add(listing.id().value());
                    return Optional.ofNullable(quotes.get(listing.id().value())).orElseThrow(() -> new IllegalStateException("Kein Kurs."));
                }, List::of);
        return new DailyDesk(overview, ListingPreference.first(), () -> watched.isEmpty() ? List.of() : List.of(new Watchlist("w", "Meine Werte", watched)), () -> practising, () -> connected,
                () -> companies, indexes, (index, sessions) -> Optional.ofNullable(series.get("index|" + index.isin())), early, isin -> List.of(), instrument -> instrument,
                Optional::empty, "Demo-Broker", services, DailyFixtures.BERLIN);
    }

    @Override public Optional<DailySeries> series(String isin, String name, HomeMarket market, int sessions) {
        return Optional.ofNullable(series.get(market.id() + "|" + isin));
    }

    private final class Links implements ProductLinks {
        @Override public ProductLink find(Instrument instrument) { return links.getOrDefault(instrument.id(), ProductLink.itself(instrument)); }
        @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
        @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
        @Override public void choose(Instrument product, Instrument underlying) { }
    }

    private final class Rates implements CurrencyRates {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            return from.equals(to) ? CurrencyRates.none().rate(from, to) : Optional.ofNullable(rates.get(from + to));
        }

        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) {
            return from.equals(to) ? CurrencyRates.none().rateOn(from, to, day) : Optional.ofNullable(rates.get(from + to + day));
        }

        @Override public String missing(String from, String to) { return ""; }
        @Override public Subscription onChange(Runnable listener) { return () -> { }; }
    }
}
