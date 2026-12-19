package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.adapter.demo.SimulatedOrderBroker.Behaviour;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.trading.ManageOrders;
import com.aresstack.aitrader.application.trading.OrderPreview;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.application.trading.OrderSubmission.Outcome;
import com.aresstack.aitrader.application.trading.OrderSubmission.Reason;
import com.aresstack.aitrader.application.trading.TradingGate;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** Order use case against the simulated broker; no real broker is ever contacted. */
class OrderTradingIntegrationTest {
    private static final AccountId ACCOUNT = new AccountId("SIM-ACCOUNT");
    private final Listing listing = new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Test", "EUR", BigDecimal.ONE);
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-19T10:00:00Z"));
    private SimulatedOrderBroker broker;
    private TradingGate gate;
    private ManageOrders orders;
    private final List<OrderSubmission> published = new ArrayList<>();

    @BeforeEach void setUp() {
        broker = new SimulatedOrderBroker(clock);
        gate = new TradingGate();
        orders = new ManageOrders(broker, gate, clock);
        orders.onSubmission(published::add);
        gate.enable("test");
    }

    @Test void readOnlyIsTheDefaultAndSendsNothing() {
        TradingGate locked = new TradingGate();
        ManageOrders readOnly = new ManageOrders(broker, locked, clock);
        OrderPreview preview = readOnly.previewPlace(ACCOUNT, limitBuy("10"), null, List.of());
        OrderSubmission result = readOnly.confirm(preview);
        assertEquals(Reason.READ_ONLY, result.reason());
        assertEquals(0, broker.bindingCalls());
        locked.enable("user");
        assertEquals(Outcome.ACCEPTED, readOnly.confirm(preview).outcome(), "a locked attempt does not consume the preview");
        locked.lock();
        assertFalse(locked.enabled());
    }

