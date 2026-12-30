package demo.ui.fx.research.school;

import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.ToggleIconButton;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * The bar at the lower edge of the main window while a lesson runs: what it is and how far, and the buttons that steer
 * it. So nothing of the school lies over the windows that are being shown.
 */
final class LessonBar extends HBox {
    private static final double TRACK = 120;
    private static final String BACK = "M14.5 6 L8.5 12 L14.5 18", ON = "M9.5 6 L15.5 12 L9.5 18";

    private final StackPane portrait = new StackPane();
    private final Label title = new Label();
    private final Label count = new Label();
    private final Region done = new Region();
    private final IconButton back = new IconButton(BACK, "Schritt zurück").enlarge();
    private final IconButton pause = new IconButton(Icons.PAUSE, "Anhalten").enlarge();
    private final IconButton next = new IconButton(ON, "Weiter").enlarge();
    private final Button ask = new Button("Fragen", Icons.of(Icons.CHAT, 14));
    private final ToggleIconButton aloud = new ToggleIconButton(Icons.SPEAKER, "Vorlesen");
    private final Button end = new Button("Beenden");
    private LessonRun run;

    LessonBar(LessonPlayer player) {
        getStyleClass().addAll("school", "lesson-bar");
        setAlignment(Pos.CENTER_LEFT);
        title.getStyleClass().add("lesson-bar-title");
        title.setTextOverrun(OverrunStyle.ELLIPSIS);
        title.setMinWidth(0);
        count.getStyleClass().add("article-note");
        count.setMinWidth(Region.USE_PREF_SIZE);
        done.getStyleClass().add("lesson-progress-done");
        done.setMaxWidth(0);
        StackPane track = new StackPane(done);
        track.getStyleClass().add("lesson-progress");
        track.setAlignment(Pos.CENTER_LEFT);
        track.setMinWidth(TRACK);
        track.setMaxWidth(TRACK);
        HBox where = new HBox(8, track, count);
        where.setAlignment(Pos.CENTER_LEFT);
        VBox words = new VBox(2, title, where);
        words.setAlignment(Pos.CENTER_LEFT);
        words.setMinWidth(0);
        HBox left = new HBox(10, portrait, words);
        left.setAlignment(Pos.CENTER_LEFT);
        left.setMinWidth(0);
        HBox steer = new HBox(6, back, pause, next);
        steer.setAlignment(Pos.CENTER);
        HBox right = new HBox(8, aloud, ask, end);
        right.setAlignment(Pos.CENTER_RIGHT);
        // Both sides take the same room, so the buttons to steer it stand in the middle of the window.
        for (HBox side : new HBox[] {left, right}) {
            side.setPrefWidth(300);
            HBox.setHgrow(side, Priority.ALWAYS);
        }
        steer.setMinWidth(Region.USE_PREF_SIZE);
        ask.setMinWidth(Region.USE_PREF_SIZE);
        end.setMinWidth(Region.USE_PREF_SIZE);
        ask.setTooltip(new Tooltip("Hält an und öffnet den Berater. Er weiß, wo du gerade bist."));
        end.setTooltip(new Tooltip("Danach steht alles wieder wie vorher."));
        back.setId("lesson-back");
        pause.setId("lesson-pause");
        next.setId("lesson-forward");
        ask.setId("lesson-ask");
        aloud.setId("lesson-aloud");
        end.setId("lesson-stop");
        back.setOnAction(event -> run.back());
        next.setOnAction(event -> run.next());
        pause.setOnAction(event -> {
            if (run.status().paused()) run.resume();
            else run.pause();
        });
        ask.setOnAction(event -> player.ask());
        end.setOnAction(event -> run.end());
        aloud.setSelected(player.aloud());
        aloud.setOnAction(event -> player.setAloud(aloud.isSelected()));
        getChildren().addAll(left, steer, right);
        managedProperty().bind(visibleProperty());
        setVisible(false);
    }

    void aloud(boolean on) {
        aloud.setSelected(on);
    }

    /** @param status null when the lesson is over */
    void show(LessonRun shown, LessonRun.Status status) {
        if (status == null) {
            setVisible(false);
            run = null;
            return;
        }
        if (run != shown) {
            run = shown;
            title.setText(shown.script().title());
            portrait.getChildren().setAll(AdvisorPortrait.of(LearnPage.advisor(shown.script().advisor()), 32));
        }
        boolean several = status.steps() > 1;
        count.setText((several ? "Schritt " + status.step() + " von " + status.steps() : "") + (status.paused() ? (several ? " · " : "") + "angehalten" : ""));
        done.getParent().setVisible(several);
        done.getParent().setManaged(several);
        done.setMaxWidth(TRACK * status.step() / Math.max(1, status.steps()));
        pause.setIcon(status.paused() ? Icons.PLAY : Icons.PAUSE);
        pause.setTooltipText(status.paused() ? "Fortsetzen" : "Anhalten");
        mark(pause, status.paused());
        mark(next, status.ready());
        back.setDisable(status.first());
        setDisable(status.ending());
        setVisible(true);
    }

    /** The button that leads on right now stands out. */
    private static void mark(IconButton button, boolean on) {
        button.getStyleClass().remove("lesson-ready");
        if (on) button.getStyleClass().add("lesson-ready");
    }
}
