package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.WatchHint;
import demo.ui.fx.toolwindow.Icons;
import javafx.css.PseudoClass;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * How a hint looks wherever a watchlist shows one: its symbol and its few words. What needs attention today stands out, the
 * rest is only there to be read.
 */
final class HintLook {
    static final String STYLE = "watch-hint";
    static final PseudoClass URGENT = PseudoClass.getPseudoClass("urgent");
    static final double ICON = 13;
    private static final String KEY = "aitrader.watch-hint";
    /** An arrow that has reached the floor, and one that has reached the ceiling. */
    private static final String LOW = "M12 3 V15 M7 10.5 L12 15.5 L17 10.5 M5 20 H19";
    private static final String HIGH = "M12 21 V9 M7 13.5 L12 8.5 L17 13.5 M5 4 H19";
    private static final String TARGET = "M12 3.5 A8.5 8.5 0 1 0 12 20.5 A8.5 8.5 0 1 0 12 3.5 M12 8.5 A3.5 3.5 0 1 0 12 15.5 A3.5 3.5 0 1 0 12 8.5";

    private HintLook() {
    }

    static String icon(WatchHint.Symbol symbol) {
        return switch (symbol) {
            case ALARM -> Icons.BELL;
            case WISH -> TARGET;
            case DATE -> Icons.CALENDAR;
            case NEWS -> Icons.NEWS;
            case LOW -> LOW;
            case HIGH -> HIGH;
            case MOVE -> Icons.LINE_CHART;
            case VOLUME -> Icons.VOLUME;
            case PATTERN -> Icons.CANDLES;
            case IDEA -> Icons.BULB;
            case PULLBACK -> Icons.PULLBACK;
            case HOLDING -> Icons.BRIEFCASE;
            case EXPIRY -> Icons.CLOCK;
        };
    }

    static Node symbol(WatchHint hint) {
        return Icons.of(icon(hint.symbol()), ICON);
    }

    /** Put a hint into a label or a cell; null takes it away. The whole sentence stands in the preview of the row. */
    static void put(Labeled field, WatchHint hint) {
        boolean urgent = hint != null && hint.attention();
        field.pseudoClassStateChanged(URGENT, urgent);
        Object before = field.getProperties().put(KEY, hint == null ? "" : hint);
        if (hint == null) {
            field.setText(null);
            field.setGraphic(null);
            field.setCursor(null);
            return;
        }
        if (!(before instanceof WatchHint shown) || shown.symbol() != hint.symbol() || field.getGraphic() == null) field.setGraphic(symbol(hint));
        field.setText(hint.text());
        field.setAccessibleHelp(hint.detail());
        field.setCursor(hint.open() == null ? null : Cursor.HAND);
    }

    /** A click on a hint that was {@link #put} somewhere opens what it is about, and nothing else happens with the row. */
    static void follow(Labeled field, Consumer<WatchHint> open) {
        follow(field, () -> field.getProperties().get(KEY) instanceof WatchHint hint ? hint : null, open);
    }

    /** @param shown the hint this place speaks of at the moment, or null */
    static void follow(Node place, Supplier<WatchHint> shown, Consumer<WatchHint> open) {
        place.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
            if (event.isControlDown() || event.isShiftDown() || event.isShortcutDown()) return;
            WatchHint hint = shown.get();
            if (hint == null || hint.open() == null) return;
            // The second click of a double click belongs to the first: the window is already open.
            event.consume();
            if (event.getClickCount() == 1) open.accept(hint);
        });
    }
}
