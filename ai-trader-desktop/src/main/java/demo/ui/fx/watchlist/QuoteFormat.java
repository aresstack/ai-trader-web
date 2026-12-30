package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.WishWay;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** German display text for quote table values; {@code null} stands for "not available". */
public final class QuoteFormat {
    /** Shown for missing values: visible, but quieter than a number. */
    public static final String MISSING = "–";

    private static final DecimalFormatSymbols GERMAN = DecimalFormatSymbols.getInstance(Locale.GERMANY);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.");

    private QuoteFormat() {
    }

    public static String format(QuoteColumn column, Object value, ZoneId zone) {
        return format(column, value, zone, LocalDate.now(zone));
    }

    /** @param today the day whose times are shown as such; an older one shows its date */
    public static String format(QuoteColumn column, Object value, ZoneId zone, LocalDate today) {
        if (value == null) return MISSING;
        if (value instanceof Instant instant) {
            var local = instant.atZone(zone);
            return local.toLocalDate().equals(today) ? TIME.format(local) : DATE.format(local);
        }
        if (value instanceof WatchHint hint) return hint.text();
        if (value instanceof NextDate date) return date.text();
        if (value instanceof WishWay way) return way.wish().text();
        if (!(value instanceof BigDecimal number)) return value.toString();
        return switch (column.kind()) {
            case PRICE -> new DecimalFormat("#,##0.00##", GERMAN).format(number);
            case SIZE -> new DecimalFormat("#,##0", GERMAN).format(number);
            case CHANGE -> (number.signum() > 0 ? "+" : "") + new DecimalFormat(
                    column == QuoteColumn.CHANGE ? "#,##0.00##" : "#,##0.00", GERMAN).format(number);
            case PERCENT -> new DecimalFormat("0.00", GERMAN).format(number);
            case FACTOR -> new DecimalFormat("0.0", GERMAN).format(number) + "×";
            default -> number.toPlainString();
        };
    }

    /** Direction of a change value for colouring: -1, 0 or 1. */
    public static int direction(Object value) {
        return value instanceof BigDecimal number ? number.signum() : 0;
    }
}
