package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.practice.OrderConditions;
import com.aresstack.aitrader.domain.practice.OrderMatching;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The order desk of the demo: orders are rows in the simulated order book of {@link DemoAccount}
 * and reach no broker. A market order is executed at once at the demo's bid or ask; every other
 * order waits for its price, which {@link #tick()} compares with the demo quotes by the same rules
 * the practice account uses. Each execution pays the demo tariff once, so depot, cash and order
 * list move as they would after a real one.
 */
public final class DemoOrderBroker implements OrderTradingPort.PlayMoney {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** An order that waits for its price, with what it has reached so far. */
    private record Waiting(AccountId depot, OrderDraft draft, OrderConditions conditions, LocalDate lastDay) {
        Waiting reached(OrderConditions now) {
            return new Waiting(depot, draft, now, lastDay);
        }
    }

    private final DemoAccount account;
    private final Clock clock;
    private final Function<Listing, BigDecimal[]> bidAsk;
    private final Function<String, BigDecimal> perEuro;
    private final Map<String, String> orderByRequest = new HashMap<>();
    private final Map<String, Waiting> waiting = new LinkedHashMap<>();
    private int next = 1;

    /** @param bidAsk current bid and ask of a listing, either may be {@code null} */
    public DemoOrderBroker(DemoAccount account, Clock clock, Function<Listing, BigDecimal[]> bidAsk) {
        this(account, clock, bidAsk, currency -> BigDecimal.ONE);
    }

    /** @param perEuro units of a currency for one euro; {@code null} while the rate is unknown */
    public DemoOrderBroker(DemoAccount account, Clock clock, Function<Listing, BigDecimal[]> bidAsk, Function<String, BigDecimal> perEuro) {
        this.account = account;
        this.clock = clock;
        this.bidAsk = bidAsk;
        this.perEuro = perEuro;
    }

    @Override public Optional<BrokerOrder> order(AccountId depot, String orderId) {
        return account.find(depot, orderId);
    }

    @Override public synchronized Optional<BrokerOrder> findByRequest(AccountId depot, String requestId) {
        String orderId = orderByRequest.get(requestId);
        return orderId == null ? Optional.empty() : account.find(depot, orderId);
    }

    @Override public synchronized BrokerOrder place(AccountId depot, String requestId, OrderDraft draft) {
        online();
        if (orderByRequest.containsKey(requestId)) throw new OrderRejectedException("Doppelte Anfrage.");
        covered(depot, draft, draft.quantity(), null);
        String id = enter(depot, draft);
        orderByRequest.put(requestId, id);
        attempt(id);
        return account.find(depot, id).orElseThrow();
    }

    @Override public synchronized BrokerOrder change(AccountId depot, String requestId, String orderId, OrderChange change) {
        online();
        BrokerOrder order = working(depot, orderId);
        BigDecimal quantity = change.quantity() == null ? order.quantity() : change.quantity();
        Waiting before = waiting.get(orderId);
        if (before != null) {
            OrderDraft draft = changed(before.draft(), change, quantity);
            covered(depot, draft, quantity, orderId);
            OrderConditions old = before.conditions();
            waiting.put(orderId, new Waiting(depot, draft, new OrderConditions(old.side(), old.type(), draft.limit(), draft.stop(),
                    draft.trailingOffset(), old.trailingStop(), old.triggered()), lastDay(draft)));
        }
        account.store(depot, new BrokerOrder(order.id(), order.instrumentId(), order.exchangeId(), order.side(), order.type(), quantity,
                change.limit() == null ? order.limit() : change.limit(), change.stop() == null ? order.stop() : change.stop(),
                change.validUntil() == null ? order.validity() : "bis " + change.validUntil().format(DAY),
                order.status(), OrderActionState.NONE, order.executedQuantity(), order.executions(), order.created(), clock.instant()));
        orderByRequest.put(requestId, orderId);
        attempt(orderId);
        return account.find(depot, orderId).orElseThrow();
    }

    @Override public synchronized BrokerOrder cancel(AccountId depot, String requestId, String orderId) {
        online();
        working(depot, orderId);
        waiting.remove(orderId);
        account.confirmCancel(depot, orderId);
        orderByRequest.put(requestId, orderId);
        return account.find(depot, orderId).orElseThrow();
    }

    /** The demo prices have moved: execute what has reached its price, end what is past its last day. */
    public synchronized void tick() {
        if (!account.connected()) return;
        for (String id : List.copyOf(waiting.keySet())) attempt(id);
    }

    // ── One order ───────────────────────────────────────────────

    private String enter(AccountId depot, OrderDraft draft) {
        String id = "DEMO-" + next++;
        account.store(depot, new BrokerOrder(id, draft.listing().instrumentId(), draft.listing().exchangeId(), draft.side(),
                type(draft.type()), draft.quantity(), draft.limit(), draft.stop(), validity(draft), OrderLifecycleStatus.ACTIVE,
                OrderActionState.NONE, BigDecimal.ZERO, List.of(), clock.instant(), clock.instant()));
        waiting.put(id, new Waiting(depot, draft, OrderConditions.of(draft), lastDay(draft)));
        return id;
    }

    private void attempt(String id) {
        Waiting order = waiting.get(id);
        if (order == null) return;
        BrokerOrder row = account.find(order.depot(), id).orElse(null);
        if (row == null || row.status() != OrderLifecycleStatus.ACTIVE) {
            waiting.remove(id);
            return;
        }
        if (order.lastDay() != null && today().isAfter(order.lastDay())) {
            end(id, row, OrderLifecycleStatus.EXPIRED);
            return;
        }
        BigDecimal[] quote = bidAsk.apply(order.draft().listing());
        BigDecimal rate = perEuro.apply(order.draft().listing().currency());
        OrderMatching.Result result = quote == null || rate == null ? null
                : OrderMatching.onQuote(order.conditions(), quote[0], quote[1]);
        if (result != null) waiting.put(id, order.reached(result.conditions()));
        if (result != null && result.filled()) {
            execute(id, order, row, result.price().orElseThrow(), rate);
        } else if (order.draft().restriction() != OrderDraft.Restriction.NONE) {
            end(id, row, OrderLifecycleStatus.EXPIRED_IMMEDIATE);
        }
    }

    private void execute(String id, Waiting order, BrokerOrder row, BigDecimal price, BigDecimal rate) {
        BigDecimal done = row.executedQuantity() == null ? BigDecimal.ZERO : row.executedQuantity();
        BigDecimal pieces = row.quantity().subtract(done);
        // Pieces another order has sold meanwhile are no longer there to be sold.
        if (row.side() == OrderDraft.Side.SELL && account.held(order.depot(), row.instrumentId()).compareTo(pieces) < 0) {
            end(id, row, OrderLifecycleStatus.CANCELED);
            return;
        }
        waiting.remove(id);
        BigDecimal volume = euros(price.multiply(pieces), rate);
        account.fill(order.depot(), id, pieces, price, rate);
        account.pay(order.depot(), DemoOrderCosts.fee(row.side(), volume).negate());
        if (order.draft().followUp() != null) attempt(enter(order.depot(), order.draft().followUp()));
    }

    private void end(String id, BrokerOrder row, OrderLifecycleStatus status) {
        Waiting order = waiting.remove(id);
        account.store(order.depot(), new BrokerOrder(row.id(), row.instrumentId(), row.exchangeId(), row.side(), row.type(), row.quantity(),
                row.limit(), row.stop(), row.validity(), status, OrderActionState.NONE, row.executedQuantity(), row.executions(),
                row.created(), clock.instant()));
    }

    /** A depot buys only what its cash pays and sells only pieces that no other sale has taken. */
    private void covered(AccountId depot, OrderDraft draft, BigDecimal quantity, String replaced) {
        if (draft.side() == OrderDraft.Side.SELL) {
            BigDecimal free = account.held(depot, draft.listing().instrumentId());
            for (BrokerOrder other : account.orders(depot)) {
                if (other.id().equals(replaced) || other.status() != OrderLifecycleStatus.ACTIVE || other.side() != OrderDraft.Side.SELL
                        || !draft.listing().instrumentId().equals(other.instrumentId())) continue;
                BigDecimal done = other.executedQuantity() == null ? BigDecimal.ZERO : other.executedQuantity();
                free = free.subtract(other.quantity().subtract(done));
            }
            if (quantity.compareTo(free) > 0) {
                throw new OrderRejectedException("Im Depot sind davon nur " + free.max(BigDecimal.ZERO).stripTrailingZeros().toPlainString().replace('.', ',')
                        + " Stück frei.");
            }
            return;
        }
        BigDecimal price = OrderConditions.of(draft).purchasePrice();
        BigDecimal[] quote = price != null ? null : bidAsk.apply(draft.listing());
        if (price == null && quote != null) price = quote[1];
        BigDecimal rate = perEuro.apply(draft.listing().currency());
        if (price == null || rate == null) return;
        BigDecimal volume = euros(price.multiply(quantity), rate);
        if (volume.add(DemoOrderCosts.fee(draft.side(), volume)).compareTo(account.balance(depot)) > 0) {
            throw new OrderRejectedException("Das Guthaben im Depot reicht dafür nicht.");
        }
    }

    private static BigDecimal euros(BigDecimal amount, BigDecimal rate) {
        return amount.divide(rate, MathContext.DECIMAL64).setScale(2, RoundingMode.HALF_UP);
    }

    private static OrderDraft changed(OrderDraft draft, OrderChange change, BigDecimal quantity) {
        OrderDraft.Builder builder = OrderDraft.builder(draft.listing(), draft.side(), draft.type(), quantity)
                .limit(change.limit() == null ? draft.limit() : change.limit())
                .stop(change.stop() == null ? draft.stop() : change.stop())
                .trailingOffset(draft.trailingOffset()).validity(draft.validity()).validUntil(draft.validUntil())
                .restriction(draft.restriction()).followUp(draft.followUp());
        if (change.validUntil() != null) builder.validity(OrderDraft.Validity.GOOD_TILL_DATE).validUntil(change.validUntil());
        try {
            return builder.build();
        } catch (IllegalArgumentException contradiction) {
            throw new OrderRejectedException("Limit und Stop passen so nicht zusammen.");
        }
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), TradingFixtures.ZONE);
    }

    /** The last day an order is valid; {@code null} until cancelled. */
    private LocalDate lastDay(OrderDraft draft) {
        if (draft.validity() == null) return today();
        return switch (draft.validity()) {
            case GOOD_FOR_DAY -> today();
            case GOOD_TILL_DATE -> draft.validUntil();
            case GOOD_TILL_CANCELLED -> null;
            case END_OF_MONTH -> YearMonth.from(today()).atEndOfMonth();
        };
    }

    /** During the simulated outage nothing is accepted, as a broker out of reach accepts nothing. */
    private void online() {
        if (!account.connected()) throw new OrderRejectedException("Demo-Verbindung getrennt; nichts angelegt oder geändert.");
    }

    private BrokerOrder working(AccountId depot, String orderId) {
        BrokerOrder order = account.find(depot, orderId).orElseThrow(() -> new OrderRejectedException("Order nicht gefunden."));
        if (order.status() != OrderLifecycleStatus.ACTIVE) throw new OrderRejectedException("Order ist nicht mehr offen.");
        return order;
    }

    private static String type(OrderDraft.Type type) {
        return switch (type) {
            case MARKET -> "Market";
            case LIMIT -> "Limit";
            case STOP -> "Stop";
            case STOP_LIMIT -> "Stop-Limit";
            case TRAILING_STOP -> "Trailing-Stop";
            case OCO -> "OCO";
        };
    }

    private static String validity(OrderDraft draft) {
        if (draft.validity() == null) return "tagesgültig";
        return switch (draft.validity()) {
            case GOOD_FOR_DAY -> "tagesgültig";
            case GOOD_TILL_DATE -> "bis " + draft.validUntil().format(DAY);
            case GOOD_TILL_CANCELLED -> "bis auf Widerruf";
            case END_OF_MONTH -> "Ultimo";
        };
    }
}
