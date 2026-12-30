package demo.ui.fx.ui;

import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/**
 * The title in a window's bar: the window's name and before it what the window shows, e.g. {@code SAP – Chart}.
 * When the window gets narrow the name is cut and then left out; what stands before it, and lets the user change
 * what is shown, keeps its room as long as there is any.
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

    /**
     * What stands before the name, with a dash between the two unless it names nothing at the moment
     * ({@link TitleLead}); null for the name alone.
     */
    public void setLead(Node node) {
        lead = node;
        dash.managedProperty().unbind();
        if (node instanceof TitleLead part) dash.managedProperty().bind(part.naming());
        else dash.setManaged(true);
        if (node == null) getChildren().setAll(name);
        else getChildren().setAll(node, dash, name);
    }

    public Node lead() {
        return lead;
    }

    @Override protected void layoutChildren() {
        if (lead == null) {
            super.layoutChildren();
            return;
        }
        double x = snappedLeftInset(), y = snappedTopInset(), gap = snapSpaceX(getSpacing());
        double end = getWidth() - snappedRightInset(), height = getHeight() - y - snappedBottomInset();
        // The name gives way first, down to nothing; only then what stands before it.
        double first = Math.max(snapSizeX(lead.minWidth(-1)), Math.min(snapSizeX(lead.prefWidth(-1)), end - x));
        layoutInArea(lead, x, y, first, height, -1, HPos.LEFT, VPos.CENTER);
        x += first + gap;
        double line = dash.isManaged() ? snapSizeX(dash.prefWidth(-1)) : 0;
        double rest = end - x - (line > 0 ? line + gap : 0);
        boolean readable = rest >= Math.min(LEAST_NAME, name.prefWidth(-1));
        dash.setVisible(readable && line > 0);
        name.setVisible(readable);
        if (!readable) return;
        if (line > 0) {
            layoutInArea(dash, x, y, line, height, -1, HPos.LEFT, VPos.CENTER);
            x += line + gap;
        }
        layoutInArea(name, x, y, rest, height, -1, HPos.LEFT, VPos.CENTER);
    }

    /** A whole title as one text, for places that show no controls: the task bar, a window of the system. */
    public static String text(String instrument, String name) {
        return instrument == null || instrument.isBlank() ? name : instrument + " " + DASH + " " + name;
    }
}
