package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.aresstack.aitrader.application.ReviewOrderDraft.Hint.*;
import static org.junit.jupiter.api.Assertions.*;

class ReviewOrderDraftTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);
    private final ReviewOrderDraft review = new ReviewOrderDraft();
    private final Listing listing = new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Test", "EUR", BigDecimal.ONE);
    private final MarketDataSnapshot quote = new MarketDataSnapshot(listing, "realtime",
            quote("10.10"), quote("10.00"), quote("10.20"), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Instant.EPOCH);

    @Test void estimatesMarketBuyAtAskAndChecksCashInListingCurrency() {
        var result = review.review(draft(OrderDraft.Side.BUY, OrderDraft.Type.MARKET, "50", null, null),
                quote, List.of(new AccountCash("EUR", new BigDecimal("400"))), TODAY);
        assertEquals(new BigDecimal("10.20"), result.referencePrice().orElseThrow());
        assertEquals(0, new BigDecimal("510").compareTo(result.estimatedValue().orElseThrow()));
        assertEquals(List.of(EXCEEDS_AVAILABLE_CASH), result.hints());
        var otherCurrency = review.review(draft(OrderDraft.Side.BUY, OrderDraft.Type.MARKET, "1", null, null),
                quote, List.of(new AccountCash("USD", BigDecimal.TEN)), TODAY);
        assertEquals(List.of(NO_CASH_IN_LISTING_CURRENCY), otherCurrency.hints());
    }

    /** One euro is 1.25 dollars or 0.80 pounds. */
    private final ReviewOrderDraft converting = new ReviewOrderDraft(new SharedCurrencyRates(ReferenceRateSource.fixed(
            ReferenceRateTable.of("Referenzkurs der EZB", List.of(TODAY), Map.of("USD", new double[]{1.25}, "GBP", new double[]{0.8}))),
            Clock.fixed(TODAY.atTime(17, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC), Runnable::run));

    /** Fifty pieces at a limit of ten, in the currency of the venue. */
    private ReviewOrderDraft.Review foreign(ReviewOrderDraft reviewer, OrderDraft.Side side, String currency, AccountCash... cash) {
        Listing abroad = new Listing(new ListingId("SYN.NYS"), "SYN", "NYS", "New York", currency, BigDecimal.ONE);
        return reviewer.review(new OrderDraft(abroad, side, OrderDraft.Type.LIMIT, new BigDecimal("50"), BigDecimal.TEN, null, null), null, List.of(cash), TODAY);
    }

    private static AccountCash cash(String currency, String amount) {
        return new AccountCash(currency, new BigDecimal(amount));
    }

    @Test void aForeignOrderIsComparedWithTheCashOfTheAccount() {
        var enough = foreign(converting, OrderDraft.Side.BUY, "USD", cash("EUR", "400"));
        assertEquals(0, new BigDecimal("500").compareTo(enough.estimatedValue().orElseThrow()));
        assertEquals("USD", enough.currency());
        assertEquals("EUR", enough.accountValue().orElseThrow().currency());
        assertEquals(0, new BigDecimal("400").compareTo(enough.accountValue().orElseThrow().amount()));
        assertEquals(List.of(), enough.hints());
        assertEquals(List.of(EXCEEDS_AVAILABLE_CASH), foreign(converting, OrderDraft.Side.BUY, "USD", cash("EUR", "399.99")).hints());
        // Whichever cash covers the order counts; a listing in the account's own currency needs no conversion.
        assertEquals("GBP", foreign(converting, OrderDraft.Side.BUY, "USD", cash("EUR", "10"), cash("GBP", "320")).accountValue().orElseThrow().currency());
        assertTrue(foreign(converting, OrderDraft.Side.BUY, "EUR", cash("EUR", "400")).accountValue().isEmpty());
        assertEquals(List.of(), foreign(converting, OrderDraft.Side.SELL, "USD", cash("EUR", "1")).hints());
    }

    @Test void penceAreNotPounds() {
        var order = foreign(converting, OrderDraft.Side.BUY, "GBp", cash("GBP", "5"));
        assertEquals(0, new BigDecimal("5").compareTo(order.accountValue().orElseThrow().amount()), "five hundred pence");
        assertEquals(List.of(), order.hints());
        assertEquals(List.of(EXCEEDS_AVAILABLE_CASH), foreign(converting, OrderDraft.Side.BUY, "GBp", cash("EUR", "6")).hints());
    }

    @Test void withoutARateNothingIsCompared() {
        var unknown = foreign(converting, OrderDraft.Side.BUY, "CHF", cash("EUR", "1"));
        assertTrue(unknown.accountValue().isEmpty());
        assertEquals(List.of(NO_CASH_IN_LISTING_CURRENCY), unknown.hints());
    }

    @Test void flagsCrossingLimitsAndImmediateStops() {
        assertTrue(review.review(draft(OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, "1", "10.50", null),
                quote, List.of(), TODAY).hints().contains(LIMIT_CROSSES_MARKET));
        assertFalse(review.review(draft(OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, "1", "9.50", null),
                quote, List.of(), TODAY).hints().contains(LIMIT_CROSSES_MARKET));
        assertTrue(review.review(draft(OrderDraft.Side.SELL, OrderDraft.Type.STOP, "1", null, "10.50"),
                quote, List.of(), TODAY).hints().contains(STOP_TRIGGERS_IMMEDIATELY));
        assertTrue(review.review(draft(OrderDraft.Side.BUY, OrderDraft.Type.STOP_LIMIT, "1", "11", "10.00"),
                quote, List.of(), TODAY).hints().contains(STOP_TRIGGERS_IMMEDIATELY));
    }

    @Test void neverGuessesWithoutQuoteOrPriceFactor() {
        var noQuote = review.review(draft(OrderDraft.Side.SELL, OrderDraft.Type.MARKET, "1", null, null),
                null, List.of(), TODAY);
        assertTrue(noQuote.estimatedValue().isEmpty());
        assertEquals(List.of(NO_REFERENCE_PRICE), noQuote.hints());
        Listing unknownFactor = new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Test", "EUR", null);
        var unknown = review.review(new OrderDraft(unknownFactor, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT,
                BigDecimal.ONE, BigDecimal.ONE, null, TODAY.minusDays(1)), null, List.of(), TODAY);
        assertTrue(unknown.estimatedValue().isEmpty());
        assertEquals(List.of(PRICE_FACTOR_UNKNOWN, VALID_UNTIL_IN_PAST), unknown.hints());
    }

    @Test void startsTrailingStopFromTheTradedQuoteSide() {
        var sell = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.TRAILING_STOP, BigDecimal.TEN)
                .trailingOffset(new TrailingOffset(new BigDecimal("10"), TrailingOffset.Unit.PERCENT)).build();
        var result = review.review(sell, quote, List.of(), TODAY);
        assertEquals(0, new BigDecimal("9").compareTo(result.referencePrice().orElseThrow()), "10 % below the bid");
        assertEquals(0, new BigDecimal("90").compareTo(result.estimatedValue().orElseThrow()));
        assertEquals(List.of(NO_REFERENCE_PRICE), review.review(sell, null, List.of(), TODAY).hints());
    }

    @Test void estimatesOcoAtTheStopAndFlagsBothLegs() {
        var oco = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.OCO, BigDecimal.TEN)
                .limit(new BigDecimal("9.90")).stop(new BigDecimal("9.50")).build();
        var result = review.review(oco, quote, List.of(), TODAY);
        assertEquals(new BigDecimal("9.50"), result.referencePrice().orElseThrow());
        assertEquals(List.of(LIMIT_CROSSES_MARKET), result.hints());
    }

    @Test void reviewsFollowUpSeparatelyWithoutCashCheckAndAddsVenueFindings() {
        var stopLoss = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.STOP, new BigDecimal("50"))
                .stop(new BigDecimal("9")).build();
        var buy = OrderDraft.builder(listing, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal("50"))
                .limit(new BigDecimal("10")).followUp(stopLoss).build();
        var result = review.review(buy, quote, List.of(new AccountCash("EUR", new BigDecimal("600"))), TODAY,
                OrderCapabilities.unknown("offen"));
        assertEquals(List.of(), result.hints());
        var followUp = result.followUp().orElseThrow();
        assertEquals(0, new BigDecimal("450").compareTo(followUp.estimatedValue().orElseThrow()));
        assertEquals(List.of(), followUp.hints());
        assertTrue(result.rejected());
        assertTrue(result.findings().contains(new OrderFormRules.Finding(OrderFormRules.Violation.CAPABILITIES_UNKNOWN, true)));
        assertFalse(review.review(buy, quote, List.of(), TODAY).rejected(), "no capabilities, no venue findings");
    }

    private OrderDraft draft(OrderDraft.Side side, OrderDraft.Type type, String quantity, String limit, String stop) {
        return new OrderDraft(listing, side, type, new BigDecimal(quantity),
                limit == null ? null : new BigDecimal(limit), stop == null ? null : new BigDecimal(stop), null);
    }

    private static Optional<MarketDataSnapshot.Quote> quote(String price) {
        return Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.ONE, Instant.EPOCH));
    }
}
