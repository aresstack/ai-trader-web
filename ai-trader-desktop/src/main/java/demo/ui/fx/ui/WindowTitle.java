package demo.ui.fx.ui;

import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.beans.value.WeakChangeListener;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;

import java.util.function.Supplier;

/**
 * The title in a window's bar: the window's name and before it what the window shows, e.g. {@code SAP – Chart} or
 * {@code Japan – Marktübersicht}. When the window gets narrow the name is cut; what stands before it, and lets the
 * user change what is shown, keeps its room as long as there is any. With a warrant in front the window may show the share
 * behind it; then that share follows the name, e.g. {@code DEMO01 – Nachrichten: Demo AG}, and is cut first.
 */
public final class WindowTitle extends Region {
    /** What stands before the name and also knows what the window shows, where that is something else than it names. */
    public interface Lead {
        /** What the window shows, for a place behind its name; empty when it is what the lead names. */
        ObservableValue<String> subject();

        /** Why it shows that, for the tooltip of the name; empty for none. */
        ObservableValue<String> explanation();

        /** Whether the lead names something now; only then a dash sets it apart from the window's name. */
        default ObservableValue<Boolean> naming() {
            return ALWAYS;
        }

        ObservableValue<Boolean> ALWAYS = new ReadOnlyBooleanWrapper(true).getReadOnlyProperty();
    }

    /** Between the instrument and the name, also where a title is one text. */
    public static final String DASH = "–";

    private static final double GAP = 4;
    /** Room for enough letters to know the name by; with less it says nothing and goes with its dash. */
    private static final double LEAST_NAME = 40;

    private final Label dash = new Label(DASH);
    private final Label name = new Label();
    private final StringProperty plain = new SimpleStringProperty("");
    private final Tooltip explanation = new Tooltip();
    private final ChangeListener<String> said = (observable, before, now) -> write();
    /** What stands in front outlives this bar when its window moves to another place. */
    private final WeakChangeListener<String> hearing = new WeakChangeListener<>(said);
    private final ChangeListener<Boolean> named = (observable, before, now) -> requestLayout();
    private final WeakChangeListener<Boolean> naming = new WeakChangeListener<>(named);
    private Node lead;
    private Supplier<? extends Node> card = () -> null;
    private HoverIntent resting;

    public WindowTitle(String text) {
        getStyleClass().add("window-title");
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

    /** What stands before the name, with a dash between the two unless it names nothing now; null for the name alone. */
    public void setLead(Node node) {
        if (lead instanceof Lead before) {
            before.subject().removeListener(hearing);
            before.explanation().removeListener(hearing);
            before.naming().removeListener(naming);
        }
        lead = node;
        if (node instanceof Lead next) {
            next.subject().addListener(hearing);
            next.explanation().addListener(hearing);
            next.naming().addListener(naming);
        }
        if (node == null) getChildren().setAll(name);
        else getChildren().setAll(node, dash, name);
        write();
    }

    private void write() {
        name.setText(about(plain.get(), subject()));
        String why = lead instanceof Lead known ? known.explanation().getValue() : "";
        explanation.setText(why);
        name.setTooltip(why == null || why.isEmpty() ? null : explanation);
    }

    private String subject() {
        return lead instanceof Lead known ? known.subject().getValue() : "";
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

    /** The room for what stands before the name, and how little it can do with: a search field there gets narrower. */
    double leadWidth() {
        return lead == null ? 0 : snapSizeX(lead.prefWidth(-1));
    }

    double leastLeadWidth() {
        return lead == null ? 0 : snapSizeX(lead.minWidth(-1));
    }

    /** The room for the name with all that follows it, and with the dash before it. */
    double nameWidth() {
        return beforeName() + snapSizeX(name.prefWidth(-1));
    }

    /** The room for the window's name alone, where what it shows behind the name is cut to its dots. */
    double plainNameWidth() {
        String subject = subject();
        if (subject == null || subject.isBlank()) return nameWidth();
        return Math.min(nameWidth(), beforeName() + snapSizeX(TextWidths.of(about(plain.get(), "..."), name.getFont())) + 1);
    }

    /** With less room than this the name says nothing. */
    double leastNameWidth() {
        return beforeName() + Math.min(LEAST_NAME, snapSizeX(name.prefWidth(-1)));
    }

    private double beforeName() {
        return lead == null ? 0 : names() ? GAP + snapSizeX(dash.prefWidth(-1)) + GAP : GAP;
    }

    private boolean names() {
        return !(lead instanceof Lead known) || known.naming().getValue();
    }

    @Override protected double computePrefWidth(double height) {
        return leadWidth() + nameWidth();
    }

    @Override protected double computeMinWidth(double height) {
        return 0;
    }

    @Override protected double computePrefHeight(double width) {
        return Math.max(name.prefHeight(-1), lead == null ? 0 : lead.prefHeight(-1));
    }

    @Override protected void layoutChildren() {
        double height = getHeight(), x = 0;
        if (lead != null) {
            x = Math.min(leadWidth(), getWidth());
            layoutInArea(lead, 0, 0, x, height, 0, HPos.LEFT, VPos.CENTER);
        }
        double before = beforeName(), room = getWidth() - x - before, wanted = snapSizeX(name.prefWidth(-1));
        boolean readable = lead == null || room + 0.5 >= Math.min(LEAST_NAME, wanted);
        boolean apart = lead != null && names();
        dash.setVisible(readable && apart);
        name.setVisible(readable);
        if (!readable) return;
        if (apart) layoutInArea(dash, x + GAP, 0, before - 2 * GAP, height, 0, HPos.LEFT, VPos.CENTER);
        layoutInArea(name, x + before, 0, Math.max(0, Math.min(room, wanted)), height, 0, HPos.LEFT, VPos.CENTER);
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
