package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.chart.BrokerOrderActivity;
import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TradeActivityPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The user's own orders of one followed account, independent of any user interface: loads a
 * snapshot, then follows the broker's live updates. The orders panel, the chart markers and
 * later agents all read this one source, so no second broker stream is needed.
 *
 * <p>Every state names the account it belongs to and says how current its orders are; an
 * interrupted update keeps the last orders but marks them {@link Status#INTERRUPTED}, so no
 * reader can mistake them for current ones. A new account or a reconnect starts from an empty
 * book. Read only: nothing in here can create, change or cancel an order.
 *
 * <p>All work and every listener call run on one worker, one after another; listeners must not
 * block.
 */
public final class OwnOrderFeed implements AutoCloseable {
    /** Where the followed account's orders stand. */
    public enum Status {
        /** Not connected to the broker. */
        DISCONNECTED,
        /** No account to follow. */
        NO_ACCOUNT,
        /** Snapshot requested, nothing received yet. */
        LOADING,
        /** Snapshot received and live updates are running. */
        LIVE,
        /** Snapshot received; the broker offers no live updates. */
        SNAPSHOT_ONLY,
        /** Snapshot received; live updates could not be started. */
        UPDATES_UNAVAILABLE,
        /** Live updates broke off; the orders are the last reported ones. */
        INTERRUPTED,
        /** The broker does not offer orders. */
        NOT_OFFERED,
        /** The snapshot could not be loaded. */
        FAILED;

        /** Whether orders were received for the account. */
        public boolean hasOrders() {
            return this == LIVE || this == SNAPSHOT_ONLY || this == UPDATES_UNAVAILABLE || this == INTERRUPTED;
        }

        /** How far the orders can be trusted. */
        public TradeActivity.OrderState orderState() {
            if (this == LIVE) return TradeActivity.OrderState.CURRENT;
            return hasOrders() ? TradeActivity.OrderState.STALE : TradeActivity.OrderState.UNAVAILABLE;
        }
    }

    /**
     * One state of the feed.
     *
     * @param account the account the orders belong to; {@code null} when none is followed
     * @param orders  newest change first; empty unless {@link Status#hasOrders()}
     * @param changes what the latest live update changed; empty after a fresh load
     * @param failure short category of a failure, otherwise {@code null}
     */
    public record State(AccountId account, Status status, List<BrokerOrder> orders,
                        List<OwnOrderBook.Change> changes, String failure) {
        public State {
            Objects.requireNonNull(status, "status");
            orders = orders == null ? List.of() : List.copyOf(orders);
            changes = changes == null ? List.of() : List.copyOf(changes);
        }

        /** These orders as the chart's trade activity, for the given account only. */
        public TradeActivity activity(AccountId requested) {
            if (requested == null || !requested.equals(account) || !status.hasOrders()) return TradeActivity.UNAVAILABLE;
            return BrokerOrderActivity.of(orders, status.orderState());
        }
    }

    private static final State DISCONNECTED = new State(null, Status.DISCONNECTED, List.of(), List.of(), null);

    private final AccountDataPort provider;
    private final Executor executor;
    private final ExecutorService ownExecutor;
    private final OwnOrderBook book = new OwnOrderBook();
    private final List<Consumer<State>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong version = new AtomicLong();
    private volatile State state = DISCONNECTED;
    private volatile boolean closed;
    /** Only touched on the worker. */
    private Subscription stream;

    /** A feed with its own worker thread. */
    public OwnOrderFeed(AccountDataPort provider) {
        this(provider, null);
    }

    /**
     * A feed whose work runs on {@code executor}, which must run tasks one after another
     * (e.g. a single thread); {@code null} creates one.
     */
    public OwnOrderFeed(AccountDataPort provider, Executor executor) {
        this.provider = Objects.requireNonNull(provider, "provider");
        if (executor == null) {
            ownExecutor = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "own-orders");
                thread.setDaemon(true);
                return thread;
            });
            this.executor = ownExecutor;
        } else {
            ownExecutor = null;
            this.executor = executor;
        }
    }

    /** The latest state; never {@code null}. */
    public State state() {
        return state;
    }

    /** Follow this account's orders from a fresh snapshot; {@code null} follows none. */
    public void follow(AccountId account) {
        long request = version.incrementAndGet();
        run(() -> load(account, request));
    }

    /** The broker connection is gone: forget all orders. */
    public void disconnect() {
        long request = version.incrementAndGet();
        run(() -> {
            if (!current(request)) return;
            retireStream();
            book.clear();
            publish(DISCONNECTED);
        });
    }

    /** Receive every state, the current one first; close the subscription to stop. */
    public Subscription subscribe(Consumer<State> listener) {
        Objects.requireNonNull(listener, "listener");
        run(() -> {
            listeners.add(listener);
            deliver(listener, state);
        });
        return () -> run(() -> listeners.remove(listener));
    }

    /**
     * The orders as trade activity. A subscription delivers the followed account's orders only
     * while that account is followed, and {@link TradeActivity#UNAVAILABLE} otherwise, so no
     * order of another account ever reaches it. {@link TradeActivityPort#activity} answers for
     * the followed account from this feed and loads a one-off snapshot for any other account.
     */
    public TradeActivityPort tradeActivity() {
        return new TradeActivityPort() {
            @Override public TradeActivity activity(AccountId account) {
                Objects.requireNonNull(account, "account");
                State now = state;
                if (account.equals(now.account())) return now.activity(account);
                try {
                    return BrokerOrderActivity.of(provider.orders(account), TradeActivity.OrderState.CURRENT);
                } catch (RuntimeException unavailable) {
                    return TradeActivity.UNAVAILABLE;
                }
            }

            @Override public Subscription subscribe(AccountId account, Consumer<TradeActivity> onValue,
                                                    Consumer<Throwable> onError) {
                Objects.requireNonNull(account, "account");
                return OwnOrderFeed.this.subscribe(value -> onValue.accept(value.activity(account)));
            }
        };
    }

    private void load(AccountId account, long request) {
        if (!current(request)) return;
        retireStream();
        book.clear();
        if (account == null) {
            publish(new State(null, Status.NO_ACCOUNT, List.of(), List.of(), null));
            return;
        }
        publish(new State(account, Status.LOADING, List.of(), List.of(), null));
        List<BrokerOrder> snapshot;
        try {
            snapshot = provider.orders(account);
        } catch (UnsupportedOperationException unsupported) {
            if (current(request)) publish(new State(account, Status.NOT_OFFERED, List.of(), List.of(), null));
            return;
        } catch (RuntimeException failure) {
            if (current(request)) {
                publish(new State(account, Status.FAILED, List.of(), List.of(), errorCategory(failure)));
            }
            return;
        }
        if (!current(request)) return;
        book.replace(snapshot == null ? List.of() : snapshot);
        Subscription created;
        try {
            created = provider.subscribeOrders(account,
                    value -> run(() -> update(account, request, value)),
                    failure -> run(() -> interrupted(account, request)));
        } catch (UnsupportedOperationException unsupported) {
            publish(new State(account, Status.SNAPSHOT_ONLY, book.orders(), List.of(), null));
            return;
        } catch (RuntimeException failure) {
            publish(new State(account, Status.UPDATES_UNAVAILABLE, book.orders(), List.of(), errorCategory(failure)));
            return;
        }
        if (!current(request)) {
            close(created);
            return;
        }
        stream = created;
        publish(new State(account, Status.LIVE, book.orders(), List.of(), null));
    }

    private void update(AccountId account, long request, List<BrokerOrder> value) {
        if (!current(request) || value == null) return;
        List<OwnOrderBook.Change> changes = book.replace(value);
        publish(new State(account, Status.LIVE, book.orders(), changes, null));
    }

    private void interrupted(AccountId account, long request) {
        if (!current(request)) return;
        State now = state;
        if (!account.equals(now.account()) || !now.status().hasOrders()) return;
        publish(new State(account, Status.INTERRUPTED, now.orders(), List.of(), null));
    }

    private boolean current(long request) {
        return !closed && version.get() == request;
    }

    private void publish(State value) {
        state = value;
        for (Consumer<State> listener : listeners) deliver(listener, value);
    }

    private static void deliver(Consumer<State> listener, State value) {
        try {
            listener.accept(value);
        } catch (RuntimeException ignored) {
            // One failing reader must not stop the others.
        }
    }

    private void retireStream() {
        Subscription previous = stream;
        stream = null;
        if (previous != null) close(previous);
    }

    private static void close(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException ignored) {
            // Nothing more to receive either way.
        }
    }

    private void run(Runnable task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException afterClose) {
            // Closed: nothing to do any more.
        }
    }

    /** Short German text for a failure, without broker details. */
    public static String errorCategory(RuntimeException failure) {
        String message = failure.getMessage();
        if (message != null && message.contains("Zeitüberschreitung")) return "Zeitüberschreitung";
        if (message != null && message.contains("abgelehnt")) return "vom Server abgelehnt";
        if (message != null && message.contains("Ungültige")) return "Antwortformat nicht unterstützt";
        return "Abruf fehlgeschlagen";
    }

    @Override public void close() {
        version.incrementAndGet();
        run(() -> {
            closed = true;
            retireStream();
            listeners.clear();
        });
        if (ownExecutor != null) ownExecutor.shutdown();
    }
}
