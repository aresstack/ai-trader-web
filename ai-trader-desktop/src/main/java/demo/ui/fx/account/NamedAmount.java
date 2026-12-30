package demo.ui.fx.account;

import demo.ui.fx.ui.StyleSwitch;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** One figure of an account under its name, e.g. "Guthaben" above "1.000,00 €". It is never cut. */
public final class NamedAmount extends VBox {
    private final Label value = new Label("–");
    private final Tooltip tooltip = new Tooltip();
    private final String explanation;
    private final Label caption;

    /** @param id of the label that holds the figure */
    public NamedAmount(String name, String id, String explanation) {
        this.explanation = explanation;
        caption = new Label(name);
        caption.getStyleClass().add("caption");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        value.setId(id);
        value.getStyleClass().add("practice-figure");
        value.setMinWidth(Region.USE_PREF_SIZE);
        getChildren().setAll(caption, value);
        managedProperty().bind(visibleProperty());
        tooltip.setText(explanation);
        if (!explanation.isBlank()) Tooltip.install(this, tooltip);
    }

    /** A figure that is neither good nor bad. */
    public void show(String text) {
        show(text, 0);
    }

    /** @param sign green above zero, red below: only for what the prices made of the money */
    public void show(String text, int sign) {
        if (!text.equals(value.getText())) value.setText(text);
        StyleSwitch.move(value, sign);
    }

    /** What there is to know about the figure right now, below what it means. */
    public void note(String text) {
        tooltip.setText(text == null || text.isBlank() ? explanation : explanation.isBlank() ? text : explanation + "\n" + text);
        if (!tooltip.getText().isBlank()) Tooltip.install(this, tooltip);
    }

    /** Another name, e.g. "Freitag" instead of "Heute" while no exchange has opened. */
    public void name(String name) {
        if (!name.equals(caption.getText())) caption.setText(name);
    }

    /** The figure larger than those around it. */
    public NamedAmount large() {
        value.getStyleClass().add("practice-total");
        return this;
    }
}
