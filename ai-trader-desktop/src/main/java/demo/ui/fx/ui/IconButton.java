package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;

/** Square icon-only button; the tooltip carries the label and the shortcut. */
public class IconButton extends Button {
    private String iconPath;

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
        setGraphic(Icons.of(path, Ui.ICON_SIZE));
    }

    public final String icon() {
        return iconPath;
    }

    public final void setTooltipText(String text) {
        getTooltip().setText(text);
    }
}
