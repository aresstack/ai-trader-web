package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.application.exchanges.ExchangeComparisonTest.listing;
import static com.aresstack.aitrader.application.exchanges.ExchangeComparisonTest.snapshot;
import static org.junit.jupiter.api.Assertions.*;

class ExchangeBoardTest {
    private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
    private final Listing xetra = listing("SAP.XETR", "XETR", "Xetra", "EUR");
    private final Listing tradegate = listing("SAP.TGAT", "TGAT", "Tradegate", "EUR");
    private final Listing frankfurt = listing("SAP.FRA", "FRA", "Frankfurt", "EUR");
    private final Listing nyse = listing("SAP.NYSE", "NYSE", "New York", "USD");
    private final Listing london = listing("SAP.LSE", "LSE", "London", "GBP");
    private final Listing stuttgart = listing("SAP.STU", "STU", "Stuttgart", "EUR");

    private final ExchangeBoard board = new ExchangeBoard(new Instrument("SAP", "SAP SE", "", "EUR"), List.of(
            row(xetra, "realtime", "99.80", "100.20", NOW),
            row(tradegate, "realtime", "99.90", "100.05", NOW),
            row(frankfurt, "delayed", "99.50", "100.60", NOW.minusSeconds(900)),
            row(nyse, "realtime", "104.00", "104.40", NOW),
            row(london, "realtime", "86.00", "86.30", NOW.minus(Duration.ofHours(3))),
            VenueQuote.waiting(stuttgart)), NOW);

    @Test
    void priceSortGroupsByCurrencyInsteadOfRankingAcrossCurrencies() {
        List<String> ascending = venues(board.view(ExchangeFilter.ALL, ExchangeSort.BID, false));
        // EUR before GBP before USD; within EUR by bid; Stuttgart has no bid and goes last in its group.
        assertEquals(List.of("Frankfurt", "Xetra", "Tradegate", "Stuttgart", "London", "New York"), ascending);

        List<String> descending = venues(board.view(ExchangeFilter.ALL, ExchangeSort.BID, true));
        assertEquals(List.of("Tradegate", "Xetra", "Frankfurt", "Stuttgart", "London", "New York"), descending);
        assertNotEquals("New York", descending.get(0), "104 USD is not ranked above 99.90 EUR");
    }

    @Test
    void aVenueThatHasNotAnsweredYetKeepsWhatItSaidBefore() {
        ExchangeBoard again = new ExchangeBoard(board.instrument(), List.of(VenueQuote.waiting(xetra), row(tradegate, "realtime", "99.95", "100.10", NOW), VenueQuote.waiting(stuttgart)), NOW);
        assertFalse(again.complete());
        ExchangeBoard shown = again.over(board);
        assertEquals(new BigDecimal("99.80"), shown.row(xetra.id()).orElseThrow().bid().orElseThrow().price());
        assertEquals(Freshness.STALE, shown.row(xetra.id()).orElseThrow().freshness(), "but not as a price of now");
        assertEquals(new BigDecimal("99.95"), shown.row(tradegate.id()).orElseThrow().bid().orElseThrow().price());
        assertEquals(Freshness.WAITING, shown.row(stuttgart.id()).orElseThrow().freshness(), "it has never said anything");
    }

    @Test
    void relativeSpreadComparesAcrossCurrencies() {
        List<String> tightest = venues(board.view(ExchangeFilter.ALL, ExchangeSort.SPREAD_PERCENT, false));
        assertEquals("Tradegate", tightest.get(0));
        assertEquals("Stuttgart", tightest.get(tightest.size() - 1));
        assertEquals(new BigDecimal("0.1500"), board.row(tradegate.id()).orElseThrow().spreadPercent().orElseThrow());
        assertEquals(new BigDecimal("0.15"), board.row(tradegate.id()).orElseThrow().spread().orElseThrow());
    }

    @Test
    void sortsByVenueCurrencyAndFreshness() {
        assertEquals(List.of("Frankfurt", "London", "New York", "Stuttgart", "Tradegate", "Xetra"),
                venues(board.view(ExchangeFilter.ALL, ExchangeSort.VENUE, false)));
        assertEquals(List.of("Frankfurt", "Stuttgart", "Tradegate", "Xetra", "London", "New York"),
                venues(board.view(ExchangeFilter.ALL, ExchangeSort.CURRENCY, false)));
        List<String> byFreshness = venues(board.view(ExchangeFilter.ALL, ExchangeSort.FRESHNESS, false));
        assertEquals(Set.of("Xetra", "Tradegate", "New York"), Set.copyOf(byFreshness.subList(0, 3)));
        assertEquals(List.of("Frankfurt", "London", "Stuttgart"), byFreshness.subList(3, 6));
    }

    @Test
    void filtersByVenueCurrencyAndCurrentness() {
        assertEquals(List.of("Tradegate"), venues(board.view(new ExchangeFilter("tgat", "", false), ExchangeSort.VENUE, false)));
        assertEquals(List.of("New York"), venues(board.view(ExchangeFilter.ALL.withCurrency("usd"), ExchangeSort.VENUE, false)));
        assertEquals(List.of("Frankfurt", "New York", "Tradegate", "Xetra"),
                venues(board.view(ExchangeFilter.ALL.withOnlyCurrent(true), ExchangeSort.VENUE, false)),
                "stale London and waiting Stuttgart are hidden, delayed Frankfurt stays");
        assertEquals(Set.of("EUR", "GBP", "USD"), board.currencies());
    }

    @Test
    void bestPricesAreMarkedPerCurrencyOnly() {
        assertEquals(Optional.of(tradegate), board.bestBid("EUR").map(VenueQuote::listing));
        assertEquals(Optional.of(tradegate), board.bestAsk("EUR").map(VenueQuote::listing));
        assertTrue(board.isBestBid(board.row(tradegate.id()).orElseThrow()));
        assertFalse(board.isBestBid(board.row(xetra.id()).orElseThrow()));
        assertTrue(board.bestBid("USD").isEmpty(), "a single venue in a currency has nothing to compare with");
        assertTrue(board.bestBid("GBP").isEmpty(), "stale prices are not marked as best");
    }

    @Test
    void delayedQualityNamesAreRecognised() {
        assertTrue(VenueQuote.delayed("delayed"));
        assertTrue(VenueQuote.delayed("DLY"));
        assertTrue(VenueQuote.delayed("verzögert"));
        assertFalse(VenueQuote.delayed("realtime"));
        assertFalse(VenueQuote.delayed(null));
    }

    private static VenueQuote row(Listing listing, String quality, String bid, String ask, Instant time) {
        MarketDataSnapshot snapshot = snapshot(listing, quality, bid, ask, time);
        return new VenueQuote(listing, Optional.of(snapshot), Freshness.WAITING, Optional.empty())
                .at(NOW, Duration.ofMinutes(15));
    }

    private static List<String> venues(List<VenueQuote> rows) {
        return rows.stream().map(VenueQuote::venue).toList();
    }
}
