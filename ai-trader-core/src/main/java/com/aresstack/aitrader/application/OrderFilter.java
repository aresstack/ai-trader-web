package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

/**
 * Status filters of the order list. As in the web trader they are not mutually exclusive: a
 * partially executed order is both open and executed. Rejected and cancelled orders are kept
 * apart on purpose, although the web trader groups them in one filter.
 */
public enum OrderFilter {
    ALL("Alle"),
    OPEN("Offen"),
    EXECUTED("Ausgeführt"),
    CANCELED("Storniert"),
    REJECTED("Abgelehnt"),
    EXPIRED("Abgelaufen");

    private static final Set<OrderLifecycleStatus> OPEN_STATES = EnumSet.of(
            OrderLifecycleStatus.ACTIVE, OrderLifecycleStatus.ACCEPTED, OrderLifecycleStatus.UNTRIGGERED);

    private final String label;

    OrderFilter(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean matches(BrokerOrder order) {
        return switch (this) {
            case ALL -> true;
            case OPEN -> OPEN_STATES.contains(order.status());
            case EXECUTED -> order.status() == OrderLifecycleStatus.FILLED || positive(order.executedQuantity());
            case CANCELED -> order.status() == OrderLifecycleStatus.CANCELED;
            case REJECTED -> order.status() == OrderLifecycleStatus.REJECTED;
            case EXPIRED -> order.status() == OrderLifecycleStatus.EXPIRED
                    || order.status() == OrderLifecycleStatus.EXPIRED_IMMEDIATE;
        };
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    @Override public String toString() {
        return label;
    }
}
