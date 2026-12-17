package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;

/** Square icon-only toggle; selected state is shown through the theme's accent colour. */
public class ToggleIconButton extends ToggleButton {
    public ToggleIconButton(String iconPath, String tooltip) {
        this(iconPath, tooltip, null);
    }

    public ToggleIconButton(String iconPath, String tooltip, String shortcut) {
        getStyleClass().addAll("icon-button", "icon-toggle");
        setFocusTraversable(false);
        setMinSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        setPrefSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        setMaxSize(Ui.CONTROL_HEIGHT, Ui.CONTROL_HEIGHT);
        setIcon(iconPath);
        setTooltip(new Tooltip(Ui.tooltip(tooltip, shortcut)));
    }

    public final void setIcon(String path) {
        setGraphic(Icons.of(path, Ui.ICON_SIZE));
    }
}
