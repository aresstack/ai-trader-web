package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TradeActivityPort;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic accounts and orders only; the worker is a queue the test drains by hand. */
class OwnOrderFeedTest {
    private static final Instant T0 = Instant.parse("2026-12-18T09:00:00Z");
    private static final AccountId A = new AccountId("SYNTHETIC_A");
    private static final AccountId B = new AccountId("SYNTHETIC_B");

    private final Queue<Runnable> tasks = new ArrayDeque<>();
    private final Executor queue = tasks::add;
    private final FakeBroker broker = new FakeBroker();

    @Test void subscriptionDeliversOnlyTheRequestedAccountsOrders() {
        broker.snapshots.put(A, List.of(order("A-1", OrderLifecycleStatus.ACTIVE)));
        broker.snapshots.put(B, List.of(order("B-1", OrderLifecycleStatus.ACTIVE), order("B-2", OrderLifecycleStatus.ACTIVE)));
        OwnOrderFeed feed = new OwnOrderFeed(broker, queue);
        TradeActivityPort port = feed.tradeActivity();
        List<TradeActivity> forA = new ArrayList<>();
        List<TradeActivity> forB = new ArrayList<>();
        port.subscribe(A, forA::add, failure -> fail());
        port.subscribe(B, forB::add, failure -> fail());

        feed.follow(A);
        drain();
        assertEquals(OwnOrderFeed.Status.LIVE, feed.state().status());
        assertEquals(List.of("A-1"), ids(last(forA)));
        assertEquals(TradeActivity.OrderState.CURRENT, last(forA).orderState());
        assertTrue(forB.stream().allMatch(value -> value == TradeActivity.UNAVAILABLE),
                "orders of the followed account never reach a subscriber of another account");

        // The followed account changes: A's subscriber no longer receives any orders.
        feed.follow(B);
        drain();
        assertSame(TradeActivity.UNAVAILABLE, last(forA));
        assertEquals(List.of("B-1", "B-2"), ids(last(forB)));
    }

    @Test void activityIsNotEmptyAndAnswersForTheRequestedAccount() {
        broker.snapshots.put(A, List.of(order("A-1", OrderLifecycleStatus.ACTIVE)));
        broker.snapshots.put(B, List.of(order("B-1", OrderLifecycleStatus.ACTIVE)));
        OwnOrderFeed feed = new OwnOrderFeed(broker, queue);
        TradeActivityPort port = feed.tradeActivity();
        assertEquals(List.of("A-1"), ids(port.activity(A)), "a one-off snapshot when no account is followed");
        feed.follow(A);
        drain();
        int loads = broker.loads;
        assertEquals(List.of("A-1"), ids(port.activity(A)));
        assertEquals(loads, broker.loads, "the followed account is answered from the feed, without a broker call");
        assertEquals(List.of("B-1"), ids(port.activity(B)), "another account gets its own orders, not A's");
        broker.failing = true;
        assertSame(TradeActivity.UNAVAILABLE, port.activity(B), "a failure is unavailable, not an empty order list");
    }

    @Test void interruptedUpdatesKeepTheLastOrdersButMarkThemStale() {
        broker.snapshots.put(A, List.of(order("A-1", OrderLifecycleStatus.ACTIVE)));
        OwnOrderFeed feed = new OwnOrderFeed(broker, queue);
        List<TradeActivity> chart = new ArrayList<>();
        feed.tradeActivity().subscribe(A, chart::add, failure -> fail());
        feed.follow(A);
        drain();
        assertFalse(last(chart).ordersStale());

        broker.errors.get(0).accept(new IllegalStateException("stream lost"));
        drain();
        assertEquals(OwnOrderFeed.Status.INTERRUPTED, feed.state().status());
        assertEquals(List.of("A-1"), ids(last(chart)));
        assertTrue(last(chart).ordersStale(), "the chart learns that the orders are outdated");
        assertTrue(feed.tradeActivity().activity(A).ordersStale());

        // The stream recovers with a new full list: current again.
        broker.streams.get(0).accept(List.of(order("A-1", OrderLifecycleStatus.FILLED)));
        drain();
        assertEquals(OwnOrderFeed.Status.LIVE, feed.state().status());
        assertFalse(last(chart).ordersStale());
        assertEquals(1, feed.state().changes().size());
    }

