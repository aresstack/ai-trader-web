package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.NOW;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.TRADEGATE;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.WORLD_ACC;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.costs;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.flat;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.instrument;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.product;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The broker's own cost preview: read without ordering, compared with the calculation, absent without harm. */
class EtfOrderCostPreviewTest {
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    /** A preview source that answers every purchase with the given transaction costs. */
    private static OrderCostPort answering(String amount, List<OrderDraft> seen, AtomicInteger closed) {
        return new OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) { return Optional.empty(); }
            @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
                seen.add(draft);
                onEstimate.accept(new CostEstimate(draft, Optional.empty(), "EUR", "EUR", Optional.empty(), List.of(
                        new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Provision", new BigDecimal(amount), "EUR"),
                        new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Handelsplatz", new BigDecimal("2.50"), "EUR"),
                        new CostEstimate.Item(CostEstimate.Phase.HOLDING, "Laufende Kosten", new BigDecimal("4.00"), "EUR")), NOW));
                return closed::incrementAndGet;
            }
        };
    }

    private static EtfOrderCostPreview.Answer named(String purchase, String sale) {
        return new EtfOrderCostPreview.Answer(Optional.of(Money.eur(purchase)), Optional.ofNullable(sale).map(Money::eur), "", NOW);
    }

    @Test void thePreviewAsksForALimitPurchaseAtTheAskAndSumsOnlyTransactionCosts() {
        List<OrderDraft> seen = new ArrayList<>();
        AtomicInteger closed = new AtomicInteger();
        EtfOrderCostPreview preview = new EtfOrderCostPreview(() -> answering("9.90", seen, closed), Duration.ofSeconds(2), CLOCK);

        EtfOrderCostPreview.Answer answer = preview.purchase(TRADEGATE, new BigDecimal("20"), new BigDecimal("100.00"));

        assertTrue(Money.eur("12.40").sameValue(answer.purchaseCosts().orElseThrow()), "holding costs are no purchase costs");
        assertEquals(1, seen.size());
        assertEquals(OrderDraft.Side.BUY, seen.get(0).side());
        assertEquals(OrderDraft.Type.LIMIT, seen.get(0).type());
        assertEquals(0, new BigDecimal("100.00").compareTo(seen.get(0).limit()));
        assertEquals(1, closed.get(), "the request is released after the answer");
    }

    @Test void aBrokerWithoutPreviewIsNeverContactedAndSaysWhy() {
        EtfOrderCostPreview preview = EtfOrderCostPreview.unavailable("Datenvertrag der Kostenauskunft nicht belegt.", CLOCK);

        EtfOrderCostPreview.Answer answer = preview.purchase(TRADEGATE, new BigDecimal("20"), new BigDecimal("100.00"));

        assertFalse(answer.available());
        assertEquals("Orderkostenvorschau nicht verfügbar: Datenvertrag der Kostenauskunft nicht belegt.", answer.note());
    }

    @Test void aFailureASilentBrokerAndAMissingQuantityLeaveTheFigureOpen() {
        OrderCostPort failing = new OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) { return Optional.empty(); }
            @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
                onError.accept(new IllegalStateException("Sitzung abgelaufen"));
                return () -> { };
            }
        };
        OrderCostPort silent = new OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) { return Optional.empty(); }
            @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
                return () -> { };
            }
        };
        assertEquals("Orderkostenvorschau fehlgeschlagen: Sitzung abgelaufen",
                new EtfOrderCostPreview(() -> failing, Duration.ofSeconds(2), CLOCK).purchase(TRADEGATE, BigDecimal.TEN, BigDecimal.ONE).note());
        assertTrue(new EtfOrderCostPreview(() -> silent, Duration.ofMillis(50), CLOCK).purchase(TRADEGATE, BigDecimal.TEN, BigDecimal.ONE)
                .note().contains("keine Antwort"));
        assertFalse(new EtfOrderCostPreview(() -> silent, Duration.ofMillis(50), CLOCK).purchase(TRADEGATE, BigDecimal.ZERO, BigDecimal.ONE).available());
    }

    @Test void aPreviewThatDiffersFromTheCalculationIsFlaggedOnThatVenueOnly() {
        EtfProduct product = product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)")
                .withInstrument(instrument("DEMO-1", WORLD_ACC, "DEMO01", "Demo Core MSCI World UCITS ETF USD (Acc)"));
        EtfVariants variants = new EtfVariants(instrument -> List.of(TRADEGATE, EtfTestSupport.XETRA), EtfOrderCostPreviewTest::quote,
                OrderCapabilitiesPort.unknown("nicht angebunden"), new EtfTradeCosts(costs(request -> flat("9.90")), List::of), CLOCK);
        EtfVariants.Plan plan = new EtfVariants.Plan(Money.eur("2000"), List.of(), "comdirect", "", null, null);
        List<EtfVariants.Variant> loaded = variants.load(product, plan);

        List<EtfVariants.Variant> compared = variants.reprice(product, loaded, plan, Map.of(TRADEGATE.id().value(), named("12.40", null)));

        assertTrue(compared.get(0).costs().orElseThrow().findings().stream().anyMatch(finding -> finding.code().equals(EtfTradeCosts.PREVIEW_DEVIATION)));
        assertTrue(compared.get(1).costs().orElseThrow().findings().stream().noneMatch(finding -> finding.code().equals(EtfTradeCosts.PREVIEW_DEVIATION)));
        assertTrue(Money.eur("9.90").sameValue(compared.get(0).costs().get().purchaseFee().total().orElseThrow()), "the calculation itself is not replaced");
        List<EtfVariants.Variant> same = variants.reprice(product, loaded, plan, Map.of(TRADEGATE.id().value(), named("9.90", null)));
        assertTrue(same.get(0).costs().orElseThrow().findings().stream().noneMatch(finding -> finding.code().equals(EtfTradeCosts.PREVIEW_DEVIATION)));
    }

    @Test void whatTheBrokerNamesForALaterSaleIsReadAsWell() {
        OrderCostPort port = new OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) { return Optional.empty(); }
            @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
                onEstimate.accept(new CostEstimate(draft, Optional.empty(), "EUR", "EUR", Optional.empty(), List.of(
                        new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Kauf", new BigDecimal("9.90"), "EUR"),
                        new CostEstimate.Item(CostEstimate.Phase.EXIT, "Provision", new BigDecimal("7.90"), "EUR"),
                        new CostEstimate.Item(CostEstimate.Phase.EXIT, "Handelsplatz", new BigDecimal("2.50"), "EUR")), NOW));
                return () -> { };
            }
        };
        EtfOrderCostPreview.Answer answer = new EtfOrderCostPreview(() -> port, Duration.ofSeconds(2), CLOCK).purchase(TRADEGATE, BigDecimal.TEN, BigDecimal.ONE);
        assertTrue(Money.eur("10.40").sameValue(answer.saleCosts().orElseThrow()));
    }

    /** Nobody has to enter a tariff: where none is known, the calculation stands on what the broker names. */
    @Test void withoutATariffThePreviewIsWhatThePurchaseCosts() {
        EtfProduct product = product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)")
                .withInstrument(instrument("DEMO-1", WORLD_ACC, "DEMO01", "Demo Core MSCI World UCITS ETF USD (Acc)"));
        EtfVariants variants = new EtfVariants(instrument -> List.of(TRADEGATE), EtfOrderCostPreviewTest::quote, OrderCapabilitiesPort.unknown("nicht angebunden"),
                new EtfTradeCosts(costs(request -> FeeQuote.unknown("", "Kein Tarif hinterlegt.")), List::of), CLOCK);
        EtfVariants.Plan plan = new EtfVariants.Plan(Money.eur("2000"), List.of(), "comdirect", "", null, null);
        List<EtfVariants.Variant> loaded = variants.load(product, plan);
        assertTrue(loaded.getFirst().costs().orElseThrow().purchaseFee().total().isEmpty());

        EtfCostComparison priced = variants.reprice(product, loaded, plan, Map.of(TRADEGATE.id().value(), named("9.90", "7.90"))).getFirst().costs().orElseThrow();
        assertEquals(0, new BigDecimal("19").compareTo(priced.quantity()), "20 pieces and the costs would be more than the budget");
        assertTrue(Money.eur("9.90").sameValue(priced.purchaseFee().total().orElseThrow()));
        assertEquals(EtfTradeCosts.BROKER_PREVIEW, priced.purchaseFee().ruleId());
        // 19 × (99.90 − 100.00) − 9.90 − 7.90
        assertTrue(Money.eur("-19.70").sameValue(priced.immediateExit().orElseThrow()));
        assertEquals(new BigDecimal("100.94"), priced.breakEven().bid().orElseThrow());

        EtfCostComparison alike = variants.reprice(product, loaded, plan, Map.of(TRADEGATE.id().value(), named("9.90", null))).getFirst().costs().orElseThrow();
        assertTrue(Money.eur("9.90").sameValue(alike.saleFeeNow().total().orElseThrow()), "a sale the broker says nothing about costs what the purchase does");
        assertTrue(alike.saleFeeNow().notes().stream().anyMatch(note -> note.message().contains("wie der Kauf")));
    }

    private static MarketDataSnapshot quote(Listing listing) {
        return new MarketDataSnapshot(listing, "realtime", Optional.empty(),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal("99.90"), null, NOW)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal("100.00"), null, NOW)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOW);
    }
}
