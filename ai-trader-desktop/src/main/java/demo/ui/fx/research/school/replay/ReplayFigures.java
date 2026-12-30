package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.domain.replay.ReplayBalance;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** The player beside somebody who decides by chance and somebody who always buys: how often right, and how much on average. */
final class ReplayFigures extends ReplayGrid {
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

    /** One strength and one weakness, as far as the cases say. */
    static List<Node> habits(ReplayBalance figures) {
        List<Node> habits = new ArrayList<>();
        figures.strength().ifPresent(text -> habits.add(habit(Icons.CHECK, "right", text)));
        figures.weakness().ifPresent(text -> habits.add(habit(Icons.BULB, "hint", text)));
        return habits;
    }

    private static Node habit(String icon, String style, String text) {
        StackPane mark = new StackPane(Icons.of(icon, 12));
        mark.getStyleClass().addAll("replay-mark", style);
        Label words = new Label(ReplaySide.bound(text));
        words.setWrapText(true);
        words.getStyleClass().add("replay-words");
        words.setMinHeight(USE_PREF_SIZE);
        HBox line = new HBox(10, mark, words);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }
}
