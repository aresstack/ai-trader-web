package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.domain.replay.ReplayBalance;
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplayResult;
import com.aresstack.aitrader.domain.replay.ReplayWords;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** What came of ten cases: how many were right, what the player is good at and what to practise, and every case to look at again. */
final class ReplayRound extends ScrollPane {
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY);
    private final VBox page = new VBox(18);
    private final Predicate<ReplayRecord> choosable;
    private final Consumer<ReplayRecord> look;
    private final Runnable another;
    private final Runnable others;
    private final ReplayFigures.Remedies remedies;

    /**
     * @param look    shows a case of the round again
     * @param another begins the next round of the same exercise
     * @param others  back to all exercises
     */
    ReplayRound(Predicate<ReplayRecord> choosable, Consumer<ReplayRecord> look, Runnable another, Runnable others, ReplayFigures.Remedies remedies) {
        this.choosable = choosable;
        this.look = look;
        this.another = another;
        this.others = others;
        this.remedies = remedies;
        getStyleClass().add("replay-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setFocusTraversable(false);
        page.getStyleClass().add("replay-page");
        setContent(page);
    }

    void show(ReplayDesk.Table table) {
        List<ReplayRecord> played = table.played();
        ReplayBalance figures = ReplayBalance.of(played);
        long right = played.stream().filter(record -> record.result().right()).count();
        Label score = new Label(right + " von " + played.size() + " richtig");
        score.getStyleClass().add("replay-score");
        Label chance = new Label("Mit Raten wären es etwa " + Math.round(figures.chanceRight() * played.size()) + " gewesen"
                + (table.before().size() < played.size() ? "." : ", in der Runde davor waren es "
                + table.before().stream().filter(record -> record.result().right()).count() + "."));
        chance.getStyleClass().add("muted");
        VBox top = new VBox(2, score, chance);

        page.getChildren().setAll(top, new ReplayFigures(figures));
        page.getChildren().addAll(ReplayFigures.habits(figures, table.exercise(), remedies));
        if (table.experience() != null) {
            Label usual = new Label(ReplaySide.bound(table.experience().sentence(table.exercise())));
            usual.getStyleClass().add("muted");
            usual.setWrapText(true);
            page.getChildren().add(usual);
        }
        page.getChildren().addAll(cases(played), buttons());
        setVvalue(0);
    }

    private Node cases(List<ReplayRecord> played) {
        ReplayGrid grid = new ReplayGrid(260, 420, 6);
        for (ReplayRecord record : played) {
            ReplayResult result = record.result();
            StackPane mark = new StackPane(Icons.of(result.right() ? Icons.CHECK : Icons.CLOSE, 10));
            mark.getStyleClass().addAll("replay-mark", "small", result.right() ? "right" : "wrong");
            String flaw = ReplayDots.flaw(result);
            Label name = new Label(record.name()), when = new Label(MONTH.format(record.day()) + (flaw.isEmpty() ? "" : ", " + flaw)), figure = new Label();
            name.getStyleClass().add("replay-case-name");
            name.setMinWidth(0);
            when.getStyleClass().add("caption");
            double shown = switch (result.ending()) {
                case LEFT -> result.held();
                case ANSWERED -> result.afterwards();
                default -> result.percent();
            };
            figure.setText(ReplayWords.signed(shown));
            figure.setMinWidth(USE_PREF_SIZE);
            // Money made or lost is coloured; what a share left alone did is only told.
            figure.getStyleClass().add(!result.bought() ? "caption" : shown > 0 ? "price-up" : "price-down");
            VBox words = new VBox(0, name, when);
            words.setMinWidth(0);
            HBox.setHgrow(words, Priority.ALWAYS);
            HBox line = new HBox(8, mark, words, figure);
            line.setAlignment(Pos.CENTER_LEFT);
            line.getStyleClass().add("replay-case");
            Tooltip.install(line, new Tooltip(ReplayDots.told(record)));
            if (choosable.test(record)) {
                line.getStyleClass().add("open");
                line.setOnMouseClicked(event -> look.accept(record));
            }
            grid.getChildren().add(line);
        }
        return grid;
    }

    private Node buttons() {
        Button next = new Button("Weiter"), all = new Button("Übungen");
        next.getStyleClass().addAll("primary", "replay-button", "replay-main");
        all.getStyleClass().add("replay-button");
        next.setTooltip(new Tooltip("Zehn neue Fälle  (Eingabetaste)"));
        next.setOnAction(event -> another.run());
        AdvisorMay.press(next);
        AdvisorMay.press(all).setOnAction(event -> others.run());
        for (Button button : List.of(next, all)) button.setPrefWidth(150);
        HBox line = new HBox(8, next, all);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(Region.USE_PREF_SIZE);
        return line;
    }
}
