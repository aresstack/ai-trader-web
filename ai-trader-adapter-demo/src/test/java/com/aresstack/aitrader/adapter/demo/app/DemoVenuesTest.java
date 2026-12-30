package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** The demo venues that compete with the home exchange: other hours, other spreads, the same security in euro. */
class DemoVenuesTest {
    /** A Monday; New York still trades by winter time, so its session runs from 15:30 to 22:00 here. */
    private static final Instant MORNING = Instant.parse("2026-03-02T10:00:00Z"), EVENING = Instant.parse("2026-03-02T19:00:00Z"),
            NIGHT = Instant.parse("2026-03-02T22:30:00Z"), LAST_PRICE = Instant.parse("2026-03-02T20:59:59Z");
    private static final Instrument AMERICAN = DemoUsCompanies.all().getFirst().instrument();

    private static DemoBroker at(Instant now) {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(now, ZoneOffset.UTC)));
        broker.connect();
        return broker;
    }

    private static MarketDataSnapshot quote(Instant now, Instrument instrument, String venue) {
        return at(now).marketDataPort().load(DemoMarket.listing(instrument, venue));
    }

    private static double spread(MarketDataSnapshot quote) {
        return quote.ask().orElseThrow().price().subtract(quote.bid().orElseThrow().price()).doubleValue() / quote.bid().orElseThrow().price().doubleValue();
    }

    private static double middle(MarketDataSnapshot quote) {
        return (quote.ask().orElseThrow().price().doubleValue() + quote.bid().orElseThrow().price().doubleValue()) / 2;
    }

    @Test void theVenuesOfAGermanShareQuoteTheSamePriceWithTheirOwnSpread() {
        List<Listing> venues = at(MORNING).listingPort().findListings(DemoMarket.UNDERLYING);
        assertEquals(List.of("Demo Xetra", "Demo Frankfurt", "Demo Tradegate", "Demo gettex", "Musterbank"), venues.stream().map(Listing::venue).toList());
        MarketDataSnapshot home = quote(MORNING, DemoMarket.UNDERLYING, "XETRA");
        for (Listing listing : venues) {
            MarketDataSnapshot quote = quote(MORNING, DemoMarket.UNDERLYING, listing.exchangeId());
            // A venue that tells of its prices later tells what was true then.
            Instant then = MORNING.minus(DemoMarket.late(listing));
            assertEquals(then, quote.last().orElseThrow().time(), listing.venue());
            double same = middle(quote(then, DemoMarket.UNDERLYING, "XETRA"));
            assertEquals(same, middle(quote), same * 0.002, listing.venue());
            assertTrue(spread(quote) >= spread(home), listing.venue());
            assertEquals("EUR", listing.currency());
        }
    }

    @Test void theEveningVenuesGoOnAfterXetraAndStopAtTen() {
        MarketDataSnapshot evening = quote(EVENING, DemoMarket.UNDERLYING, DemoMarket.EVENING_VENUE);
        assertEquals(EVENING, evening.bid().orElseThrow().time());
        assertTrue(spread(evening) > spread(quote(MORNING, DemoMarket.UNDERLYING, DemoMarket.EVENING_VENUE)), "without Xetra the spread is wider");
        for (String venue : List.of(DemoMarket.EVENING_VENUE, DemoMarket.DIRECT_VENUE)) {
            assertEquals(LAST_PRICE, quote(NIGHT, DemoMarket.UNDERLYING, venue).ask().orElseThrow().time(), venue);
        }
    }

    @Test void anAmericanShareIsQuotedInEuroHereAndCloserOnceNewYorkIsOpen() {
        MarketDataSnapshot home = quote(EVENING, AMERICAN, AMERICAN.exchangeIds().getFirst());
        MarketDataSnapshot here = quote(EVENING, AMERICAN, DemoMarket.EVENING_VENUE);
        assertEquals("USD", home.listing().currency());
        assertEquals("EUR", here.listing().currency());
        assertEquals(middle(home) / 1.25, middle(here), middle(here) * 0.001);
        assertTrue(spread(quote(MORNING, AMERICAN, DemoMarket.EVENING_VENUE)) > 1.5 * spread(here));
        // The day's figures are in euro too.
        assertEquals(home.previousClose().orElseThrow().doubleValue() / 1.25, here.previousClose().orElseThrow().doubleValue(), 0.02);
        assertTrue(here.dayVolume().orElseThrow().signum() > 0);
        assertTrue(here.dayVolume().orElseThrow().compareTo(home.dayVolume().orElseThrow()) < 0);
    }

    @Test void theIssuerQuotesItsProductsWiderWhileTheHomeExchangeIsClosed() {
        Instrument warrant = at(MORNING).derivatives().example(AMERICAN.id(), ProductType.CLASSIC_CALL).orElseThrow();
        List<Listing> venues = at(MORNING).listingPort().findListings(warrant);
        assertEquals(List.of("Demo Stuttgart", warrant.issuer()), venues.stream().map(Listing::venue).toList());
        for (Listing listing : venues) {
            double closed = spread(quote(MORNING, warrant, listing.exchangeId())), open = spread(quote(EVENING, warrant, listing.exchangeId()));
            assertTrue(closed > 1.4 * open, listing.venue() + ": " + closed + " and " + open);
            // In the morning the program already knows how close the prices usually are.
            double usual = at(MORNING).supply().market().usualSpread(listing).orElseThrow().doubleValue();
            assertEquals(open * 100, usual, open * 60, listing.venue());
            assertTrue(usual < closed * 100, listing.venue());
        }
        assertEquals(LAST_PRICE, quote(NIGHT, warrant, DemoMarket.DIRECT_VENUE).ask().orElseThrow().time(), "at night the issuer makes no prices");
        assertEquals(BigDecimal.ZERO, quote(EVENING, warrant, DemoMarket.DIRECT_VENUE).dayVolume().orElse(BigDecimal.ZERO), "nobody reports trades with a bank");
    }

    private static MarketDepthUpdate book(Instant now, Instrument instrument, String venue) {
        AtomicReference<MarketDepthUpdate> delivered = new AtomicReference<>();
        at(now).marketDataPort().subscribeDepth(DemoMarket.listing(instrument, venue), 10, delivered::set, failure -> fail(failure));
        return delivered.get();
    }

    @Test void theOrderBookBelongsToTheQuoteAndHasLargeOrdersAtRoundPrices() {
        MarketDataSnapshot quote = quote(MORNING, DemoMarket.UNDERLYING, "XETRA");
        MarketDepthUpdate.Snapshot book = assertInstanceOf(MarketDepthUpdate.Snapshot.class, book(MORNING, DemoMarket.UNDERLYING, "XETRA"));
        assertEquals(10, book.bids().size());
        assertEquals(10, book.asks().size());
        assertEquals(quote.bid().orElseThrow().price(), book.bids().getFirst().price().orElseThrow());
        assertEquals(quote.ask().orElseThrow().size(), book.asks().getFirst().size(), "every window names the same number of pieces");
        for (List<BookEntry> side : List.of(book.bids(), book.asks())) {
            for (int k = 1; k < side.size(); k++) {
                int further = side.get(k).price().orElseThrow().compareTo(side.get(k - 1).price().orElseThrow());
                assertEquals(side.getFirst().side() == BookSide.BID ? -1 : 1, further, "away from the middle");
            }
            assertTrue(side.stream().allMatch(entry -> entry.orderCount().orElse(0) >= 1 && !entry.time().orElseThrow().isAfter(MORNING)));
        }
        assertEquals(book, book(MORNING, DemoMarket.UNDERLYING, "XETRA"), "the same moment shows the same book");
        assertNotEquals(book.bids(), ((MarketDepthUpdate.Snapshot) book(MORNING.plusSeconds(60), DemoMarket.UNDERLYING, "XETRA")).bids(), "a minute later it is another");
        // Somewhere within a day a large order comes into view.
        assertTrue(IntStream.range(0, 40).anyMatch(k -> ((MarketDepthUpdate.Snapshot) book(MORNING.plusSeconds(k * 300L), DemoMarket.UNDERLYING, "XETRA")).bids().stream()
                .anyMatch(entry -> entry.size().doubleValue() * entry.price().orElseThrow().doubleValue() > 50_000)));
    }

    @Test void nobodyButTheIssuerQuotesAProductAndABankHasNoBook() {
        Instrument warrant = at(MORNING).derivatives().example(AMERICAN.id(), ProductType.CLASSIC_CALL).orElseThrow();
        assertInstanceOf(MarketDepthUpdate.NotProvided.class, book(MORNING, warrant, DemoMarket.DIRECT_VENUE));
        assertInstanceOf(MarketDepthUpdate.NotProvided.class, book(MORNING, DemoMarket.UNDERLYING, DemoMarket.DIRECT_VENUE));
        assertInstanceOf(MarketDepthUpdate.Snapshot.class, book(MORNING, DemoMarket.UNDERLYING, DemoMarket.EVENING_VENUE));
    }

    @Test void theCandlesOfAnEveningVenueReachToItsOwnClose() {
        DemoBroker broker = at(EVENING);
        Listing listing = DemoMarket.listing(DemoMarket.UNDERLYING, DemoMarket.EVENING_VENUE);
        List<Candle> minutes = broker.historicalDataPort().load(listing, new HistoryRequest(LocalDate.of(2026, 2, 27), AggregationPeriod.ONE_MINUTE)).candles();
        List<Instant> friday = minutes.stream().map(Candle::time).filter(time -> time.toString().startsWith("2026-02-27")).toList();
        assertEquals(Instant.parse("2026-02-27T06:30:00Z"), friday.getFirst());
        assertEquals(Instant.parse("2026-02-27T20:59:00Z"), friday.getLast());
        assertEquals(EVENING, minutes.getLast().time());
        List<Candle> days = broker.historicalDataPort().load(listing, new HistoryRequest(LocalDate.of(2026, 1, 1), AggregationPeriod.ONE_DAY)).candles();
        MarketDataSnapshot quote = broker.marketDataPort().load(listing);
        assertEquals(quote.last().orElseThrow().price(), days.getLast().close(), "the running day ends at the price of now");
    }
}
