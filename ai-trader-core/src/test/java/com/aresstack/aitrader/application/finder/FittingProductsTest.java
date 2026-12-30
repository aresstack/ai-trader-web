package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.FittingProducts.State;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.aresstack.aitrader.application.finder.AnswerFixtures.product;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FittingProductsTest {
    private static final Instrument SHARE = new Instrument("DEMO", "Demo AG", "DMO", "Aktie", "", "", null, List.of());

    @Test
    void whatKeepsTheTaughtRulesComesBeforeTheBetterFigure() {
        List<String> order = Stream.of(product("A", Fit.NO_GAIN, 0, 9), product("B", Fit.SUITABLE, 1, 5), product("C", Fit.SUITABLE, 0, 1), product("D", Fit.SUITABLE, 0, 2))
                .sorted(FittingProduct.BEST_FIRST).map(found -> found.product().wkn()).toList();
        assertEquals(List.of("D", "C", "B", "A"), order);
        assertTrue(product("C", Fit.SUITABLE, 0, 1).recommended());
        assertTrue(!product("B", Fit.SUITABLE, 1, 1).recommended() && !product("A", Fit.NO_GAIN, 0, 1).recommended());
    }

    @Test
    void theSuggestionIsTheFirstKindWithAProductThatFits() {
        Map<ProductFamily, List<FittingProduct>> found = new LinkedHashMap<>();
        found.put(ProductFamily.KNOCK_OUT, List.of());
        found.put(ProductFamily.WARRANT, List.of(product("A", Fit.TOO_LARGE, 0, 1)));
        found.put(ProductFamily.DISCOUNT, List.of(product("B", Fit.SUITABLE, 0, 1), product("C", Fit.SUITABLE, 1, 1)));
        Result result = new Result(request(), State.DONE, null, found, null, null, null, null, 3, 3, null, Instant.EPOCH);
        assertEquals("B", result.best().orElseThrow().product().wkn());
        assertEquals(List.of("A", "B"), result.bestOfEach().stream().map(product -> product.product().wkn()).toList());
        assertEquals(3, result.all().size());
        assertEquals(List.of(ProductFamily.KNOCK_OUT, ProductFamily.WARRANT, ProductFamily.DISCOUNT), List.copyOf(result.products().keySet()));
    }

    @Test
    void withoutFindersTheSearchSaysSoInsteadOfStayingSilent() {
        List<Result> heard = new ArrayList<>();
        FittingProducts.none().search(request(), heard::add).close();
        assertEquals(State.FAILED, heard.getFirst().state());
        assertTrue(heard.getFirst().finished() && heard.getFirst().best().isEmpty() && !heard.getFirst().message().isBlank());
    }

    @Test
    void theUsualExpectationFollowsTheProfileAndTheShare() {
        Expectation weeks = UsualExpectation.of(TraderProfile.standard(), new BigDecimal("96.2"), 0.30, View.RISES);
        // 30 % a year are 8.3 % in the 28 days of "Einige Wochen"; levels lie on a grid of half a euro.
        assertEquals(28, weeks.days());
        assertEquals(new BigDecimal("104"), weeks.target());
        assertEquals(new BigDecimal("92"), weeks.stop());
        assertEquals(Money.eur("2000"), weeks.stake());
        assertEquals(Money.eur("100"), weeks.lossLimit());
        Expectation falls = UsualExpectation.of(TraderProfile.standard().withHorizon(TraderProfile.Horizon.MONTHS), new BigDecimal("96.2"), 0.30, View.FALLS);
        assertEquals(126, falls.days());
        assertTrue(falls.target().doubleValue() < 80 && falls.stop().doubleValue() > 100, falls.toString());
    }

    @Test
    void everyPriceGetsAUsableExpectation() {
        for (String price : List.of("0.0123", "0.85", "4.2", "17", "96.20", "873.5", "24310.7")) {
            for (TraderProfile.Horizon horizon : TraderProfile.Horizon.values()) {
                for (View view : View.values()) {
                    Expectation usual = UsualExpectation.of(TraderProfile.standard().withHorizon(horizon), new BigDecimal(price), 0, view);
                    double now = Double.parseDouble(price);
                    if (view == View.RISES) assertTrue(usual.stop().doubleValue() < now && usual.target().doubleValue() > now, usual.toString());
                    if (view == View.FALLS) assertTrue(usual.stop().doubleValue() > now && usual.target().doubleValue() < now, usual.toString());
                }
            }
        }
    }

    @Test
    void levelsAreRoundedTheWayOneSaysThem() {
        assertEquals("104", UsualExpectation.round(104.17).toPlainString());
        assertEquals("96.5", UsualExpectation.round(96.42).toPlainString());
        assertEquals("875", UsualExpectation.round(873.6).toPlainString());
        assertEquals("24300", UsualExpectation.round(24310.7).toPlainString());
        assertEquals("4.24", UsualExpectation.round(4.238).toPlainString());
    }

    private static Request request() {
        return Request.of(SHARE, new Expectation(View.RISES, BigDecimal.TEN, 28, Money.eur("1000"), null));
    }
}
