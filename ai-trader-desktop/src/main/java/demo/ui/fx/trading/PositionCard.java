package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.position.OwnPosition;
import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.ui.StyleSwitch;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;

/** One position in the list: what it is, how it has gone, what is the matter and the one button that helps. */
final class PositionCard extends VBox {
    private static final PseudoClass CHOSEN = PseudoClass.getPseudoClass("chosen"), PRESSING = PseudoClass.getPseudoClass("pressing");

    private final Label name = new Label();
    private final Label percent = new Label();
    private final Label about = new Label();
    private final Label result = new Label();
    private final Tooltip whole = PlanPriceField.tip(" ."), line = PlanPriceField.tip(" .");
    private final PositionNoteRow state;
    private final PositionBar bar = new PositionBar();
    private final HBox looking;
    private WatchedPosition held;

    PositionCard(PositionNoteRow.Help help) {
        super(2);
        getStyleClass().add("position-card");
        setAccessibleRole(AccessibleRole.LIST_ITEM);
        setFocusTraversable(true);
        name.getStyleClass().add("position-name");
        about.getStyleClass().add("position-about");
        result.getStyleClass().add("position-result");
        percent.getStyleClass().add("position-percent");
        for (Label figure : new Label[] {percent, result}) figure.setMinWidth(Region.USE_PREF_SIZE);
        state = new PositionNoteRow(help);
        VBox.setMargin(state, new javafx.geometry.Insets(3, 0, 0, 0));
        ProgressIndicator busy = new ProgressIndicator();
        busy.setPrefSize(12, 12);
        busy.setMaxSize(12, 12);
        busy.setMinSize(12, 12);
        Label word = new Label("Wird geprüft …");
        word.getStyleClass().add("muted");
        looking = new HBox(6, busy, word);
        looking.setAlignment(Pos.CENTER_LEFT);
        name.setTooltip(whole);
        about.setTooltip(line);
        getChildren().addAll(line(name, percent), line(about, result), looking, state, bar);
    }

    private static HBox line(Label left, Label right) {
        left.setMinWidth(0);
        left.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox line = new HBox(8, left, right);
        line.setAlignment(Pos.BASELINE_LEFT);
        return line;
    }

    /** @param account whether the card has to say where the position lies */
    void show(WatchedPosition now, LocalDate today, boolean account) {
        held = now;
        OwnPosition position = now.position();
        name.setText(PositionWords.name(now));
        whole.setText(now.link().product() ? ProductText.describe(now.link()) : position.instrument().name());
        percent.setText(PositionWords.percent(position));
        about.setText(PositionWords.about(now, today, account));
        line.setText(about.getText());
        result.setText(PositionWords.result(position));
        StyleSwitch.move(percent, PositionWords.direction(position));
        StyleSwitch.move(result, PositionWords.direction(position));
        PositionNote note = now.state().orElse(null);
        looking.setVisible(note == null);
        looking.setManaged(note == null);
        state.setVisible(note != null);
        state.setManaged(note != null);
        if (note != null) state.show(note, now.help().orElse(null));
        bar.show(note == null ? null : now.range());
        pseudoClassStateChanged(PRESSING, now.seen() && now.urgency() == Urgency.ACT);
        setAccessibleText(name.getText() + ", " + about.getText() + (note == null ? "" : ", " + note.title()));
    }

    WatchedPosition held() {
        return held;
    }

    void choose(boolean chosen) {
        pseudoClassStateChanged(CHOSEN, chosen);
    }

    PositionNoteRow state() {
        return state;
    }
}