    @Test void previewDoesNotSendAndConfirmPlacesOnce() {
        OrderPreview preview = orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of());
        assertTrue(preview.review().isPresent());
        assertEquals(0, broker.bindingCalls());
        OrderSubmission result = orders.confirm(preview);
        assertEquals(Outcome.ACCEPTED, result.outcome());
        assertEquals(OrderLifecycleStatus.ACTIVE, result.order().orElseThrow().status());
        assertEquals(1, broker.bindingCalls());
        assertEquals(List.of(result), published);
        assertEquals(List.of(result), orders.submissions());
    }

    @Test void brokerRejectionIsReported() {
        broker.then(Behaviour.REJECT);
        OrderSubmission result = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()));
        assertEquals(Outcome.REJECTED, result.outcome());
        assertEquals(Reason.BROKER_REJECTED, result.reason());
        assertTrue(broker.orders().isEmpty());
    }

    @Test void expiredPreviewIsRefused() {
        OrderPreview preview = orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of());
        clock.advance(Duration.ofMinutes(2));
        assertEquals(Reason.PREVIEW_EXPIRED, orders.confirm(preview).reason());
        assertEquals(0, broker.bindingCalls());
    }

    @Test void doubleConfirmationSendsOnce() throws Exception {
        OrderPreview preview = orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of());
        OrderSubmission first = orders.confirm(preview);
        assertSame(first, orders.confirm(preview));
        assertEquals(1, broker.bindingCalls());

        OrderPreview concurrent = orders.previewPlace(ACCOUNT, limitBuy("11"), null, List.of());
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<OrderSubmission>> clicks = new ArrayList<>();
            for (int i = 0; i < 8; i++) clicks.add(() -> orders.confirm(concurrent));
            long accepted = 0;
            for (Future<OrderSubmission> click : pool.invokeAll(clicks)) {
                if (click.get().outcome() == Outcome.ACCEPTED) accepted++;
            }
            assertTrue(accepted >= 1);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(2, broker.bindingCalls(), "eight clicks on one preview reach the broker once");
    }

    @Test void identicalOrderShortlyAfterIsFlaggedAsPossibleDoubleEntry() {
        orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()));
        OrderPreview again = orders.previewPlace(ACCOUNT, limitBuy("10.00"), null, List.of());
        assertTrue(again.notices().contains(OrderPreview.Notice.IDENTICAL_ORDER_RECENTLY_SENT));
        clock.advance(Duration.ofMinutes(1));
        assertFalse(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()).notices()
                .contains(OrderPreview.Notice.IDENTICAL_ORDER_RECENTLY_SENT));
    }

    @Test void timeoutAfterApplyingIsResolvedByReadOnlyLookup() {
        broker.then(Behaviour.TIMEOUT_AFTER_APPLYING);
        OrderSubmission result = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()));
        assertEquals(Outcome.ACCEPTED, result.outcome());
        assertEquals(1, broker.bindingCalls(), "no second send after the timeout");
        assertEquals(1, broker.orders().size());
    }

    @Test void lostRequestStaysUnknownAndBlocksRepetitionUntilAcknowledged() {
        broker.then(Behaviour.TIMEOUT_BEFORE_APPLYING);
        OrderSubmission unknown = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()));
        assertEquals(Outcome.UNKNOWN, unknown.outcome());
        assertEquals(1, broker.bindingCalls());

        assertThrows(IllegalStateException.class, () -> orders.previewRepeat(unknown, null, List.of()));
        OrderPreview sameAgain = orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of());
        assertEquals(Reason.PREVIOUS_OUTCOME_UNCLEAR, orders.confirm(sameAgain).reason());
        assertEquals(Outcome.UNKNOWN, orders.reconcile(unknown).outcome());
        assertEquals(1, broker.bindingCalls());

        OrderSubmission closed = orders.acknowledgeNotExecuted(unknown, "user");
        assertEquals(Outcome.REJECTED, closed.outcome());
        OrderSubmission repeated = orders.confirm(orders.previewRepeat(unknown, null, List.of()));
        assertEquals(Outcome.ACCEPTED, repeated.outcome());
        assertEquals(2, broker.bindingCalls());
    }

    @Test void bankApprovalIsRespectedAndReconciled() {
        broker.then(Behaviour.APPROVAL_REQUIRED);
        OrderSubmission held = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()));
        assertEquals(Outcome.APPROVAL_REQUIRED, held.outcome());
        assertTrue(held.unresolved());
        assertFalse(held.message().isBlank());
    }

    @Test void partialFillLimitsChangesAndCancelsOnlyTheRest() {
        broker.then(Behaviour.PARTIAL_FILL);
        OrderSubmission placed = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()));
        String id = placed.order().orElseThrow().id();
        assertEquals(1, placed.order().orElseThrow().executions().size());

        assertThrows(IllegalArgumentException.class, () -> orders.previewChange(ACCOUNT, id,
                new OrderChange(new BigDecimal("5"), null, null, null)));
        OrderPreview change = orders.previewChange(ACCOUNT, id, new OrderChange(new BigDecimal("8"), null, null, null));
        assertTrue(change.notices().contains(OrderPreview.Notice.PARTIALLY_EXECUTED));
        assertEquals(0, new BigDecimal("5").compareTo(change.executedQuantity()));
        assertEquals(Outcome.ACCEPTED, orders.confirm(change).outcome());
        assertEquals(0, new BigDecimal("8").compareTo(broker.quantity(id).orElseThrow()));

        OrderSubmission cancel = orders.confirm(orders.previewCancel(ACCOUNT, id));
        assertEquals(Outcome.ACCEPTED, cancel.outcome());
        assertEquals(OrderLifecycleStatus.CANCELED, cancel.order().orElseThrow().status());
        assertEquals(1, cancel.order().orElseThrow().executions().size(), "executions survive the cancellation");
    }

    @Test void executionBetweenPreviewAndConfirmationRefusesTheStalePreview() {
        String id = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of())).order().orElseThrow().id();
        OrderPreview cancel = orders.previewCancel(ACCOUNT, id);
        broker.fill(id, new BigDecimal("3"), new BigDecimal("10"));
        assertEquals(Reason.ORDER_CHANGED_SINCE_PREVIEW, orders.confirm(cancel).reason());
        broker.fill(id, new BigDecimal("7"), new BigDecimal("10"));
        assertThrows(IllegalStateException.class, () -> orders.previewCancel(ACCOUNT, id));
        assertEquals(1, broker.bindingCalls());
    }

    @Test void pendingCancellationIsNotReportedAsCanceledAndBlocksFurtherRequests() {
        String id = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of())).order().orElseThrow().id();
        broker.then(Behaviour.PENDING);
        OrderSubmission pending = orders.confirm(orders.previewCancel(ACCOUNT, id));
        assertEquals(Outcome.PENDING, pending.outcome());
        assertEquals(OrderLifecycleStatus.ACTIVE, pending.order().orElseThrow().status());
        assertThrows(IllegalStateException.class, () -> orders.previewChange(ACCOUNT, id,
                new OrderChange(null, new BigDecimal("9"), null, null)));
    }

    @Test void cancelledOrderCannotBeChanged() {
        String id = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of())).order().orElseThrow().id();
        OrderPreview change = orders.previewChange(ACCOUNT, id, new OrderChange(null, new BigDecimal("9.5"), null, null));
        orders.confirm(orders.previewCancel(ACCOUNT, id));
        OrderSubmission result = orders.confirm(change);
        assertEquals(Reason.ORDER_NOT_MODIFIABLE, result.reason());
        assertEquals(2, broker.bindingCalls());
    }

    @Test void rejectedOrderCanBeRepeatedAsNewPreview() {
        broker.then(Behaviour.REJECT);
        OrderSubmission rejected = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()));
        OrderPreview repeat = orders.previewRepeat(rejected, null, List.of());
        assertNotEquals(rejected.requestId(), repeat.requestId());
        assertEquals(Outcome.ACCEPTED, orders.confirm(repeat).outcome());
    }

    @Test void lostChangeIsNotReportedAsAcceptedJustBecauseTheOrderStillExists() {
        String id = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of())).order().orElseThrow().id();
        broker.then(Behaviour.TIMEOUT_BEFORE_APPLYING);
        OrderSubmission lost = orders.confirm(orders.previewChange(ACCOUNT, id,
                new OrderChange(new BigDecimal("12"), null, null, null)));
        assertEquals(Outcome.UNKNOWN, lost.outcome());
        assertEquals(0, BigDecimal.TEN.compareTo(broker.quantity(id).orElseThrow()));
        assertEquals(Outcome.UNKNOWN, orders.reconcile(lost).outcome());
        assertThrows(IllegalStateException.class, () -> orders.previewCancel(ACCOUNT, id),
                "the unclear change keeps the order busy");
    }

    @Test void changeAppliedBeforeTimeoutIsFoundByRequestId() {
        String id = orders.confirm(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of())).order().orElseThrow().id();
        broker.then(Behaviour.TIMEOUT_AFTER_APPLYING);
        OrderSubmission result = orders.confirm(orders.previewChange(ACCOUNT, id,
                new OrderChange(new BigDecimal("12"), null, null, null)));
        assertEquals(Outcome.ACCEPTED, result.outcome());
        assertEquals(2, broker.bindingCalls());
    }

    @Test void failedLookupAfterTimeoutStaysUnknown() {
        UnreachableLookups flaky = new UnreachableLookups(broker);
        ManageOrders withFlakyLookups = new ManageOrders(flaky, gate, clock);
        String id = withFlakyLookups.confirm(withFlakyLookups.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()))
                .order().orElseThrow().id();
        OrderPreview cancel = withFlakyLookups.previewCancel(ACCOUNT, id);
        broker.then(Behaviour.TIMEOUT_AFTER_APPLYING);
        flaky.failFindByRequest = true;
        OrderSubmission result = withFlakyLookups.confirm(cancel);
        assertEquals(Outcome.UNKNOWN, result.outcome());
        assertTrue(result.unresolved());
        flaky.failFindByRequest = false;
        assertEquals(Outcome.ACCEPTED, withFlakyLookups.reconcile(result).outcome());
    }

    @Test void doubleEntryWindowStartsWhenTheOrderIsSent() {
        OrderPreview slow = orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of());
        clock.advance(Duration.ofSeconds(40));
        assertEquals(Outcome.ACCEPTED, orders.confirm(slow).outcome());
        assertTrue(orders.previewPlace(ACCOUNT, limitBuy("10"), null, List.of()).notices()
                .contains(OrderPreview.Notice.IDENTICAL_ORDER_RECENTLY_SENT));
    }

    private OrderDraft limitBuy(String quantity) {
        return new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal(quantity),
                new BigDecimal("10.00"), null, null);
    }

    /** Delegates to the simulator but can fail the read-only request lookup. */
    private static final class UnreachableLookups implements OrderTradingPort {
        private final SimulatedOrderBroker delegate;
        boolean failFindByRequest;
        UnreachableLookups(SimulatedOrderBroker delegate) { this.delegate = delegate; }
        @Override public Optional<BrokerOrder> order(AccountId account, String orderId) { return delegate.order(account, orderId); }
        @Override public Optional<BrokerOrder> findByRequest(AccountId account, String requestId) {
            if (failFindByRequest) throw new IllegalStateException("Verbindung unterbrochen");
            return delegate.findByRequest(account, requestId);
        }
        @Override public BrokerOrder place(AccountId account, String requestId, OrderDraft draft) { return delegate.place(account, requestId, draft); }
        @Override public BrokerOrder change(AccountId account, String requestId, String orderId, OrderChange change) {
            return delegate.change(account, requestId, orderId, change);
        }
        @Override public BrokerOrder cancel(AccountId account, String requestId, String orderId) { return delegate.cancel(account, requestId, orderId); }
    }

    private static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant start) { now = start; }
        void advance(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
