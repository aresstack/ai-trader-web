package demo.ui.fx.research.journal;

import com.aresstack.aitrader.domain.journal.JournalHabit;
import com.aresstack.aitrader.domain.journal.JournalText;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The habits the journal has found, the dearest first: what it is, what it cost, what to do about it. */
final class HabitRows extends VBox {
    private final Consumer<JournalHabit> trades, lesson;
    private List<JournalHabit> shown = List.of();
    private boolean low, unfolded;

    /** @param trades shows the trades a habit was read from */
    HabitRows(Consumer<JournalHabit> trades, Consumer<JournalHabit> lesson) {
        this.trades = trades;
        this.lesson = lesson;
        setId("journal-habits");
        getStyleClass().add("habits");
        Confidential.mark(this);
    }

    void show(List<JournalHabit> habits) {
        if (habits.equals(shown)) return;
        shown = habits;
        fill();
    }

    /** In a low window only the dearest habit stays, so the trades keep their room. */
    void setLow(boolean low) {
        if (this.low == low) return;
        this.low = low;
        fill();
    }

    private void fill() {
        List<Node> rows = new ArrayList<>(shown.stream().limit(low && !unfolded ? 1 : shown.size()).map(this::row).toList());
        if (low && shown.size() > 1) rows.add(JournalUi.link(unfolded ? "Weniger zeigen" : shown.size() == 2 ? "Noch eine Beobachtung" : "Noch " + (shown.size() - 1) + " Beobachtungen", () -> {
            unfolded = !unfolded;
            fill();
        }));
        getChildren().setAll(rows);
        JournalUi.show(this, !shown.isEmpty());
    }

    private Node row(JournalHabit habit) {
        boolean good = habit.kind().good();
        Node symbol = Icons.of(good ? Icons.CHECK : Icons.ALERT, 14);
        symbol.getStyleClass().add(good ? "good" : "bad");
        Label sentence = JournalUi.label(habit.sentence(), "habit");
        Label cost = new Label(habit.cost() >= 1 ? JournalText.signed(-habit.cost()) : "");
        cost.getStyleClass().add("habit-cost");
        cost.setMinWidth(Region.USE_PREF_SIZE);
        JournalUi.colour(cost, -habit.cost());
        JournalUi.tip(cost, "Was dich das in diesen Geschäften gekostet hat. Dieselben Geschäfte können in mehreren Zeilen vorkommen, die Beträge darf man also nicht zusammenzählen.");
        Label advice = JournalUi.label(habit.advice(), "caption");
        Node which = JournalUi.link(habit.trades().size() + " Geschäfte zeigen", () -> trades.accept(habit));
        Node learn = JournalUi.link("Dazu lernen", () -> lesson.accept(habit));
        HBox links = new HBox(12, which, learn);
        links.setMinWidth(Region.USE_PREF_SIZE);
        sentence.setMaxWidth(Double.MAX_VALUE);
        advice.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(sentence, Priority.ALWAYS);
        HBox.setHgrow(advice, Priority.ALWAYS);
        HBox first = new HBox(12, sentence, cost), second = new HBox(12, advice, links);
        VBox text = new VBox(1, first, second);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMinWidth(0);
        HBox row = new HBox(9, symbol, text);
        row.setAlignment(Pos.TOP_LEFT);
        row.getStyleClass().add("habit-row");
        JournalUi.tip(sentence, habit.why());
        return row;
    }
}
