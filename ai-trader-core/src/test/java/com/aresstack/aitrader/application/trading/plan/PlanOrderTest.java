package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import static com.aresstack.aitrader.application.trading.plan.PlanEditorTest.basis;
import static com.aresstack.aitrader.application.trading.plan.PlanEditorTest.offer;
import static com.aresstack.aitrader.application.trading.plan.PlanEditorTest.turbo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What order comes of a plan: at once, when the price has fallen to the entry, or when it has risen there. */
class PlanOrderTest {
    private final TradePlans plans = PlanModule.plans(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE)),
            TradePlanStore.inMemory(), TradingData.unavailable(TradingMode.DEMO, "Test"));
    private final PlanEditor editor = new PlanEditor(plans, Clock.fixed(TradingFixtures.NOW, TradingFixtures.ZONE));

    private static BigDecimal of(String price) {
        return new BigDecimal(price);
    }

    private void begin(String price) {
        editor.begin(basis(price), PlanEditorTest.USER);
        editor.offer(offer());
        editor.stop(of("92"));
        editor.target(of("120"));
    }

    @Test void whereThePriceStandsNowIsBoughtAtOnce() {
        begin("100");
        PlanOrder order = PlanOrder.of(editor);
        assertTrue(order.itself());
        assertEquals(TradingFixtures.UNDERLYING, order.product());
        assertEquals(of("12"), order.pieces());
        assertEquals(of("100"), order.limit());
        assertNull(order.from());
        assertEquals(of("92"), order.stop());
        assertEquals(of("120"), order.target());
        assertFalse(order.waits());
        // A tenth of a percent is no reason to wait.
        editor.entry(of("100.1"));
        assertFalse(PlanOrder.of(editor).waits());
        assertEquals(of("100.1"), PlanOrder.of(editor).limit());
    }

    @Test void anEntryBelowWaitsWithALimitAndOneAboveUntilThePriceIsThere() {
        begin("100");
        editor.entry(of("97"));
        PlanOrder below = PlanOrder.of(editor);
        assertEquals(of("97"), below.limit());
        assertNull(below.from());
        assertEquals(LocalDate.of(2026, 3, 9), below.until(), "a week, not the whole time of the plan");
        editor.entry(of("104"));
        PlanOrder above = PlanOrder.of(editor);
        assertNull(above.limit(), "a limit above the price would buy at once");
        assertEquals(of("104"), above.from());
        editor.holdingDays(2);
        assertEquals(editor.until(), PlanOrder.of(editor).until(), "never longer than the plan");
    }

    @Test void aProductIsOrderedAtItsOwnPrices() {
        begin("100");
        editor.kind(TraderProfile.Product.KNOCK_OUT);
        editor.offer(offer(turbo(PlanProduct.Source.FOUND, TradingFixtures.PRODUCT)));
        editor.entry(of("99.904"));
        PlanOrder order = PlanOrder.of(editor);
        assertFalse(order.itself());
        assertEquals(TradingFixtures.PRODUCT, order.product());
        assertEquals(of("9.91"), order.limit(), "rounded up, or nobody would sell at it");
        assertEquals(of("2.00"), order.stop());
        assertEquals(of("30.00"), order.target());
        // Below its barrier it would be worth nothing: then there is no stop to set for it.
        editor.stop(of("88"));
        assertNull(PlanOrder.of(editor).stop());
        assertEquals(of("30.00"), PlanOrder.of(editor).target());
    }

    @Test void whereNothingCanBeBoughtASentenceSaysWhy() {
        begin("100");
        editor.kind(TraderProfile.Product.KNOCK_OUT);
        editor.offer(offer(turbo(PlanProduct.Source.CALCULATED, null)));
        assertTrue(PlanOrder.gap(editor).orElseThrow().contains("Beispiel"));
        assertThrows(IllegalStateException.class, () -> PlanOrder.of(editor));
        editor.kind(TraderProfile.Product.SHARE);
        editor.offer(offer());
        assertTrue(PlanOrder.gap(editor).isEmpty());
        editor.risk(Money.eur("5"));
        assertEquals("Kein Stück passt zum erlaubten Verlust.", PlanOrder.gap(editor).orElseThrow());
        editor.risk(Money.eur("100"));
        editor.idea("Erholt sich nach guten Zahlen");
        TradePlan plan = editor.save(TradePlan.OpenedFrom.CHART);
        assertTrue(PlanOrder.over(editor).isEmpty());
        editor.follow(plans.revise(plan.id(), PlanChange.state(ThesisState.REFUTED), "Schlechte Zahlen"));
        assertEquals("Die Idee dieses Plans ist widerlegt.", PlanOrder.gap(editor).orElseThrow());
        editor.follow(plans.revise(plan.id(), PlanChange.state(ThesisState.ACTIVE), "Doch nicht"));
        assertTrue(PlanOrder.gap(editor).isEmpty());
        editor.follow(plans.revise(plan.id(), PlanChange.state(ThesisState.CLOSED), "Verkauft"));
        assertEquals("Dieser Plan ist abgeschlossen.", PlanOrder.gap(editor).orElseThrow());
    }
}
