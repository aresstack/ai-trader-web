package demo.ui.fx.chart;

import com.aresstack.aitrader.application.chart.TradeActivity;
import com.aresstack.aitrader.application.chart.TradeMarker;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.DecimalFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Compact tags and on-demand details for own orders, positions and executions in the chart. */
public final class TradeMarkerText {
    static final int MAX_DETAIL_ROWS = 5;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm:ss", Locale.GERMANY);

    private TradeMarkerText() {
    }

    /** Last line of the details of a marker from outdated order data. */
    public static final String STALE = "Veraltet: Orderaktualisierung unterbrochen, Stand der letzten Meldung";

    /**
     * A few characters next to the line, e.g. "LK 20" for a buy limit over 20 pieces; a trailing
     * "?" marks outdated order data.
     */
    public static String tag(TradeMarker marker) {
        String tag = plainTag(marker);
        return marker.stale() ? tag + " ?" : tag;
    }

    private static String plainTag(TradeMarker marker) {
        String code = switch (marker.kind()) {
            case LIMIT_ORDER -> "L" + side(marker.side());
            case STOP_ORDER -> "S" + side(marker.side());
            case POSITION_ENTRY -> "Ø";
            case EXECUTION -> marker.side() == OrderDraft.Side.BUY ? "+" : "−";
        };
        String size = quantity(marker.quantity());
        if (marker.kind() == TradeMarker.Kind.EXECUTION) return size.isEmpty() ? code : code + size;
        return size.isEmpty() ? code : code + " " + size;
    }

    /** Heading plus one row per merged order or execution. */
    public static List<String> details(TradeMarker marker, ZoneId zone) {
        List<String> rows = new ArrayList<>();
        String price = price(marker.price());
        String size = quantity(marker.quantity());
        switch (marker.kind()) {
            case LIMIT_ORDER, STOP_ORDER -> {
                rows.add((marker.kind() == TradeMarker.Kind.LIMIT_ORDER ? "Limit " : "Stopp ") + sideName(marker.side())
                        + " " + price + (size.isEmpty() ? "" : " · " + size + " Stk. offen"));
                List<TradeActivity.Order> orders = marker.sources(TradeActivity.Order.class);
                for (int i = 0; i < Math.min(MAX_DETAIL_ROWS, orders.size()); i++) rows.add(order(orders.get(i)));
                more(rows, orders.size());
            }
            case POSITION_ENTRY -> {
                rows.add("Einstand Ø " + price + " · " + size + " Stk." + (marker.side() == OrderDraft.Side.SELL ? " short" : ""));
                rows.add(marker.sources().size() == 1 ? "Depotposition" : marker.sources().size() + " Depotpositionen");
                converted(marker).ifPresent(rows::add);
            }
            case EXECUTION -> {
                rows.add("Ausführung " + sideName(marker.side()) + " " + size + " Stk. zu " + price);
                List<TradeActivity.Execution> fills = marker.sources(TradeActivity.Execution.class);
                for (int i = 0; i < Math.min(MAX_DETAIL_ROWS, fills.size()); i++) rows.add(execution(fills.get(i), zone));
                more(rows, fills.size());
            }
        }
        if (marker.stale()) rows.add(STALE);
        return rows;
    }

    /** The cost as the depot has it, when the chart is in another currency. */
    private static Optional<String> converted(TradeMarker marker) {
        List<TradeActivity.Position> positions = marker.sources(TradeActivity.Position.class);
        if (positions.isEmpty() || positions.stream().map(TradeActivity.Position::currency).distinct().count() != 1) return Optional.empty();
        BigDecimal pieces = positions.stream().map(TradeActivity.Position::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cost = positions.stream().map(position -> position.averageCost().multiply(position.quantity())).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (pieces.signum() == 0) return Optional.empty();
        BigDecimal average = cost.divide(pieces, MathContext.DECIMAL64);
        return average.compareTo(marker.price()) == 0 ? Optional.empty()
                : Optional.of("Im Depot " + price(average) + " " + positions.get(0).currency() + ", umgerechnet zum heutigen Wechselkurs");
    }

    private static String order(TradeActivity.Order order) {
        String size = quantity(order.quantity());
        return "Order " + (order.id() == null ? "–" : order.id())
                + (size.isEmpty() ? "" : " · " + size + " Stk.") + " · " + type(order.type())
                + " · " + status(order.status());
    }

    /** Only a type the broker confirmed; otherwise "Ordertyp unbekannt". */
    static String type(OrderDraft.Type type) {
        if (type == null) return "Ordertyp unbekannt";
        return switch (type) {
            case MARKET -> "Market";
            case LIMIT -> "Limit";
            case STOP -> "Stop";
            case STOP_LIMIT -> "Stop-Limit";
            case TRAILING_STOP -> "Trailing-Stop";
            case OCO -> "OCO";
        };
    }

    private static String execution(TradeActivity.Execution fill, ZoneId zone) {
        return TIME.format(fill.time().atZone(zone)) + " · " + quantity(fill.quantity()) + " Stk."
                + (fill.orderId() == null ? "" : " · Order " + fill.orderId())
                + (fill.bookingStatus() == null ? "" : " · " + booking(fill.bookingStatus()));
    }

    private static void more(List<String> rows, int total) {
        if (total > MAX_DETAIL_ROWS) rows.add("+ " + (total - MAX_DETAIL_ROWS) + " weitere");
    }

    static String status(OrderLifecycleStatus status) {
        if (status == null) return "Status unbekannt";
        return switch (status) {
            case ACTIVE -> "aktiv";
            case ACCEPTED -> "angenommen";
            case UNTRIGGERED -> "nicht ausgelöst";
            case CANCELED -> "gestrichen";
            case REJECTED -> "abgelehnt";
            case EXPIRED, EXPIRED_IMMEDIATE -> "verfallen";
            case FILLED -> "ausgeführt";
            case UNKNOWN -> "Status unbekannt";
        };
    }

    private static String booking(ExecutionBookingStatus status) {
        return switch (status) {
            case BOOKED -> "gebucht";
            case NOT_BOOKED -> "noch nicht gebucht";
            case UNKNOWN -> "Buchung unbekannt";
        };
    }

    private static String side(OrderDraft.Side side) {
        return side == OrderDraft.Side.BUY ? "K" : "V";
    }

    private static String sideName(OrderDraft.Side side) {
        return side == OrderDraft.Side.BUY ? "Kauf" : "Verkauf";
    }

    /** Exact price with at least two decimals, e.g. "99,50" or "0,0315". */
    public static String price(BigDecimal value) {
        int decimals = Math.max(2, Math.min(6, value.stripTrailingZeros().scale()));
        DecimalFormat format = new DecimalFormat("#,##0." + "0".repeat(decimals),
                java.text.DecimalFormatSymbols.getInstance(Locale.GERMANY));
        return format.format(value);
    }

    static String quantity(BigDecimal value) {
        if (value == null) return "";
        BigDecimal plain = value.stripTrailingZeros();
        if (plain.scale() < 0) plain = plain.setScale(0);
        return new DecimalFormat("#,##0.####", java.text.DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(plain);
    }
}
