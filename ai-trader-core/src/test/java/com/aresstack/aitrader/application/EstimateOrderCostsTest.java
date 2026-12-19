package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.EstimateOrderCosts.Preview;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class EstimateOrderCostsTest {
    private final Listing listing = new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Test", "EUR", BigDecimal.ONE);
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final List<Preview> shown = new CopyOnWriteArrayList<>();

    @AfterEach void stopTimer() {
        timer.shutdownNow();
    }

    @Test void showsProviderAnswerForTheRequestedDraft() {
        RecordingPort port = new RecordingPort();
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5))) {
            OrderDraft draft = draft("10");
            costs.request(draft);
            assertInstanceOf(Preview.Pending.class, costs.current());
            awaitRequests(port, 1);
            port.answer(0, estimate(draft));
            Preview.Available available = assertInstanceOf(Preview.Available.class, costs.current());
            assertSame(draft, available.estimate().draft());
        }
    }

    @Test void lateAnswerForAnOlderDraftIsDropped() {
        RecordingPort port = new RecordingPort();
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5))) {
            OrderDraft first = draft("10");
            OrderDraft second = draft("20");
            costs.request(first);
            awaitRequests(port, 1);
            costs.request(second);
            awaitRequests(port, 2);
            port.answer(0, estimate(first));
            assertInstanceOf(Preview.Pending.class, costs.current(), "answer for the old draft must not show");
            port.answer(1, estimate(second));
            assertSame(second, ((Preview.Available) costs.current()).estimate().draft());
            port.fail(0, new IllegalStateException("late"));
            assertInstanceOf(Preview.Available.class, costs.current(), "late error of the old request is ignored");
            awaitClosed(port, 0);
        }
    }

    @Test void changedInputsMarkPreviewStaleAndIgnoreRunningAnswers() {
        RecordingPort port = new RecordingPort();
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5))) {
            OrderDraft draft = draft("10");
            costs.request(draft);
            awaitRequests(port, 1);
            port.answer(0, estimate(draft));
            costs.draftChanged();
            Preview.Stale stale = assertInstanceOf(Preview.Stale.class, costs.current());
            assertInstanceOf(Preview.Available.class, stale.previous());
            port.answer(0, estimate(draft));
            assertInstanceOf(Preview.Stale.class, costs.current(), "streamed update after a change stays hidden");
            awaitClosed(port, 0);
            costs.draftChanged();
            assertEquals(3, shown.size(), "a second change does not publish again");
        }
    }

    @Test void inputChangeWithoutPreviewKeepsNothingRequested() {
        RecordingPort port = new RecordingPort();
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5))) {
            costs.draftChanged();
            assertInstanceOf(Preview.NotRequested.class, costs.current());
            assertTrue(shown.isEmpty());
        }
    }

    @Test void incompatibleDraftIsReportedWithoutContactingTheProvider() {
        RecordingPort port = new RecordingPort();
        port.incompatibleType = OrderDraft.Type.STOP_LIMIT;
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5))) {
            OrderDraft stopLimit = new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.STOP_LIMIT,
                    BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, null);
            costs.request(stopLimit);
            Preview.Unavailable unavailable = assertInstanceOf(Preview.Unavailable.class, costs.current());
            assertTrue(unavailable.reason().contains("STOP_LIMIT"));
            assertEquals(0, port.requests.size(), "no guessed parameters may be sent");
        }
    }

    @Test void unavailablePortNeverSendsAnything() {
        OrderCostPort port = OrderCostPort.unavailable("Datenvertrag nicht bestätigt.");
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5))) {
            costs.request(draft("1"));
            assertEquals("Datenvertrag nicht bestätigt.", ((Preview.Unavailable) costs.current()).reason());
        }
    }

    @Test void providerErrorsAndRejectedRequestsBecomeFailures() {
        RecordingPort port = new RecordingPort();
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5))) {
            costs.request(draft("1"));
            awaitRequests(port, 1);
            port.fail(0, new IllegalStateException("TBMX-Abonnement vom Server abgelehnt."));
            assertEquals("TBMX-Abonnement vom Server abgelehnt.", ((Preview.Failed) costs.current()).message());
            awaitClosed(port, 0);
            port.answer(0, estimate(draft("1")));
            assertInstanceOf(Preview.Failed.class, costs.current(), "values after an error are not trusted");

            port.refuse = new IllegalStateException("Keine aktive TBMX-Verbindung.");
            costs.request(draft("2"));
            await(() -> costs.current() instanceof Preview.Failed);
            assertEquals("Keine aktive TBMX-Verbindung.", ((Preview.Failed) costs.current()).message());
        }
    }

    @Test void missingAnswerTimesOutAndLaterAnswerIsIgnored() throws Exception {
        RecordingPort port = new RecordingPort();
        try (var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofMillis(50))) {
            OrderDraft draft = draft("1");
            costs.request(draft);
            awaitRequests(port, 1);
            await(() -> costs.current() instanceof Preview.Failed);
            assertTrue(((Preview.Failed) costs.current()).message().startsWith("Keine Antwort"));
            port.answer(0, estimate(draft));
            assertInstanceOf(Preview.Failed.class, costs.current());
            awaitClosed(port, 0);
        }
    }

    @Test void blockedProviderCallStillTimesOut() throws Exception {
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        AtomicInteger closedLate = new AtomicInteger();
        OrderCostPort blocking = new OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) { return Optional.empty(); }
            @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate,
                                                   Consumer<Throwable> onError) {
                try {
                    release.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                return closedLate::incrementAndGet;
            }
        };
        var calls = Executors.newCachedThreadPool();
        try (var costs = new EstimateOrderCosts(blocking, shown::add, calls, timer, Duration.ofMillis(30))) {
            costs.request(draft("1"));
            await(() -> costs.current() instanceof Preview.Failed);
            release.countDown();
            await(() -> closedLate.get() == 1);
            assertInstanceOf(Preview.Failed.class, costs.current(), "a subscription arriving after the timeout is closed");
        } finally {
            release.countDown();
            calls.shutdownNow();
        }
    }

    @Test void closingStopsTheRequest() {
        RecordingPort port = new RecordingPort();
        var costs = new EstimateOrderCosts(port, shown::add, timer, Duration.ofSeconds(5));
        costs.request(draft("1"));
        awaitRequests(port, 1);
        costs.close();
        await(() -> port.closed.get() == 1);
        port.answer(0, estimate(draft("1")));
        assertInstanceOf(Preview.Pending.class, costs.current());
    }

    @Test void costPortOffersNoOrderPlacement() {
        List<String> methods = Arrays.stream(OrderCostPort.class.getDeclaredMethods())
                .filter(method -> !method.isSynthetic()).map(Method::getName).sorted().toList();
        assertEquals(List.of("estimate", "incompatibility", "unavailable"), methods,
                "a cost preview must not be able to create, change or cancel orders");
    }

    @Test void totalAmountCombinesTradeValueAndTransactionCostsOnlyInOneCurrency() {
        OrderDraft buy = draft("10");
        CostEstimate estimate = new CostEstimate(buy, Optional.of(new BigDecimal("100.00")), "EUR", "EUR",
                Optional.empty(), List.of(
                new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Provision", new BigDecimal("4.90"), "EUR"),
                new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Börsenentgelt", new BigDecimal("1.50"), "EUR"),
                new CostEstimate.Item(CostEstimate.Phase.EXIT, "Verkauf", new BigDecimal("6.40"), "EUR")),
                Instant.EPOCH);
        assertEquals(new BigDecimal("6.40"), estimate.transactionCosts().orElseThrow().amount());
        assertEquals(new BigDecimal("106.40"), estimate.totalAmount().orElseThrow().amount());

        OrderDraft sell = new OrderDraft(listing, OrderDraft.Side.SELL, OrderDraft.Type.MARKET, BigDecimal.TEN,
                null, null, null);
        CostEstimate sale = new CostEstimate(sell, Optional.of(new BigDecimal("100.00")), "EUR", "EUR",
                Optional.empty(), estimate.items(), Instant.EPOCH);
        assertEquals(new BigDecimal("93.60"), sale.totalAmount().orElseThrow().amount());

        CostEstimate foreign = new CostEstimate(buy, Optional.of(new BigDecimal("100.00")), "USD", "EUR",
                Optional.empty(), estimate.items(), Instant.EPOCH);
        assertTrue(foreign.totalAmount().isEmpty(), "no local currency conversion");
        CostEstimate mixed = new CostEstimate(buy, Optional.of(BigDecimal.ONE), "EUR", "EUR", Optional.empty(),
                List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "a", BigDecimal.ONE, "EUR"),
                        new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "b", BigDecimal.ONE, "USD")),
                Instant.EPOCH);
        assertTrue(mixed.transactionCosts().isEmpty());
        assertTrue(new CostEstimate(buy, Optional.empty(), "EUR", "EUR", Optional.empty(), List.of(), Instant.EPOCH)
                .totalAmount().isEmpty(), "missing cost information is not zero costs");
        CostEstimate noCurrency = new CostEstimate(buy, Optional.of(BigDecimal.TEN), null, null, Optional.empty(),
                List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "a", BigDecimal.ONE, null)), Instant.EPOCH);
        assertTrue(noCurrency.transactionCosts().isEmpty(), "unknown currencies are not summed");
        assertTrue(noCurrency.totalAmount().isEmpty(), "unknown currencies are not combined");
    }

    private OrderDraft draft(String quantity) {
        return new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, new BigDecimal(quantity),
                null, null, null);
    }

    private static CostEstimate estimate(OrderDraft draft) {
        return new CostEstimate(draft, Optional.of(BigDecimal.TEN), "EUR", "EUR", Optional.empty(),
                List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Provision", BigDecimal.ONE, "EUR")),
                Instant.EPOCH);
    }

    private static void awaitRequests(RecordingPort port, int count) {
        await(() -> port.size() >= count);
    }

    private static void await(java.util.function.BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.onSpinWait();
        assertTrue(condition.getAsBoolean(), "condition not reached in time");
    }

    private static void awaitClosed(RecordingPort port, int index) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!port.requests.get(index).closed && System.nanoTime() < deadline) Thread.onSpinWait();
        assertTrue(port.requests.get(index).closed, "request " + index + " must be unsubscribed");
    }

    /** Records requests and lets the test answer them in any order. */
    private static final class RecordingPort implements OrderCostPort {
        final List<Request> requests = new CopyOnWriteArrayList<>();
        final AtomicInteger closed = new AtomicInteger();
        OrderDraft.Type incompatibleType;
        RuntimeException refuse;

        @Override public Optional<String> incompatibility(OrderDraft draft) {
            return draft.type() == incompatibleType
                    ? Optional.of("Ordertyp " + draft.type() + " nicht bestätigt.") : Optional.empty();
        }

        @Override public synchronized Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate,
                                                            Consumer<Throwable> onError) {
            if (refuse != null) throw refuse;
            Request request = new Request(onEstimate, onError);
            requests.add(request);
            return () -> {
                request.closed = true;
                closed.incrementAndGet();
            };
        }

        int size() {
            return requests.size();
        }

        void answer(int index, CostEstimate estimate) {
            requests.get(index).onEstimate.accept(estimate);
        }

        void fail(int index, Throwable failure) {
            requests.get(index).onError.accept(failure);
        }
    }

    private static final class Request {
        final Consumer<CostEstimate> onEstimate;
        final Consumer<Throwable> onError;
        volatile boolean closed;

        Request(Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
            this.onEstimate = onEstimate;
            this.onError = onError;
        }
    }
}
