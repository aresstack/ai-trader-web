package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.plan.ExitDecision;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** E6: holdings first, then the rank of the intent; at most one sell draft for the same pieces. */
class ExitArbiterTest {
    private static final PlanId PLAN = new PlanId("DEMO-PLAN-1");
    private static final Instant NOW = TradingFixtures.NOW;
    private static final Sourced<BigDecimal> BID = TradingFixtures.price("2.10");

    private static ExitSignal signal(OrderIntent intent, String quantity, int minutesAgo, boolean forced) {
        return new ExitSignal(PLAN, new ObservationId(intent.name() + "-" + minutesAgo), "test", intent,
                quantity == null ? null : new BigDecimal(quantity), NOW.minusSeconds(60L * minutesAgo), forced, List.of(), List.of());
    }

    private static Holdings holdings(String total, String reserved) {
        return new Holdings(TradingFixtures.ACCOUNT, TradingFixtures.PRODUCT.instrumentId(), Holdings.Status.RECONCILED,
                new BigDecimal(total), new BigDecimal(reserved), NOW, "");
    }

    private static ExitDecision decide(List<ExitSignal> signals, ExitSignal active, Holdings holdings) {
        return ExitArbiter.decide(PLAN, signals, active, holdings, TradingFixtures.PRODUCT_LISTING, BID, TradingMode.DEMO, NOW);
    }

    @Test void theHigherRankWinsWhateverTheOrderOfArrival() {
        ExitSignal profit = signal(OrderIntent.PROFIT_TARGET, null, 30, true);
        ExitSignal partial = signal(OrderIntent.PARTIAL_PROFIT, "500", 20, true);
        ExitSignal thesis = signal(OrderIntent.THESIS_EXIT, null, 10, true);
        ExitSignal risk = signal(OrderIntent.RISK_EXIT, null, 5, true);
        ExitSignal ended = signal(OrderIntent.PRODUCT_TERMINATION, null, 1, true);
        ExitDecision decision = decide(List.of(profit, partial, thesis, risk, ended), null, holdings("1000", "0"));
        assertEquals(ended, decision.winner().orElseThrow());
        assertEquals(List.of(risk, thesis, partial, profit), decision.superseded());
        PlannedOrder draft = decision.draft().orElseThrow();
        assertEquals(OrderDraft.Side.SELL, draft.draft().side());
        // A risk-reducing sale is a market draft: no limit to miss, no cost check in its way.
        assertEquals(OrderDraft.Type.MARKET, draft.draft().type());
        assertEquals(0, new BigDecimal("1000").compareTo(draft.quantity()));
        assertEquals(TradingMode.DEMO, draft.mode());
        assertFalse(decision.ambiguous());
    }

    @Test void profitSaleIsALimitAtTheFreshBidAndNeedsOne() {
        ExitSignal partial = signal(OrderIntent.PARTIAL_PROFIT, "500", 5, true);
        PlannedOrder draft = decide(List.of(partial), null, holdings("1000", "0")).draft().orElseThrow();
        assertEquals(OrderDraft.Type.LIMIT, draft.draft().type());
        assertEquals(0, new BigDecimal("2.10").compareTo(draft.draft().limit()));
        assertEquals(0, new BigDecimal("500").compareTo(draft.quantity()));

        ExitDecision stale = ExitArbiter.decide(PLAN, List.of(partial), null, holdings("1000", "0"), TradingFixtures.PRODUCT_LISTING,
                BID.withQuality(DataQuality.STALE), TradingMode.DEMO, NOW);
        assertTrue(stale.draft().isEmpty());
        assertTrue(Finding.contains(stale.findings(), Finding.Codes.DATA_STALE));

        // A risk sale does not wait for a price.
        ExitDecision risk = ExitArbiter.decide(PLAN, List.of(signal(OrderIntent.RISK_EXIT, null, 1, true)), null, holdings("1000", "0"),
                TradingFixtures.PRODUCT_LISTING, Sourced.unavailable("", "kein Kurs"), TradingMode.DEMO, NOW);
        assertTrue(risk.draft().isPresent());
    }

