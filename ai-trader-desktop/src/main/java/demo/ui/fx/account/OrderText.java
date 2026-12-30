package demo.ui.fx.account;

import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** German display texts of own orders; a dash for everything the broker did not report. */
public final class OrderText {
    public static final String MISSING = "–";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm:ss", Locale.GERMANY);

    private OrderText() {
    }

    public static String status(OrderLifecycleStatus status) {
        return switch (status) {
            case ACTIVE -> "Aktiv";
            case ACCEPTED -> "Angenommen";
            case UNTRIGGERED -> "Nicht ausgelöst";
            case FILLED -> "Ausgeführt";
            case CANCELED -> "Storniert";
            case REJECTED -> "Abgelehnt";
            case EXPIRED -> "Abgelaufen";
            case EXPIRED_IMMEDIATE -> "Sofort verfallen";
            case UNKNOWN -> "Unbekannt";
        };
    }

    /** State with partial execution and a pending request, e.g. "Aktiv, teilausgeführt". */
    public static String state(BrokerOrder order) {
        StringBuilder text = new StringBuilder(status(order.status()));
        if (order.fillState() == BrokerOrder.FillState.PARTIAL) text.append(", teilausgeführt");
        if (order.actionState() == OrderActionState.REQUEST_PENDING) text.append(" (Anfrage läuft)");
        return text.toString();
    }

    /**
     * The one price that counts for an order: what it was executed at, or what it waits for, e.g.
     * "Limit 19,00" or "22,00 / 18,50" for the one of two that comes first.
     */
    public static String condition(BrokerOrder order) {
        if (order.status() == OrderLifecycleStatus.FILLED && order.averageExecutionPrice() != null) return price(order.averageExecutionPrice());
        if (order.limit() != null && order.stop() != null) return price(order.limit()) + " / " + price(order.stop());
        if (order.limit() != null) return "Limit " + price(order.limit());
        if (order.stop() != null) return "Stopp " + price(order.stop());
        if (order.status() == OrderLifecycleStatus.FILLED) return MISSING;
        return "market".equalsIgnoreCase(order.type()) ? "Market" : text(order.type());
    }

    public static String side(OrderDraft.Side side) {
        if (side == null) return MISSING;
        return side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf";
    }

    public static String booking(ExecutionBookingStatus status) {
        return switch (status) {
            case BOOKED -> "gebucht";
            case NOT_BOOKED -> "nicht gebucht";
            case UNKNOWN -> MISSING;
        };
    }

    public static String quantity(BigDecimal value) {
        return value == null ? MISSING
                : new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    public static String price(BigDecimal value) {
        return value == null ? MISSING
                : new DecimalFormat("#,##0.00##", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value);
    }

    public static String time(Instant value) {
        return value == null ? MISSING : TIME.format(value.atZone(ZoneId.systemDefault()));
    }

    public static String text(String value) {
        return value == null || value.isBlank() ? MISSING : value;
    }
}
