package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.ideas.IdeaFixtures.TODAY;
import static com.aresstack.aitrader.application.ideas.IdeaFixtures.share;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ideas ask the search of the application: with their own target, stop and time, and take what fits best. */
class SearchedProductsTest {
    private static final IdeaSecurity A = share("A", ""), B = share("B", "");
    private static final TypicalProducts.Need NEED = new TypicalProducts.Need(PriceLevels.of(100, 95, 112), "EUR", TODAY, TODAY.plusDays(42), 0.3, 1.0, 0.02);

    private static ProductAnswer answer(ProductAnswer.Fit fit) {
        return answer(fit, "DEMO01");
    }

    private static ProductAnswer answer(ProductAnswer.Fit fit, String wkn) {
        DerivativeTerms terms = new DerivativeTerms(new InstrumentRef("", wkn, "XX0000" + wkn, "Demo-Call"), ProductType.CLASSIC_CALL, Optional.empty(), "EUR",
                "EUR", new BigDecimal("100"), null, null, new BigDecimal("0.1"), LocalDate.of(2026, 9, 18), LocalDate.of(2026, 9, 18), null, false, false, "Demobank",
                Set.of(), "Demo", null);
        ProductAnswer.Outcome target = outcome("112", "1.62"), same = outcome("100", "0.84"), stop = outcome("95", "0.55");
        return new ProductAnswer(terms, new BigDecimal("0.95"), new BigDecimal("0.97"), BigDecimal.TEN, Money.eur("9.70"), target, same, stop, stop,
                Optional.of(stop), Optional.empty(), Money.eur("0.10"), Optional.empty(), Money.eur("0.20"), Optional.empty(), Money.eur("9.70"),
                new BigDecimal("6"), Optional.of(new BigDecimal("0.58")), Optional.of(new BigDecimal("0.31")), true, Optional.empty(), fit, 1, List.of());
    }

    private static ProductAnswer.Outcome outcome(String share, String price) {
        return new ProductAnswer.Outcome(new BigDecimal(share), new BigDecimal(price), Money.eur("1"), BigDecimal.ONE, false);
    }

    private static FittingProducts.Result result(FittingProducts.Request request, FittingProducts.State state, ProductAnswer.Fit fit) {
        return new FittingProducts.Result(request, state, request.expectation(), Map.of(ProductFamily.WARRANT, List.of(new FittingProduct(ProductFamily.WARRANT, answer(fit), List.of(), ""))),
                null, List.of(), null, "EUR", 1, 1, "", Instant.EPOCH);
    }

    private static SearchedProducts searched(FittingProducts search, int millis) {
        return new SearchedProducts(() -> Optional.of(search), TraderProfile::standard, Duration.ofMillis(millis));
    }

    @Test void theSearchGetsTargetStopAndTimeOfTheIdea() {
        List<FittingProducts.Request> asked = new ArrayList<>();
        AtomicInteger closed = new AtomicInteger();
        IdeaProducts products = searched((request, hears) -> {
            asked.add(request);
            hears.accept(result(request, FittingProducts.State.DONE, ProductAnswer.Fit.SUITABLE));
            return closed::incrementAndGet;
        }, 5000);

        List<Optional<IdeaProduct>> found = products.find(Product.WARRANT, List.of(new IdeaProducts.Wanted(A, NEED), new IdeaProducts.Wanted(B, NEED)));

        assertEquals(List.of("Demo A AG", "Demo B AG"), asked.stream().map(request -> request.underlying().name()).toList());
        Expectation expectation = asked.get(0).expectation();
        assertEquals(Expectation.View.RISES, expectation.view());
        assertEquals(new BigDecimal("112.00"), expectation.target());
        assertEquals(new BigDecimal("95.00"), expectation.stop());
        assertEquals(42, expectation.days());
        assertEquals(TraderProfile.standard().stakePerTrade(), expectation.stake());
        assertEquals(ProductFamily.WARRANT, asked.get(0).families().get(0));
        assertEquals("EUR", asked.get(0).currency(), "the levels of the idea are in its own currency");
        IdeaProduct product = found.get(0).orElseThrow();
        assertFalse(product.typical());
        assertEquals("Demobank", product.terms().issuer());
        assertEquals(0.97, product.price(), 1e-9, "one buys at the ask");
        assertEquals(1.62, product.atTarget(), 1e-9);
        assertEquals(0.55, product.atStop(), 1e-9);
        assertEquals(0.95, product.sale(100, TODAY, null), 1e-9, "and sells at the bid");
        assertEquals(2, closed.get());
        String paper = IdeaText.paper(product);
        assertTrue(paper.startsWith("WKN DEMO01, Demobank, Hebel ") && paper.endsWith(", Spanne 2,1 %"), paper);
        assertEquals("", IdeaText.paper(TypicalProducts.of(Product.WARRANT, NEED).orElseThrow()), "nobody issues the typical one");
    }

