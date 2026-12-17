package demo.ui.fx.shell;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * Resizable side column with an optional rail and a header; can be hidden entirely.
 *
 * <p>Width changes are reported so the shell can persist them with the workspace.
 */
public final class SidebarPane extends BorderPane {
    private final BooleanProperty shown = new SimpleBooleanProperty(true);
    private final Label heading = new Label();
    private final HBox headerActions = new HBox(4);
    private double lastWidth;

    public SidebarPane(String title, boolean right, Runnable onHide) {
        getStyleClass().addAll("sidebar", right ? "right" : "left");
        heading.setText(title);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button hide = new Button(right ? "⟩" : "⟨");
        hide.getStyleClass().add("icon-button");
        hide.setTooltip(new Tooltip("Leiste ausblenden"));
        hide.setFocusTraversable(false);
        hide.setOnAction(event -> onHide.run());
        HBox header = new HBox(6, heading, spacer, headerActions, hide);
        header.getStyleClass().add("sidebar-header");
        header.setAlignment(Pos.CENTER_LEFT);
        setTop(header);
        setMinWidth(180);
        managedProperty().bind(shown);
        visibleProperty().bind(shown);
    }

    public void setHeading(String text) {
        heading.setText(text);
    }

    public void setHeaderActions(Node... nodes) {
        headerActions.getChildren().setAll(nodes);
    }

    public void setRail(Node rail) {
        setLeft(rail);
    }

    public void setContent(Node content) {
        setCenter(content);
    }

    public BooleanProperty shownProperty() {
        return shown;
    }

    /** Remember the last layout width so the shell can store it even while hidden. */
    public double rememberedWidth() {
        if (isVisible() && getWidth() > 0) lastWidth = getWidth();
        return lastWidth;
    }

    public void setRememberedWidth(double width) {
        lastWidth = width;
    }
}
