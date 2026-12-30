package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.practice.ProductOffers.Entries;
import com.aresstack.aitrader.application.practice.ProductOffers.Pointed;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A right click on a share offers what the user trades, and a price in a chart is the target. */
class ProductOffersTest {
    private static final Instrument SHARE = new Instrument("DEMO", "Demo AG", "DMO", "Aktie", "", "", null, List.of());
    private static final TraderProfile USUAL = TraderProfile.standard();

    private static Pointed at(String price) {
        return new Pointed(ProductOffers.meant(new BigDecimal(price)), new BigDecimal("100"), "EUR");
    }

    @Test void withoutAPriceTheUsualExpectationIsAskedForTheKindsTheUserTrades() {
        List<Request> requests = ProductOffers.requests(SHARE, USUAL, null);
        assertEquals(1, requests.size(), "only rising prices, as Mein Handel says");
        assertEquals(View.RISES, requests.getFirst().view());
        assertNull(requests.getFirst().expectation(), "target and time are left to the search");
        assertEquals(List.of(ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT, ProductFamily.KNOCK_OUT), requests.getFirst().families());

        List<Request> both = ProductOffers.requests(SHARE, USUAL.withRisingOnly(false).withPreferred(Product.KNOCK_OUT), null);
        assertEquals(List.of(View.RISES, View.FALLS), both.stream().map(Request::view).toList());
        assertEquals(List.of(ProductFamily.KNOCK_OUT, ProductFamily.WARRANT, ProductFamily.DISCOUNT_WARRANT), both.getLast().families());
        assertEquals(List.of(ProductFamily.KNOCK_OUT), ProductOffers.requests(SHARE, USUAL.withProducts(Set.of(Product.SHARE, Product.KNOCK_OUT)), null).getFirst().families());
    }

    @Test void whoBuysOnlySharesIsOfferedNoProducts() {
        assertTrue(ProductOffers.wanted(USUAL));
        assertFalse(ProductOffers.wanted(USUAL.withProducts(Set.of(Product.SHARE, Product.ETF)).withPreferred(Product.SHARE)));
    }

    @Test void aPriceInTheChartIsTheTargetWithAStopHalfAsFarOnTheOtherSide() {
        List<Request> requests = ProductOffers.requests(SHARE, USUAL, at("108.03"));
        assertEquals(1, requests.size());
        Expectation up = requests.getFirst().expectation();
        assertEquals(View.RISES, up.view());
        assertEquals(new BigDecimal("108"), up.target());
        assertEquals(new BigDecimal("96"), up.stop());
        assertEquals(28, up.days());
        assertEquals(Money.eur("2000"), up.stake());
        assertEquals(Money.eur("100"), up.maxLoss());
        assertEquals("EUR", requests.getFirst().currency());

        Expectation down = ProductOffers.requests(SHARE, USUAL.withRisingOnly(false), at("90")).getFirst().expectation();
        assertEquals(View.FALLS, down.view());
        assertEquals(new BigDecimal("90"), down.target());
        assertEquals(new BigDecimal("105"), down.stop());
    }

    @Test void whatIsEnteredForTheShareCountsAsItIs() {
        assertEquals(new BigDecimal("108.03"), ProductOffers.requests(SHARE, USUAL, new Pointed(new BigDecimal("108.03"), new BigDecimal("100"), "EUR"))
                .getFirst().expectation().target(), "to the cent");
        assertEquals(new BigDecimal("97.5"), stop("110", "97.5"));
        assertEquals(new BigDecimal("95"), stop("110", "101"), "above the price it cannot be the stop of a rise");
        assertEquals(new BigDecimal("95"), stop("110", "100"), "nor at the price");
        assertEquals(new BigDecimal("95"), stop("110", "0"));
        Expectation down = ProductOffers.requests(SHARE, USUAL.withRisingOnly(false), new Pointed(new BigDecimal("90"), new BigDecimal("100"), "EUR",
                new BigDecimal("102"))).getFirst().expectation();
        assertEquals(new BigDecimal("102"), down.stop(), "for a fall it lies above");
    }

    private static BigDecimal stop(String target, String stop) {
        return ProductOffers.requests(SHARE, USUAL, new Pointed(new BigDecimal(target), new BigDecimal("100"), "EUR", new BigDecimal(stop))).getFirst().expectation().stop();
    }

    @Test void aPriceThatSaysNothingLeavesTheUsualExpectation() {
        for (String price : List.of("101", "99", "250", "40", "90")) {
            List<Request> requests = ProductOffers.requests(SHARE, USUAL, at(price));
            assertEquals(1, requests.size(), price);
            assertNull(requests.getFirst().expectation(), price + ": too near, too far, or below for somebody who trades rising prices only");
            assertEquals(View.RISES, requests.getFirst().view(), price);
        }
        assertNull(ProductOffers.requests(SHARE, USUAL, new Pointed(BigDecimal.TEN, BigDecimal.ZERO, "EUR")).getFirst().expectation(), "a share without a price");
    }

    @Test void theTicketSellsAgainAtTargetAndStop() {
        Entries entries = ProductOffers.entries(found("0.95", "0.971", "1.6184", "0.5512"));
        assertEquals(BigDecimal.TEN, entries.quantity());
        assertEquals(new BigDecimal("1.618"), entries.target());
        assertEquals(new BigDecimal("0.551"), entries.stop());
        assertEquals(new BigDecimal("16.18"), ProductOffers.entries(found("9.5", "9.71", "16.184", "5.512")).target(), "cents, as the venue writes the price");
    }

    @Test void aLevelThatWouldSellAtOnceIsLeftOut() {
        Entries entries = ProductOffers.entries(found("0.95", "0.97", "0.96", "0.95"));
        assertNull(entries.target());
        assertNull(entries.stop());
        assertNull(ProductOffers.entries(found("0.95", "0.97", "1.6", "0")).stop(), "worthless at the stop");
    }

    private static FittingProduct found(String bid, String ask, String atTarget, String atStop) {
        DerivativeTerms terms = new DerivativeTerms(new InstrumentRef("", "DEMO01", "XX00000DEMO1", "Demo-Call"), ProductType.CLASSIC_CALL, Optional.empty(), "EUR",
                "EUR", new BigDecimal("100"), null, null, new BigDecimal("0.1"), LocalDate.of(2026, 9, 18), LocalDate.of(2026, 9, 18), null, false, false, "Demobank",
                Set.of(), "Demo", null);
        ProductAnswer.Outcome target = outcome("108", atTarget), same = outcome("100", "0.84"), stop = outcome("96", atStop);
        return new FittingProduct(ProductFamily.WARRANT, new ProductAnswer(terms, new BigDecimal(bid), new BigDecimal(ask), BigDecimal.TEN, Money.eur("9.70"), target, same, stop,
                stop, Optional.of(stop), Optional.empty(), Money.eur("0.10"), Optional.empty(), Money.eur("0.20"), Optional.empty(), Money.eur("9.70"), new BigDecimal("6"),
                Optional.empty(), Optional.empty(), false, Optional.empty(), ProductAnswer.Fit.SUITABLE, 1, List.of()), List.of(), "");
    }

    private static ProductAnswer.Outcome outcome(String share, String price) {
        return new ProductAnswer.Outcome(new BigDecimal(share), new BigDecimal(price), Money.eur("1"), BigDecimal.ONE, false);
    }
}
