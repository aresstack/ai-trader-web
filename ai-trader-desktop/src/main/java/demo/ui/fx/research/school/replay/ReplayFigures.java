package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.replay.ReplayBalance;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** The player beside somebody who decides by chance and somebody who always buys: how often right, and how much on average. */
final class ReplayFigures extends ReplayGrid {
    /** What helps against a weakness. */
    interface Remedies {
        void practise(ReplayExercise exercise);

        /** Null while there is no school that could give a lesson. */
        Runnable lesson(ReplayExercise exercise);
    }

    ReplayFigures(ReplayBalance figures) {
        super(230, 420, 28);
        getChildren().add(group("Richtig entschieden", List.of(
                share("Du", figures.right(), true, "So oft lagst du richtig"),
                share("Zufall", figures.chanceRight(), false, "So oft läge richtig, wer nur rät"))));
        if (figures.trades() > 0) {
            getChildren().add(group("Ergebnis je Fall", List.of(
                    ReplaySide.bar("Du", figures.mean(), true, "Im Schnitt nach Gebühren; ausgelassene Fälle zählen als null"),
                    ReplaySide.bar("Zufall", figures.chance(), false, "Im Schnitt, wenn Münze und Würfel entscheiden, nach Gebühren"),
                    ReplaySide.bar("Immer kaufen", figures.always(), false, "Jedes Mal sofort gekauft und bis zum letzten Tag gehalten, nach Gebühren"))));
        }
        figures.warrants().ifPresent(chosen -> getChildren().add(group("Ergebnis je Schein", List.of(
                ReplaySide.bar("Du", chosen.mean(), true, "Im Schnitt aller Scheine, die du genommen hast, nach Gebühren und Spanne"),
                ReplaySide.bar("Passend", chosen.fitting(), false, "Im Schnitt der Scheine, die zum Plan passten, nach Gebühren und Spanne"),
                ReplaySide.bar("Zufall", chosen.chance(), false, "Im Schnitt, wenn der Zufall wählt, nach Gebühren und Spanne")))));
        // A mean of a few warrants hangs on the luckiest one; how often a good part of the money was gone says more.
        if (figures.trades() == 0) {
            figures.warrants().ifPresent(chosen -> getChildren().add(group("Mehr als die Hälfte verloren", List.of(
                    share("Du", chosen.halved(), true, "So oft verlor der Schein, den du genommen hast, mehr als die Hälfte des Einsatzes"),
                    share("Passend", chosen.fittingHalved(), false, "So oft verlor der Schein, der zum Plan passte, mehr als die Hälfte des Einsatzes")))));
        }
    }

    private static ReplayBars.Row share(String name, double share, boolean own, String tip) {
        return new ReplayBars.Row(name, share * 100, Math.round(share * 100) + " %", own, tip);
    }

    private static Node group(String title, List<ReplayBars.Row> rows) {
        Label name = new Label(title);
        name.getStyleClass().add("caption");
        return new VBox(4, name, new ReplayBars(rows));
    }

    /**
     * One strength and one weakness, as far as the cases say, and below the weakness what helps against it.
     *
     * @param next the exercise the page goes on with anyway; null when it does with none
     */
    static List<Node> habits(ReplayBalance figures, ReplayExercise next, Remedies remedies) {
        List<Node> habits = new ArrayList<>();
        figures.strength().ifPresent(text -> habits.add(habit(Icons.CHECK, "right", text, null)));
        figures.weakness().ifPresent(text -> habits.add(habit(Icons.BULB, "hint", text, figures.practise().map(exercise -> links(exercise, next, remedies)).orElse(null))));
        return habits;
    }

    private static Node links(ReplayExercise exercise, ReplayExercise next, Remedies remedies) {
        HBox links = new HBox(16);
        links.getStyleClass().add("replay-links");
        if (exercise != next) links.getChildren().add(link("Üben", "Zehn Fälle „" + exercise.title() + "“", () -> remedies.practise(exercise)));
        Runnable lesson = remedies.lesson(exercise);
        if (lesson != null) links.getChildren().add(link("Lektion", "Die Trading-Schule erklärt es und zeigt es im Programm", lesson));
        return links.getChildren().isEmpty() ? null : links;
    }

    private static Hyperlink link(String text, String tip, Runnable action) {
        Hyperlink link = AdvisorMay.press(new Hyperlink(text));
        link.setTooltip(new Tooltip(tip));
        link.setMinWidth(USE_PREF_SIZE);
        link.setOnAction(event -> {
            link.setVisited(false);
            action.run();
        });
        return link;
    }

    private static Node habit(String icon, String style, String text, Node links) {
        StackPane mark = new StackPane(Icons.of(icon, 12));
        mark.getStyleClass().addAll("replay-mark", style);
        Label words = new Label(ReplaySide.bound(text));
        words.setWrapText(true);
        words.getStyleClass().add("replay-words");
        words.setMinHeight(USE_PREF_SIZE);
        if (links == null) {
            HBox line = new HBox(10, mark, words);
            line.setAlignment(Pos.CENTER_LEFT);
            return line;
        }
        HBox line = new HBox(10, mark, new VBox(2, words, links));
        line.setAlignment(Pos.TOP_LEFT);
        return line;
    }
}
