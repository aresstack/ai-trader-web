package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class MarketOverviewTest {
    @Test
    void delegatesSearchAndProtectsReturnedList() {
        Instrument instrument = new Instrument("TEST", "Test AG", "Test venue", "EUR");
        List<Instrument> source = new ArrayList<>(List.of(instrument));
        MarketOverview overview = new MarketOverview(query -> {
            assertEquals("Test", query);
            return source;
        }, selected -> List.of(), List::of);
        List<Instrument> result = overview.search("Test");
        source.clear();
        assertEquals(List.of(instrument), result);
        assertThrows(UnsupportedOperationException.class, () -> result.clear());
    }

    @Test
    void whoListensHearsEveryQuoteAndKeepsNoneBack() {
        Listing listing = new Listing(new ListingId("i-a@NYSE"), "i-a", "NYSE", "NYSE", "USD", BigDecimal.ONE);
        MarketDataSnapshot quote = new MarketDataSnapshot(listing, "realtime", Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Instant.EPOCH);
        MarketDataPort quotes = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing asked) { return quote; }
            @Override public Subscription subscribe(Listing asked, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                onSnapshot.accept(quote);
                return () -> { };
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), (asked, request) -> null, quotes, List::of);
        List<MarketDataSnapshot> heard = new ArrayList<>(), received = new ArrayList<>();
        overview.onQuote(heard::add);
        overview.onQuote(failing -> { throw new IllegalStateException("not mine"); });
        received.add(overview.marketData(listing));
        overview.subscribeMarketData(listing, received::add, failure -> { });
        assertEquals(List.of(quote, quote), heard);
        assertEquals(List.of(quote, quote), received);
    }
}
