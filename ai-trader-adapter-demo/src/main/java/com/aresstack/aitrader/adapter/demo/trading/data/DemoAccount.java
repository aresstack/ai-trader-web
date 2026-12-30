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
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * <p>The first account starts with the shared reference position, the second one empty. A position is
 * worth what its pieces would bring now ({@link #valuedBy}), and purchases, sales and fees move the cash,
 * so the depot wins and loses like a real one.
 */
public final class DemoAccount implements AccountDataPort {
    private record PortfolioReader(AccountId account, Consumer<AccountPortfolio> onValue, Consumer<Throwable> onError) {
    }

    private record OrderReader(AccountId account, Consumer<List<BrokerOrder>> onValue, Consumer<Throwable> onError) {
    }

    private record CashReader(AccountId account, Consumer<List<AccountCash>> onValue, Consumer<Throwable> onError) {
    }

    private static final BigDecimal START = new BigDecimal("10000.00");

    private final Clock clock;
    private final Map<AccountId, Map<String, AccountPosition>> positions = new LinkedHashMap<>();
    private final Map<AccountId, Map<String, BrokerOrder>> orders = new LinkedHashMap<>();
    /** Whether an order reports its own cumulative executed quantity besides the fills. */
    private final Map<String, Boolean> reportsCumulative = new LinkedHashMap<>();
    private final List<PortfolioReader> portfolioReaders = new CopyOnWriteArrayList<>();
    private final List<OrderReader> orderReaders = new CopyOnWriteArrayList<>();
    private final List<CashReader> cashReaders = new CopyOnWriteArrayList<>();
    private final Map<AccountId, BigDecimal> cash = new LinkedHashMap<>();
    /** The value the readers of a depot were told last. */
    private final Map<AccountId, BigDecimal> told = new LinkedHashMap<>();
    private volatile Function<String, BigDecimal> bid = instrument -> null;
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

    @Override public AccountPortfolio portfolio(AccountId account) {
        List<AccountPosition> held;
        synchronized (this) {
            check();
            portfolioReads++;
            held = heldIn(account);
        }
        return valued(held);
    }

    @Override public synchronized List<AccountCash> cash(AccountId account) {
        check();
        return cashOf(account);
    }

    @Override public synchronized Subscription subscribeCash(AccountId account, Consumer<List<AccountCash>> onValue, Consumer<Throwable> onError) {
        check();
        CashReader reader = new CashReader(account, onValue, onError);
        cashReaders.add(reader);
        return () -> cashReaders.remove(reader);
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

    // ── Money and value ─────────────────────────────────────────

    /** Where the present value comes from: the bid of an instrument in euros, null while there is none. */
    public void valuedBy(Function<String, BigDecimal> bidInEuros) {
        bid = Objects.requireNonNull(bidInEuros, "bidInEuros");
    }

    /** The prices have moved: tell the readers what their depot is worth now. */
    public void revalue() {
        for (AccountId account : List.copyOf(positions.keySet())) publishPortfolio(account, true);
    }

    /** Free cash of a depot in euros. */
    public synchronized BigDecimal balance(AccountId account) {
        return cash.getOrDefault(account, START);
    }

    /** Move cash, e.g. minus an order's fee. */
    public void pay(AccountId account, BigDecimal amount) {
        synchronized (this) {
            cash.put(account, balance(account).add(amount).setScale(2, RoundingMode.HALF_UP));
        }
        publishCash(account);
    }

    /** Pieces of an instrument in a depot. */
    public synchronized BigDecimal held(AccountId account, String instrumentId) {
        AccountPosition position = positions.getOrDefault(account, Map.of()).get(instrumentId);
        return position == null ? BigDecimal.ZERO : position.quantity();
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

    /** Execute part of an order: the execution is reported, position and cash follow. */
    public void fill(AccountId account, String orderId, String quantity, String price) {
        fill(account, orderId, new BigDecimal(quantity), new BigDecimal(price), BigDecimal.ONE);
    }

    /** @param perEuro units of the price's currency per euro */
    public void fill(AccountId account, String orderId, BigDecimal pieces, BigDecimal price, BigDecimal perEuro) {
        BigDecimal euros = price.divide(perEuro, MathContext.DECIMAL64);
        synchronized (this) {
            BrokerOrder order = order(account, orderId);
            List<OrderExecution> executions = new ArrayList<>(order.executions());
            executions.add(new OrderExecution(pieces, price, clock.instant(), ExecutionBookingStatus.BOOKED));
            BigDecimal executed = executions.stream().map(OrderExecution::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
            OrderLifecycleStatus status = executed.compareTo(order.quantity()) >= 0 ? OrderLifecycleStatus.FILLED : order.status();
            put(account, order, status, order.actionState(), executed, executions);
            AccountPosition held = positions.get(account).get(order.instrumentId());
            BigDecimal before = held == null ? BigDecimal.ZERO : held.quantity();
            BigDecimal after = order.side() == OrderDraft.Side.SELL ? before.subtract(pieces) : before.add(pieces);
            BigDecimal cost = held == null ? euros : held.averageCost();
            if (held != null && order.side() == OrderDraft.Side.BUY) {
                cost = held.averageCost().multiply(before).add(euros.multiply(pieces)).divide(after, 4, RoundingMode.HALF_UP).stripTrailingZeros();
            }
            BigDecimal moved = euros.multiply(pieces).setScale(2, RoundingMode.HALF_UP);
            cash.put(account, balance(account).add(order.side() == OrderDraft.Side.SELL ? moved : moved.negate()));
            if (after.signum() <= 0) {
                positions.get(account).remove(order.instrumentId());
            } else {
                positions.get(account).put(order.instrumentId(), new AccountPosition(order.instrumentId(), after, cost, after.multiply(cost)));
            }
        }
        publishOrders(account);
        publishPortfolio(account);
        publishCash(account);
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
        List<CashReader> balances;
        synchronized (this) {
            down = true;
            portfolios = List.copyOf(portfolioReaders);
            orderStreams = List.copyOf(orderReaders);
            balances = List.copyOf(cashReaders);
            portfolioReaders.clear();
            orderReaders.clear();
            cashReaders.clear();
        }
        IllegalStateException failure = new IllegalStateException("Demo-Verbindung getrennt.");
        portfolios.forEach(reader -> reader.onError().accept(failure));
        balances.forEach(reader -> reader.onError().accept(failure));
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
        return portfolioReaders.size() + orderReaders.size() + cashReaders.size();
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

    private synchronized List<AccountPosition> heldIn(AccountId account) {
        return List.copyOf(positions.getOrDefault(account, Map.of()).values());
    }

    /** Priced outside the lock, because the prices come from other parts of the demo. */
    private AccountPortfolio valued(List<AccountPosition> held) {
        List<AccountPosition> now = held.stream().map(this::valued).toList();
        return new AccountPortfolio(now.stream().map(AccountPosition::netValue).reduce(BigDecimal.ZERO, BigDecimal::add), "EUR", now);
    }

    /** The position at its present bid; at its cost while there is no price. */
    private AccountPosition valued(AccountPosition position) {
        BigDecimal price;
        try {
            price = bid.apply(position.instrumentId());
        } catch (RuntimeException unknown) {
            price = null;
        }
        return price == null ? position : new AccountPosition(position.instrumentId(), position.quantity(), position.averageCost(),
                position.quantity().multiply(price).setScale(2, RoundingMode.HALF_UP));
    }

    private List<AccountCash> cashOf(AccountId account) {
        return List.of(new AccountCash("EUR", balance(account)));
    }

    private void publishCash(AccountId account) {
        List<AccountCash> value;
        synchronized (this) {
            if (down) return;
            value = cashOf(account);
        }
        for (CashReader reader : cashReaders) {
            if (reader.account().equals(account)) reader.onValue().accept(value);
        }
    }

    private void publishPortfolio(AccountId account) {
        publishPortfolio(account, false);
    }

    private void publishPortfolio(AccountId account, boolean onlyIfWorthSomethingElse) {
        AccountPortfolio portfolio = valued(heldIn(account));
        synchronized (this) {
            if (down) return;
            BigDecimal before = told.put(account, portfolio.netValue());
            if (onlyIfWorthSomethingElse && before != null && before.compareTo(portfolio.netValue()) == 0) return;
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
