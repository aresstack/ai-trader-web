package demo.ui.fx.theme;

import javafx.beans.value.ChangeListener;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;

/**
 * Keeps a scene's own fill the colour of its root. A scene starts out white, and that white is
 * what a window shows wherever the root has not been painted yet: along the edge while the
 * window is resized, or for a moment when it appears. On a dark theme this flashes. The fill
 * follows the root's background, so it changes with the theme by itself.
 *
 * <p>Only scenes still carrying the default white are taken over; a scene given a fill on
 * purpose (transparent popups, print pages) keeps it.
 */
final class SceneBackdrop {
    private static final Object FOLLOWED = new Object();

    private SceneBackdrop() {
    }

    static void follow(Scene scene) {
        if (scene == null || scene.getProperties().containsKey(FOLLOWED)) return;
        if (!Color.WHITE.equals(scene.getFill())) return;
        scene.getProperties().put(FOLLOWED, Boolean.TRUE);
        ChangeListener<Background> background = (observable, was, now) -> adopt(scene, now);
        ChangeListener<Parent> root = (observable, was, now) -> {
            if (was instanceof Region region) region.backgroundProperty().removeListener(background);
            if (now instanceof Region region) {
                region.backgroundProperty().addListener(background);
                adopt(scene, region.getBackground());
            }
        };
        scene.rootProperty().addListener(root);
        root.changed(scene.rootProperty(), null, scene.getRoot());
    }

    /** The bottom-most fill is the one behind everything else; only an opaque colour can stand in for it. */
    private static void adopt(Scene scene, Background background) {
        if (background == null || background.getFills().isEmpty()) return;
        BackgroundFill lowest = background.getFills().get(0);
        Paint paint = lowest.getFill();
        if (paint instanceof Color colour && colour.isOpaque()) scene.setFill(colour);
    }
}
