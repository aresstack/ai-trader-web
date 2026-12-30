package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;

/** Square icon-only button; the tooltip carries the label and the shortcut. */
public class IconButton extends Button {
    /** Edge length of a toolbar-sized button and of its icon. */
    public static final double LARGE = 28, LARGE_ICON = 18;
    /** The same of one that stands before a name, e.g. that of a tab. */
    public static final double SMALL = 18, SMALL_ICON = 12;

    private String iconPath;
    private double iconSize = Ui.ICON_SIZE;

    public IconButton(String iconPath, String tooltip) {
        this(iconPath, tooltip, null);
    }

    public IconButton(String iconPath, String tooltip, String shortcut) {
        getStyleClass().add("icon-button");
        setFocusTraversable(false);
        setMinSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        setPrefSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        setMaxSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        setIcon(iconPath);
        setTooltip(new Tooltip(Ui.tooltip(tooltip, shortcut)));
    }

    public final void setIcon(String path) {
        iconPath = path;
        setGraphic(Icons.of(path, iconSize));
    }

    /** Toolbar size: a larger button with a larger icon, for a row that is higher than a compact toolbar. */
    public final IconButton enlarge() {
        if (!getStyleClass().contains("icon-button-large")) getStyleClass().add("icon-button-large");
        return size(LARGE, LARGE_ICON);
    }

    /** Small enough to stand before a name. */
    public final IconButton reduce() {
        return size(SMALL, SMALL_ICON);
    }

    private IconButton size(double edge, double icon) {
        setMinSize(edge, edge);
        setPrefSize(edge, edge);
        setMaxSize(edge, edge);
        iconSize = icon;
        setIcon(iconPath);
        return this;
    }

    public final String icon() {
        return iconPath;
    }

    public final void setTooltipText(String text) {
        getTooltip().setText(text);
    }
}
