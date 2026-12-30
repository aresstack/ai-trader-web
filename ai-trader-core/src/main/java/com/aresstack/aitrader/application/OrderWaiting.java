package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.util.Locale;

/** How an order stands, in the words of a person: "wartet, noch 1,4 % bis zum Limit". */
public final class OrderWaiting {
    private OrderWaiting() {
    }

    /** @param price of the security now; null while unknown */
    public static String sentence(BrokerOrder order, BigDecimal price) {
        String asked = order.actionState() == OrderActionState.REQUEST_PENDING ? " (Anfrage läuft)" : "";
        boolean partial = order.fillState() == BrokerOrder.FillState.PARTIAL;
        return switch (order.status()) {
            case FILLED -> "ausgeführt";
            case CANCELED -> partial ? "zum Teil ausgeführt, Rest gestrichen" : "gestrichen";
            case REJECTED -> "abgelehnt";
            case EXPIRED -> partial ? "zum Teil ausgeführt, Rest abgelaufen" : "abgelaufen";
            case EXPIRED_IMMEDIATE -> "sofort verfallen";
            case UNKNOWN -> "unbekannt" + asked;
            case ACTIVE, ACCEPTED, UNTRIGGERED -> (partial ? "zum Teil ausgeführt, Rest " : "") + "wartet" + distance(order, price) + asked;
        };
    }

    private static String distance(BrokerOrder order, BigDecimal price) {
        if (price == null || price.signum() <= 0 || order.side() == null) return "";
        boolean buy = order.side() == OrderDraft.Side.BUY;
        // A purchase waits for its limit from above and for its stop from below, a sale the other way round.
        Double limit = away(price, order.limit(), buy), stop = away(price, order.stop(), !buy);
        if (limit == null && stop == null) return "";
        boolean first = stop == null || limit != null && limit <= stop;
        double nearest = first ? limit : stop;
        String level = first ? "Limit" : "Stopp";
        return nearest <= 0 ? ", " + level + " erreicht" : String.format(Locale.GERMANY, ", noch %.1f %% bis zum %s", nearest, level);
    }

    private static Double away(BigDecimal price, BigDecimal level, boolean below) {
        if (level == null || level.signum() <= 0) return null;
        double way = (below ? price.subtract(level) : level.subtract(price)).doubleValue();
        return way / price.doubleValue() * 100;
    }
}
