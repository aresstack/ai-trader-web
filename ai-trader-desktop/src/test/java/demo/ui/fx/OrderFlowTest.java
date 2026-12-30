package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoAccount;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoOrderBroker;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Order operations as the windows run them, on the demo's simulated order book. No broker is involved. */
class OrderFlowTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);
    private static final AccountId DEPOT = TradingFixtures.ACCOUNT;
    private static final Listing LISTING = new Listing(new ListingId("SYN.SYNX"), "SYN", "SYNX", "Synthetik", "EUR", BigDecimal.ONE);
    private static final OrderCostPort NO_COSTS = OrderCostPort.unavailable("kein Kostenadapter im Test");

    /** Answers like a user and remembers what was asked. */
    private static final class Answers implements OrderFlow.Asker {
        final List<String> asked = new ArrayList<>();
        boolean yes = true;
        OrderChange change;

        @Override public boolean confirm(String title, String text) {
            asked.add(title + "\n" + text);
            return yes;
        }

        @Override public Optional<OrderChange> change(BrokerOrder order) {
            return Optional.ofNullable(change);
        }
    }

    private final DemoAccount account = new DemoAccount(CLOCK);
    private final DemoOrderBroker broker = new DemoOrderBroker(account, CLOCK,
            listing -> new BigDecimal[] {new BigDecimal("9.90"), new BigDecimal("10.10")});
    private final Answers answers = new Answers();
    private final List<String> reports = new ArrayList<>();

    private OrderFlow flow(OrderDesk desk) {
        return new OrderFlow(desk, answers, Runnable::run, Runnable::run, reports::add);
    }

    private OrderDesk open() {
        return OrderDesk.simulated(NO_COSTS, broker, () -> DEPOT, CLOCK);
    }

    private static OrderDraft limitBuy() {
        return OrderDraft.builder(LISTING, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, new BigDecimal("10"))
                .limit(new BigDecimal("9.50")).validity(OrderDraft.Validity.GOOD_FOR_DAY).build();
    }

    @Test void severalOrdersAtOnceAreNeverCancelledInADepotOfTheBank() {
        flow(open()).place(limitBuy(), null, List.of(), "Unverbindlicher Entwurf\nSYN");
        reports.clear();
        answers.asked.clear();
        flow(open()).cancelAll(account.orders(DEPOT));
        assertEquals(List.of("Mehrere Orders auf einmal streichen geht nur im Übungskonto."), reports);
        assertTrue(answers.asked.isEmpty());
    }

    @Test void placedOrderAppearsInTheOrderBookAndCanBeChangedAndCancelled() {
        OrderFlow flow = flow(open());
        flow.place(limitBuy(), null, List.of(), "Unverbindlicher Entwurf\nSYN");
        assertTrue(answers.asked.get(0).startsWith("Order senden?\nVerbindliche Order"), answers.asked.get(0));
        BrokerOrder placed = account.orders(DEPOT).stream().filter(order -> "SYN".equals(order.instrumentId())).findFirst().orElseThrow();
        assertEquals(OrderLifecycleStatus.ACTIVE, placed.status());
        assertTrue(reports.get(0).startsWith("Order angenommen. Order " + placed.id()), reports.get(0));

        answers.change = new OrderChange(null, new BigDecimal("9.80"), null, null);
        flow.change(placed);
        assertEquals(0, new BigDecimal("9.80").compareTo(account.find(DEPOT, placed.id()).orElseThrow().limit()));
        assertTrue(answers.asked.get(1).contains("Limit: 9,5") && answers.asked.get(1).contains("→ 9,8"), answers.asked.get(1));
        assertTrue(reports.get(1).startsWith("Änderung angenommen"), reports.get(1));

        flow.cancel(account.find(DEPOT, placed.id()).orElseThrow());
        assertEquals(OrderLifecycleStatus.CANCELED, account.find(DEPOT, placed.id()).orElseThrow().status());
        assertTrue(reports.get(2).startsWith("Streichung angenommen"), reports.get(2));
    }

    @Test void marketOrderIsExecutedAtTheDemoQuoteAndMovesTheDepot() {
        OrderDraft market = OrderDraft.builder(LISTING, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, new BigDecimal("5")).build();
        flow(open()).place(market, null, List.of(), "Unverbindlicher Entwurf");
        BrokerOrder order = account.orders(DEPOT).stream().filter(found -> "SYN".equals(found.instrumentId())).findFirst().orElseThrow();
        assertEquals(OrderLifecycleStatus.FILLED, order.status());
        assertEquals(0, new BigDecimal("10.10").compareTo(order.averageExecutionPrice()));
        assertTrue(account.portfolio(DEPOT).positions().stream().anyMatch(position -> "SYN".equals(position.instrumentId())));
    }

    @Test void withoutAYesNothingIsSent() {
        answers.yes = false;
        int before = account.orders(DEPOT).size();
        flow(open()).place(limitBuy(), null, List.of(), "Unverbindlicher Entwurf");
        assertEquals(before, account.orders(DEPOT).size());
        assertEquals(List.of("Abgebrochen. Nichts gesendet."), reports);
    }

    @Test void aLockedDeskAsksNothingAndSendsNothing() {
        OrderDesk locked = OrderDesk.locked(NO_COSTS, broker, () -> DEPOT, CLOCK, "Orderaufgabe gesperrt");
        int before = account.orders(DEPOT).size();
        flow(locked).place(limitBuy(), null, List.of(), "Unverbindlicher Entwurf");
        assertFalse(locked.open());
        assertTrue(answers.asked.isEmpty());
        assertEquals(before, account.orders(DEPOT).size());
        assertEquals(List.of("Orderaufgabe gesperrt"), reports);
        // Even a confirmed preview is refused by the order management itself.
        var preview = locked.orders().previewPlace(DEPOT, limitBuy(), null, List.of());
        assertEquals(com.aresstack.aitrader.application.trading.OrderSubmission.Reason.READ_ONLY, locked.orders().confirm(preview).reason());
        assertEquals(before, account.orders(DEPOT).size());
    }

    @Test void aNoticeOfTheBrokerNeedsItsOwnYes() {
        List<String> calls = new ArrayList<>();
        OrderTradingPort.PlayMoney holding = new OrderTradingPort.PlayMoney() {
            @Override public Optional<BrokerOrder> order(AccountId depot, String orderId) { return Optional.empty(); }
            @Override public Optional<BrokerOrder> findByRequest(AccountId depot, String requestId) { return Optional.empty(); }
            @Override public BrokerOrder place(AccountId depot, String requestId, OrderDraft draft) {
                calls.add("place");
                throw new ConfirmationRequiredException("H-1", "Limit weit vom Kurs");
            }
            @Override public BrokerOrder change(AccountId depot, String requestId, String orderId, OrderChange change) { throw new AssertionError(); }
            @Override public BrokerOrder cancel(AccountId depot, String requestId, String orderId) { throw new AssertionError(); }
            @Override public BrokerOrder confirmHeld(AccountId depot, String requestId, String orderId) {
                calls.add("confirm " + orderId);
                return new BrokerOrder(orderId, OrderLifecycleStatus.ACTIVE, com.aresstack.aitrader.domain.OrderActionState.NONE, List.of());
            }
        };
        flow(OrderDesk.simulated(NO_COSTS, holding, () -> DEPOT, CLOCK)).place(limitBuy(), null, List.of(), "Unverbindlicher Entwurf");
        assertEquals(List.of("place", "confirm H-1"), calls);
        assertTrue(answers.asked.get(1).startsWith("Hinweis des Brokers\nLimit weit vom Kurs"), answers.asked.get(1));
        assertTrue(reports.get(0).startsWith("Order angenommen. Order H-1"), reports.get(0));
    }
}
