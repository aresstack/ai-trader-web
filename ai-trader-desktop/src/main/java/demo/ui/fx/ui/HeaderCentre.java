package demo.ui.fx.ui;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

/**
 * Puts a node of a panel into the middle of its window's title bar, in a side window as well as in a window of
 * the centre. The node may be higher than the bar; it then hangs out below it, over the upper edge of the
 * content, and the panel keeps that strip of its content free.
 * <p>
 * What gives way when the window gets narrow, in this order: the panel's own buttons beside the window buttons
 * disappear (the panel offers the same in its options menu), then the node leaves the exact middle, then the
 * title is cut. The node, what stands directly beside the title and the window buttons always stay. The node takes the mouse only where it draws
 * something, so the bar around it still moves the window.
 */
public final class HeaderCentre {
    private static final double GAP = 8;
    /** The room a title is granted when deciding whether the panel's buttons still fit. */
    private static final double TITLE_ROOM = 96;

    private HeaderCentre() {
    }

    /**
     * @param bar            the title bar; its first child is the title
     * @param beside         what stands directly after the title and stays with it, e.g. the panel's main
     *                       action; may be null or empty
     * @param panelControls  the panel's own buttons in the bar, hidden when there is no room; may be null
     * @param windowControls the window buttons at the right end of the bar
     */
    public static void install(Pane bar, Label title, Node beside, Node centre, Node panelControls, Node windowControls) {
        if (centre.getParent() instanceof Pane old) old.getChildren().remove(centre);
        centre.setManaged(false);
        bar.getChildren().add(centre);
        // The bar lies above the content, so what hangs out of it is not painted over.
        bar.setViewOrder(-1);
        title.setMinWidth(0);
        Runnable place = () -> place(bar, title, beside, centre, panelControls, windowControls);
        // After every layout of the bar: its width, the title or the buttons may have changed. Placing changes
        // nothing when nothing changed, so this comes to rest after one more pass.
        bar.needsLayoutProperty().addListener((observable, before, needed) -> {
            if (!needed) place.run();
        });
        place.run();
    }

    private static void place(Pane bar, Label title, Node beside, Node centre, Node panelControls, Node windowControls) {
        if (centre.getParent() != bar) return; // the node moved on to another window
        double width = bar.getWidth();
        double nodeWidth = centre.prefWidth(-1);
        double titleX = bar.snappedLeftInset();
        double titleWidth = title.prefWidth(-1);
        double besideWidth = beside == null ? 0 : beside.prefWidth(-1);
        if (besideWidth > 0) besideWidth += GAP / 2;
        double windowWidth = windowControls.prefWidth(-1) + bar.snappedRightInset();
        double panelWidth = panelControls == null ? 0 : panelControls.prefWidth(-1) + GAP;
        // Measured with a fixed room for the title, so the buttons do not come and go with the length of a name.
        boolean room = titleX + TITLE_ROOM + besideWidth + GAP + nodeWidth + GAP + panelWidth + windowWidth <= width;
        if (panelControls != null) {
            panelControls.setManaged(room);
            panelControls.setVisible(room);
        }
        double rightStart = width - windowWidth - (room ? panelWidth : 0);
        double x = (width - nodeWidth) / 2;
        x = Math.max(x, titleX + titleWidth + besideWidth + GAP);
        x = Math.max(0, Math.min(x, rightStart - GAP - nodeWidth));
        title.setMaxWidth(Math.max(0, x - GAP - titleX - besideWidth));
        double nodeHeight = centre.prefHeight(-1);
        // In the bar's middle when it fits; a higher node starts at the bar's upper edge and hangs out below.
        double y = Math.max(1, Math.floor((bar.getHeight() - nodeHeight) / 2));
        centre.resizeRelocate(Math.round(x), y, nodeWidth, nodeHeight);
    }

    /** A thin line that sets the panel's own buttons apart from the window buttons. */
    public static Region separator() {
        Region line = new Region();
        line.getStyleClass().add("header-separator");
        line.setMinSize(1, 14);
        line.setPrefSize(1, 14);
        line.setMaxSize(1, 14);
        return line;
    }
}
