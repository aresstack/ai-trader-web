package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.product.ProductWorld;
import com.aresstack.aitrader.application.trading.plan.PlanPrice;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.aresstack.aitrader.application.product.ProductWorld.HOME;
import static com.aresstack.aitrader.application.product.ProductWorld.NOW;
import static com.aresstack.aitrader.application.product.ProductWorld.WARRANT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the user hears about positions with a trade plan while the window is closed. */
class PositionNoticesTest {
    private static final String WARRANT_KEY = "depot:DEMO-W", SHARE_KEY = "UEBUNG-1:DEMO-A";

    private final WatchedWorld world = new WatchedWorld();
    private final Set<PlanPrice> alarmed = new HashSet<>();
    private final List<String> told = new ArrayList<>(), settled = new ArrayList<>();
    private Map<String, LocalDate> kept = new HashMap<>();
    private PositionNotices notices;

    @BeforeEach void open() {
        notices = notices();
    }

    private PositionNotices notices() {
        return new PositionNotices(world.watch, (PlanId plan, PlanPrice price) -> alarmed.contains(price), new PositionNotices.Memory() {
            @Override public Map<String, LocalDate> read() { return kept; }
            @Override public void keep(Map<String, LocalDate> stood) { kept = new HashMap<>(stood); }
        }, new PositionNotices.Voice() {
            @Override public void tell(List<PositionNotices.Occasion> occasions) {
                told.add(String.join(" + ", occasions.stream().map(one -> one.held().position().key() + " " + one.note().title()).toList()));
            }

            @Override public void settle(String id) { settled.add(id); }
        }, world.clock, Runnable::run);
    }

    private void price(String price) {
        world.market.quotes.put("NAS", ProductWorld.quote(HOME, price, price, price, DataQuality.LIVE, NOW));
    }

    private void days(int days) {
        world.now = NOW.plus(Duration.ofDays(days));
    }

    @Test void theStopOfAPlanIsToldOnceAlsoAfterARestart() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.plan(InstrumentRef.of(WARRANT), "97", null);
        notices.look();
        assertTrue(told.isEmpty(), "all is well");
        price("96");
        notices.look();
        notices.look();
        assertEquals(List.of(WARRANT_KEY + " Stopp unterschritten"), told);
        notices = notices();
        notices.look();
        assertEquals(1, told.size(), "known from the last time");
    }

    @Test void whatHasBeenDealtWithNeedsNoNoticeAnyMore() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.plan(InstrumentRef.of(WARRANT), "97", null);
        price("96");
        notices.look();
        var depot = world.market.depot;
        world.market.depot = null;
        notices.look();
        assertTrue(settled.isEmpty(), "without the bank nobody knows whether it was sold");
        world.market.depot = depot;
        price("99");
        notices.look();
        assertEquals(List.of("position:" + WARRANT_KEY), settled);

        price("96");
        notices.look();
        assertEquals(1, told.size(), "up and down around the stop is one occasion");
        price("99");
        days(1);
        notices.look();
        days(6);
        price("96");
        notices.look();
        assertEquals(2, told.size(), "after some quiet days it is one again");
    }

    @Test void whatAnAlarmTellsIsLeftToIt() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.plan(InstrumentRef.of(WARRANT), "97", null);
        alarmed.add(PlanPrice.STOP);
        price("96");
        notices.look();
        assertTrue(told.isEmpty());
        price("121");
        notices.look();
        assertEquals(List.of(WARRANT_KEY + " Ziel erreicht"), told, "nobody watches the target");
    }

    @Test void theLastDayAndTheDayAfterItAreTwoOccasions() {
        world.share("100");
        TradePlan plan = world.plan(null, "90", LocalDate.of(2026, 3, 4));
        notices.look();
        days(2);
        notices.look();
        notices.look();
        days(3);
        notices.look();
        days(4);
        notices.look();
        assertEquals(List.of(SHARE_KEY + " Letzter geplanter Tag", SHARE_KEY + " Geplante Zeit ist um"), told);

        world.extend(plan, LocalDate.of(2026, 3, 8));
        notices.look();
        assertEquals(List.of("position:" + SHARE_KEY), settled);
        days(8);
        notices.look();
        assertEquals(3, told.size(), "the new end is a new occasion");
    }

    @Test void theRulesOfThePlanAreHeard() {
        world.share("100");
        world.plan(null, "90", null, WatchedWorld.rule("e4-atr-trail"));
        world.raised = true;
        notices.look();
        assertEquals(List.of(SHARE_KEY + " Dein Plan sagt: verkaufen"), told);
    }

    @Test void severalAtOnceComeTogetherAndEachPositionSaysOneThing() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.share("89");
        world.plan(InstrumentRef.of(WARRANT), "97", LocalDate.of(2026, 3, 1));
        world.plan(null, "90", null);
        price("96");
        notices.look();
        assertEquals(List.of(WARRANT_KEY + " Stopp unterschritten + " + SHARE_KEY + " Stopp unterschritten"), told, "that its time is over as well can be read in the window");
        notices.look();
        assertEquals(1, told.size());
    }

    @Test void nobodyIsWokenAndNothingIsAskedWithoutAPlan() {
        world.market.holds("DEMO-W", "300", "1.00");
        price("50");
        notices.look();
        assertTrue(told.isEmpty(), "no plan, no stop");
        world.plan(InstrumentRef.of(WARRANT), "97", null);
        world.now = LocalDate.of(2026, 3, 3).atTime(0, 5).atZone(world.clock.getZone()).toInstant();
        notices.look();
        assertTrue(told.isEmpty(), "in the middle of the night");
        world.now = LocalDate.of(2026, 3, 3).atTime(8, 0).atZone(world.clock.getZone()).toInstant();
        notices.look();
        assertEquals(1, told.size());
    }
}
