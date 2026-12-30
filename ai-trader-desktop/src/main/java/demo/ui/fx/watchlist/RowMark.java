package demo.ui.fx.watchlist;

import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.function.Supplier;

/**
 * A small picture in a row that says something of its own and can be clicked, see {@link RowStar} and {@link HintBox}. It
 * explains itself in its tooltip; the card of the row waits meanwhile, so two explanations never lie over each other.
 */
abstract class RowMark extends Region {
    private final double size;
    private final Tooltip tip = new Tooltip();
    private Node picture;

    RowMark(String style, double size) {
        this.size = size;
        getStyleClass().add(style);
        setAccessibleRole(AccessibleRole.BUTTON);
        setPrefSize(size, size);
        setMinSize(size, size);
        setMaxSize(size, size);
        Tooltip.install(this, tip);
    }

    /** The card of a row opens when the mouse rests on the row, but not while it is on one of its marks. */
    static void beforeTheCard(Node row, Supplier<WatchRow> shown, WatchActions actions) {
        row.addEventHandler(MouseEvent.MOUSE_ENTERED_TARGET, event -> {
            if (event.getTarget() instanceof RowMark) actions.hovered(null, row);
        });
        row.addEventHandler(MouseEvent.MOUSE_EXITED_TARGET, event -> {
            if (event.getTarget() instanceof RowMark) actions.hovered(shown.get(), row);
        });
    }

    final Tooltip tip() {
        return tip;
    }

    final void picture(Node next) {
        if (next == picture) return;
        picture = next;
        getChildren().setAll(next);
    }

    /** What the mark says, for the tooltip and for whoever reads the window aloud. */
    final void say(String words) {
        tip.setText(words);
        setAccessibleText(words);
    }

    final void appear(boolean there) {
        setVisible(there);
        setManaged(there);
    }

    @Override protected void layoutChildren() {
        if (picture != null) layoutInArea(picture, 0, 0, size, size, 0, HPos.CENTER, VPos.CENTER);
    }
}