    @Test void noDraftWithoutReconciledHoldingsAndNeverForReservedPieces() {
        ExitSignal risk = signal(OrderIntent.RISK_EXIT, null, 1, true);
        Holdings stale = new Holdings(TradingFixtures.ACCOUNT, "DEMO-DC1", Holdings.Status.STALE, new BigDecimal("1000"), null, NOW, "Verbindung unterbrochen");
        ExitDecision unreliable = decide(List.of(risk), null, stale);
        assertEquals(risk, unreliable.winner().orElseThrow());
        assertTrue(unreliable.draft().isEmpty());
        assertTrue(Finding.contains(unreliable.findings(), Finding.Codes.HOLDINGS_UNRELIABLE));

        // 600 of 1,000 pieces rest in a working sell order: only 400 are free.
        assertEquals(0, new BigDecimal("400").compareTo(decide(List.of(risk), null, holdings("1000", "600")).draft().orElseThrow().quantity()));
        ExitDecision limited = decide(List.of(signal(OrderIntent.PARTIAL_PROFIT, "500", 1, true)), null, holdings("1000", "600"));
        assertEquals(0, new BigDecimal("400").compareTo(limited.draft().orElseThrow().quantity()));
        assertTrue(Finding.contains(limited.findings(), Finding.Codes.OVERSELL));

        ExitDecision allReserved = decide(List.of(risk), null, holdings("1000", "1000"));
        assertTrue(allReserved.draft().isEmpty());
        assertTrue(Finding.anyBlocks(allReserved.findings()));
        assertTrue(Finding.contains(allReserved.findings(), Finding.Codes.OVERSELL));

        assertTrue(decide(List.of(risk), null, holdings("0", "0")).draft().isEmpty());
    }

    @Test void anExistingDraftOfEqualOrHigherRankKeepsThePieces() {
        ExitSignal thesis = signal(OrderIntent.THESIS_EXIT, null, 10, true);
        ExitSignal partial = signal(OrderIntent.PARTIAL_PROFIT, "500", 1, true);
        ExitDecision kept = decide(List.of(partial), thesis, holdings("1000", "0"));
        assertEquals(thesis, kept.winner().orElseThrow());
        assertEquals(List.of(partial), kept.superseded());
        assertEquals(1, kept.draft().stream().count());

        // A higher rank replaces the draft; the old intention is superseded, not added.
        ExitSignal risk = signal(OrderIntent.RISK_EXIT, null, 1, true);
        ExitDecision replaced = decide(List.of(risk), thesis, holdings("1000", "0"));
        assertEquals(risk, replaced.winner().orElseThrow());
        assertEquals(List.of(thesis), replaced.superseded());
        assertEquals(OrderIntent.RISK_EXIT, replaced.draft().orElseThrow().intent());
    }

    @Test void reviewsAndWarningsInformButDraftNothing() {
        ExitSignal review = signal(OrderIntent.TIME_EXIT, null, 5, false);
        ExitSignal warning = signal(OrderIntent.PATTERN_EXIT, null, 3, false);
        ExitDecision decision = decide(List.of(warning, review), null, holdings("1000", "0"));
        assertEquals(review, decision.winner().orElseThrow());
        assertTrue(decision.draft().isEmpty());

        // An actionable signal of lower rank still gets its draft; the review does not hold it back.
        ExitSignal partial = signal(OrderIntent.PARTIAL_PROFIT, "500", 1, true);
        ExitDecision withProfit = decide(List.of(review, partial), null, holdings("1000", "0"));
        assertEquals(partial, withProfit.winner().orElseThrow());
        assertTrue(withProfit.draft().isPresent());

        assertTrue(decide(List.of(), null, holdings("1000", "0")).winner().isEmpty());
        assertNull(decide(List.of(), null, holdings("1000", "0")).draft().orElse(null));
    }

    @Test void riskAndProfitInTheSameBarAreFlaggedWithBothOutcomes() {
        ExitSignal risk = signal(OrderIntent.RISK_EXIT, null, 5, true);
        ExitSignal profit = new ExitSignal(PLAN, new ObservationId("profit"), "test", OrderIntent.PROFIT_TARGET, null, risk.confirmedAt(),
                true, List.of(), List.of());
        ExitDecision decision = decide(List.of(profit, risk), null, holdings("1000", "0"));
        assertTrue(decision.ambiguous());
        assertEquals(risk, decision.winner().orElseThrow(), "the conservative outcome is acted on");
        Finding finding = decision.findings().stream().filter(f -> f.code().equals(Finding.Codes.INTRABAR_AMBIGUOUS)).findFirst().orElseThrow();
        assertTrue(finding.message().contains("Konservativer Ausgang") && finding.message().contains("Günstiger Ausgang"));
    }
}
