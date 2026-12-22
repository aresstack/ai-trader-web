package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.data.AccountState;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The one reading of the selected account for the trading system. It owns no data of its own:
 * positions come from the application's {@link AccountDataPort}, orders and executions from the
 * application's single {@link OwnOrderFeed}, the account from the application's selection.
 *
 * <p>Every account change and every loss of the connection starts a new generation. In a new
 * generation nothing is known until the broker delivered it again: positions count only once
 * they were read in this generation, orders only while the feed follows this account live. So
 * no free pieces can be derived from a state that predates a reconnect, and an answer that
 * carries an older generation can be recognised and discarded. Executions are counted once
 * through an {@link ExecutionLedger}, also when the broker replays them after a reconnect.
 */
public final class AccountReading implements AutoCloseable {
    private final Supplier<AccountId> selected;
    private final AccountDataPort accounts;
    private final Clock clock;
    private final Executor worker;
    private final Subscription orderSubscription;
    private final List<Consumer<AccountState>> listeners = new CopyOnWriteArrayList<>();
    private final Object lock = new Object();

    private AccountId account;
    private long generation;
    private boolean positionsKnown;
    private List<AccountPosition> positions = List.of();
    private Instant asOf;
    private TradeActivity.OrderState orderState = TradeActivity.OrderState.UNAVAILABLE;
    private List<BrokerOrder> orders = List.of();
    private ExecutionLedger ledger = new ExecutionLedger();
    private boolean resyncPending = true;
    private OwnOrderFeed.State lastFeed;
    private Subscription portfolioStream;
    private long portfolioStreamGeneration = -1;
    private boolean closed;

    /**
     * @param selected the account chosen in the application; {@code null} from it when none is
     * @param orders   the application's own-orders feed; this class only listens to it
     * @param worker   runs the blocking position reads
     */
    public AccountReading(Supplier<AccountId> selected, AccountDataPort accounts, OwnOrderFeed orders, Clock clock, Executor worker) {
        this.selected = Objects.requireNonNull(selected, "selected");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.orderSubscription = Objects.requireNonNull(orders, "orders").subscribe(this::onOrders);
        refresh();
    }

    /** The current reading; notices an account change made since the last call. */
    public AccountState state() {
        boolean changed;
        AccountState state;
        synchronized (lock) {
            changed = checkSelection();
            state = snapshot();
        }
        if (changed) publish(state);
        return state;
    }

    public long generation() {
        return state().generation();
    }

    /** Receive every reading, the current one first. */
    public Subscription follow(Consumer<AccountState> listener) {
        Objects.requireNonNull(listener, "listener");
        listeners.add(listener);
        deliver(listener, state());
        return () -> listeners.remove(listener);
    }

    /** Look at the selection again and read the positions anew. */
    public void refresh() {
        AccountState state;
        synchronized (lock) {
            checkSelection();
            loadPositions();
            state = snapshot();
        }
        publish(state);
    }

    /** Every execution of the account's orders, each once; empty unless orders are known. */
    public List<TradeActivity.Execution> executions() {
        List<BrokerOrder> current;
        synchronized (lock) {
            current = orders;
        }
        List<TradeActivity.Execution> executions = new ArrayList<>();
        for (BrokerOrder order : current) {
            for (OrderExecution execution : order.executions()) {
                executions.add(new TradeActivity.Execution(order.id(), order.instrumentId(), order.exchangeId(), null, order.side(),
                        execution.quantity(), execution.price(), execution.time(), execution.bookingStatus()));
            }
        }
        return executions;
    }

    /** Duplicate execution deliveries removed for the current account. */
    public int duplicateExecutionsDropped() {
        synchronized (lock) {
            return ledger.dropped();
        }
    }

    private void onOrders(OwnOrderFeed.State feed) {
        AccountState state;
        synchronized (lock) {
            if (closed) return;
            checkSelection();
            OwnOrderFeed.State previous = lastFeed;
            lastFeed = feed;
            boolean hadOrders = previous != null && previous.status().hasOrders() && Objects.equals(previous.account(), account);
            if (feed.status() == OwnOrderFeed.Status.DISCONNECTED) {
                // The connection is gone: whatever was known may have changed meanwhile.
                if (previous == null || previous.status() != OwnOrderFeed.Status.DISCONNECTED) newGeneration();
            } else if (account != null && account.equals(feed.account())) {
                if (feed.status() == OwnOrderFeed.Status.LOADING && hadOrders) newGeneration();
                applyOrders(feed);
            } else {
                orders = List.of();
                orderState = TradeActivity.OrderState.UNAVAILABLE;
            }
            state = snapshot();
        }
        publish(state);
    }