    @Test void lateValuesOfAnEarlierAccountAreIgnored() {
        broker.snapshots.put(A, List.of(order("A-1", OrderLifecycleStatus.ACTIVE)));
        broker.snapshots.put(B, List.of());
        OwnOrderFeed feed = new OwnOrderFeed(broker, queue);
        feed.follow(A);
        drain();
        Consumer<List<BrokerOrder>> oldStream = broker.streams.get(0);
        feed.follow(B);
        drain();
        assertEquals(1, broker.closed, "the earlier account's stream is closed");
        oldStream.accept(List.of(order("A-9", OrderLifecycleStatus.ACTIVE)));
        broker.errors.get(0).accept(new IllegalStateException("late"));
        drain();
        assertEquals(B, feed.state().account());
        assertEquals(OwnOrderFeed.Status.LIVE, feed.state().status());
        assertTrue(feed.state().orders().isEmpty());
    }

    @Test void missingFeaturesAndDisconnectAreReportedHonestly() {
        broker.snapshots.put(A, List.of(order("A-1", OrderLifecycleStatus.ACTIVE)));
        broker.streamsOffered = false;
        OwnOrderFeed feed = new OwnOrderFeed(broker, queue);
        feed.follow(A);
        drain();
        assertEquals(OwnOrderFeed.Status.SNAPSHOT_ONLY, feed.state().status());
        assertTrue(feed.tradeActivity().activity(A).ordersStale(), "without live updates the orders may be outdated");

        broker.ordersOffered = false;
        feed.follow(A);
        drain();
        assertEquals(OwnOrderFeed.Status.NOT_OFFERED, feed.state().status());
        assertSame(TradeActivity.UNAVAILABLE, feed.tradeActivity().activity(A));

        broker.ordersOffered = true;
        broker.failing = true;
        feed.follow(A);
        drain();
        assertEquals(OwnOrderFeed.Status.FAILED, feed.state().status());
        assertEquals("Abruf fehlgeschlagen", feed.state().failure());

        broker.failing = false;
        broker.streamsOffered = true;
        feed.follow(A);
        drain();
        assertEquals(OwnOrderFeed.Status.LIVE, feed.state().status());
        feed.disconnect();
        drain();
        assertEquals(OwnOrderFeed.Status.DISCONNECTED, feed.state().status());
        assertTrue(feed.state().orders().isEmpty());
        assertEquals(1, broker.closed);
        assertSame(TradeActivity.UNAVAILABLE, feed.state().activity(A));
        feed.close();
        drain();
    }

    private void drain() {
        Runnable task;
        while ((task = tasks.poll()) != null) task.run();
    }

    private static TradeActivity last(List<TradeActivity> values) {
        assertFalse(values.isEmpty());
        return values.get(values.size() - 1);
    }

    private static List<String> ids(TradeActivity activity) {
        return activity.orders().stream().map(TradeActivity.Order::id).toList();
    }

    private static BrokerOrder order(String id, OrderLifecycleStatus status) {
        return OwnOrderBookTest.order(id, "SYN", status, "10", List.of(), T0);
    }

    private static final class FakeBroker implements AccountDataPort {
        final Map<AccountId, List<BrokerOrder>> snapshots = new HashMap<>();
        final List<Consumer<List<BrokerOrder>>> streams = new ArrayList<>();
        final List<Consumer<Throwable>> errors = new ArrayList<>();
        boolean ordersOffered = true;
        boolean streamsOffered = true;
        boolean failing;
        int loads;
        int closed;

        @Override public List<AccountId> accounts() { return List.of(A, B); }
        @Override public AccountPortfolio portfolio(AccountId account) {
            return new AccountPortfolio(BigDecimal.ZERO, "EUR", List.of());
        }
        @Override public List<AccountCash> cash(AccountId account) { return List.of(); }

        @Override public List<BrokerOrder> orders(AccountId account) {
            if (!ordersOffered) throw new UnsupportedOperationException();
            if (failing) throw new IllegalStateException("broken");
            loads++;
            return snapshots.getOrDefault(account, List.of());
        }

        @Override public Subscription subscribeOrders(AccountId account, Consumer<List<BrokerOrder>> onValue,
                                                      Consumer<Throwable> onError) {
            if (!streamsOffered) throw new UnsupportedOperationException();
            streams.add(onValue);
            errors.add(onError);
            return () -> closed++;
        }
    }
}
