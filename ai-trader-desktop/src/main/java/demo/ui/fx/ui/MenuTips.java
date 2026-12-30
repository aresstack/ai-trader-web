package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.stage.Screen;

import java.util.Objects;

/**
 * Tooltips on the entries of a menu, which JavaFX does not have. They wait like any other tooltip and stand
 * beside the menu, so that they cover none of its entries. A greyed-out entry has one as well: there it says
 * why it cannot be used.
 */
public final class MenuTips {
    /** On an entry: its text. */
    private static final String TEXT = "aitrader.menu-tip";
    /** On a row of a menu that is open: the tooltip of its entry. On what holds the rows: the one of the greyed-out row under the mouse. */
    private static final String SHOWN = "aitrader.menu-tip.shown";
    private static final String WATCHED = "aitrader.menu-tip.watched";
    private static final double WIDEST = 320, GAP = 6;

    private MenuTips() {
    }

    /** Gives an entry a tooltip, whichever menu it is put in; returns the entry. Calling it again changes the text. */
    public static <M extends MenuItem> M tip(M item, String text) {
        if (item.getProperties().put(TEXT, text) != null) return item;
        ChangeListener<Boolean> showing = (observable, was, now) -> {
            if (now) later(item);
        };
        ChangeListener<ContextMenu> held = (observable, before, menu) -> {
            if (before != null) before.showingProperty().removeListener(showing);
            if (menu == null) return;
            menu.showingProperty().addListener(showing);
            if (menu.isShowing()) later(item);
        };
        item.parentPopupProperty().addListener(held);
        held.changed(null, null, item.getParentPopup());
        return item;
    }

    /** The tooltip of an entry; null when it has none. */
    public static String of(MenuItem item) {
        return (String) item.getProperties().get(TEXT);
    }

    /** The rows of a menu exist only once it is on screen, and are new every time. */
    private static void later(MenuItem item) {
        Platform.runLater(() -> {
            if (!(item.getStyleableNode() instanceof Node row) || row.getProperties().containsKey(SHOWN)) return;
            Tooltip tooltip = new Tooltip(of(item));
            tooltip.setWrapText(true);
            tooltip.setMaxWidth(WIDEST);
            // It may have changed since the menu opened, e.g. once the price of an entry is known.
            tooltip.setOnShowing(event -> tooltip.setText(of(item)));
            tooltip.setOnShown(event -> beside(tooltip, row));
            row.getProperties().put(SHOWN, tooltip);
            Tooltip.install(row, tooltip);
            if (row.getParent() != null) watch(row.getParent());
        });
    }

    /** A greyed-out row gets no mouse events; what holds the rows sees the mouse over it instead. */
    private static void watch(Parent rows) {
        if (rows.getProperties().put(WATCHED, true) != null) return;
        rows.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            Tooltip wanted = rows.getChildrenUnmodifiable().stream()
                    .filter(row -> row.isDisabled() && row.hasProperties() && row.getBoundsInParent().contains(event.getX(), event.getY()))
                    .map(row -> (Tooltip) row.getProperties().get(SHOWN)).filter(Objects::nonNull).findFirst().orElse(null);
            Tooltip current = (Tooltip) rows.getProperties().get(SHOWN);
            if (wanted == current) return;
            if (current != null) Tooltip.uninstall(rows, current);
            if (wanted != null) Tooltip.install(rows, wanted);
            rows.getProperties().put(SHOWN, wanted);
        });
    }

    private static void beside(Tooltip tooltip, Node row) {
        Bounds bounds = row.localToScreen(row.getLayoutBounds());
        if (bounds == null) return;
        Rectangle2D screen = Screen.getScreensForRectangle(bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight())
                .stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        double right = bounds.getMaxX() + GAP, left = bounds.getMinX() - GAP - tooltip.getWidth();
        if (right + tooltip.getWidth() <= screen.getMaxX()) tooltip.setAnchorX(right);
        else if (left >= screen.getMinX()) tooltip.setAnchorX(left);
        else return;
        tooltip.setAnchorY(Math.min(bounds.getMinY(), screen.getMaxY() - tooltip.getHeight()));
    }
}
