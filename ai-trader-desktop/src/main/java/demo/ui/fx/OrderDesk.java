package demo.ui.fx;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.practice.BankOrdersOnly;
import com.aresstack.aitrader.application.practice.PracticeBroker;
import com.aresstack.aitrader.application.practice.PracticeExit;
import com.aresstack.aitrader.application.practice.PracticeOrderCosts;
import com.aresstack.aitrader.application.trading.ManageOrders;
import com.aresstack.aitrader.application.trading.OrderPreview;
import com.aresstack.aitrader.application.trading.OrderSubmission;
import com.aresstack.aitrader.application.trading.TradingGate;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeSettings;

import java.time.Clock;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the windows need to price, place, change and cancel orders: the cost information and the
 * order management with its lock, for the depot chosen at the moment.
 *
 * <p>The desk has two counters that share nothing. The one for the bank's depots is open only
 * where it was opened on purpose: the demo opens it because its broker is a simulation, which the
 * type of the broker says ({@link OrderTradingPort.PlayMoney}); a real connection stays locked, and
 * nothing in the windows can open it. The one for the practice
 * accounts is always open and talks to the practice broker alone. The account of an order decides
 * which counter takes it, and an order prepared for another depot than the one chosen now is
 * refused, so changing to the real depot locks at once.
 *
 * <p>Windows find the desk through the desktop's services, so it is not a part of every test's
 * desktop context.
 */
public final class OrderDesk {
    /** One order management with its own lock. */
    private static final class Counter {
        final OrderCostPort costs;
        final TradingGate gate = new TradingGate();
        final ManageOrders orders;

        Counter(OrderCostPort costs, OrderTradingPort broker, Clock clock) {
            this.costs = Objects.requireNonNull(costs, "costs");
            this.orders = new ManageOrders(broker, gate, clock);
        }
    }

