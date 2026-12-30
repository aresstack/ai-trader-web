package demo.ui.fx.ui;

import javafx.scene.layout.Region;

/**
 * Layout tokens shared by every panel, tool window and toolbar. The same values are repeated
 * as literals in {@code aitrader.css} because JavaFX CSS cannot look up numeric variables.
 */
public final class Ui {
    /** Height of panel and tool-window headers. */
    public static final double HEADER_HEIGHT = 26;
    /** Height of a toolbar row inside a panel. */
    public static final double TOOLBAR_HEIGHT = 30;
    /** Height of every compact control: buttons, combos, fields. */
    public static final double CONTROL_HEIGHT = 24;
    /** Edge length of toolbar icons. */
    public static final double ICON_SIZE = 13;
    /** Horizontal gap between toolbar controls. */
    public static final double GAP = 6;
    /** Inner padding of toolbars and content areas. */
    public static final double PADDING = 6;

    private Ui() {
    }

    /** Tooltip text with an optional keyboard shortcut appended in the common form. */
    public static String tooltip(String text, String shortcut) {
        return shortcut == null || shortcut.isBlank() ? text : text + "  (" + shortcut + ")";
    }

    /** The same text for a label that wraps: a number stays on one line with the unit behind it, e.g. "90,00 €" or "5 %". */
    public static String unitsKept(String text) {
        return text.replaceAll("(?<=\\d) (?=\\p{Sc}|%|Pkt|PKT)", "\u00a0");
    }

    /**
     * Open a popup under its button, right edges aligned, so it drops down like a menu. Only where
     * the screen has no room below does it open above the button instead.
     */
    public static void showUnder(javafx.stage.PopupWindow popup, javafx.scene.Node anchor, double width, double height) {
        javafx.geometry.Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getScreensForRectangle(
                bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight()).stream().findFirst()
                .orElse(javafx.stage.Screen.getPrimary()).getVisualBounds();
        double x = Math.max(screen.getMinX(), bounds.getMaxX() - width);
        boolean below = bounds.getMaxY() + 4 + height <= screen.getMaxY() || bounds.getMinY() - height - 4 < screen.getMinY();
        popup.show(anchor, x, below ? bounds.getMaxY() + 4 : bounds.getMinY() - height - 4);
    }

    /** Whether somebody could look at it: neither it nor anything around it is hidden, as another perspective or a minimized window is. */
    public static boolean inSight(javafx.scene.Node node) {
        for (javafx.scene.Node step = node; step != null; step = step.getParent()) if (!step.isVisible()) return false;
        return node.getScene() != null && node.getScene().getWindow() != null && node.getScene().getWindow().isShowing();
    }

    /**
     * Keep a toolbar row inside the window: whatever does not fit is cut at the row's edge instead
     * of widening the whole content beyond its frame.
     */
    public static void clipToBounds(Region region) {
        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle();
        clip.widthProperty().bind(region.widthProperty());
        clip.heightProperty().bind(region.heightProperty());
        region.setClip(clip);
    }
}
