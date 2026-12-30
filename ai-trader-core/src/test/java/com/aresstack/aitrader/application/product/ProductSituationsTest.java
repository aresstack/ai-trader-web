package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.marketdata.MarketDataModule;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.application.chart.TradeActivity;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** A warrant in euros on a share in dollars that also trades in Germany. */
class ProductSituationsTest {
    private static final Instant NOW = Instant.parse("2026-03-02T08:30:00Z");
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Call", "", "EUR", "", "DEMOW1", null, List.of(), "", "Optionsschein");
    private static final Instrument SHARE = new Instrument("DEMO-A", "Demo Corp", "", "USD", "", "DEMOA1", null, List.of(), "", "Aktie");
    private static final Listing WARRANT_VENUE = venue("DEMO-W", "STU", "EUR");
    private static final Listing HOME = venue("DEMO-A", "NAS", "USD");
    private static final Listing GERMANY = venue("DEMO-A", "GAT", "EUR");

    private final Map<String, QuoteSnapshot> quotes = new ConcurrentHashMap<>();
    private final Map<String, Consumer<QuoteSnapshot>> streams = new ConcurrentHashMap<>();
    private final List<String> read = new ArrayList<>();
    private final Map<String, BigDecimal> rates = new HashMap<>(Map.of("EURUSD", new BigDecimal("1.10")));
    private final List<MarketInputs> valued = new ArrayList<>();
    private ProductLink link = ProductLink.searching(WARRANT).withTerms(new DerivativeTerms(InstrumentRef.of(WARRANT), ProductType.CLASSIC_CALL, Optional.empty(), "USD", "EUR",
            new BigDecimal("110"), null, null, new BigDecimal("0.1"), LocalDate.of(2026, 6, 19), null, null, false, false, "", null, "Test", NOW), Optional.empty(), NOW)
            .to(SHARE, Optional.of(HOME));
    private Consumer<ProductLink> links = changed -> { };
    private Consumer<AccountState> account = state -> { };
    private List<AccountPosition> positions = List.of();

    private static Listing venue(String id, String exchange, String currency) {
        return new Listing(new ListingId(id + "." + exchange), id, exchange, exchange, currency, BigDecimal.ONE);
    }

    private static QuoteSnapshot quote(Listing listing, String bid, String ask, String last, DataQuality quality, Instant at) {
        return new QuoteSnapshot(listing, value(bid, quality, at), value(ask, quality, at), value(last, quality, at), null, null);
    }

    private static Sourced<BigDecimal> value(String price, DataQuality quality, Instant at) {
        return price == null ? null : Sourced.of(new BigDecimal(price), at, "Test", quality);
    }

    private AccountState state() {
        return new AccountState(null, true, positions, TradeActivity.OrderState.CURRENT, List.of(), NOW, 1);
    }

