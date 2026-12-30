package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A few products out of many that leave a choice. */
class VariedChoiceTest {
    private static final LocalDate SEPTEMBER = LocalDate.parse("2026-09-18"), OCTOBER = LocalDate.parse("2026-10-16"), DECEMBER = LocalDate.parse("2026-12-18");

    private static DerivativeTerms terms(String wkn, ProductType type, String strike, String barrier, LocalDate end) {
        return new DerivativeTerms(InstrumentRef.ofWkn(wkn, ""), type, Optional.empty(), "EUR", "EUR", new BigDecimal(strike), null, barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"),
                end, end, null, false, false, "Demo Emittent", Set.of(), "Test", Instant.parse("2026-03-02T09:30:00Z"));
    }

    private static FittingProduct call(String wkn, String strike, LocalDate end) {
        return product(terms(wkn, ProductType.CLASSIC_CALL, strike, null, end));
    }

    private static FittingProduct product(DerivativeTerms terms) {
        ProductAnswer any = AnswerFixtures.results("100", "-10", "-50", ProductAnswer.Fit.SUITABLE);
        return new FittingProduct(ProductFamily.WARRANT, new ProductAnswer(terms, any.bid(), any.ask(), any.quantity(), any.invested(), any.atTarget(), any.unchanged(), any.against5(), any.against10(), any.atStop(), any.breakEven(),
                any.lossPerDay(), any.barrierDistance(), any.spreadCost(), any.fees(), any.largestLoss(), any.leverage(), any.delta(), any.impliedVolatility(), false, any.greeks(), any.fit(), 1, List.of()), List.of(), "");
    }

    private static String chosen(int most, FittingProduct... products) {
        return String.join(" ", VariedChoice.of(List.of(products), most).stream().map(product -> product.product().wkn()).toList());
    }

    @Test
    void twinsAreOneSuggestion() {
        assertEquals("DEMO01 DEMO04 DEMO05", chosen(3, call("DEMO01", "100", SEPTEMBER), call("DEMO02", "102", SEPTEMBER), call("DEMO03", "100", OCTOBER), call("DEMO04", "110", SEPTEMBER), call("DEMO05", "100", DECEMBER)),
                "Two percent more or four weeks later is no other choice.");
    }

    @Test
    void whatIsAlikeOnlyFillsUp() {
        assertEquals("DEMO01 DEMO02 DEMO04", chosen(3, call("DEMO01", "100", SEPTEMBER), call("DEMO02", "101", SEPTEMBER), call("DEMO03", "102", SEPTEMBER), call("DEMO04", "110", SEPTEMBER)),
                "The order of what fits best stays.");
        assertEquals("DEMO01", chosen(3, call("DEMO01", "100", SEPTEMBER)));
        assertEquals("", chosen(3));
    }

    @Test
    void aKnockOutIsToldApartByItsBarrier() {
        DerivativeTerms near = terms("DEMO01", ProductType.TURBO_LONG, "90", "90", null), far = terms("DEMO02", ProductType.TURBO_LONG, "80", "80", null), ending = terms("DEMO03", ProductType.TURBO_LONG, "90", "90", SEPTEMBER);
        assertEquals(List.of(false, false, false, true), List.of(VariedChoice.alike(near, far), VariedChoice.alike(near, ending), VariedChoice.alike(near, terms("DEMO04", ProductType.CLASSIC_CALL, "90", null, null)),
                VariedChoice.alike(near, terms("DEMO05", ProductType.TURBO_LONG, "91", "91", null))));
    }
}
