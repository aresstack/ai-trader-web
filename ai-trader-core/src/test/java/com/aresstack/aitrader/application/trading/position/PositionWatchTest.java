package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductWorld;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.application.product.ProductWorld.HOME;
import static com.aresstack.aitrader.application.product.ProductWorld.NOW;
import static com.aresstack.aitrader.application.product.ProductWorld.SHARE;
import static com.aresstack.aitrader.application.product.ProductWorld.WARRANT;
import static com.aresstack.aitrader.application.product.ProductWorld.WARRANT_VENUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The watch over a depot at the bank and a practice account. */
class PositionWatchTest {
    private final WatchedWorld world = new WatchedWorld();
    private final PositionWatch watch = world.watch;

    private WatchedPosition find(String key) {
        return watch.now().find(key).orElseThrow();
    }

    @Test void depotAndPracticeAccountStandInOneList() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.share("100");
        PositionWatch.Board board = watch.look();
        assertTrue(board.complete() && board.depot());
        assertEquals(List.of("depot:DEMO-W", "UEBUNG-1:DEMO-A"), board.positions().stream().map(one -> one.position().key()).toList());
        assertEquals("Alles ruhig", board.summary());

        WatchedPosition warrant = find("depot:DEMO-W");
        assertEquals(WARRANT_VENUE, warrant.position().listing());
        assertEquals(new BigDecimal("1.20"), warrant.position().price());
        assertEquals("USD", warrant.range().currency(), "it is looked at by its share");
        assertEquals(new BigDecimal("100"), warrant.range().now());
        assertEquals(new BigDecimal("300"), warrant.product().holding().orElseThrow().quantity());
    }

    @Test void withoutTheDepotNobodySaysThatItIsEmpty() {
        world.market.depot = null;
        PositionWatch.Board board = watch.look();
        assertFalse(board.depot());
        assertEquals("", board.summary());
    }

    @Test void theStopOfThePlanIsWatchedAtTheShare() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.plan(InstrumentRef.of(WARRANT), "97", null);
        assertEquals("Läuft nach Plan", watch.look().positions().getFirst().state().orElseThrow().title());
        world.market.quotes.put("NAS", ProductWorld.quote(HOME, "95.9", "96.1", "96", DataQuality.LIVE, NOW));
        PositionNote note = watch.look().positions().getFirst().state().orElseThrow();
        assertEquals("Die Aktie steht bei 96,00 $, dein Stopp liegt bei 97,00 $.", note.text());
        assertEquals("1 dringend", watch.now().summary());
    }

    @Test void anOrderAtTheBankCountsAtItsVenue() {
        world.market.holds("DEMO-W", "300", "1.00");
        world.orders.add(new BrokerOrder("1", "DEMO-W", "STU", OrderDraft.Side.SELL, "", new BigDecimal("300"), null, new BigDecimal("0.90"), "", OrderLifecycleStatus.UNTRIGGERED,
                OrderActionState.UNKNOWN, null, List.of(), NOW, NOW));
        world.orders.add(new BrokerOrder("2", "DEMO-W", "STU", OrderDraft.Side.BUY, "", new BigDecimal("300"), new BigDecimal("0.50"), null, "", OrderLifecycleStatus.ACTIVE,
                OrderActionState.UNKNOWN, null, List.of(), NOW, NOW));
        world.orders.add(new BrokerOrder("3", "DEMO-W", "FRA", OrderDraft.Side.SELL, "", new BigDecimal("300"), new BigDecimal("3"), null, "", OrderLifecycleStatus.ACTIVE,
                OrderActionState.UNKNOWN, null, List.of(), NOW, NOW));
        OwnPosition position = watch.look().positions().getFirst().position();
        assertEquals(new BigDecimal("0.90"), position.stop());
        assertEquals(null, position.target(), "waits at a venue nobody knows here");
        assertEquals(PositionRange.Origin.ORDER, find("depot:DEMO-W").range().stop().origin());
    }

    @Test void whoeverFollowsHearsAtOnceAndAfterEveryChange() {
        world.market.holds("DEMO-W", "300", "1.00");
        List<PositionWatch.Board> heard = new ArrayList<>();
        Subscription following = watch.follow(heard::add);
        assertFalse(heard.getFirst().complete(), "what is held is on show before anybody has thought about it");
        assertFalse(heard.getFirst().positions().getFirst().seen());
        assertTrue(heard.getLast().complete());
        assertTrue(heard.getLast().positions().getFirst().seen());

        int before = heard.size();
        world.plan(InstrumentRef.of(WARRANT), "97", null);
        assertEquals("Läuft nach Plan", heard.getLast().positions().getFirst().state().orElseThrow().title());
        assertTrue(heard.subList(before, heard.size()).stream().allMatch(board -> board.positions().getFirst().seen()), "never empty again");
        world.changed.run();
        world.market.streams.get("STU").accept(ProductWorld.quote(WARRANT_VENUE, "1.30", "1.32", null, DataQuality.LIVE, NOW));
        assertTrue(heard.size() > before + 2);

        following.close();
        before = heard.size();
        assertTrue(world.market.streams.isEmpty(), "nobody watches, so no price is followed");
        world.changed.run();
        world.plan(InstrumentRef.of(WARRANT), "98", null);
        assertEquals(before, heard.size());
    }

    @Test void theRulesOfAPlanAreAskedFromTimeToTime() {
        world.share("100");
        world.plan(null, "90", null, WatchedWorld.rule("e4-atr-trail"));
        world.raised = true;
        PositionNote note = watch.look().positions().getFirst().state().orElseThrow();
        assertEquals("Dein Plan sagt: verkaufen", note.title());
        assertEquals("„Ausstiegsregel“: Der Kurs ist zu weit gefallen.", note.text());
        watch.look();
        assertEquals(1, world.asked, "finished candles say nothing new every second");
        world.raised = false;
        world.now = NOW.plus(Duration.ofMinutes(6));
        assertEquals("Läuft nach Plan", watch.look().positions().getFirst().state().orElseThrow().title());
        assertEquals(2, world.asked);
    }

    @Test void aPlanThatWasExtendedCountsAnew() {
        world.share("100");
        TradePlan plan = world.plan(null, "90", LocalDate.of(2026, 3, 4));
        world.now = NOW.plus(Duration.ofDays(2));
        assertEquals("Letzter geplanter Tag", watch.look().positions().getFirst().state().orElseThrow().title());
        world.now = NOW.plus(Duration.ofDays(3));
        assertEquals("Geplante Zeit ist um", watch.look().positions().getFirst().state().orElseThrow().title());
        world.extend(plan, LocalDate.of(2026, 3, 20));
        assertEquals("Läuft nach Plan", watch.look().positions().getFirst().state().orElseThrow().title());
        assertEquals(LocalDate.of(2026, 3, 20), find("UEBUNG-1:DEMO-A").leave());
    }

    @Test void theSummaryCountsWhatMatters() {
        assertEquals("2 zum Ansehen", board(PositionNote.Urgency.LOOK, PositionNote.Urgency.LOOK, PositionNote.Urgency.CALM).summary());
        assertEquals("2 dringend, 1 zum Ansehen", board(PositionNote.Urgency.ACT, PositionNote.Urgency.LOOK, PositionNote.Urgency.ACT).summary());
        assertEquals("1 zum Ansehen", board(PositionNote.Urgency.LOOK).summary());
    }

    private static PositionWatch.Board board(PositionNote.Urgency... states) {
        List<WatchedPosition> all = new ArrayList<>();
        for (PositionNote.Urgency state : states) {
            OwnPosition position = new OwnPosition(null, "", SHARE, HOME, BigDecimal.TEN, null, null, "EUR", null, null, null, null, null, null, null, null);
            all.add(new WatchedPosition(position, ProductLink.itself(SHARE), null, null, null, null, null, null,
                    List.of(new PositionNote(PositionNote.Topic.RUNNING, state, "Test", "", PositionNote.Step.NONE))));
        }
        return new PositionWatch.Board(all, true, true);
    }
}
