package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class NewestTradeQuotesTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private final Listing listing = new Listing(new ListingId("DE0008469008.IX"), "DAX", "IX", "Index", "XXP", BigDecimal.ONE);
    private final Instant now = Instant.parse("2026-12-28T16:00:00Z");
    private Consumer<MarketDataSnapshot> quoteFeed;
    private Consumer<TickHistorySnapshot> tradeFeed;
    private TickHistoryRequest asked;
    private boolean quotesClosed;
    private boolean tradesClosed;
    private final List<MarketDataSnapshot> received = new ArrayList<>();

    private Subscription open() {
        MarketDataPort source = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { return null; }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                quoteFeed = onSnapshot;
                return () -> quotesClosed = true;
            }
        };
        var quotes = new NewestTradeQuotes(source, (value, request, receive, error) -> {
            asked = request;
            tradeFeed = receive;
            return () -> tradesClosed = true;
        }, Clock.fixed(now, ZoneOffset.UTC), ZONE, Runnable::run);
        return quotes.subscribe(listing, received::add, error -> fail(error));
    }

    private MarketDataSnapshot quote(String last, Instant time) {
        Optional<Quote> side = Optional.of(new Quote(new BigDecimal("1.00"), BigDecimal.ONE, time));
        return new MarketDataSnapshot(listing, "realtime", Optional.of(new Quote(new BigDecimal(last), BigDecimal.TEN, time)), side, side,
                Optional.of(new BigDecimal("25939.00")), Optional.of(new BigDecimal("26000.00")), Optional.of(new BigDecimal("26400.00")),
                Optional.of(new BigDecimal("25990.00")), Optional.of(new BigDecimal("16254900")), now);
    }

    private void trades(TradeTick... ticks) {
        tradeFeed.accept(new TickHistorySnapshot(listing, asked, List.of(ticks), 0, now));
    }

    private static TradeTick trade(String time, String price) {
        return new TradeTick(Instant.parse(time), new BigDecimal(price), BigDecimal.ONE);
    }

    @Test void aFreshQuoteIsPassedOnWithoutAskingForTrades() {
        open();
        MarketDataSnapshot fresh = quote("26445.89", now.minusSeconds(1));
        quoteFeed.accept(fresh);
        assertSame(fresh, received.getLast());
        assertNull(tradeFeed, "no second stream for a quote that is up to date");
    }

    @Test void aQuoteOfAnEarlierDayTakesTheNewestTradeAndItsOwnLastTradeAsTheCloseBefore() {
        open();
        quoteFeed.accept(quote("26305.62", Instant.parse("2026-12-23T16:50:00Z")));
        assertEquals(new BigDecimal("26305.62"), received.getLast().last().orElseThrow().price(), "until the trades answer");
        assertEquals(TickHistoryRequest.class, asked.getClass());
        assertEquals(Instant.parse("2026-12-20T23:00:00Z"), asked.start(), "a week back, over the holidays");

        trades(trade("2026-12-28T15:59:58Z", "26440.10"), trade("2026-12-28T15:59:59Z", "26445.89"));
        MarketDataSnapshot shown = received.getLast();
        assertEquals(new BigDecimal("26445.89"), shown.last().orElseThrow().price());
        assertEquals(Instant.parse("2026-12-28T15:59:59Z"), shown.last().orElseThrow().time());
        assertEquals(Optional.of(new BigDecimal("26305.62")), shown.previousClose(), "the old last trade is the close before");
        assertTrue(shown.open().isEmpty() && shown.high().isEmpty() && shown.low().isEmpty() && shown.dayVolume().isEmpty(),
                "the figures of the old day are not shown as today's");
        assertTrue(shown.bid().isEmpty() && shown.ask().isEmpty(), "nor are bid and ask of the old day");

        int before = received.size();
        trades(trade("2026-12-28T15:59:58Z", "26440.10"), trade("2026-12-28T15:59:59Z", "26445.89"));
        assertEquals(before, received.size(), "the same answer again changes nothing");
        trades(trade("2026-12-28T16:00:03Z", "26450.00"));
        assertEquals(new BigDecimal("26450.00"), received.getLast().last().orElseThrow().price());
    }

    @Test void aQuoteThatCatchesUpCountsAgain() {
        open();
        quoteFeed.accept(quote("26305.62", Instant.parse("2026-12-23T16:50:00Z")));
        trades(trade("2026-12-28T15:59:59Z", "26445.89"));
        MarketDataSnapshot live = quote("26446.50", Instant.parse("2026-12-28T16:00:01Z"));
        quoteFeed.accept(live);
        assertSame(live, received.getLast());
    }

    @Test void aNewerTradeOfTheSameDayOnlyMovesThePriceAndTheRange() {
        open();
        quoteFeed.accept(quote("26380.00", Instant.parse("2026-12-28T15:30:00Z")));
        trades(trade("2026-12-28T15:59:59Z", "26445.89"));
        MarketDataSnapshot shown = received.getLast();
        assertEquals(new BigDecimal("26445.89"), shown.last().orElseThrow().price());
        assertEquals(Optional.of(new BigDecimal("25939.00")), shown.previousClose());
        assertEquals(Optional.of(new BigDecimal("26445.89")), shown.high());
        assertEquals(Optional.of(new BigDecimal("25990.00")), shown.low());
        assertTrue(shown.bid().isPresent());
    }

    @Test void olderTradesChangeNothingAndClosingLetsGoOfBothStreams() {
        Subscription subscription = open();
        MarketDataSnapshot old = quote("26305.62", Instant.parse("2026-12-23T16:50:00Z"));
        quoteFeed.accept(old);
        trades(trade("2026-12-23T16:50:00Z", "26305.62"));
        assertSame(old, received.getLast(), "the list knows nothing newer");
        subscription.close();
        assertTrue(quotesClosed && tradesClosed);
    }
}
