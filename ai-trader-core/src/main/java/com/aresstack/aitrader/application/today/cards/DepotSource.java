package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Where the page reads a depot: the user's own at the broker, or the practice account. */
public interface DepotSource {
    /** The depot as it stands; empty while it is not known yet, e.g. right after signing in. Never waits for long. */
    Optional<Depot> read();

    /**
     * @param name      what the user calls it; empty when there is only one
     * @param currency  currency of all its amounts
     * @param value     value of its securities as the broker states it; null when it states none
     * @param positions what it holds
     * @param orders    its orders in any state
     * @param levels    prices at which a holding ends, apart from the stops of its orders and the barrier of a product
     */
    record Depot(String name, String currency, BigDecimal value, List<AccountPosition> positions, List<BrokerOrder> orders, List<Level> levels) {
        public Depot {
            name = name == null ? "" : name;
            currency = currency == null ? "" : currency;
            positions = positions == null ? List.of() : List.copyOf(positions);
            orders = orders == null ? List.of() : List.copyOf(orders);
            levels = levels == null ? List.of() : List.copyOf(levels);
        }
    }

    /**
     * A price at which a holding ends, e.g. the barrier of a knock-out product.
     *
     * @param instrumentId the holding
     * @param word         what happens there, e.g. "Knock-out"
     * @param price        the level
     * @param measured     whose price has to reach it; null for the holding itself
     */
    record Level(String instrumentId, String word, BigDecimal price, Listing measured) {
    }

    /** No depot at all, e.g. in a test. */
    static DepotSource none() {
        return Optional::empty;
    }
}
