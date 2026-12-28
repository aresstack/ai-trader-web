package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.application.port.OrderTradingPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The order desk of the demo: orders are rows in the simulated order book of {@link DemoAccount}
 * and reach no broker. A market order is executed at once at the demo's bid or ask, so the depot
 * and the order list move as they would after a real execution; every other order waits until it
 * is changed or cancelled.
 */
public final class DemoOrderBroker implements OrderTradingPort {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private final DemoAccount account;
    private final Clock clock;
    private final Function<Listing, BigDecimal[]> bidAsk;
    private final Map<String, String> orderByRequest = new HashMap<>();
    private int next = 1;

    /** @param bidAsk current bid and ask of a listing, either may be {@code null} */
    public DemoOrderBroker(DemoAccount account, Clock clock, Function<Listing, BigDecimal[]> bidAsk) {
        this.account = account;
        this.clock = clock;
        this.bidAsk = bidAsk;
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
        if (draft.followUp() != null) throw new OrderRejectedException("Folgeorders bildet das Demo nicht nach; nichts angelegt.");
        String id = "DEMO-" + next++;
        account.store(depot, new BrokerOrder(id, draft.listing().instrumentId(), draft.listing().exchangeId(), draft.side(),
                type(draft.type()), draft.quantity(), draft.limit(), draft.stop(), validity(draft), OrderLifecycleStatus.ACTIVE,
                OrderActionState.NONE, BigDecimal.ZERO, List.of(), clock.instant(), clock.instant()));
        orderByRequest.put(requestId, id);
        if (draft.type() == OrderDraft.Type.MARKET) {
            BigDecimal[] quote = bidAsk.apply(draft.listing());
            BigDecimal price = quote == null ? null : draft.side() == OrderDraft.Side.BUY ? quote[1] : quote[0];
            if (price != null) account.fill(depot, id, draft.quantity().toPlainString(), price.toPlainString());
        }
        return account.find(depot, id).orElseThrow();
    }

    @Override public synchronized BrokerOrder change(AccountId depot, String requestId, String orderId, OrderChange change) {
        online();
        BrokerOrder order = working(depot, orderId);
        account.store(depot, new BrokerOrder(order.id(), order.instrumentId(), order.exchangeId(), order.side(), order.type(),
                change.quantity() == null ? order.quantity() : change.quantity(),
                change.limit() == null ? order.limit() : change.limit(), change.stop() == null ? order.stop() : change.stop(),
                change.validUntil() == null ? order.validity() : "bis " + change.validUntil().format(DAY),
                order.status(), OrderActionState.NONE, order.executedQuantity(), order.executions(), order.created(), clock.instant()));
        orderByRequest.put(requestId, orderId);
        return account.find(depot, orderId).orElseThrow();
    }

    @Override public synchronized BrokerOrder cancel(AccountId depot, String requestId, String orderId) {
        online();
        working(depot, orderId);
        account.confirmCancel(depot, orderId);
        orderByRequest.put(requestId, orderId);
        return account.find(depot, orderId).orElseThrow();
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
