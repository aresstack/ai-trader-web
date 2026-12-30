package demo.ui.fx.settings;

import demo.ui.fx.ui.InfoSign;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * One card of a settings page: a heading and its rows. The kinds of rows are fixed here, so that labels and
 * controls stand in the same place on every page: {@link #row} with the label on the left and its controls
 * beside it, {@link #check} for something switched on or off, {@link #choice} for a switch with a detail beside
 * it, {@link #line} for one entry of a list with its controls at the right edge. Explanations are never written
 * out; they open from the info sign.
 */
public final class SettingsSection {
    /** Width of the label column, the same on every page. */
    static final double LABEL_WIDTH = 200;
    private static final double GAP = 8;

    private final HBox heading;
    private final VBox rows = new VBox();
    private final VBox card;

    SettingsSection(String title) {
        Label name = wrapping(new Label(title));
        name.getStyleClass().add("settings-heading");
        heading = new HBox(6, name);
        heading.setAlignment(Pos.CENTER_LEFT);
        rows.getStyleClass().add("settings-rows");
        card = new VBox(heading, rows);
        card.getStyleClass().add("settings-card");
        card.setMinWidth(0);
    }

    Region card() {
        return card;
    }

    /** Explains the whole card, behind an info sign beside its heading. */
    public SettingsSection help(String text) {
        heading.getChildren().add(new InfoSign(text));
        return this;
    }

    /** A label and its controls, texts between the controls as plain labels. */
    public SettingsSection row(String label, Node... controls) {
        return row(label, null, controls);
    }

    /** A label with an explanation, and its controls. */
    public SettingsSection row(String label, String help, Node... controls) {
        Label name = new Label(label);
        if (controls.length > 0) name.setLabelFor(controls[0]);
        return columns(name, help, controls);
    }

    /** A row whose label is itself a switch, for something that is chosen and has a detail to set. */
    public SettingsSection choice(CheckBox box, Node... details) {
        return columns(box, null, details);
    }

    private SettingsSection columns(Labeled name, String help, Node... controls) {
        HBox caption = new HBox(6, wrapping(name));
        caption.setAlignment(Pos.CENTER_LEFT);
        if (help != null) caption.getChildren().add(new InfoSign(help));
        caption.setMinWidth(LABEL_WIDTH);
        caption.setPrefWidth(LABEL_WIDTH);
        caption.setMaxWidth(LABEL_WIDTH);
        Region field = controls.length == 1 && controls[0] instanceof Region single ? shrinking(single) : flow(controls);
        HBox.setHgrow(field, Priority.ALWAYS);
        HBox row = new HBox(GAP, caption, field);
        row.setAlignment(Pos.CENTER_LEFT);
        return wide(row);
    }

    /** A check box over the whole width, its explanation behind the sign after it. */
    public SettingsSection check(CheckBox box, String help) {
        HBox row = new HBox(6, wrapping(box));
        if (help != null) row.getChildren().add(new InfoSign(help));
        row.setAlignment(Pos.CENTER_LEFT);
        return wide(row);
    }

    /** One entry of a list: its text takes the room, its controls stand at the right edge. */
    public SettingsSection line(Labeled text, Node... controls) {
        wrapping(text).setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(GAP, text);
        row.getChildren().addAll(controls);
        for (Node control : controls) {
            if (control instanceof Region region) region.setMinWidth(Region.USE_PREF_SIZE);
        }
        row.setAlignment(Pos.CENTER_LEFT);
        return wide(row);
    }

    /** Buttons side by side, below each other where the window is narrow. */
    public SettingsSection buttons(Node... buttons) {
        return wide(flow(buttons));
    }

    /** Anything that needs the whole width. */
    public SettingsSection wide(Node node) {
        rows.getChildren().add(node);
        return this;
    }

    /** Takes all rows out, for a list that is filled anew. */
    public SettingsSection clear() {
        rows.getChildren().clear();
        return this;
    }

    private static FlowPane flow(Node... controls) {
        FlowPane flow = new FlowPane(GAP, 6, controls);
        flow.setAlignment(Pos.CENTER_LEFT);
        flow.setMinWidth(0);
        return flow;
    }

    /** A long text gets more lines instead of an ellipsis. */
    private static <T extends Labeled> T wrapping(T text) {
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMinHeight(Region.USE_PREF_SIZE);
        return text;
    }

    /** A choice with long entries becomes narrower with the window instead of being cut off, a text gets more lines. */
    private static Region shrinking(Region control) {
        if (control instanceof ComboBoxBase<?>) control.setMinWidth(80);
        return control instanceof Label text ? wrapping(text) : control;
    }
}
