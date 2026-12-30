package demo.ui.fx.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * A switch as known from system settings: a short pill with a thumb that slides right when
 * on, with a quiet caption before it. One click toggles; the state is a property so a panel
 * can bind it to its persisted setting. Fits the header height of a window.
 */
public class ToggleSwitch extends HBox {
    private static final PseudoClass ON = PseudoClass.getPseudoClass("on");
    private final BooleanProperty selected = new SimpleBooleanProperty(this, "selected", false);
    private final StackPane track = new StackPane();
    private final Region thumb = new Region();
    private final Label caption = new Label();

    public ToggleSwitch(String text, String tooltip) {
        super(6);
        getStyleClass().add("toggle-switch");
        setAlignment(Pos.CENTER_LEFT);
        caption.setText(text);
        caption.getStyleClass().add("toggle-switch-caption");
        track.getStyleClass().add("toggle-switch-track");
        thumb.getStyleClass().add("toggle-switch-thumb");
        track.getChildren().add(thumb);
        StackPane.setAlignment(thumb, Pos.CENTER_LEFT);
        track.setMinSize(32, 16);
        track.setPrefSize(32, 16);
        track.setMaxSize(32, 16);
        thumb.setMinSize(12, 12);
        thumb.setPrefSize(12, 12);
        thumb.setMaxSize(12, 12);
        getChildren().addAll(caption, track);
        if (tooltip != null) Tooltip.install(this, new Tooltip(tooltip));
        setOnMouseClicked(event -> {
            selected.set(!selected.get());
            event.consume();
        });
        selected.addListener((observable, oldValue, on) -> render(on));
        render(false);
    }

    private void render(boolean on) {
        pseudoClassStateChanged(ON, on);
        StackPane.setAlignment(thumb, on ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
    }

    /** The caption, which names the switch. */
    public String text() {
        return caption.getText();
    }

    public BooleanProperty selectedProperty() {
        return selected;
    }

    public boolean isSelected() {
        return selected.get();
    }

    public void setSelected(boolean value) {
        selected.set(value);
    }
}
