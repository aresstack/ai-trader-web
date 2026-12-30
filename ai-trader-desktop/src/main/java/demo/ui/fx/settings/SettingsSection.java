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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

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

    /**
     * One thing on the card that is set or pressed, for whoever explains the settings, see {@link SettingsGuide}.
     *
     * @param name     what it is called, as the user reads it
     * @param help     what the program explains about it; may be empty
     * @param node     where it stands, the whole row
     * @param controls what it is set with, from left to right, with the texts between them
     * @param state    how it stands, where that is the program's own word and no setting; usually empty
     */
    record Entry(String name, String help, Node node, List<Node> controls, String state) {
    }

    /** Something over the whole width that is no ordinary row and says itself what it is. */
    interface Described {
        Entry entry();
    }

    private final String title;
    private final HBox heading;
    private final VBox rows = new VBox();
    private final VBox card;
    /** Asked each time, because a name may change with what was chosen elsewhere. */
    private final List<Supplier<Entry>> entries = new ArrayList<>();
    private String help = "";

    SettingsSection(String title) {
        this.title = title;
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

    String title() {
        return title;
    }

    /** What the sign beside the heading explains; empty without one. */
    String help() {
        return help;
    }

    /** What can be set here, from top to bottom. What the user keeps in lists is not among it, see {@link #line}. */
    List<Entry> entries() {
        return entries.stream().map(Supplier::get).toList();
    }

    /** Explains the whole card, behind an info sign beside its heading. */
    public SettingsSection help(String text) {
        help = text;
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
        List<Node> set = new ArrayList<>(List.of(controls));
        // A name that is a switch itself comes first: whether it is on, then its details.
        if (name instanceof CheckBox) set.addFirst(name);
        record(name, help, row, set);
        return wide(row);
    }

    /** A check box over the whole width, its explanation behind the sign after it. */
    public SettingsSection check(CheckBox box, String help) {
        HBox row = new HBox(6, wrapping(box));
        if (help != null) row.getChildren().add(new InfoSign(help));
        row.setAlignment(Pos.CENTER_LEFT);
        record(box, help, row, List.of(box));
        return wide(row);
    }

    /** One of many settings of the same kind, e.g. a key: written like the entries of a list, but it is always there. */
    public SettingsSection entry(Labeled name, Node... controls) {
        line(name, controls);
        record(name, null, rows.getChildren().getLast(), List.of(controls));
        return this;
    }

    private void record(Labeled name, String help, Node node, List<Node> controls) {
        List<Node> set = List.copyOf(controls);
        entries.add(() -> new Entry(name.getText(), help != null ? help : name.getTooltip() == null ? "" : name.getTooltip().getText(), node, set, ""));
    }

    /** One entry of a list of the user's own: its text takes the room, its controls stand at the right edge. */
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
        for (Node button : buttons) if (button instanceof Labeled named) record(named, null, button, List.of(button));
        return wide(flow(buttons));
    }

    /** Anything that needs the whole width. */
    public SettingsSection wide(Node node) {
        if (node instanceof Described described) entries.add(described::entry);
        rows.getChildren().add(node);
        return this;
    }

    /** Takes all rows out, for a list that is filled anew. */
    public SettingsSection clear() {
        entries.clear();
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
