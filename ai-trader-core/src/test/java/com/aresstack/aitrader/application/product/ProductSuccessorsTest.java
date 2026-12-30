package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.product.ProductSuccessors.Answer;
import com.aresstack.aitrader.application.product.ProductSuccessors.Successor;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.SwitchText;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.MarketInputs;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer.Fit;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

/** What takes the place of a product that runs out, and what the change costs. The day is March 2, the warrant ends on June 19. */
class ProductSuccessorsTest {
    private static final LocalDate SEPTEMBER = LocalDate.of(2026, 9, 18), DECEMBER = LocalDate.of(2026, 12, 18);

    private final ProductWorld world = new ProductWorld();
    private final List<FittingProducts.Request> asked = new ArrayList<>();
    private final List<FeeRequest> fees = new ArrayList<>();
    private Consumer<FittingProducts.Result> searching;
    private boolean closed;
    private Money fee = Money.eur("5.00");

    private final FittingProducts search = (request, listener) -> {
        asked.add(request);
        searching = listener;
        return () -> closed = true;
    };
    private final CostPlanning costs = (CostPlanning) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {CostPlanning.class}, (proxy, method, arguments) -> {
        fees.add((FeeRequest) arguments[0]);
        return fee == null ? FeeQuote.unknown("", "kein Tarif") : FeeQuote.estimated(fee, "1", "rule");
    });

    private ProductSuccessors successors() {
        return new ProductSuccessors(() -> Optional.of(search), world.situations(), world.analysis, costs, world.environment(java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC)));
    }

    /** The user holds 300 warrants, worth 360 euros. */
    private ProductSituation held() {
        world.tradedNow();
        world.curves.put("DEMOW1", straight(world.links.get("DEMO-W").terms().orElseThrow()));
        world.holds("DEMO-W", "300", "1.10");
        return world.situations().now(WARRANT);
    }

    private FittingProduct found(String wkn, String strike, LocalDate end, String ask, Fit fit) {
        return found(terms(product("", "Demo " + wkn, wkn), ProductType.CLASSIC_CALL, strike, null, end), ask, fit);
    }

    /** Offered for two cents more than it brings, while the share stands at 100. */
    private FittingProduct found(DerivativeTerms terms, String ask, Fit fit) {
        world.curves.put(terms.product().wkn(), straight(terms));
        BigDecimal price = new BigDecimal(ask);
        ProductAnswer.Outcome none = new ProductAnswer.Outcome(new BigDecimal("100"), price, Money.eur("0"), BigDecimal.ZERO, false);
        return new FittingProduct(ProductFamily.of(terms.type()).orElseThrow(), new ProductAnswer(terms, price.subtract(new BigDecimal("0.02")), price, BigDecimal.TEN,
                Money.eur("20"), none, none, none, none, Optional.empty(), Optional.empty(), Money.eur("0"), Optional.empty(), Money.eur("0.20"), Optional.empty(), Money.eur("20"),
                BigDecimal.TEN, Optional.empty(), Optional.empty(), false, Optional.empty(), fit, 1, List.of()), List.of(), "");
    }

    private void answers(FittingProducts.State state, String message, FittingProduct... products) {
        FittingProducts.Request request = asked.getLast();
        MarketInputs inputs = new MarketInputs(Sourced.of(new BigDecimal("100"), NOW, "Test", DataQuality.LIVE), null, null, null, NOW);
        searching.accept(new FittingProducts.Result(request, state, null, Map.of(request.families().getFirst(), List.of(products)), null, List.of(), inputs, "USD", 1, 1, message, NOW));
    }

    private List<Answer> find(ProductSituation old) {
        List<Answer> heard = new ArrayList<>();
        successors().find(old, heard::add);
        return heard;
    }

    private static List<String> names(Answer answer) {
        return answer.successors().stream().map(one -> one.product().product().wkn()).toList();
    }

    // ── What is looked for ──────────────────────────────────────

    @Test void theSameKindIsLookedForWithALaterEnd() {
        find(held());
        FittingProducts.Request request = asked.getFirst();
        assertEquals(SHARE, request.underlying());
        assertEquals(View.RISES, request.view());
        assertEquals(List.of(ProductFamily.WARRANT), request.families());
        assertEquals(LocalDate.of(2026, 7, 19), request.limits().endsAfter(), "a month longer than the old one");
        assertNull(request.limits().barrierDistance());
        assertNull(request.expectation(), "what the user usually trades");
    }

    @Test void theBarrierOfASuccessorIsNotCloserAndNeverJustAsNear() {
        assertEquals(0.12, barrier("88"), 1e-9, "as far away as now");
        assertEquals(0.075, barrier("97"), 1e-9, "far enough that nobody is warned again at once");
        assertEquals(0.5, barrier("20"), 1e-9);
        assertEquals(0.075, barrier("104"), 1e-9, "the old one is gone");
        assertNull(asked.getLast().limits().endsAfter(), "both live without end");
    }

    private double barrier(String level) {
        world.tradedNow();
        world.links.put("DEMO-W", link(WARRANT, terms(WARRANT, ProductType.TURBO_LONG, level, level, null)));
        world.curve = straight(world.links.get("DEMO-W").terms().orElseThrow());
        find(world.situations().now(WARRANT));
        assertEquals(List.of(ProductFamily.KNOCK_OUT), asked.getLast().families());
        return asked.getLast().limits().barrierDistance();
    }

    // ── What is suggested ───────────────────────────────────────

    @Test void upToThreeThatDifferAreSuggestedInTheirOrder() {
        List<Answer> heard = find(held());
        answers(FittingProducts.State.SEARCHING, "Suche Optionsscheine …");
        assertEquals(new Answer(false, List.of(), "Sucht einen Nachfolger …"), heard.getLast());
        answers(FittingProducts.State.DONE, "", found("DEMO1", "100", SEPTEMBER, "2.00", Fit.SUITABLE), found("DEMO2", "101", SEPTEMBER, "1.95", Fit.SUITABLE),
                found("DEMO3", "100", DECEMBER, "2.50", Fit.SUITABLE), found("DEMOW1", "110", LocalDate.of(2026, 6, 19), "1.22", Fit.SUITABLE),
                found("DEMO4", "110", SEPTEMBER, "1.40", Fit.SUITABLE), found("DEMO5", "90", SEPTEMBER, "2.80", Fit.NO_GAIN));
        assertTrue(heard.getLast().finished());
        assertEquals(List.of("DEMO1", "DEMO3", "DEMO4"), names(heard.getLast()), "not a second one like the first, not the old one, none that does not fit");
        assertEquals("", heard.getLast().message());

        answers(FittingProducts.State.DONE, "", found("DEMO1", "100", SEPTEMBER, "2.00", Fit.SUITABLE), found("DEMO2", "101", SEPTEMBER, "1.95", Fit.SUITABLE));
        assertEquals(List.of("DEMO1", "DEMO2"), names(heard.getLast()), "alike is better than nothing");
    }

    @Test void whyThereIsNothingIsTold() {
        List<Answer> heard = find(held());
        answers(FittingProducts.State.DONE, "", found("DEMO5", "90", SEPTEMBER, "2.80", Fit.NO_GAIN));
        assertEquals("Es gibt gerade keinen passenden Nachfolger.", heard.getLast().message());
        answers(FittingProducts.State.FAILED, "Der Finder antwortet nicht.");
        assertEquals(new Answer(true, List.of(), "Der Finder antwortet nicht."), heard.getLast());
    }

    @Test void whatNeedsNoSuccessorIsNotLookedFor() {
        world.tradedNow();
        assertEquals("Eine Aktie braucht keinen Nachfolger.", find(world.situations().now(SHARE)).getFirst().message());
        world.links.put("DEMO-W", link(WARRANT, terms(WARRANT, ProductType.FACTOR_LONG, "100", null, null)));
        assertEquals("Das Papier läuft ohne Ende und braucht keinen Nachfolger.", find(world.situations().now(WARRANT)).getFirst().message());
        world.links.put("DEMO-W", link(WARRANT, terms(WARRANT, ProductType.REVERSE_CONVERTIBLE, "100", null, SEPTEMBER)));
        assertFalse(ProductSuccessors.possible(world.situations().now(WARRANT)));
        world.links.computeIfPresent("DEMO-W", (id, link) -> link.unanswered());
        assertEquals("Der Basiswert ist nicht bekannt.", find(world.situations().now(WARRANT)).getFirst().message());
        assertEquals(List.of(), asked);
    }

    // ── What the change costs ───────────────────────────────────

    @Test void theMoneyFromTheSalePaysForWholePiecesAndBothFees() {
        List<Answer> heard = find(held());
        answers(FittingProducts.State.DONE, "", found("DEMO1", "100", SEPTEMBER, "2.02", Fit.SUITABLE));
        Successor one = heard.getLast().successors().getFirst();
        // 300 pieces at 1.20 less 5.00 for the sale and 5.00 for the purchase are 350.00.
        assertEquals(new BigDecimal("173"), one.situation().holding().orElseThrow().quantity());
        assertEquals(Money.eur("0.54"), one.change().orElseThrow().rest());
        assertEquals("", one.gap());
        assertEquals("Der Wechsel kostet etwa 13,46 €: 10,00 € Gebühren und 3,46 € Spanne.", SwitchText.cost(one.change().orElseThrow()));
        assertEquals("STU", fees.getFirst().venue());
        assertEquals("WARRANT", fees.getFirst().productGroup());
        assertEquals(new BigDecimal("300"), fees.getFirst().quantity());
        assertEquals(LocalDate.of(2026, 6, 19), one.change().orElseThrow().day());
    }

    @Test void anUnknownFeeIsAnAssumptionAndSaysSo() {
        fee = null;
        List<Answer> heard = find(held());
        answers(FittingProducts.State.DONE, "", found("DEMO1", "100", SEPTEMBER, "2.02", Fit.SUITABLE));
        assertTrue(SwitchText.cost(heard.getLast().successors().getFirst().change().orElseThrow()).contains("20,00 € Gebühren (geschätzt)"));
    }

    @Test void whoHoldsNothingSeesOnlyWhatThereIs() {
        world.tradedNow();
        world.curves.put("DEMOW1", straight(world.links.get("DEMO-W").terms().orElseThrow()));
        List<Answer> heard = find(world.situations().now(WARRANT));
        answers(FittingProducts.State.DONE, "", found("DEMO1", "100", SEPTEMBER, "2.02", Fit.SUITABLE));
        Successor one = heard.getLast().successors().getFirst();
        assertEquals(Optional.empty(), one.change());
        assertEquals("", one.gap());
        assertEquals(new BigDecimal("2.02"), one.situation().prices().ask());
        assertEquals(List.of(), fees, "nobody is asked for a fee");
    }

    @Test void whyNothingCanBeComparedIsTold() {
        ProductSituation old = held();
        assertEquals("Der Verkauf bringt nach Gebühren nicht genug für ein Stück.", gap(old, "351"));
        world.quotes.put("STU", quote(WARRANT_VENUE, null, "1.22", null, DataQuality.LIVE, NOW));
        assertEquals("Gerade kauft niemand den Schein.", gap(world.situations().now(WARRANT), "2.02"));
        world.tradedNow();
        world.links.put("DEMO-W", link(WARRANT, terms(WARRANT, ProductType.TURBO_LONG, "101", "101", null)));
        assertEquals("Für den Schein gibt es nichts mehr.", gap(world.situations().now(WARRANT), "2.02"));
    }

    private String gap(ProductSituation old, String ask) {
        List<Answer> heard = find(old);
        ProductType type = old.link().type();
        answers(FittingProducts.State.DONE, "", found(terms(product("", "Demo", "DEMO1"), type, "80", type.hasBarrier() ? "80" : null, SEPTEMBER), ask, Fit.SUITABLE));
        Successor one = heard.getLast().successors().getFirst();
        assertEquals(Optional.empty(), one.change());
        return one.gap();
    }

    // ── When ────────────────────────────────────────────────────

    @Test void itIsTimeWhenTheEndTheDecayOrTheBarrierIsNear() {
        world.tradedNow();
        assertFalse(due(terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 6, 19)), 0.01));
        assertTrue(due(terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 6, 19)), 0.02), "every day takes two percent");
        assertTrue(due(terms(WARRANT, ProductType.CLASSIC_CALL, "110", null, LocalDate.of(2026, 4, 1)), 0.001), "thirty days");
        assertFalse(due(terms(WARRANT, ProductType.TURBO_LONG, "90", "90", null), 0));
        assertTrue(due(terms(WARRANT, ProductType.TURBO_LONG, "96", "96", null), 0));
        assertFalse(due(terms(WARRANT, ProductType.TURBO_LONG, "101", "101", null), 0), "it is too late");
        assertFalse(ProductSuccessors.due(world.situations().now(SHARE)));
    }

    private boolean due(DerivativeTerms terms, double decay) {
        world.links.put("DEMO-W", link(WARRANT, terms));
        world.curve = melting(terms, decay);
        return ProductSuccessors.due(world.situations().now(WARRANT));
    }

    // ── Who may wait ────────────────────────────────────────────

    @Test void anAdvisorWaitsForTheEndOfTheSearchOrTakesWhatIsThere() throws InterruptedException {
        ProductSituation old = held();
        FittingProduct first = found("DEMO1", "100", SEPTEMBER, "2.02", Fit.SUITABLE);
        Thread answering = new Thread(() -> {
            while (asked.isEmpty()) Thread.onSpinWait();
            answers(FittingProducts.State.SEARCHING, "", first);
            answers(FittingProducts.State.DONE, "", first);
        });
        answering.start();
        Answer answer = successors().await(old, Duration.ofSeconds(5));
        answering.join();
        assertTrue(answer.finished());
        assertEquals(List.of("DEMO1"), names(answer));
        assertTrue(closed);

        assertEquals("Die Suche nach einem Nachfolger dauert gerade zu lange.", successors().await(old, Duration.ofMillis(50)).message());
    }
}
