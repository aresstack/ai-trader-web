package com.aresstack.aitrader.domain.trading.data;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Positions and own orders of the selected account as one consistent reading of the existing
 * account sources; there is no second depot truth. After a reconnect a state counts as current
 * only once positions and open executions were read again.
 *
 * @param account    the selected account; {@code null} when none is selected
 * @param positions  positions of the account; empty and meaningless unless {@code positionsKnown}
 * @param orders     own orders; trust them as far as {@code orderState} says
 * @param generation counts up with every account change and reconnect; an answer that belongs to
 *                   an older generation must be discarded
 */
public record AccountState(AccountId account, boolean positionsKnown, List<AccountPosition> positions,
                           TradeActivity.OrderState orderState, List<BrokerOrderState> orders, Instant asOf,
                           long generation) {
    public AccountState {
        positions = positions == null ? List.of() : List.copyOf(positions);
        Objects.requireNonNull(orderState, "orderState");
        orders = orders == null ? List.of() : List.copyOf(orders);
    }

    public static AccountState none(long generation) {
        return new AccountState(null, false, List.of(), TradeActivity.OrderState.UNAVAILABLE, List.of(), null, generation);
    }

    /** Whether positions and orders together allow stating free pieces. */
    public boolean reconciled() {
        return account != null && positionsKnown && orderState == TradeActivity.OrderState.CURRENT;
    }
}
