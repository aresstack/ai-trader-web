package demo.ui.fx.ui;

import javafx.scene.Cursor;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.stage.Stage;

/**
 * Lets a window without the system's frame be resized at its edges and corners. The outermost pixels of the
 * window belong to its edges, whatever lies below them.
 */
public final class WindowEdges {
    private static final double MARGIN = 5;

    private final Stage stage;
    private final Region root;
    private final Runnable resized;
    private int horizontal;
    private int vertical;
    private boolean dragging;
    private double pressX;
    private double pressY;
    private double startX;
    private double startY;
    private double startWidth;
    private double startHeight;

    private WindowEdges(Stage stage, Region root, Runnable resized) {
        this.stage = stage;
        this.root = root;
        this.resized = resized;
    }

    /**
     * @param root    the region that fills the window
     * @param resized called when an edge is let go after the window got another size
     */
    public static void install(Stage stage, Region root, Runnable resized) {
        WindowEdges edges = new WindowEdges(stage, root, resized);
        root.addEventFilter(MouseEvent.MOUSE_MOVED, edges::moved);
        root.addEventFilter(MouseEvent.MOUSE_PRESSED, edges::pressed);
        root.addEventFilter(MouseEvent.MOUSE_DRAGGED, edges::dragged);
        root.addEventFilter(MouseEvent.MOUSE_RELEASED, edges::released);
    }

    private void locate(MouseEvent event) {
        double x = event.getSceneX();
        double y = event.getSceneY();
        horizontal = x < MARGIN ? -1 : x >= root.getWidth() - MARGIN ? 1 : 0;
        vertical = y < MARGIN ? -1 : y >= root.getHeight() - MARGIN ? 1 : 0;
    }

    private void moved(MouseEvent event) {
        locate(event);
        Cursor cursor = horizontal == 0 ? vertical == 0 ? null : Cursor.V_RESIZE
                : vertical == 0 ? Cursor.H_RESIZE
                : horizontal == vertical ? Cursor.NW_RESIZE : Cursor.NE_RESIZE;
        // The scene's cursor holds for everything below the edge that brings none of its own.
        if (root.getCursor() != cursor) root.setCursor(cursor);
    }

    private void pressed(MouseEvent event) {
        locate(event);
        dragging = event.isPrimaryButtonDown() && (horizontal != 0 || vertical != 0);
        if (!dragging) return;
        pressX = event.getScreenX();
        pressY = event.getScreenY();
        startX = stage.getX();
        startY = stage.getY();
        startWidth = stage.getWidth();
        startHeight = stage.getHeight();
        event.consume();
    }

    private void dragged(MouseEvent event) {
        if (!dragging) return;
        double width = horizontal == 0 ? startWidth
                : Math.max(stage.getMinWidth(), startWidth + horizontal * (event.getScreenX() - pressX));
        double height = vertical == 0 ? startHeight
                : Math.max(stage.getMinHeight(), startHeight + vertical * (event.getScreenY() - pressY));
        if (horizontal < 0) stage.setX(startX + startWidth - width);
        if (vertical < 0) stage.setY(startY + startHeight - height);
        // Always both: GTK forgets the new size when only one of them comes together with a new place.
        stage.setWidth(width);
        stage.setHeight(height);
        event.consume();
    }

    private void released(MouseEvent event) {
        if (!dragging) return;
        dragging = false;
        event.consume();
        if (stage.getWidth() != startWidth || stage.getHeight() != startHeight) resized.run();
    }
}
