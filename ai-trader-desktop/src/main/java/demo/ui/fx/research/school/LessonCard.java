package demo.ui.fx.research.school;

import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.assistant.AdvisorPortrait;
import demo.ui.fx.present.WalkthroughPlayer;
import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Random;

/**
 * What a lesson puts on the card under the advisor's sentence: a picture, the answers to a question, help with a task,
 * and at the end where to go next. Everything here is on the JavaFX thread.
 */
final class LessonCard {
    private static final double TASK = 310, QUESTION = 400;

    private final LessonRun run;
    private final Random order = new Random();
    /** The advisor who explains, large, for a step without any window; null when there is no such picture. */
    private final ImageView speaker;
    private LessonRun.Turn turn;
    private Node node;
    private String picture = "";
    private Node drawing;
    private VBox help;
    private LessonRun.Help shown;
    private boolean met;

    LessonCard(LessonRun run) {
        this.run = run;
        Image picture = AdvisorPortrait.large(LearnPage.advisor(run.script().advisor()));
        speaker = picture == null ? null : new ImageView(picture);
        if (speaker != null) speaker.setSmooth(true);
    }

    /** Who stands beside the words while no window is open; nobody while an exercise fills the desk. */
    ImageView speaker(WalkthroughPlayer.Now now) {
        LessonRun.Turn at = run.turn();
        return at != null && at.part.from() instanceof LessonStep.Replay ? null : speaker;
    }

    /** The addition for the step that runs, or null; the same node as long as the step is the same. */
    Node show(WalkthroughPlayer.Now now) {
        LessonRun.Turn at = run.turn();
        if (at == null) return null;
        if (at != turn) {
            turn = at;
            node = build(at);
        }
        met = now.state() == WalkthroughPlayer.State.MET;
        if (help != null) help();
        return node;
    }

    /** Something has changed that the tour does not tell, from any thread. */
    void refresh() {
        Platform.runLater(() -> {
            if (help != null && run.turn() == turn) help();
        });
    }

    private Node build(LessonRun.Turn at) {
        help = null;
        shown = null;
        LessonScript.Part part = at.part;
        Node inside = switch (part.from()) {
            case LessonStep.Say say -> picture(say.picture());
            case LessonStep.Question question -> QuestionCard.answers(question, order, choice -> run.answered(at, choice));
            case LessonStep.Task task -> help = new VBox();
            case LessonStep.Replay exercise -> null;
            case null -> null;
        };
        Node end = part.last() ? end() : null;
        if (inside == null && end == null) return null;
        VBox whole = new VBox();
        whole.getStyleClass().addAll("school", "on-card");
        // The card keeps its width while a hint or the reason for an answer appears on it.
        if (part.from() instanceof LessonStep.Task) whole.setPrefWidth(TASK);
        if (part.from() instanceof LessonStep.Question) whole.setPrefWidth(QUESTION);
        if (inside != null) whole.getChildren().add(inside);
        if (end != null) whole.getChildren().add(end);
        return whole;
    }

    /** The picture of the step before stays when it is the same. */
    private Node picture(String name) {
        if (name.isEmpty()) return null;
        if (!name.equals(picture)) {
            picture = name;
            drawing = LearnPage.picture(name);
        }
        return drawing;
    }

    // ── Help with a task ───────────────────────────────────────

    /** The hint once it was given, and one button for whatever helps next. */
    private void help() {
        LessonRun.Help given = met ? null : turn.help();
        if (given == shown && !help.getChildren().isEmpty()) return;
        shown = given;
        help.getStyleClass().setAll("task-help");
        help.getChildren().clear();
        if (met) {
            Label done = new Label("Geschafft");
            done.setGraphic(Icons.of(Icons.CHECK, 14));
            done.getStyleClass().add("task-done");
            help.getChildren().add(done);
            return;
        }
        LessonStep.Task task = (LessonStep.Task) turn.part.from();
        if (given != LessonRun.Help.NONE && !task.hint().isEmpty()) help.getChildren().add(Article.words(task.hint(), "article-note"));
        if (given == LessonRun.Help.SHOWN && task.goal() instanceof Goal.PracticeOrder) {
            help.getChildren().add(Article.words("Die Order ist ausgefüllt. Senden musst du sie selbst.", "article-note"));
        }
        LessonRun.Help more = turn.more();
        if (more == null) return;
        Button button = Article.button(new Article.Link(switch (more) {
            case HINT -> "Tipp";
            case FRAME -> "Wo ist das?";
            default -> "Zeig es mir";
        }, more == LessonRun.Help.HINT ? Icons.BULB : more == LessonRun.Help.FRAME ? Icons.EYE : Icons.PLAY, run::help));
        button.setId("lesson-help");
        help.getChildren().add(button);
    }

    // ── The end ────────────────────────────────────────────────

    private Node end() {
        School school = run.school();
        Lesson lesson = run.script().lesson();
        Lesson next = lesson != null ? school.schooling().after(lesson).orElse(null)
                : school.schooling().library().lesson(run.script().deeper()).orElse(null);
        HBox row = new HBox();
        row.getStyleClass().add("lesson-end");
        row.setAlignment(Pos.CENTER_LEFT);
        if (next != null) {
            Button more = Article.button(new Article.Link(next.title(), Icons.PLAY, () -> school.start(next.id())));
            more.setId("lesson-next");
            more.setAccessibleText("Nächste Lektion: " + next.title());
            Label words = new Label(lesson != null ? "Danach passt" : "Genauer erklärt");
            words.getStyleClass().add("article-note");
            VBox offer = new VBox(3, words, more);
            row.getChildren().add(offer);
        }
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        Button done = Article.primary("Fertig", null, run::next);
        done.setId("lesson-done");
        row.getChildren().addAll(between, done);
        return row;
    }
}