    private final TradingData data = (TradingData) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {TradingData.class}, (proxy, method, arguments) -> switch (method.getName()) {
        case "listings" -> ((InstrumentRef) arguments[0]).instrumentId().equals("DEMO-W") ? List.of(WARRANT_VENUE) : List.of(HOME, GERMANY);
        case "quote" -> {
            read.add(((Listing) arguments[0]).exchangeId());
            yield quotes.getOrDefault(((Listing) arguments[0]).exchangeId(), QuoteSnapshot.unavailable((Listing) arguments[0], "keiner"));
        }
        case "followQuote" -> {
            String venue = ((Listing) arguments[0]).exchangeId();
            @SuppressWarnings("unchecked") Consumer<QuoteSnapshot> reader = (Consumer<QuoteSnapshot>) arguments[1];
            streams.put(venue, reader);
            if (quotes.containsKey(venue)) reader.accept(quotes.get(venue));
            yield (Subscription) () -> streams.remove(venue);
        }
        case "followAccount" -> {
            @SuppressWarnings("unchecked") Consumer<AccountState> reader = (Consumer<AccountState>) arguments[0];
            account = reader;
            yield (Subscription) () -> account = state -> { };
        }
        case "account" -> state();
        case "productSheet" -> Optional.empty();
        case "calendar" -> TradingData.unavailable(TradingMode.DEMO, "").calendar("");
        case "fxRate" -> {
            BigDecimal rate = rates.get("" + arguments[0] + arguments[1]);
            yield rate == null ? Sourced.unavailable("Test", "keiner") : Sourced.of(rate, NOW, "Test", DataQuality.LIVE);
        }
        default -> throw new AssertionError(method.getName());
    });

    private final DerivativeAnalysis analysis = (DerivativeAnalysis) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {DerivativeAnalysis.class}, (proxy, method, arguments) -> switch (method.getName()) {
        case "complete" -> arguments[0];
        case "curve" -> {
            valued.add((MarketInputs) arguments[3]);
            yield Optional.empty();
        }
        default -> throw new AssertionError(method.getName());
    });

    private ProductSituations situations() {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(NOW, ZoneOffset.UTC));
        ProductLinks known = new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) { return instrument.id().equals("DEMO-W") ? link : ProductLink.itself(instrument); }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) {
                links = listener;
                return () -> links = changed -> { };
            }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
        return new ProductSituations(known, data, analysis, MarketDataModule.create(environment, data), ListingPreference.first(), environment);
    }

    private void tradedNow() {
        quotes.put("STU", quote(WARRANT_VENUE, "1.20", "1.22", null, DataQuality.LIVE, NOW));
        quotes.put("NAS", quote(HOME, "99.9", "100.1", "100", DataQuality.LIVE, NOW.minusSeconds(20)));
    }

    @Test void theOpenHomeMarketIsTakenAsItIs() {
        tradedNow();
        ProductSituation now = situations().now(WARRANT);
        assertEquals(new BigDecimal("1.20"), now.prices().bid());
        assertEquals(new BigDecimal("100"), now.prices().underlying());
        assertEquals(NOW.minusSeconds(20), now.prices().at());
        assertEquals(new BigDecimal("1.10"), valued.getFirst().fxRate().value());
        assertEquals(List.of("STU", "NAS"), read, "no other venue is asked");
        assertEquals(0.1, now.strike().orElseThrow().move().doubleValue(), 1e-9);
    }

    @Test void inTheMorningTheGermanVenueKnowsMoreThanLastNightsClose() {
        tradedNow();
        quotes.put("NAS", quote(HOME, null, null, "100", DataQuality.LIVE, NOW.minus(Duration.ofHours(11))));
        quotes.put("GAT", quote(GERMANY, "95.9", "96.1", "96", DataQuality.LIVE, NOW.minusSeconds(5)));
        rates.put("EURUSD", new BigDecimal("1.25"));
        ProductSituations situations = situations();
        assertEquals(120, situations.now(WARRANT).prices().underlying().doubleValue(), 0.01, "96 euros in dollars");
        int asked = read.size();
        assertEquals(120, situations.now(WARRANT).prices().underlying().doubleValue(), 0.01);
        assertEquals(asked + 2, read.size(), "the other venues are not asked again within a minute");
    }

    @Test void whenNobodyKnowsMoreTheOldPriceCounts() {
        tradedNow();
        quotes.put("NAS", quote(HOME, null, null, "100", DataQuality.STALE, NOW.minus(Duration.ofDays(20))));
        assertEquals(100, situations().now(WARRANT).prices().underlying().doubleValue(), 1e-9);
    }

    @Test void whatIsMissingIsSaid() {
        ProductSituations situations = situations();
        assertEquals("Für das Papier gibt es gerade keinen Kurs.", situations.now(WARRANT).gap());
        quotes.put("STU", quote(WARRANT_VENUE, "1.20", "1.22", null, DataQuality.LIVE, NOW));
        assertEquals("Für Demo Corp gibt es gerade keinen Kurs.", situations.now(WARRANT).gap());
        tradedNow();
        assertEquals("Das Papier lässt sich nicht berechnen.", situations.now(WARRANT).gap());
        rates.clear();
        assertEquals("Der Wechselkurs für USD fehlt gerade.", situations.now(WARRANT).gap());
        link = link.unanswered();
        assertEquals("Der Basiswert ist nicht bekannt.", situations.now(WARRANT).gap());
        assertFalse(situations.now(SHARE).link().product());
    }

    @Test void aLastPriceStandsInForAMissingBid() {
        tradedNow();
        quotes.put("STU", quote(WARRANT_VENUE, null, null, "1.18", DataQuality.LIVE, NOW));
        assertEquals(new BigDecimal("1.18"), situations().now(WARRANT).prices().bid());
        quotes.put("STU", quote(WARRANT_VENUE, null, "1.25", "1.50", DataQuality.LIVE, NOW));
        assertNull(situations().now(WARRANT).prices().bid(), "an old trade above the ask is no bid");
    }

    @Test void whatTheUserHoldsIsFoundInTheDepot() {
        positions = List.of(new AccountPosition("DEMO-A", BigDecimal.TEN, BigDecimal.ONE, null), new AccountPosition("DEMO-W", new BigDecimal("300"), new BigDecimal("1.10"), null));
        tradedNow();
        ProductSituation held = situations().now(WARRANT);
        assertEquals(new BigDecimal("300"), held.holding().orElseThrow().quantity());
        assertEquals(0, new BigDecimal("30").compareTo(held.profit().orElseThrow().amount()));
        assertEquals(Optional.empty(), situations().now(WARRANT, null).holding());
    }

    @Test void followersHearAtOnceAndAfterEveryChange() throws InterruptedException {
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        ProductLink complete = link;
        link = ProductLink.searching(WARRANT);
        Subscription following = situations().follow(WARRANT, heard::add);
        assertEquals("Der Basiswert wird noch gesucht.", next(heard).gap());
        assertEquals(Map.of(), streams, "nothing to follow yet");

        tradedNow();
        links.accept(ProductLink.itself(SHARE));
        links.accept(complete);
        ProductSituation found = next(heard);
        assertEquals(new BigDecimal("100"), found.prices().underlying());
        assertEquals(new BigDecimal("1.20"), found.prices().bid());

        streams.get("STU").accept(quote(WARRANT_VENUE, "1.30", "1.32", null, DataQuality.LIVE, NOW));
        streams.get("NAS").accept(quote(HOME, "101.9", "102.1", "102", DataQuality.LIVE, NOW));
        ProductSituation moved = next(heard);
        assertEquals(new BigDecimal("1.30"), moved.prices().bid());
        assertEquals(new BigDecimal("102"), moved.prices().underlying(), "both changes in one answer");
        assertNull(heard.poll(200, TimeUnit.MILLISECONDS));

        positions = List.of(new AccountPosition("DEMO-W", BigDecimal.TEN, new Holding(BigDecimal.TEN, Optional.empty()).quantity(), null));
        account.accept(state());
        assertTrue(next(heard).holding().isPresent());

        following.close();
        assertEquals(Map.of(), streams);
        account.accept(state());
        links.accept(complete);
        assertNull(heard.poll(1300, TimeUnit.MILLISECONDS));
    }

    private static ProductSituation next(BlockingQueue<ProductSituation> heard) throws InterruptedException {
        ProductSituation situation = heard.poll(5, TimeUnit.SECONDS);
        assertNotNull(situation);
        return situation;
    }
}