    private final Counter bank;
    private final Counter practice;
    private final PracticeBroker practiceBroker;
    private final PracticeOrders practiceOrders;
    private final Supplier<AccountId> account;
    private final String lockReason;
    /** The cost source of whichever depot is chosen when it is asked. */
    private final OrderCostPort costs = new OrderCostPort() {
        @Override public Optional<String> incompatibility(OrderDraft draft) {
            return counter(account()).costs.incompatibility(draft);
        }

        @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
            return counter(account()).costs.estimate(draft, onEstimate, onError);
        }
    };

    private OrderDesk(Counter bank, String lockReason, Supplier<AccountId> account, PracticeBroker practiceBroker, Clock clock) {
        this.bank = bank;
        this.lockReason = lockReason;
        this.account = Objects.requireNonNull(account, "account");
        this.practiceBroker = practiceBroker;
        this.practiceOrders = practiceBroker == null ? null : new PracticeOrders(practiceBroker);
        this.practice = practiceBroker == null ? null : new Counter(new PracticeOrderCosts(practiceBroker, account), practiceOrders, clock);
        if (practice != null) practice.gate.enable("Übungskonto");
    }

    /** A desk on a simulated broker: every order operation works and reaches nobody. No connection of a bank fits in here. */
    public static OrderDesk simulated(OrderCostPort costs, OrderTradingPort.PlayMoney broker, Supplier<AccountId> account, Clock clock) {
        OrderDesk desk = new OrderDesk(new Counter(costs, new BankOrdersOnly(broker), clock), null, account, null, clock);
        desk.bank.gate.enable("Simulierter Broker");
        return desk;
    }

    /** A desk on a real broker: costs are read, every binding operation is refused. */
    public static OrderDesk locked(OrderCostPort costs, OrderTradingPort broker, Supplier<AccountId> account, Clock clock, String reason) {
        return new OrderDesk(new Counter(costs, new BankOrdersOnly(broker), clock), Objects.requireNonNull(reason, "reason"), account, null, clock);
    }

    /** The same desk with a second counter for the practice accounts; the first one stays as it is. */
    public OrderDesk withPractice(PracticeBroker broker, Clock clock) {
        return new OrderDesk(bank, lockReason, account, Objects.requireNonNull(broker, "broker"), clock);
    }

    private Counter counter(AccountId of) {
        return practice != null && PracticeAccounts.isPractice(of) ? practice : bank;
    }

    /** Prices an order of the depot chosen when it is asked. */
    public OrderCostPort costs() {
        return costs;
    }

    /** The order management of the depot chosen now; the windows go through the desk instead. */
    ManageOrders orders() {
        return counter(account()).orders;
    }

    /** The depot the next operation is for, or null while none is selected. */
    public AccountId account() {
        return account.get();
    }

    /** Whether the depot chosen now is a practice account this desk takes orders for. */
    public boolean practising() {
        return practice != null && PracticeAccounts.isPractice(account());
    }

    /** The practice accounts behind this desk; empty where there are none. */
    public Optional<PracticeBroker> practiceBroker() {
        return Optional.ofNullable(practiceBroker);
    }

    /** Whether binding operations are sent at all for the depot chosen now. */
    public boolean open() {
        AccountId now = account();
        return counter(now).gate.enabled() && (counter(now) == bank || owner(now).isEmpty());
    }

    /** Why the desk is locked for the depot chosen now; empty when it is open. */
    public String lockReason() {
        if (open()) return "";
        if (counter(account()) == bank) return lockReason == null ? "Orderaufgabe gesperrt." : lockReason;
        return "Hier handelt nur " + owner(account()) + ". Deine Orders gehören in dein Übungskonto.";
    }

    /** Who trades in a model account; empty for the user's own. An account just deleted belongs to nobody. */
    private String owner(AccountId of) {
        try {
            return practiceBroker == null ? "" : practiceBroker.owner(of);
        } catch (IllegalArgumentException deleted) {
            return "";
        }
    }

    /** What has to happen between "send" and the order. The setting counts for practice only; the bank's orders always ask. */
    public PracticeSettings.Confirmation confirmation() {
        return practising() ? practiceBroker.settings().confirmation() : PracticeSettings.Confirmation.ONE_CLICK;
    }

    // ── One operation: prepared for an account, sent only while that account is still chosen ──

    /**
     * @param exit   where a practice purchase is to be sold again; null for none, and always none at the bank
     * @param origin where the idea came from; kept with a practice order, may be empty
     */
    public OrderPreview previewPlace(AccountId of, OrderDraft draft, PracticeExit exit, String origin, MarketDataSnapshot quote,
                                     List<AccountCash> cash) {
        OrderPreview preview = counter(of).orders.previewPlace(of, draft, quote, cash);
        if (counter(of) == practice) practiceOrders.remember(preview.requestId(), exit, origin);
        return preview;
    }

    public OrderPreview previewChange(AccountId of, String orderId, OrderChange change) {
        return counter(of).orders.previewChange(of, orderId, change);
    }

    public OrderPreview previewCancel(AccountId of, String orderId) {
        return counter(of).orders.previewCancel(of, orderId);
    }

    public OrderSubmission confirm(OrderPreview preview) {
        if (!preview.account().equals(account())) {
            return new OrderSubmission(preview, OrderSubmission.Outcome.REJECTED, Optional.empty(), OrderSubmission.Reason.PREVIEW_EXPIRED,
                    "Das Depot wurde inzwischen gewechselt. Nichts gesendet.");
        }
        return counter(preview.account()).orders.confirm(preview);
    }

    public OrderSubmission confirmNotices(OrderSubmission held) {
        return counter(held.preview().account()).orders.confirmNotices(held);
    }

    /** Carries stop, target and origin past the order management, which has no fields for them. */
    private static final class PracticeOrders implements OrderTradingPort.PlayMoney {
        private record Extras(PracticeExit exit, String origin) {
        }

        private final PracticeBroker broker;
        /** Only previews of the last minutes can still be confirmed, so few entries are enough. */
        private final Map<String, Extras> extras = Collections.synchronizedMap(new LinkedHashMap<>() {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Extras> eldest) {
                return size() > 50;
            }
        });

        PracticeOrders(PracticeBroker broker) {
            this.broker = broker;
        }

        void remember(String requestId, PracticeExit exit, String origin) {
            extras.put(requestId, new Extras(exit, origin == null ? "" : origin));
        }

        @Override public Optional<BrokerOrder> order(AccountId of, String orderId) {
            return broker.order(of, orderId);
        }

        @Override public Optional<BrokerOrder> findByRequest(AccountId of, String requestId) {
            return broker.findByRequest(of, requestId);
        }

        @Override public BrokerOrder place(AccountId of, String requestId, OrderDraft draft) {
            Extras known = extras.remove(requestId);
            return known == null ? broker.place(of, requestId, draft) : broker.place(of, requestId, draft, known.exit(), known.origin());
        }

        @Override public BrokerOrder change(AccountId of, String requestId, String orderId, OrderChange change) {
            return broker.change(of, requestId, orderId, change);
        }

        @Override public BrokerOrder cancel(AccountId of, String requestId, String orderId) {
            return broker.cancel(of, requestId, orderId);
        }
    }
}
