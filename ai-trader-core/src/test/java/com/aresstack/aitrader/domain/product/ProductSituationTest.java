package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductSituation.Prices;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductCurve;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.*;

/** A share at 100, products with a tenth of it and a curve simple enough to check every figure in the head. */
class ProductSituationTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
    private static final Instrument PRODUCT = new Instrument("DEMO-W", "Demo W", "", "EUR", "", "", null, List.of(), "", "Optionsschein");
    private static final Instrument SHARE = new Instrument("DEMO-A", "Demo Industrie AG", "", "EUR", "", "", null, List.of(), "", "Aktie");
    private static final double START = 100;
    /** Time value of one piece, gone on the last day. */
    private static final double TIME = 0.5;

    private static DerivativeTerms terms(ProductType type, String strike, String cap, String barrier, Integer days) {
        LocalDate end = days == null ? null : TODAY.plusDays(days);
        return new DerivativeTerms(InstrumentRef.of(PRODUCT), type, Optional.empty(), "EUR", "EUR", number(strike), number(cap), number(barrier), new BigDecimal("0.1"),
                end, end, null, false, false, "", null, "Test", Instant.EPOCH);
    }

    private static BigDecimal number(String text) {
        return text == null ? null : new BigDecimal(text);
    }

    /** The payout plus a time value that fades evenly. */
    private static ProductCurve curve(DerivativeTerms terms, Integer days) {
        return new ProductCurve() {
            @Override public DerivativeTerms terms() { return terms; }
            @Override public double start() { return START; }
            @Override public double price() { return worth(START, 0, 0, false); }
            @Override public double spread() { return 0.02; }
            @Override public OptionalInt days() { return days == null ? OptionalInt.empty() : OptionalInt.of(days); }
            @Override public OptionalDouble volatility() { return OptionalDouble.empty(); }
            @Override public boolean volatilityFitted() { return false; }
            @Override public double worth(double underlying, int day, double shift, boolean touched) {
                if (terms.type().hasBarrier() && (touched || beyondBarrier(underlying))) return 0;
                double sign = terms.type().gainsWhenUnderlyingRises() ? 1 : -1;
                double reached = terms.cap() == null ? underlying : sign > 0 ? Math.min(underlying, terms.cap().doubleValue()) : Math.max(underlying, terms.cap().doubleValue());
                double inner = Math.max(0, sign * (reached - terms.strike().doubleValue())) / 10;
                return inner + (days == null || day >= days ? 0 : TIME * (1 - day / (double) days));
            }
        };
    }

    private static ProductSituation situation(DerivativeTerms terms, Integer days, Holding holding) {
        ProductLink link = ProductLink.searching(PRODUCT).withTerms(terms, Optional.empty(), Instant.EPOCH).to(SHARE, Optional.empty());
        ProductCurve curve = curve(terms, days);
        return new ProductSituation(link, holding, new Prices(BigDecimal.valueOf(curve.price() - 0.01), BigDecimal.valueOf(curve.price() + 0.01), new BigDecimal("100"), null), curve, "", TODAY);
    }

    private static Holding pieces(int quantity, String cost) {
        return new Holding(BigDecimal.valueOf(quantity), Optional.ofNullable(number(cost)));
    }

    private static void near(double expected, BigDecimal actual) {
        assertEquals(expected, actual.doubleValue(), 0.005);
    }

    @Test void aHoldingIsToldInItsOwnSize() {
        ProductSituation call = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 100), 100, pieces(1000, "0.40"));
        near(490, call.value().orElseThrow().amount());
        near(90, call.profit().orElseThrow().amount());
        near(0.225, call.profitShare().orElseThrow());
        near(5, call.lossPerDay().orElseThrow().amount());
        near(0.01, call.lossPerDayShare().orElseThrow());
        near(104, call.breakEven().orElseThrow().price());
        near(0.04, call.breakEven().orElseThrow().move());
        assertEquals(OptionalLong.of(100), call.daysLeft());
        assertEquals("EUR", call.value().orElseThrow().currency());
    }

    @Test void withoutAHoldingItIsAPurchaseNow() {
        ProductSituation call = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 100), 100, null);
        near(0.49, call.value().orElseThrow().amount());
        assertTrue(call.profit().isEmpty());
        near(105.1, call.breakEven().orElseThrow().price());
    }

    @Test void aHoldingOfUnknownCostHasNoProfit() {
        ProductSituation call = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 100), 100, pieces(10, null));
        near(4.9, call.value().orElseThrow().amount());
        assertTrue(call.profit().isEmpty());
        near(105.1, call.breakEven().orElseThrow().price());
    }

    @Test void whatIsBoughtForFallingPricesIsReadTheOtherWayRound() {
        ProductSituation put = situation(terms(ProductType.CLASSIC_PUT, "100", null, null, 100), 100, pieces(1000, "0.40"));
        near(96, put.breakEven().orElseThrow().price());
        near(-0.04, put.breakEven().orElseThrow().move());
        near(-10, put.leverage().orElseThrow());
    }

    @Test void theOutlookTellsWhatASaleBringsThen() {
        ProductSituation call = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 100), 100, pieces(100, "0.40"));
        assertEquals(List.of(TODAY, TODAY.plusDays(14), TODAY.plusDays(100)), call.outlookDays());
        assertEquals(List.of(-10, -5, 0, 5, 10), call.outlook().stream().map(ProductSituation.Outlook::percent).toList());
        ProductSituation.Outlook up = call.outlook().get(4);
        near(110, up.underlying());
        near(149, up.values().get(0).amount());
        near(142, up.values().get(1).amount());
        near(100, up.values().get(2).amount());
    }

    @Test void shortlyBeforeTheEndTheOutlookHasFewerDays() {
        assertEquals(List.of(TODAY, TODAY.plusDays(9)), situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 9), 9, null).outlookDays());
        assertEquals(List.of(TODAY), situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 0), 0, null).outlookDays());
        assertEquals(List.of(TODAY, TODAY.plusDays(14)), situation(terms(ProductType.TURBO_LONG, "90", null, "90", null), null, null).outlookDays());
    }

    @Test void pricesOfShareAndProductAreConvertedBothWays() {
        ProductSituation call = situation(terms(ProductType.CLASSIC_CALL, "100", null, null, 100), 100, null);
        LocalDate day = TODAY.plusDays(50);
        near(1.24, call.priceAt(new BigDecimal("110"), day).orElseThrow());
        near(110, call.underlyingAt(new BigDecimal("1.24"), day).orElseThrow());
        assertEquals(Optional.empty(), call.underlyingAt(new BigDecimal("0.10"), day), "it brings that at any price");
        assertEquals(Optional.empty(), call.underlyingAt(new BigDecimal("500"), day), "and that at none");
    }

    @Test void aKnockOutEndsAtItsBarrier() {
        ProductSituation turbo = situation(terms(ProductType.TURBO_LONG, "90", null, "90", null), null, pieces(100, "1.20"));
        near(-0.1, turbo.barrier().orElseThrow().move());
        assertFalse(turbo.knockedOut());
        near(102.1, turbo.breakEven().orElseThrow().price());
        near(0, turbo.priceAt(new BigDecimal("89"), TODAY).orElseThrow());
        assertEquals(OptionalLong.empty(), turbo.daysLeft());
        assertTrue(turbo.most().isEmpty());

        ProductSituation fallen = situation(terms(ProductType.TURBO_LONG, "90", null, "101", null), null, pieces(100, "1.20"));
        assertTrue(fallen.knockedOut());
        assertTrue(fallen.lossPerDay().isEmpty());
    }

    @Test void aCapLimitsWhatItCanBring() {
        ProductSituation spread = situation(terms(ProductType.DISCOUNT_CALL, "90", "105", null, 100), 100, pieces(100, "1.70"));
        near(1.5, spread.most().orElseThrow());
        assertTrue(spread.breakEven().isEmpty(), "it pays less at best than it cost");
        near(105, spread.cap().orElseThrow().price());
    }

    @Test void withoutPricesTheTermsStillTell() {
        DerivativeTerms terms = terms(ProductType.CLASSIC_CALL, "110", null, null, 30);
        ProductLink link = ProductLink.searching(PRODUCT).withTerms(terms, Optional.empty(), Instant.EPOCH).to(SHARE, Optional.empty());
        ProductSituation bare = new ProductSituation(link, null, new Prices(null, null, new BigDecimal("100"), null), null, "Kein Kurs.", TODAY);
        near(0.1, bare.strike().orElseThrow().move());
        assertEquals(OptionalLong.of(30), bare.daysLeft());
        assertEquals(List.of(), bare.outlook());
        assertEquals(List.of(TODAY), bare.outlookDays());
        assertTrue(bare.value().isEmpty() && bare.lossPerDay().isEmpty() && bare.breakEven().isEmpty() && bare.priceAt(BigDecimal.TEN, TODAY).isEmpty());

        ProductSituation blind = new ProductSituation(link, null, Prices.NONE, null, "Kein Kurs.", TODAY);
        assertNull(blind.strike().orElseThrow().move(), "nothing to compare the strike with");
        assertFalse(blind.knockedOut());
    }

    @Test void aDepotPositionIsAHolding() {
        Holding holding = Holding.of(new AccountPosition("DEMO-W", new BigDecimal("300"), new BigDecimal("1.20"), null)).orElseThrow();
        assertEquals(new BigDecimal("300"), holding.quantity());
        assertEquals(Optional.of(new BigDecimal("1.20")), holding.cost());
        assertEquals(Optional.empty(), Holding.of(new AccountPosition("DEMO-W", BigDecimal.ZERO, BigDecimal.ONE, null)));
        assertEquals(Optional.empty(), Holding.of(new AccountPosition("DEMO-W", BigDecimal.TEN, BigDecimal.ZERO, null)).orElseThrow().cost());
        assertEquals(Optional.empty(), Holding.of(null));
    }

    @Test void aKnockOutWithoutAPriceOfItsShareIsNotOver() {
        DerivativeTerms terms = terms(ProductType.TURBO_LONG, "80", null, "80", null);
        ProductLink link = ProductLink.searching(PRODUCT).withTerms(terms, Optional.empty(), Instant.EPOCH).to(SHARE, Optional.empty());
        ProductSituation unpriced = new ProductSituation(link, null, Prices.NONE, null, "Kein Kurs.", TODAY);
        assertFalse(unpriced.knockedOut());
        near(80, unpriced.barrier().orElseThrow().price());
        assertEquals("", ProductText.sentence(unpriced));
    }
}
