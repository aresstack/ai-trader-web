package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.briefing.BriefingText;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/** The small building blocks of the pages about a security, so that they all look and answer alike. */
public final class Bits {
    private Bits() {
    }

    public static Label text(String text, String... styles) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styles);
        return label;
    }

    /** A text that takes as many lines as it needs. */
    public static Label wrapped(String text, String... styles) {
        Label label = text(text, styles);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    /** A number or a short word that is never cut. */
    public static Label whole(String text, String... styles) {
        Label label = text(text, styles);
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    /** A move with its sign, in the colour of its direction; a dash when it is not known. */
    public static Label move(Double percent) {
        Label label = whole("", "figure");
        move(label, percent);
        return label;
    }

    public static void move(Label label, Double percent) {
        label.setText(percent == null ? "–" : BriefingText.signed(percent));
        boolean moved = percent != null && Math.abs(percent) >= 0.05;
        StyleSwitch.move(label, moved ? percent : 0);
    }

    public static HBox line(double gap, Node... nodes) {
        HBox line = new HBox(gap, nodes);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    /** Takes the room that is left in a line. */
    public static Region space() {
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    public static <N extends Node> N wide(N node) {
        HBox.setHgrow(node, Priority.ALWAYS);
        if (node instanceof Region region) region.setMaxWidth(Double.MAX_VALUE);
        return node;
    }

    /** A small symbol in front of a line. */
    public static StackPane symbol(String icon) {
        StackPane box = new StackPane(Icons.of(icon, 13));
        box.getStyleClass().add("symbol");
        box.setMinSize(16, 16);
        box.setMaxSize(16, 16);
        return box;
    }

    /** Makes a line answer a click like a button. */
    public static <N extends Node> N click(N node, Runnable run) {
        node.getStyleClass().add("clickable");
        node.setAccessibleRole(AccessibleRole.BUTTON);
        node.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
            run.run();
            event.consume();
        });
        return node;
    }

    public static <N extends Node> N tip(N node, String text) {
        if (text == null || text.isBlank()) return node;
        Tooltip.install(node, Card.tip(text));
        return node;
    }

    /** A tooltip that wraps longer explanations. */
    public static Tooltip tooltip(String text) {
        return Card.tip(text);
    }

    /** Shows a part or takes it away together with its place. */
    public static void show(Node node, boolean visible) {
        Card.show(node, visible);
    }

    public static String capital(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(java.util.Locale.GERMAN) + text.substring(1);
    }

    public static String small(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toLowerCase(java.util.Locale.GERMAN) + text.substring(1);
    }
}
