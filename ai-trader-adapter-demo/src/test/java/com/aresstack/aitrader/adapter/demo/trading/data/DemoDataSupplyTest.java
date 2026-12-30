package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.FeedTradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.Verification;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.adapter.demo.trading.TradingFixtures.n;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The demo data supply end to end: identities, quote quality per field, shared feeds, reconnect, release. */
class DemoDataSupplyTest {
    private final DemoDataSupply supply = DemoDataSupply.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()));
    private final FeedTradingData data = supply.data();

    @AfterEach
    void close() {
        supply.close();
    }

    // ── Identities ──────────────────────────────────────────────

    @Test
    void wknFindsTheInstrumentAndItsListingsAsSeparateIdentities() {
        Instrument product = data.instrument(InstrumentRef.ofWkn("demo01", "")).orElseThrow();
        assertEquals("DEMO-DC1", product.id());
        List<Listing> listings = data.listings(TradingFixtures.UNDERLYING);
        assertEquals(List.of("XETRA", DemoMarket.DELAYED_VENUE, DemoMarket.QUIET_VENUE, DemoMarket.EVENING_VENUE, DemoMarket.DIRECT_VENUE), listings.stream().map(Listing::exchangeId).toList());
        assertEquals(TradingFixtures.UNDERLYING_LISTING.id(), listings.get(0).id());
        assertTrue(data.instrument(InstrumentRef.ofWkn("NOPE99", "")).isEmpty());
    }

    @Test
    void twoProductsOnOneUnderlyingShareOneUnderlyingId() {
        UnderlyingLink first = data.underlying(TradingFixtures.PRODUCT);
        UnderlyingLink second = data.underlying(TradingFixtures.SECOND_PRODUCT);
        assertEquals(UnderlyingLink.Resolution.UNIQUE, first.resolution());
        assertEquals(TradingFixtures.UNDERLYING_ID, first.underlying().orElseThrow());
        assertEquals(first.underlying(), second.underlying());
        assertEquals(first.underlying(), data.underlying(TradingFixtures.UNDERLYING).underlying(), "a share is its own underlying");
    }

    @Test
    void ambiguousUnderlyingStaysAmbiguous() {
        UnderlyingLink link = data.underlying(InstrumentRef.of(DemoMarket.TWIN_PRODUCT));
        assertEquals(UnderlyingLink.Resolution.AMBIGUOUS, link.resolution());
        assertTrue(link.underlying().isEmpty());
        assertEquals(2, link.candidates().size());
    }

    @Test
    void unknownProductHasNoUnderlying() {
        assertEquals(UnderlyingLink.Resolution.UNKNOWN, data.underlying(InstrumentRef.ofWkn("NOPE99", "")).resolution());
    }

    @Test
    void productSheetIsVerbatimAndMatchesTheFixtureTerms() {
        ProductSheet sheet = data.productSheet(TradingFixtures.PRODUCT).orElseThrow();
        assertEquals("78,00 EUR", sheet.field("Basispreis"));
        assertEquals("110,00 EUR", sheet.field("Cap"));
        assertEquals("0,1", sheet.field("Bezugsverhältnis"));
        assertEquals("Demo Industrie AG", sheet.field("Basiswert"));
        assertFalse(sheet.field("Basiswertkurs").isEmpty());
        assertTrue(data.productSheet(InstrumentRef.ofWkn("NOPE99", "")).isEmpty());
    }

    // ── Quotes ──────────────────────────────────────────────────

    @Test
    void everyQuoteFieldNamesTimeSourceDelayAndQuality() {
        supply.market().quote(TradingFixtures.PRODUCT_LISTING, "2.10", "2.12");
        QuoteSnapshot quote = data.quote(TradingFixtures.PRODUCT_LISTING);
        for (Sourced<BigDecimal> field : List.of(quote.bid(), quote.ask(), quote.last(), quote.bidSize(), quote.askSize())) {
            assertEquals(DataQuality.FIXTURE, field.quality());
            assertEquals(TradingFixtures.SOURCE, field.source());
            assertEquals(TradingFixtures.NOW, field.asOf());
            assertEquals(Duration.ZERO, field.delay());
        }
        assertEquals(0, n("2.10").compareTo(quote.bid().value()));
        assertEquals(0, n("2.12").compareTo(quote.ask().value()));
        assertEquals(0, n("0.02").compareTo(quote.spread().orElseThrow()));
        assertTrue(quote.tradable());
    }

    @Test
    void venuesDifferInQuality() {
        List<Listing> listings = data.listings(TradingFixtures.UNDERLYING);
        QuoteSnapshot delayed = data.quote(listings.get(1));
        QuoteSnapshot quiet = data.quote(listings.get(2));
        assertEquals(DataQuality.DELAYED, delayed.bid().quality());
        assertEquals(null, delayed.bid().delay(), "the provider does not name the delay");
        assertTrue(delayed.tradable());
        assertEquals(DataQuality.STALE, quiet.bid().quality(), "bid and ask half an hour old are not fresh");
        assertEquals(TradingFixtures.NOW.minus(Duration.ofMinutes(30)), quiet.bid().asOf());
        assertFalse(quiet.tradable());
        assertEquals(DataQuality.FIXTURE, quiet.last().quality(), "the last trade does not age by itself");
    }

    @Test
    void readersShareOneStreamAndReleaseIt() {
        List<QuoteSnapshot> first = new ArrayList<>();
        List<QuoteSnapshot> second = new ArrayList<>();
        Subscription a = data.followQuote(TradingFixtures.PRODUCT_LISTING, first::add, failure -> { });
        Subscription b = data.followQuote(TradingFixtures.PRODUCT_LISTING, second::add, failure -> { });
        assertEquals(1, supply.market().openStreams());
        assertEquals(1, first.size());
        assertEquals(1, second.size(), "a late reader gets the latest value at once");

        supply.market().quote(TradingFixtures.PRODUCT_LISTING, "2.20", "2.22");
        assertEquals(2, first.size());
        assertEquals(2, second.size());
        assertEquals(0, n("2.20").compareTo(data.quote(TradingFixtures.PRODUCT_LISTING).bid().value()), "a read takes the running stream's value");

        a.close();
        assertEquals(1, supply.market().openStreams());
        b.close();
        assertEquals(0, supply.market().openStreams());
    }

    @Test
    void outageMarksQuotesStaleAndReconnectResumesWithoutNewSubscription() {
        List<QuoteSnapshot> quotes = new ArrayList<>();
        List<Throwable> errors = new ArrayList<>();
        supply.market().quote(TradingFixtures.PRODUCT_LISTING, "2.10", "2.12");
        data.followQuote(TradingFixtures.PRODUCT_LISTING, quotes::add, errors::add);

        supply.disconnect();
        QuoteSnapshot stale = quotes.get(quotes.size() - 1);
        assertEquals(DataQuality.STALE, stale.bid().quality());
        assertEquals(0, n("2.10").compareTo(stale.bid().value()), "the last value stays visible");
        assertFalse(stale.tradable(), "a stale quote carries no new draft");
        assertFalse(data.quote(TradingFixtures.PRODUCT_LISTING).tradable());

        supply.reconnect();
        QuoteSnapshot fresh = quotes.get(quotes.size() - 1);
        assertEquals(DataQuality.FIXTURE, fresh.bid().quality());
        assertTrue(fresh.tradable());
        assertEquals(1, supply.market().openStreams(), "the feed was opened again, once");
        assertTrue(errors.isEmpty(), "an interruption is a stale value, not a failed subscription");
    }

    @Test
    void quoteWithoutConnectionIsUnavailableNotZero() {
        supply.disconnect();
        QuoteSnapshot quote = data.quote(TradingFixtures.UNDERLYING_LISTING);
        assertFalse(quote.bid().available());
        assertTrue(quote.bid().known().isEmpty());
        assertFalse(quote.bid().note().isEmpty());
    }

    // ── Bars ────────────────────────────────────────────────────

    @Test
    void runningCandleUpdatesTheChartButConfirmsNothing() {
        HistoryRequest request = new HistoryRequest(LocalDate.of(2026, 2, 27), AggregationPeriod.FIVE_MINUTES);
        BarSeries series = data.bars(TradingFixtures.UNDERLYING_LISTING, request);
        assertFalse(series.isEmpty());
        assertEquals(TradingFixtures.ZONE, series.zone());
        assertEquals(TradingFixtures.SOURCE, series.source());
        assertEquals(DataQuality.FIXTURE, series.quality());
        // 09:30 UTC is 10:30 in Berlin: the candle that starts now has not finished.
        assertFalse(series.bars().get(series.bars().size() - 1).closed());
        assertEquals(series.candles().size() - 1, series.closedCandles().size());
        assertEquals(TradingFixtures.NOW, series.candles().get(series.candles().size() - 1).time());
    }

    @Test
    void sameDataGivesTheSameSeriesToEveryReader() {
        HistoryRequest request = new HistoryRequest(LocalDate.of(2026, 1, 1), AggregationPeriod.ONE_DAY);
        List<BarSeries> chart = new ArrayList<>();
        List<BarSeries> evaluation = new ArrayList<>();
        data.followBars(TradingFixtures.UNDERLYING_LISTING, request, chart::add, failure -> { });
        data.followBars(TradingFixtures.UNDERLYING_LISTING, request, evaluation::add, failure -> { });
        assertEquals(1, supply.market().openStreams());
        assertEquals(chart.get(0), evaluation.get(0));
        assertEquals(chart.get(0), data.bars(TradingFixtures.UNDERLYING_LISTING, request));
        // Another supply on the same clock yields the same candles: the data is a function of time only.
        try (DemoDataSupply other = DemoDataSupply.create(TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock()))) {
            assertEquals(chart.get(0).candles(), other.data().bars(TradingFixtures.UNDERLYING_LISTING, request).candles());
        }
    }

    @Test
    void historyOutageIsStaleThenResumes() {
        HistoryRequest request = new HistoryRequest(LocalDate.of(2026, 2, 1), AggregationPeriod.ONE_DAY);
        List<BarSeries> series = new ArrayList<>();
        data.followBars(TradingFixtures.UNDERLYING_LISTING, request, series::add, failure -> { });
        int candles = series.get(0).candles().size();

        supply.disconnect();
        assertEquals(DataQuality.STALE, series.get(series.size() - 1).quality());
        assertEquals(candles, series.get(series.size() - 1).candles().size());

        supply.reconnect();
        assertEquals(DataQuality.FIXTURE, series.get(series.size() - 1).quality());
        assertFalse(series.get(series.size() - 1).gaps());
    }

    // ── Account ─────────────────────────────────────────────────

    @Test
    void startsReconciledWithTheReferencePosition() {
        AccountState state = data.account();
        assertEquals(TradingFixtures.ACCOUNT, state.account());
        assertTrue(state.reconciled());
        assertEquals(1, state.positions().size());
        assertEquals(0, n(TradingFixtures.REFERENCE_QUANTITY).compareTo(state.positions().get(0).quantity()));
        assertEquals(TradingFixtures.NOW, state.asOf());
    }

    @Test
    void brokenAccountStreamsLeaveNothingThatLooksCurrent() {
        supply.account().workingOrder(TradingFixtures.ACCOUNT, "DEMO-SELL-9", TradingFixtures.PRODUCT.instrumentId(),
                com.aresstack.aitrader.domain.OrderDraft.Side.SELL, "500", "2.12");
        assertTrue(data.account().reconciled());

        // Only the account streams break; the session itself is still considered up.
        supply.account().outage();

        AccountState state = data.account();
        assertEquals(TradeActivity.OrderState.STALE, state.orderState(), "the last orders are kept but marked");
        assertEquals(1, state.orders().size());
        assertFalse(state.positionsKnown(), "unknown is not empty and not current");
        assertFalse(state.reconciled());
    }

    @Test
    void noAccountSelectedIsNoAccountNotAnEmptyOne() {
        supply.selectAccount(null);
        AccountState state = data.account();
        assertEquals(null, state.account());
        assertFalse(state.reconciled());
        assertEquals(TradeActivity.OrderState.UNAVAILABLE, state.orderState());
    }

    // ── Rates, grids, calendar, paths ───────────────────────────

    @Test
    void fxRateIsQuoteCurrencyPerBaseCurrency() {
        Sourced<BigDecimal> usdPerEur = data.fxRate("EUR", "USD");
        assertEquals(0, n(TradingFixtures.USD_PER_EUR).compareTo(usdPerEur.value()));
        assertEquals(DataQuality.FIXTURE, usdPerEur.quality());
        assertEquals(0, n("0.8").compareTo(data.fxRate("USD", "EUR").value()));
        assertEquals(0, BigDecimal.ONE.compareTo(data.fxRate("EUR", "EUR").value()));
        assertFalse(data.fxRate("EUR", "CHF").available(), "no pair, no rate");
    }

    @Test
    void priceGridComesFromTheVenueAndStaysUnknownElsewhere() {
        assertEquals(0, n("0.01").compareTo(data.priceGrid(TradingFixtures.PRODUCT_LISTING).tickAt(n("2.12")).orElseThrow()));
        assertFalse(data.priceGrid(DemoMarket.EURUSD_LISTING).known());
    }

    @Test
    void calendarKnowsTheFixtureHoliday() {
        assertFalse(data.calendar("XETRA").tradingDay(LocalDate.of(2026, 4, 3)));
        assertTrue(data.calendar("XETRA").tradingDay(LocalDate.of(2026, 4, 2)));
    }

    @Test
    void everyDemoPathIsMarkedAsFixture() {
        List<DataPath> paths = data.paths();
        assertTrue(paths.stream().map(DataPath::id).toList().containsAll(List.of(DataPath.QUOTES, DataPath.BARS, DataPath.ACCOUNT_POSITIONS,
                DataPath.ACCOUNT_ORDERS, DataPath.BROKER_COSTS, DataPath.PRODUCT_SHEETS, DataPath.UNDERLYING_LINKS, DataPath.FX_RATES,
                DataPath.PRICE_GRIDS)));
        assertTrue(paths.stream().noneMatch(path -> path.verification() == Verification.LIVE_PROVEN), "demo data is never live proof");
        assertEquals(TradingMode.DEMO, data.mode());
    }

    @Test
    void closingReleasesEverySubscription() {
        data.followQuote(TradingFixtures.PRODUCT_LISTING, quote -> { }, failure -> { });
        data.followQuote(TradingFixtures.UNDERLYING_LISTING, quote -> { }, failure -> { });
        data.followBars(TradingFixtures.UNDERLYING_LISTING, new HistoryRequest(LocalDate.of(2026, 2, 1), AggregationPeriod.ONE_DAY),
                series -> { }, failure -> { });
        data.followAccount(state -> { });
        assertEquals(3, supply.market().openStreams());
        assertTrue(supply.account().openStreams() > 0);

        supply.close();

        assertEquals(0, supply.market().openStreams());
        assertEquals(0, supply.account().openStreams());
    }
}
