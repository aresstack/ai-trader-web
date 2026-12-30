package demo.ui.fx.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/**
 * The title in a window's bar: the window's name and, in a window that shows an instrument, what says which one
 * before it, e.g. {@code SAP – Chart}. When the window gets narrow the name is cut; what stands before it, and
 * lets the user change the instrument, always stays whole.
 */
public final class WindowTitle extends HBox {
    /** Between the instrument and the name, also where a title is one text. */
    public static final String DASH = "–";

    /** Room for a letter and the dots; with less the name says nothing. */
    private static final double LEAST_NAME = 20;

    private final Label dash = new Label(DASH);
    private final Label name = new Label();
    private Node lead;

    public WindowTitle(String text) {
        super(4);
        getStyleClass().add("window-title");
        setAlignment(Pos.CENTER_LEFT);
        name.setText(text);
        name.getStyleClass().add("title");
        name.setMinWidth(0);
        dash.getStyleClass().add("title");
        dash.setMinWidth(Region.USE_PREF_SIZE);
        getChildren().add(name);
    }

    /** The label with the window's name alone. */
    public Label name() {
        return name;
    }

    /** What stands before the name, with a dash between the two; null for the name alone. */
    public void setLead(Node node) {
        lead = node;
        if (node == null) getChildren().setAll(name);
        else getChildren().setAll(node, dash, name);
    }

    public Node lead() {
        return lead;
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        boolean readable = lead == null || name.getWidth() >= Math.min(LEAST_NAME, name.prefWidth(-1));
        dash.setVisible(readable);
        name.setVisible(readable);
    }

    /** A whole title as one text, for places that show no controls: the task bar, a window of the system. */
    public static String text(String instrument, String name) {
        return instrument == null || instrument.isBlank() ? name : instrument + " " + DASH + " " + name;
    }
}
