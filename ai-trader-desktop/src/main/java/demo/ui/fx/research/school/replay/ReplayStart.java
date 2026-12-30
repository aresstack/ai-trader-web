package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.domain.replay.ReplayBalance;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The way in: every series as a tile with its latest round, and below them what all results say about the player. */
final class ReplayStart extends ScrollPane {
    /** A tile with what changes on it. */
    private record Tile(Button button, ReplayDots dots, Label score) {
    }

    private final Map<ReplayExercise, Tile> tiles = new EnumMap<>(ReplayExercise.class);
    private final Label welcome = new Label("Ein alter Kursverlauf, Name und Datum sind verdeckt. Du entscheidest, dann läuft die Zeit weiter.");
    private final ReplayGrid grid = new ReplayGrid(244, 340, 12);
    private final VBox balance = new VBox(10);
    private final ReplayFigures.Remedies remedies;

    ReplayStart(Consumer<ReplayExercise> open, ReplayFigures.Remedies remedies) {
        this.remedies = remedies;
        getStyleClass().add("replay-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setFocusTraversable(false);
        welcome.getStyleClass().add("replay-welcome");
        welcome.setWrapText(true);
        for (ReplayExercise exercise : ReplayExercise.values()) {
            Tile tile = tile(exercise, open);
            tiles.put(exercise, tile);
            grid.getChildren().add(tile.button());
        }
        VBox page = new VBox(16, welcome, grid, balance);
        page.getStyleClass().add("replay-page");
        setContent(page);
    }

    private static Tile tile(ReplayExercise exercise, Consumer<ReplayExercise> open) {
        Label title = new Label(exercise.title()), text = new Label(exercise.summary()), score = new Label();
        title.getStyleClass().add("replay-tile-title");
        title.setWrapText(true);
        text.getStyleClass().add("replay-tile-text");
        text.setWrapText(true);
        text.setMinHeight(Region.USE_PREF_SIZE);
        score.getStyleClass().add("caption");
        score.setMinWidth(Region.USE_PREF_SIZE);
        ReplayDots dots = new ReplayDots(8);
        HBox round = new HBox(8, dots, score);
        round.setAlignment(Pos.CENTER_LEFT);
        Region between = new Region();
        VBox.setVgrow(between, javafx.scene.layout.Priority.ALWAYS);
        VBox words = new VBox(4, sketch(exercise), title, text, between, round);
        words.setFillWidth(true);
        Button button = new Button(exercise.title(), words);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.getStyleClass().add("replay-tile");
        button.setAlignment(Pos.TOP_LEFT);
        button.setAccessibleText(exercise.title());
        button.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        button.setOnAction(event -> open.accept(exercise));
        words.prefWidthProperty().bind(button.widthProperty().subtract(28));
        return new Tile(AdvisorMay.press(button), dots, score);
    }

    /** What the series is about, drawn in one stroke. */
    private static Node sketch(ReplayExercise exercise) {
        String[] paths = switch (exercise) {
            case FALLING_KNIFE -> new String[] {"M0 6 L14 10 L22 7 L34 15 L42 34 L50 31 L56 38", "M56 38 L66 27 L74 30 L88 14 M56 38 L68 44 L88 46"};
            case STOP -> new String[] {"M0 30 L12 22 L22 27 L36 14 L48 22 L60 12 L74 17 L88 5", "M0 38 H88"};
            case TREND -> new String[] {"M0 42 L14 32 L24 36 L40 22 L52 27 L68 12 L76 16 L88 5", "M0 47 L88 15"};
            case PATTERN -> new String[] {"M0 8 L16 38 L32 18 L50 38 L66 18 L88 6", "M6 19 H80"};
            case BREAKOUT -> new String[] {"M0 34 L10 18 L22 34 L34 18 L46 33 L58 17 L70 9 L88 13", "M0 17 H88"};
            case SELLING -> new String[] {"M0 44 L14 36 L26 38 L42 20 L52 24 L62 8", "M62 8 L72 4 L88 2 M62 8 L74 22 L88 30"};
            case WARRANT -> new String[] {"M0 28 L12 24 L22 27 L36 16 L48 19 L64 8 L74 11 L88 3", "M0 28 L16 26 L30 30 L46 25 L60 28 L88 21 M0 28 L12 31 L26 35 L40 42 L60 46 L88 48"};
        };
        SVGPath course = new SVGPath(), beside = new SVGPath();
        course.setContent(paths[0]);
        beside.setContent(paths[1]);
        course.getStyleClass().add("replay-sketch");
        beside.getStyleClass().add("replay-sketch-beside");
        StackPane drawing = new StackPane(new javafx.scene.Group(beside, course));
        drawing.setAlignment(Pos.CENTER_LEFT);
        drawing.setMinHeight(56);
        drawing.setPrefHeight(56);
        drawing.setMouseTransparent(true);
        return drawing;
    }

    /** @param newcomer whether to say once what this is */
    void show(ReplayDesk desk, boolean newcomer) {
        shown(welcome, newcomer);
        tiles.forEach((exercise, tile) -> {
            List<ReplayRecord> round = desk.latestRound(exercise);
            boolean begun = !round.isEmpty();
            shown(tile.dots(), begun);
            shown(tile.score(), begun || desk.interrupted(exercise));
            if (begun) {
                tile.dots().show(round, ReplayDesk.ROUND, -1);
                tile.score().setText(round.stream().filter(record -> record.result().right()).count() + " von " + round.size());
            } else {
                tile.score().setText("Angefangen");
            }
        });
        ReplayBalance figures = desk.balance();
        shown(balance, figures.cases() > 0);
        if (figures.cases() > 0) balance.getChildren().setAll(balance(figures));
    }

    private List<Node> balance(ReplayBalance figures) {
        List<Node> parts = new ArrayList<>();
        Label title = new Label("Deine Bilanz");
        title.getStyleClass().add("heading");
        Label cases = new Label(figures.cases() == 1 ? "1 Fall" : String.format(java.util.Locale.GERMANY, "%,d Fälle", figures.cases()));
        cases.getStyleClass().add("caption");
        HBox line = new HBox(8, title, cases);
        line.setAlignment(Pos.BASELINE_LEFT);
        parts.add(line);
        parts.add(new ReplayFigures(figures));
        parts.addAll(ReplayFigures.habits(figures, null, remedies));
        return parts;
    }

    Button tile(ReplayExercise exercise) {
        return tiles.get(exercise).button();
    }

    private static void shown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }
}
