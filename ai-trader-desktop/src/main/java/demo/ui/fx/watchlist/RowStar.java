package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.StarLists.Look;
import demo.ui.fx.toolwindow.Icons;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

/**
 * The star before a value on a list that is not the user's own. A click puts the value on his list; there it stays when it has long
 * left the other one. It looks and works like every star of the program, see {@link Stars}.
 */
final class RowStar extends Region {
    static final double SIZE = 18;
    private static final double ICON = 13;
    private static final PseudoClass FULL = PseudoClass.getPseudoClass("on"), PARTLY = PseudoClass.getPseudoClass("partly");

    private final Node icon = Icons.of(Icons.STAR, ICON);
    private final Tooltip tip = new Tooltip();
    private final ChangeListener<WatchRow.Star> changed = (observable, before, star) -> say(star);
    private WatchRow row;

    RowStar(WatchActions actions) {
        getStyleClass().add("watch-star");
        setAccessibleRole(AccessibleRole.BUTTON);
        getChildren().add(icon);
        setPrefSize(SIZE, SIZE);
        setMinSize(SIZE, SIZE);
        setMaxSize(SIZE, SIZE);
        Tooltip.install(this, tip);
        // The row neither becomes the chosen one nor opens when only its star is meant.
        addEventHandler(MouseEvent.ANY, event -> {
            if (event.getEventType() == MouseEvent.MOUSE_CLICKED && event.getButton() == MouseButton.PRIMARY && row != null) actions.starred(row, this, false);
            if (event.getEventType() == MouseEvent.MOUSE_PRESSED || event.getEventType() == MouseEvent.MOUSE_RELEASED
                    || event.getEventType() == MouseEvent.MOUSE_CLICKED || event.getEventType() == MouseEvent.DRAG_DETECTED) event.consume();
        });
        setOnContextMenuRequested(event -> {
            if (row != null) actions.starred(row, this, true);
            event.consume();
        });
        say(null);
    }

    /** The row whose star this is; null for none. */
    void show(WatchRow next) {
        if (next == row) return;
        if (row != null) row.starProperty().removeListener(changed);
        row = next;
        if (row != null) row.starProperty().addListener(changed);
        say(row == null ? null : row.starProperty().get());
    }

    private void say(WatchRow.Star star) {
        setVisible(star != null);
        setManaged(star != null);
        pseudoClassStateChanged(FULL, star != null && star.look() == Look.FULL);
        pseudoClassStateChanged(PARTLY, star != null && star.look() == Look.PARTLY);
        if (star == null) return;
        tip.setText(star.tip());
        setAccessibleText(star.tip());
    }

    @Override protected void layoutChildren() {
        layoutInArea(icon, 0, 0, getWidth(), getHeight(), 0, javafx.geometry.HPos.CENTER, javafx.geometry.VPos.CENTER);
    }
}
