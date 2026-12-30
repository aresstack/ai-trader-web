package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.school.Skills;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.scene.Scene;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.util.Duration;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Notices what the user does in the program without being told: what they can do already is left out on their way
 * through the school, and where something is opened for the first time a lesson is offered.
 *
 * <p>Only what follows a click or a key counts, so what an advisor does is not taken for the user's. While a lesson runs
 * nobody looks, and while the user rests nothing is done at all. Everything here is on the JavaFX thread.</p>
 */
final class SchoolHabits {
    /** So long after a click or a key what came of it is looked at. */
    private static final Duration AFTER = Duration.seconds(3);
    private static final Goal SEARCH = new Goal.Opened("warrants"), CHARTS = new Goal.Opened("chart");

    private final LessonPlayer player;
    private final FxPerspectives perspectives;
    private final LessonGoals goals;
    private final Schooling schooling;
    private final Runnable searching;
    /** What the lessons have one do, as far as it shows what somebody can do. */
    private final Set<Goal> watched = new LinkedHashSet<>();
    private final Map<Goal, Set<String>> before = new HashMap<>();
    private final PauseTransition later = new PauseTransition(AFTER);
    private String perspective = "";
    private Scene window;
    private boolean more;

    /** @param searching called when the user opens the search for warrants */
    SchoolHabits(LessonPlayer player, FxPerspectives perspectives, LessonGoals goals, Schooling schooling, Runnable searching) {
        this.player = player;
        this.perspectives = perspectives;
        this.goals = goals;
        this.schooling = schooling;
        this.searching = searching;
        schooling.library().lessons().forEach(lesson -> lesson.steps().forEach(step -> {
            if (step instanceof LessonStep.Task task && Skills.name(task.goal()).isPresent()) watched.add(task.goal());
        }));
        later.setOnFinished(event -> look());
    }

    void follow(Scene window) {
        this.window = window;
        window.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> pressed());
        window.addEventFilter(KeyEvent.KEY_PRESSED, event -> pressed());
    }

    /** Before the click has done anything. */
    private void pressed() {
        if (later.getStatus() == Animation.Status.RUNNING) {
            more = true;
            return;
        }
        if (player.running().isPresent()) return;
        perspective = perspectives.activeId();
        Set<String> known = schooling.progress().skills();
        watched.removeIf(goal -> known.contains(Skills.name(goal).orElseThrow()));
        before.clear();
        for (Goal goal : watched) before.put(goal, goals.things(goal));
        before.put(SEARCH, goals.things(SEARCH));
        before.put(CHARTS, goals.things(CHARTS));
        more = false;
        later.playFromStart();
    }

    private void look() {
        // The program was closed right after the click.
        if (window.getWindow() == null || !window.getWindow().isShowing()) return;
        // What a lesson opens is not the user's doing, and another perspective has other windows.
        if (player.running().isPresent() || !perspective.equals(perspectives.activeId())) return;
        Set<String> charts = before.get(CHARTS);
        for (Map.Entry<Goal, Set<String>> each : before.entrySet()) {
            Set<String> fresh = new HashSet<>(goals.things(each.getKey()));
            fresh.removeAll(each.getValue());
            // A new chart comes with indicators nobody has chosen.
            if (each.getKey() instanceof Goal.IndicatorShown) fresh.retainAll(charts);
            if (fresh.isEmpty()) continue;
            if (watched.contains(each.getKey())) schooling.did(each.getKey());
            if (each.getKey().equals(SEARCH)) searching.run();
        }
        if (!more) return;
        // The user is still at it, e.g. between two ends of a line.
        for (Goal goal : before.keySet()) before.put(goal, goals.things(goal));
        more = false;
        later.playFromStart();
    }
}
