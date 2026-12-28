package demo.ui.fx;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.trading.ManageOrders;
import com.aresstack.aitrader.application.trading.TradingGate;
import com.aresstack.aitrader.domain.AccountId;

import java.time.Clock;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * What the windows need to price, place, change and cancel orders: the broker's cost
 * information and the order management with its lock.
 *
 * <p>The desk is open only where it was opened on purpose. The demo opens it because its broker
 * is a simulation; a real connection stays locked, and nothing in the windows can open it.
 * Windows find the desk through the desktop's services, so it is not a part of every test's
 * desktop context.
 */
public final class OrderDesk {
    private final OrderCostPort costs;
    private final ManageOrders orders;
    private final TradingGate gate = new TradingGate();
    private final Supplier<AccountId> account;
    private final String lockReason;

    private OrderDesk(OrderCostPort costs, OrderTradingPort broker, Supplier<AccountId> account, Clock clock, String lockReason) {
        this.costs = Objects.requireNonNull(costs, "costs");
        this.account = Objects.requireNonNull(account, "account");
        this.orders = new ManageOrders(broker, gate, clock);
        this.lockReason = lockReason;
    }

    /** A desk on a simulated broker: every order operation works and reaches nobody. */
    public static OrderDesk simulated(OrderCostPort costs, OrderTradingPort broker, Supplier<AccountId> account, Clock clock) {
        OrderDesk desk = new OrderDesk(costs, broker, account, clock, null);
        desk.gate.enable("Simulierter Broker");
        return desk;
    }

    /** A desk on a real broker: costs are read, every binding operation is refused. */
    public static OrderDesk locked(OrderCostPort costs, OrderTradingPort broker, Supplier<AccountId> account, Clock clock, String reason) {
        return new OrderDesk(costs, broker, account, clock, Objects.requireNonNull(reason, "reason"));
    }

    public OrderCostPort costs() {
        return costs;
    }

    public ManageOrders orders() {
        return orders;
    }

    /** The depot the next operation is for, or null while none is selected. */
    public AccountId account() {
        return account.get();
    }

    /** Whether binding operations are sent at all. */
    public boolean open() {
        return gate.enabled();
    }

    /** Why the desk is locked; empty when it is open. */
    public String lockReason() {
        return open() ? "" : lockReason == null ? "Orderaufgabe gesperrt." : lockReason;
    }
}
