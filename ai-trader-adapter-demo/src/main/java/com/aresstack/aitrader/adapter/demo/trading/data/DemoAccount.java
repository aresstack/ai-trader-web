package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The synthetic depot of the demo data supply: two accounts, positions, own orders and their
 * executions, all in memory. Tests and the demo script what a broker would report: a working
 * order, partial fills, a requested and a confirmed cancellation, the same execution delivered
 * twice, an outage and the return of the connection. Nothing here reaches a broker; the
 * "orders" are rows of a simulation.
 *
 * <p>The first account starts with the shared reference position, the second one empty.
 */
public final class DemoAccount implements AccountDataPort {
    private record PortfolioReader(AccountId account, Consumer<AccountPortfolio> onValue, Consumer<Throwable> onError) {
    }

    private record OrderReader(AccountId account, Consumer<List<BrokerOrder>> onValue, Consumer<Throwable> onError) {
    }

    private final Clock clock;
    private final Map<AccountId, Map<String, AccountPosition>> positions = new LinkedHashMap<>();
    private final Map<AccountId, Map<String, BrokerOrder>> orders = new LinkedHashMap<>();
    /** Whether an order reports its own cumulative executed quantity besides the fills. */
    private final Map<String, Boolean> reportsCumulative = new LinkedHashMap<>();
    private final List<PortfolioReader> portfolioReaders = new CopyOnWriteArrayList<>();
    private final List<OrderReader> orderReaders = new CopyOnWriteArrayList<>();
    /** Prices by the id of a security; null while positions stand at cost. */
    private Function<String, BigDecimal> prices;
    private boolean down;
    private int portfolioReads;

    public DemoAccount(Clock clock) {
        this.clock = clock;
        positions.put(TradingFixtures.ACCOUNT, new LinkedHashMap<>());
        positions.put(TradingFixtures.OTHER_ACCOUNT, new LinkedHashMap<>());
        orders.put(TradingFixtures.ACCOUNT, new LinkedHashMap<>());
        orders.put(TradingFixtures.OTHER_ACCOUNT, new LinkedHashMap<>());
        position(TradingFixtures.ACCOUNT, TradingFixtures.PRODUCT.instrumentId(), TradingFixtures.REFERENCE_QUANTITY,
                TradingFixtures.REFERENCE_PRICE);
    }

    // ── What the application reads ──────────────────────────────

    @Override public synchronized List<AccountId> accounts() {
        check();
        return List.copyOf(positions.keySet());
    }

    @Override public synchronized AccountPortfolio portfolio(AccountId account) {
        check();
        portfolioReads++;
        return portfolioOf(account);
    }

    @Override public synchronized List<AccountCash> cash(AccountId account) {
        check();
        return List.of(new AccountCash("EUR", new BigDecimal("10000.00")));
    }

    @Override public synchronized Subscription subscribePortfolio(AccountId account, Consumer<AccountPortfolio> onValue,
                                                                 Consumer<Throwable> onError) {
        check();
        PortfolioReader reader = new PortfolioReader(account, onValue, onError);
        portfolioReaders.add(reader);
        return () -> portfolioReaders.remove(reader);
    }

    @Override public synchronized List<BrokerOrder> orders(AccountId account) {
        check();
        return List.copyOf(orders.getOrDefault(account, Map.of()).values());
    }

    @Override public synchronized Subscription subscribeOrders(AccountId account, Consumer<List<BrokerOrder>> onValue,
                                                              Consumer<Throwable> onError) {
        check();
        OrderReader reader = new OrderReader(account, onValue, onError);
        orderReaders.add(reader);
        return () -> orderReaders.remove(reader);
    }

    // ── Script ──────────────────────────────────────────────────

    /** Set a position; quantity zero removes it. */
    public void position(AccountId account, String instrumentId, String quantity, String averageCost) {
        synchronized (this) {
            BigDecimal pieces = new BigDecimal(quantity);
            if (pieces.signum() == 0) {
                positions.get(account).remove(instrumentId);
            } else {
                BigDecimal cost = new BigDecimal(averageCost);
                positions.get(account).put(instrumentId, new AccountPosition(instrumentId, pieces, cost, pieces.multiply(cost)));
            }
        }
        publishPortfolio(account);
    }

