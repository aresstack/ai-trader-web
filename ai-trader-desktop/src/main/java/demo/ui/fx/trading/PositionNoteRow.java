package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.StyleSwitch;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** One word about a position: a sign, a few bold words, the sentence below and, where something helps, its button. */
final class PositionNoteRow extends VBox {
    /** What the button of a note does, and what stands in its way. */
    interface Help {
        void run(PositionNote note);

        /** Why it cannot be done at the moment; empty when it can. */
        String gap(PositionNote note);

        /** What a click does, for the tooltip. */
        String meaning(PositionNote note);
    }

    private static final String ACT = "position-act", LOOK = "position-look", CALM = "position-calm", HINT = "position-hint";

    private final Help help;
    private final StackPane sign = new StackPane();
    private final Label title = new Label();
    private final Label text = new Label();
    private final Button button = new Button();
    private final StackPane holder = new StackPane(button);
    private final Tooltip tip = PlanPriceField.tip(" .");
    private Urgency shown;
    private PositionNote offered;

    PositionNoteRow(Help help) {
        super(1);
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
        holder.setMinWidth(Region.USE_PREF_SIZE);
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox.setHgrow(title, Priority.SOMETIMES);
        HBox head = new HBox(6, sign, title, between, holder);
        head.setAlignment(Pos.CENTER_LEFT);
        title.setMinWidth(0);
        getChildren().addAll(head, text);
    }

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
