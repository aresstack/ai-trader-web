package demo.ui.fx.research.events;

import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * The dates and what is said about them, beside each other or below, with a line between them to drag. The side keeps
 * its size in pixels when the window grows, so the additional room goes to the dates; in a tight window it gives way
 * before the dates do.
 */
final class EventSplit extends Region {
    /** The line is one pixel, what the mouse can take hold of is more. */
    private static final double GRIP = 7;
    /** The side never gets smaller by dragging, and leaves the dates at least this share. */
    private static final double SMALLEST = 180, SHARE = 0.65;

    private final Region grip = new Region();
    private final DoubleConsumer onSize;
    private Node main, side;
    private boolean beside = true;
    private double size, needed;
    private double pressedAt, pressedSize;

    /** @param onSize told the new size of the side after the user has dragged the line */
    EventSplit(DoubleConsumer onSize) {
        this.onSize = onSize;
        getStyleClass().add("event-split");
        grip.getStyleClass().add("event-grip");
        grip.setOnMousePressed(event -> {
            pressedAt = beside ? event.getSceneX() : event.getSceneY();
            pressedSize = taken();
            event.consume();
        });
        grip.setOnMouseDragged(event -> {
            double moved = pressedAt - (beside ? event.getSceneX() : event.getSceneY());
            size = Math.max(SMALLEST, Math.min(room() * SHARE, pressedSize + moved));
            // A hand on the line outweighs what the dates would like to have.
            needed = 0;
            requestLayout();
            event.consume();
        });
        grip.setOnMouseReleased(event -> {
            if (Math.abs(size - pressedSize) >= 1) onSize.accept(size);
            event.consume();
        });
    }

    /**
     * @param shownMain   the dates; null while the side stands in their place
     * @param shownSide   what is said about them; null for nothing
     * @param sideBySide  beside each other, else below
     * @param sideSize    width or height of the side
     * @param mainAtLeast what the dates need; the side gets smaller than wished for it
     */
    void show(Node shownMain, Node shownSide, boolean sideBySide, double sideSize, double mainAtLeast) {
        beside = sideBySide;
        size = sideSize;
        needed = mainAtLeast;
        if (shownMain != main || shownSide != side) {
            main = shownMain;
            side = shownSide;
            List<Node> nodes = new ArrayList<>();
            if (main != null) nodes.add(main);
            if (side != null) nodes.add(side);
            if (main != null && side != null) nodes.add(grip);
            getChildren().setAll(nodes);
        }
        grip.setCursor(beside ? Cursor.H_RESIZE : Cursor.V_RESIZE);
        grip.getStyleClass().removeAll("beside", "below");
        grip.getStyleClass().add(beside ? "beside" : "below");
        requestLayout();
    }

    boolean shows(Node node) {
        return node != null && (node == main || node == side);
    }

    private double room() {
        return beside ? getWidth() : getHeight();
    }

    private double taken() {
        double room = room(), wished = Math.min(size, room * SHARE);
        return Math.round(Math.max(Math.min(SMALLEST, room / 2), needed > 0 ? Math.min(wished, room - needed) : wished));
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computeMinHeight(double width) {
        return 0;
    }

    @Override protected double computePrefWidth(double height) {
        return 700;
    }

    @Override protected double computePrefHeight(double width) {
        return 400;
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight();
        if (main == null || side == null) {
            Node only = main == null ? side : main;
            if (only != null) only.resizeRelocate(0, 0, width, height);
            return;
        }
        double taken = taken();
        if (beside) {
            main.resizeRelocate(0, 0, width - taken, height);
            side.resizeRelocate(width - taken, 0, taken, height);
            grip.resizeRelocate(width - taken - GRIP / 2, 0, GRIP, height);
        } else {
            main.resizeRelocate(0, 0, width, height - taken);
            side.resizeRelocate(0, height - taken, width, taken);
            grip.resizeRelocate(0, height - taken - GRIP / 2, width, GRIP);
        }
    }
}
