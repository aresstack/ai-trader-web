package demo.ui.fx.research.school;

import demo.ui.fx.present.Presentable;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.scene.Node;

import java.util.List;

/**
 * Exercises on old prices, shown inside the school's window: the user decides without knowing how it went on. Whoever
 * builds them provides this service in the research services; without it the school offers none and a lesson skips
 * the step.
 */
public interface SchoolReplay {
    /**
     * A series of exercises.
     *
     * @param id   as a lesson names it, e.g. {@code stopp-setzen}
     * @param text one sentence on what is practised
     */
    record Exercise(String id, String title, String text) {
    }

    List<Exercise> exercises();

    /** Puts an exercise on the table, or none with null: that is what a view opened without one shows. Called on the FX thread. */
    default void choose(String exerciseId) {
    }

    /**
     * Builds the view of an exercise. Called on the FX thread.
     *
     * @param exerciseId the exercise, or null for where the user left off: a case on the table, or the start page with
     *                   all series and the results so far
     * @param cases      how many cases are played; 0 for a whole round
     * @param finished   called on the FX thread once the user is through or turns back; the school then goes on
     */
    View open(String exerciseId, int cases, DesktopContext context, FxWorkspace workspace, Runnable finished);

    interface View extends AutoCloseable {
        Node node();

        /** What advisors can read and point at in it; null for nothing beyond its controls. */
        default Presentable presentable() {
            return null;
        }

        @Override void close();
    }
}