    /** Call with the lock held. */
    private void applyOrders(OwnOrderFeed.State feed) {
        if (!feed.status().hasOrders()) {
            orders = List.of();
            orderState = TradeActivity.OrderState.UNAVAILABLE;
            return;
        }
        TradeActivity.OrderState before = orderState;
        orders = ledger.accept(feed.orders(), resyncPending).orders();
        resyncPending = false;
        orderState = feed.status().orderState();
        // Positions read before the orders were current may miss what the orders already show.
        if (orderState == TradeActivity.OrderState.CURRENT && before != TradeActivity.OrderState.CURRENT) loadPositions();
    }

    /** Call with the lock held; returns whether the account changed. */
    private boolean checkSelection() {
        AccountId now = selected.get();
        if (Objects.equals(now, account)) return false;
        account = now;
        ledger = new ExecutionLedger();
        newGeneration();
        if (lastFeed != null && now != null && now.equals(lastFeed.account())) applyOrders(lastFeed);
        loadPositions();
        return true;
    }

    /** Call with the lock held. */
    private void newGeneration() {
        generation++;
        positionsKnown = false;
        positions = List.of();
        asOf = null;
        orders = List.of();
        orderState = TradeActivity.OrderState.UNAVAILABLE;
        resyncPending = true;
        Subscription stream = portfolioStream;
        portfolioStream = null;
        portfolioStreamGeneration = -1;
        if (stream != null) closeQuietly(stream);
    }

    /** Call with the lock held. */
    private void loadPositions() {
        AccountId target = account;
        long token = generation;
        if (target == null || closed) return;
        try {
            worker.execute(() -> readPositions(target, token));
        } catch (RejectedExecutionException shutdown) {
            // The application is closing; nothing to read any more.
        }
    }

    private void readPositions(AccountId target, long token) {
        AccountPortfolio portfolio;
        try {
            portfolio = accounts.portfolio(target);
        } catch (RuntimeException failure) {
            portfolio = null;
        }
        AccountState state;
        boolean subscribe = false;
        synchronized (lock) {
            if (closed || token != generation || !target.equals(account)) return;
            applyPortfolio(portfolio);
            if (portfolio != null && portfolioStreamGeneration != token) {
                portfolioStreamGeneration = token;
                subscribe = true;
            }
            state = snapshot();
        }
        publish(state);
        if (subscribe) followPositions(target, token);
    }

    private void followPositions(AccountId target, long token) {
        Subscription stream;
        try {
            stream = accounts.subscribePortfolio(target, value -> positionsChanged(target, token, value),
                    failure -> positionsChanged(target, token, null));
        } catch (RuntimeException notOffered) {
            // No live updates: the positions stay as read until the next generation or refresh.
            return;
        }
        synchronized (lock) {
            if (!closed && token == generation && target.equals(account)) {
                portfolioStream = stream;
                return;
            }
        }
        closeQuietly(stream);
    }

    private void positionsChanged(AccountId target, long token, AccountPortfolio portfolio) {
        AccountState state;
        synchronized (lock) {
            if (closed || token != generation || !target.equals(account)) return;
            applyPortfolio(portfolio);
            state = snapshot();
        }
        publish(state);
    }

    /** Call with the lock held; {@code null} means the positions could not be read. */
    private void applyPortfolio(AccountPortfolio portfolio) {
        if (portfolio == null) {
            // Unknown is not empty: keep nothing that could be taken for a current holding.
            positionsKnown = false;
            positions = List.of();
            return;
        }
        positionsKnown = true;
        positions = List.copyOf(portfolio.positions());
        asOf = clock.instant();
    }

    /** Call with the lock held. */
    private AccountState snapshot() {
        if (account == null) return AccountState.none(generation);
        return new AccountState(account, positionsKnown, positions, orderState,
                orders.stream().map(BrokerOrderState::of).toList(), asOf, generation);
    }

    private void publish(AccountState state) {
        for (Consumer<AccountState> listener : listeners) deliver(listener, state);
    }

    private static void deliver(Consumer<AccountState> listener, AccountState state) {
        try {
            listener.accept(state);
        } catch (RuntimeException ignored) {
            // One failing reader must not stop the others.
        }
    }

    private static void closeQuietly(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException ignored) {
            // Nothing more to receive either way.
        }
    }

    @Override public void close() {
        Subscription stream;
        synchronized (lock) {
            closed = true;
            stream = portfolioStream;
            portfolioStream = null;
        }
        listeners.clear();
        closeQuietly(orderSubscription);
        if (stream != null) closeQuietly(stream);
    }
}
