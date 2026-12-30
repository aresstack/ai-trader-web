package demo.ui.fx.ui;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.beans.value.WeakChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;

import java.util.function.Supplier;

/**
 * The title in a window's bar: the window's name and, in a window that shows an instrument, what says which one
 * before it, e.g. {@code SAP – Chart}. When the window gets narrow the name is cut; what stands before it, and
 * lets the user change the instrument, always stays whole. With a warrant in front the window may show the share
 * behind it; then that share follows the name, e.g. {@code DEMO01 – Nachrichten: Demo AG}.
 */
public final class WindowTitle extends HBox {
    /** What stands before the name and also knows what the window shows, where that is something else than it names. */
    public interface Lead {
        /** What the window shows, for a place behind its name; empty when it is what the lead names. */
        ObservableValue<String> subject();

        /** Why it shows that, for the tooltip of the name; empty for none. */
        ObservableValue<String> explanation();
    }

    /** Between the instrument and the name, also where a title is one text. */
    public static final String DASH = "–";

    /** Room for a letter and the dots; with less the name says nothing. */
    private static final double LEAST_NAME = 20;

    private final Label dash = new Label(DASH);
    private final Label name = new Label();
    private final StringProperty plain = new SimpleStringProperty("");
    private final Tooltip explanation = new Tooltip();
    private final ChangeListener<String> said = (observable, before, now) -> write();
    /** What stands in front outlives this bar when its window moves to another place. */
    private final WeakChangeListener<String> hearing = new WeakChangeListener<>(said);
    private Node lead;
    private Supplier<? extends Node> card = () -> null;
    private HoverIntent resting;

    public WindowTitle(String text) {
        super(4);
        getStyleClass().add("window-title");
        setAlignment(Pos.CENTER_LEFT);
        plain.addListener(said);
        plain.set(text);
        name.getStyleClass().add("title");
        name.setMinWidth(0);
        dash.getStyleClass().add("title");
        dash.setMinWidth(Region.USE_PREF_SIZE);
        getChildren().add(name);
    }

    /** The label with the window's name, without what stands before it. */
    public Label name() {
        return name;
    }

    /** The window's name. */
    public StringProperty nameProperty() {
        return plain;
    }

    /** What stands before the name, with a dash between the two; null for the name alone. */
    public void setLead(Node node) {
        if (lead instanceof Lead before) {
            before.subject().removeListener(hearing);
            before.explanation().removeListener(hearing);
        }
        lead = node;
        if (node instanceof Lead next) {
            next.subject().addListener(hearing);
            next.explanation().addListener(hearing);
        }
        if (node == null) getChildren().setAll(name);
        else getChildren().setAll(node, dash, name);
        write();
    }

    private void write() {
        name.setText(about(plain.get(), lead instanceof Lead known ? known.subject().getValue() : ""));
        String why = lead instanceof Lead known ? known.explanation().getValue() : "";
        explanation.setText(why);
        name.setTooltip(why == null || why.isEmpty() ? null : explanation);
    }

    public Node lead() {
        return lead;
    }

    /**
     * What opens below the window's name while the mouse rests on it, for what one wants to know now and then and
     * need not see all the time. It stays while the mouse is on it.
     *
     * @param content asked each time it opens; null for nothing to show
     */
    public void setCard(Supplier<? extends Node> content) {
        card = content;
        if (resting != null) return;
        Popup popup = new Popup();
        popup.setAutoHide(true);
        // The press that closes the card still does what it was meant for.
        popup.setConsumeAutoHidingEvents(false);
        StackPane frame = new StackPane();
        frame.getStyleClass().add("instrument-card");
        popup.getContent().add(frame);
        resting = new HoverIntent(() -> {
            Node shown = card.get();
            if (shown == null || name.getScene() == null || name.getScene().getWindow() == null) return;
            frame.getChildren().setAll(shown);
            CardPlace.show(popup, name);
        }, popup::hide).opens(name).keeps(frame);
        // A press moves the window or brings it to the front; the card would lie over it.
        name.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> resting.shut());
        popup.setOnHidden(event -> resting.shut());
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        boolean readable = lead == null || name.getWidth() >= Math.min(LEAST_NAME, name.prefWidth(-1));
        dash.setVisible(readable);
        name.setVisible(readable);
    }

    /** The name of a window together with what it shows, e.g. {@code Nachrichten: Demo AG}. */
    public static String about(String name, String subject) {
        return subject == null || subject.isBlank() ? name : name + ": " + subject;
    }

    /** A whole title as one text, for places that show no controls: the task bar, a window of the system. */
    public static String text(String instrument, String name) {
        return instrument == null || instrument.isBlank() ? name : instrument + " " + DASH + " " + name;
    }
}