    /** A working limit order as the broker would confirm it; nothing is sent anywhere. */
    public void workingOrder(AccountId account, String orderId, String instrumentId, OrderDraft.Side side, String quantity, String limit) {
        workingOrder(account, orderId, instrumentId, side, quantity, limit, true);
    }

    /** @param reportsCumulative whether the simulated broker reports the cumulative executed quantity itself */
    public void workingOrder(AccountId account, String orderId, String instrumentId, OrderDraft.Side side, String quantity, String limit,
                             boolean reportsCumulative) {
        synchronized (this) {
            this.reportsCumulative.put(orderId, reportsCumulative);
            orders.get(account).put(orderId, new BrokerOrder(orderId, instrumentId, TradingFixtures.VENUE, side, "Limit",
                    new BigDecimal(quantity), new BigDecimal(limit), null, "tagesgültig", OrderLifecycleStatus.ACTIVE,
                    OrderActionState.NONE, reportsCumulative ? BigDecimal.ZERO : null, List.of(), clock.instant(), clock.instant()));
        }
        publishOrders(account);
    }

    /** Execute part of an order: the execution is reported and the position follows. */
    public void fill(AccountId account, String orderId, String quantity, String price) {
        synchronized (this) {
            BrokerOrder order = order(account, orderId);
            BigDecimal pieces = new BigDecimal(quantity);
            List<OrderExecution> executions = new ArrayList<>(order.executions());
            executions.add(new OrderExecution(pieces, new BigDecimal(price), clock.instant(), ExecutionBookingStatus.BOOKED));
            BigDecimal executed = executions.stream().map(OrderExecution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
            OrderLifecycleStatus status = executed.compareTo(order.quantity()) >= 0 ? OrderLifecycleStatus.FILLED : order.status();
            put(account, order, status, order.actionState(), executed, executions);
            AccountPosition held = positions.get(account).get(order.instrumentId());
            BigDecimal before = held == null ? BigDecimal.ZERO : held.quantity();
            BigDecimal after = order.side() == OrderDraft.Side.SELL ? before.subtract(pieces) : before.add(pieces);
            BigDecimal cost = held == null ? new BigDecimal(price) : held.averageCost();
            if (after.signum() <= 0) {
                positions.get(account).remove(order.instrumentId());
            } else {
                positions.get(account).put(order.instrumentId(), new AccountPosition(order.instrumentId(), after, cost, after.multiply(cost)));
            }
        }
        publishOrders(account);
        publishPortfolio(account);
    }

    /** Deliver the newest execution of an order a second time, as a replay after a reconnect would. */
    public void replayLastExecution(AccountId account, String orderId) {
        synchronized (this) {
            BrokerOrder order = order(account, orderId);
            if (order.executions().isEmpty()) throw new IllegalStateException("Order ohne Ausführung: " + orderId);
            List<OrderExecution> executions = new ArrayList<>(order.executions());
            OrderExecution last = executions.get(executions.size() - 1);
            executions.add(new OrderExecution(last.quantity(), last.price(), last.time(), last.bookingStatus()));
            // The cumulative figure, where reported, stays what was really executed.
            put(account, order, order.status(), order.actionState(), order.executedQuantity(), executions);
        }
        publishOrders(account);
    }

    /** Put an order into the simulated order book, new or in place of the one with the same id. */
    public void store(AccountId account, BrokerOrder order) {
        synchronized (this) {
            if (!orders.containsKey(account)) throw new IllegalArgumentException("Unbekanntes Demo-Depot.");
            reportsCumulative.putIfAbsent(order.id(), true);
            orders.get(account).put(order.id(), order);
        }
        publishOrders(account);
    }

    /** One order of the simulated order book. */
    public synchronized java.util.Optional<BrokerOrder> find(AccountId account, String orderId) {
        return java.util.Optional.ofNullable(orders.getOrDefault(account, Map.of()).get(orderId));
    }

    /** A cancellation is on its way; the order keeps working until the broker confirms. */
    public void requestCancel(AccountId account, String orderId) {
        synchronized (this) {
            BrokerOrder order = order(account, orderId);
            put(account, order, order.status(), OrderActionState.REQUEST_PENDING, order.executedQuantity(), order.executions());
        }
        publishOrders(account);
    }

    /** The broker confirmed the cancellation of the remainder. */
    public void confirmCancel(AccountId account, String orderId) {
        synchronized (this) {
            BrokerOrder order = order(account, orderId);
            put(account, order, OrderLifecycleStatus.CANCELED, OrderActionState.NONE, order.executedQuantity(), order.executions());
        }
        publishOrders(account);
    }

    /** The connection is lost: running streams fail and every call fails until {@link #restore()}. */
    public void outage() {
        List<PortfolioReader> portfolios;
        List<OrderReader> orderStreams;
        synchronized (this) {
            down = true;
            portfolios = List.copyOf(portfolioReaders);
            orderStreams = List.copyOf(orderReaders);
            portfolioReaders.clear();
            orderReaders.clear();
        }
        IllegalStateException failure = new IllegalStateException("Demo-Verbindung getrennt.");
        portfolios.forEach(reader -> reader.onError().accept(failure));
        orderStreams.forEach(reader -> reader.onError().accept(failure));
    }

    public synchronized void restore() {
        down = false;
    }

    /** How often the positions were read as a snapshot, to prove a re-read after a reconnect. */
    public synchronized int portfolioReads() {
        return portfolioReads;
    }

    public int openStreams() {
        return portfolioReaders.size() + orderReaders.size();
    }

    // ── Internals ───────────────────────────────────────────────

    private BrokerOrder order(AccountId account, String orderId) {
        BrokerOrder order = orders.get(account).get(orderId);
        if (order == null) throw new IllegalArgumentException("Unbekannte Demo-Order: " + orderId);
        return order;
    }

    private void put(AccountId account, BrokerOrder order, OrderLifecycleStatus status, OrderActionState action, BigDecimal executed,
                     List<OrderExecution> executions) {
        boolean cumulative = reportsCumulative.getOrDefault(order.id(), true);
        orders.get(account).put(order.id(), new BrokerOrder(order.id(), order.instrumentId(), order.exchangeId(), order.side(),
                order.type(), order.quantity(), order.limit(), order.stop(), order.validity(), status, action,
                cumulative ? executed : null, executions, order.created(), clock.instant()));
    }

    /**
     * Positions are worth what these prices say from now on, as a real broker values them; until then, and for a
     * security without a price, a position is worth what it cost.
     *
     * @param prices the price of a security by its id; may give null
     */
    public void valuedAt(Function<String, BigDecimal> prices) {
        synchronized (this) {
            this.prices = prices;
        }
        revalue();
    }

    /** Tells every reader what the depot is worth now, unless it stands at cost. */
    public void revalue() {
        List<AccountId> accounts;
        synchronized (this) {
            if (prices == null) return;
            accounts = List.copyOf(positions.keySet());
        }
        accounts.forEach(this::publishPortfolio);
    }

    private AccountPosition valued(AccountPosition position) {
        BigDecimal price = prices == null ? null : prices.apply(position.instrumentId());
        return price == null ? position : new AccountPosition(position.instrumentId(), position.quantity(), position.averageCost(),
                position.quantity().multiply(price).setScale(2, RoundingMode.HALF_EVEN));
    }

    private AccountPortfolio portfolioOf(AccountId account) {
        List<AccountPosition> held = positions.getOrDefault(account, Map.of()).values().stream().map(this::valued).toList();
        BigDecimal value = held.stream().map(AccountPosition::netValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new AccountPortfolio(value, "EUR", held);
    }

    private void publishPortfolio(AccountId account) {
        AccountPortfolio portfolio;
        synchronized (this) {
            if (down) return;
            portfolio = portfolioOf(account);
        }
        for (PortfolioReader reader : portfolioReaders) {
            if (reader.account().equals(account)) reader.onValue().accept(portfolio);
        }
    }

    private void publishOrders(AccountId account) {
        List<BrokerOrder> snapshot;
        synchronized (this) {
            if (down) return;
            snapshot = List.copyOf(orders.get(account).values());
        }
        for (OrderReader reader : orderReaders) {
            if (reader.account().equals(account)) reader.onValue().accept(snapshot);
        }
    }

    /** False during the simulated outage. */
    public synchronized boolean connected() {
        return !down;
    }

    private void check() {
        if (down) throw new IllegalStateException("Demo-Verbindung getrennt.");
    }
}
