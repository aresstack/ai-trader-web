package demo.ui.fx.ui;

import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.Function;

/**
 * The tabs of a window, side by side. Whatever they show, they can be taken by the hand in the same way: moved along the
 * row, pulled out of the window and laid into another one. This is what whoever does that has to know of a row, and how
 * the row shows it. A tab is named as in the window's state.
 */
public abstract class TabStrip extends Region {
    /** For a tab that is let go here: the window knows its place. */
    public static final int ANYWHERE = -1;
    private static final double LINE = 3, INSET = 3;
    private static final String TARGET = "drop-target";
    private static final PseudoClass LIFTED = PseudoClass.getPseudoClass("lifted");

    private final Region line = new Region();
    private final ContextMenu menu = new ContextMenu();
    private Function<String, List<MenuItem>> moves = tab -> List.of();
    private Region lifted;

    protected TabStrip() {
        getStyleClass().add("tab-row");
        line.getStyleClass().add("drop-marker");
        line.setManaged(false);
        line.setMouseTransparent(true);
        setOnContextMenuRequested(this::offer);
    }

    /** All tabs from left to right, also those there is no room for. */
    public abstract List<String> order();

    /** What it says on a tab. */
    public abstract String label(String tab);

    /** Where a tab stands in this row; null when it is only found in a list, for want of room. */
    protected abstract Region place(String tab);

    /** The tab in front while a list takes the place of the whole row; null where the tabs stand beside each other. */
    protected String listed() {
        return null;
    }

    // ── In the hand ─────────────────────────────────────────────

    /** The tab that is taken by the hand by pressing here; null for none, and on something that has a click of its own. */
    public final String taken(MouseEvent press) {
        for (Node at = press.getTarget() instanceof Node node ? node : null; at != null && at != this; at = at.getParent()) {
            if (at instanceof ButtonBase && !(at instanceof ToggleButton)) return null;
        }
        return tabAt(press.getSceneX(), press.getSceneY());
    }

    private String tabAt(double sceneX, double sceneY) {
        for (String tab : order()) {
            Region place = place(tab);
            if (place != null && place.contains(place.sceneToLocal(sceneX, sceneY))) return tab;
        }
        return null;
    }

    /**
     * Before which tab one would stand that is let go here, counted from 0; {@link #ANYWHERE} where the tabs do not stand
     * beside each other.
     *
     * @param x from the left end of the row
     */
    public final int gapAt(double x) {
        List<String> order = order();
        int gap = ANYWHERE;
        for (int at = 0; at < order.size(); at++) {
            Region place = place(order.get(at));
            if (place == null) continue;
            if (x < place.getLayoutX() + place.getWidth() / 2) return at;
            gap = at + 1;
        }
        return gap;
    }

    /** Shows where a tab would stand that is let go now: a line between two tabs, for {@link #ANYWHERE} the row alone. */
    public final void mark(int gap) {
        if (!getStyleClass().contains(TARGET)) getStyleClass().add(TARGET);
        if (gap < 0) {
            getChildren().remove(line);
            return;
        }
        if (!getChildren().contains(line)) getChildren().add(line);
        line.resizeRelocate(Math.round(edge(gap) - LINE / 2), INSET, LINE, Math.max(0, getHeight() - 2 * INSET));
    }

    public final void unmark() {
        getStyleClass().remove(TARGET);
        getChildren().remove(line);
    }

    /** In the middle between the neighbours, for one at the end of the row at its side. */
    private double edge(int gap) {
        List<String> order = order();
        Region before = null, behind = null;
        for (int at = Math.min(gap, order.size()) - 1; at >= 0 && before == null; at--) before = place(order.get(at));
        for (int at = gap; at < order.size() && behind == null; at++) behind = place(order.get(at));
        if (before == null) return behind == null ? 0 : behind.getLayoutX() - LINE / 2;
        double end = before.getLayoutX() + before.getWidth();
        return behind == null ? end + LINE / 2 : (end + behind.getLayoutX()) / 2;
    }

    /** The tab that is in the hand stands back in its place; null once it is let go. */
    public final void lift(String tab) {
        if (lifted != null) lifted.pseudoClassStateChanged(LIFTED, false);
        lifted = tab == null ? null : place(tab);
        if (lifted != null) lifted.pseudoClassStateChanged(LIFTED, true);
    }

    // ── A right click ───────────────────────────────────────────

    /** What can be done with a tab by whoever arranges the windows: taking it out, putting it back. */
    public final void setMoves(Function<String, List<MenuItem>> entries) {
        moves = entries;
    }

    protected final List<MenuItem> moves(String tab) {
        return moves.apply(tab);
    }

    /** What a right click on a tab offers. */
    protected List<MenuItem> entries(String tab) {
        return moves(tab);
    }

    private void offer(ContextMenuEvent event) {
        String tab = listed() == null ? tabAt(event.getSceneX(), event.getSceneY()) : listed();
        List<MenuItem> entries = tab == null ? List.of() : entries(tab);
        if (entries.isEmpty()) return;
        menu.getItems().setAll(entries);
        menu.show(this, event.getScreenX(), event.getScreenY());
        event.consume();
    }
}