    @Test void aSlowSearchDoesNotKeepTheIdeasWaiting() {
        IdeaProducts products = searched((request, hears) -> {
            if (request.underlying().name().startsWith("Demo A")) hears.accept(result(request, FittingProducts.State.SEARCHING, ProductAnswer.Fit.SUITABLE));
            return () -> { };
        }, 60);

        List<Optional<IdeaProduct>> found = products.find(Product.WARRANT, List.of(new IdeaProducts.Wanted(A, NEED), new IdeaProducts.Wanted(B, NEED)));

        assertTrue(found.get(0).isPresent(), "what was found by then counts");
        assertTrue(found.get(1).isEmpty());
    }

    @Test void whatDoesNotFitIsNotSuggested() {
        IdeaProducts products = searched((request, hears) -> {
            hears.accept(result(request, FittingProducts.State.DONE, ProductAnswer.Fit.NO_GAIN));
            return () -> { };
        }, 5000);

        assertTrue(products.find(Product.WARRANT, List.of(new IdeaProducts.Wanted(A, NEED))).get(0).isEmpty());
    }

    @Test void forTheIdeaInFrontTheProductItWasMadeWithStaysWhileItFits() {
        List<FittingProducts.Request> asked = new ArrayList<>();
        AtomicInteger closed = new AtomicInteger();
        List<Consumer<FittingProducts.Result>> hears = new ArrayList<>();
        IdeaProducts products = searched((request, listener) -> {
            asked.add(request);
            hears.add(listener);
            return closed::incrementAndGet;
        }, 5000);
        IdeaProduct before = product("DEMO02");
        List<List<String>> told = new ArrayList<>();

        Subscription search = products.follow(new IdeaProducts.Wanted(A, NEED), List.of(before), found -> told.add(found.stream()
                .map(product -> product.kind() + " " + product.terms().product().wkn()).toList()));
        hears.getFirst().accept(results(asked.getFirst(), Map.of(ProductFamily.WARRANT, List.of())));
        hears.getFirst().accept(results(asked.getFirst(), Map.of(ProductFamily.WARRANT, List.of(found(ProductFamily.WARRANT, "DEMO01", ProductAnswer.Fit.SUITABLE),
                found(ProductFamily.WARRANT, "DEMO02", ProductAnswer.Fit.SUITABLE)))));
        hears.getFirst().accept(results(asked.getFirst(), Map.of(ProductFamily.WARRANT, List.of(found(ProductFamily.WARRANT, "DEMO01", ProductAnswer.Fit.SUITABLE),
                found(ProductFamily.WARRANT, "DEMO02", ProductAnswer.Fit.NO_GAIN)), ProductFamily.KNOCK_OUT, List.of(found(ProductFamily.KNOCK_OUT, "DEMO03", ProductAnswer.Fit.SUITABLE)))));
        search.close();

        assertEquals(List.of(List.of("WARRANT DEMO02"), List.of("WARRANT DEMO01", "KNOCK_OUT DEMO03")), told,
                "nothing is told while there is nothing; the one of the idea stays until it does not fit any more; every kind has its own");
        assertEquals(ProductFamily.WARRANT, asked.getFirst().families().getFirst(), "what is usually traded is looked for first");
        assertTrue(asked.getFirst().families().containsAll(List.of(ProductFamily.KNOCK_OUT, ProductFamily.DISCOUNT)));
        assertEquals(1, closed.get());
    }

    private static FittingProduct found(ProductFamily family, String wkn, ProductAnswer.Fit fit) {
        return new FittingProduct(family, answer(fit, wkn), List.of(), "");
    }

    private static FittingProducts.Result results(FittingProducts.Request request, Map<ProductFamily, List<FittingProduct>> products) {
        return new FittingProducts.Result(request, FittingProducts.State.SEARCHING, request.expectation(), products, null, List.of(), null, "EUR", 1, 3, "", Instant.EPOCH);
    }

    private static IdeaProduct product(String wkn) {
        return new IdeaProduct(Product.WARRANT, answer(ProductAnswer.Fit.SUITABLE, wkn).terms(), 1.0, 0.3, 0.02, TODAY, 100, 0.9, 0.02, TODAY.plusDays(42), 1.6, 0.5);
    }

    @Test void withoutASearchNothingIsFound() {
        IdeaProducts products = new SearchedProducts(Optional::empty, TraderProfile::standard, Duration.ofSeconds(1));

        assertEquals(List.of(Optional.empty()), products.find(Product.WARRANT, List.of(new IdeaProducts.Wanted(A, NEED))));
        assertEquals(List.of(Optional.empty()), searched(FittingProducts.none(), 1000).find(Product.WARRANT, List.of(new IdeaProducts.Wanted(A, NEED))));
    }
}
