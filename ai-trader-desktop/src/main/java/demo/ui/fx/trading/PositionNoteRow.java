package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * One word about a position: a sign, a few bold words, the sentence below and, where something helps, its button. The
 * button stands beside the bold words; where there is no room for both it stands below the sentence.
 */
final class PositionNoteRow extends Region {
    /** What the button of a note does, and what stands in its way. */
    interface Help {
        void run(PositionNote note);

        /** Why it cannot be done at the moment; empty when it can. */
        String gap(PositionNote note);

        /** What a click does, for the tooltip. */
        String meaning(PositionNote note);
    }

    private static final double GAP = 8, LINE = 1, BELOW = 4;
    private static final String ACT = "position-act", LOOK = "position-look", CALM = "position-calm", HINT = "position-hint";

    private final Help help;
    private final StackPane sign = new StackPane();
    private final Label title = new Label();
    private final Label text = new Label();
    private final Button button = new Button();
    private final StackPane holder = new StackPane(button);
    private final HBox head = new HBox(6, sign, title);
    private final Tooltip tip = PlanPriceField.tip(" .");
    private Urgency shown;
    private PositionNote offered;

    PositionNoteRow(Help help) {
        this.help = help;
        getStyleClass().add("position-note");
        title.getStyleClass().add("position-note-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        text.getStyleClass().add("position-note-text");
        text.setWrapText(true);
        text.setMinHeight(Region.USE_PREF_SIZE);
        button.getStyleClass().add("position-help");
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> {
            if (offered != null) help.run(offered);
        });
        // A disabled button shows no tooltip itself.
        Tooltip.install(holder, tip);
        head.setAlignment(Pos.CENTER_LEFT);
        title.setMinWidth(0);
        getChildren().addAll(head, text, holder);
    }

    // ── Where its parts stand ───────────────────────────────────

    /** Whether the button fits beside the bold words. */
    private boolean beside(double width) {
        return holder.isManaged() && Math.ceil(head.prefWidth(-1)) + GAP + holder.prefWidth(-1) <= width;
    }

    @Override public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override protected double computeMinWidth(double height) {
        return snappedLeftInset() + snappedRightInset() + (holder.isManaged() ? holder.prefWidth(-1) : 0);
    }

    @Override protected double computePrefWidth(double height) {
        double first = head.prefWidth(-1) + (holder.isManaged() ? GAP + holder.prefWidth(-1) : 0);
        return snappedLeftInset() + snappedRightInset() + Math.max(first, text.isManaged() ? text.prefWidth(-1) : 0);
    }

    @Override protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override protected double computePrefHeight(double width) {
        double inside = (width < 0 ? prefWidth(-1) : width) - snappedLeftInset() - snappedRightInset();
        boolean beside = beside(inside);
        double high = beside ? Math.max(head.prefHeight(inside - GAP - holder.prefWidth(-1)), holder.prefHeight(-1)) : head.prefHeight(inside);
        if (text.isManaged()) high += LINE + text.prefHeight(inside);
        if (holder.isManaged() && !beside) high += BELOW + holder.prefHeight(-1);
        return snappedTopInset() + snapSizeY(high) + snappedBottomInset();
    }

    @Override protected void layoutChildren() {
        double left = snappedLeftInset(), y = snappedTopInset(), inside = getWidth() - left - snappedRightInset();
        boolean beside = beside(inside);
        double button = holder.isManaged() ? holder.prefWidth(-1) : 0, buttonHigh = holder.isManaged() ? holder.prefHeight(-1) : 0;
        double words = beside ? inside - GAP - button : inside, first = head.prefHeight(words);
        double high = beside ? Math.max(first, buttonHigh) : first;
        head.resizeRelocate(left, snapPositionY(y + (high - first) / 2), words, first);
        if (beside) holder.resizeRelocate(snapPositionX(left + inside - button), snapPositionY(y + (high - buttonHigh) / 2), button, buttonHigh);
        y += high;
        if (text.isManaged()) {
            double sentence = text.prefHeight(inside);
            text.resizeRelocate(left, snapPositionY(y + LINE), inside, sentence);
            y += LINE + sentence;
        }
        if (holder.isManaged() && !beside) holder.resizeRelocate(left, snapPositionY(y + BELOW), Math.min(button, inside), buttonHigh);
    }

    // ── What it says ────────────────────────────────────────────

    /**
     * @param note  what is said
     * @param with  whose button stands beside it, mostly the same one; {@code null} for none
     */
    void show(PositionNote note, PositionNote with) {
        if (note.urgency() != shown) {
            shown = note.urgency();
            sign.getChildren().setAll(icon(shown));
            StyleSwitch.choose(this, style(shown), ACT, LOOK, CALM, HINT);
        }
        title.setText(note.title());
        text.setText(note.text());
        visible(text, !note.text().isEmpty());
        offered = with;
        visible(holder, with != null);
        if (with == null) return;
        String gap = help.gap(with);
        button.setText(with.action());
        button.setDisable(!gap.isEmpty());
        tip.setText(!gap.isEmpty() ? gap : with == note ? help.meaning(with) : (with.text() + " " + help.meaning(with)).strip());
    }

    Button button() {
        return button;
    }

    private static Node icon(Urgency urgency) {
        return Icons.of(switch (urgency) {
            case ACT -> Icons.ALERT;
            case LOOK -> Icons.EYE;
            case CALM -> Icons.CHECK;
            case HINT -> Icons.BULB;
        }, 14);
    }

    private static String style(Urgency urgency) {
        return switch (urgency) {
            case ACT -> ACT;
            case LOOK -> LOOK;
            case CALM -> CALM;
            case HINT -> HINT;
        };
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }
}
