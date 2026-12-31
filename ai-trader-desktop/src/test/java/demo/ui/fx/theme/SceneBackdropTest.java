package demo.ui.fx.theme;

import demo.ui.fx.Theme;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** A window never shows white behind its content: the scene's fill is the theme's background. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SceneBackdropTest {
    @Test void theSceneFillFollowsTheTheme() throws Exception {
        start();
        Theme before = ThemeManager.get().theme();
        try {
            Scene scene = run(() -> {
                ThemeManager.get().preview(Theme.DARK);
                Scene made = new Scene(new BorderPane(), 300, 200);
                ThemeManager.get().style(made);
                made.getRoot().applyCss();
                return made;
            });
            assertEquals(Color.web("#1b1e23"), scene.getFill(), "dark theme: no white behind the content");
            run(() -> {
                // The scene is in no window here, so the switch is applied to it by hand as the manager does for windows.
                ThemeManager.get().preview(Theme.METAL);
                ThemeManager.get().style(scene);
                scene.getRoot().applyCss();
                return null;
            });
            assertEquals(Color.web("#f4f4f4"), scene.getFill(), "the fill changes with the theme");
        } finally {
            run(() -> {
                ThemeManager.get().preview(before);
                return null;
            });
        }
    }

    @Test void aFillChosenOnPurposeIsKept() throws Exception {
        start();
        Scene scene = run(() -> {
            Scene made = new Scene(new BorderPane(), 300, 200, Color.TRANSPARENT);
            ThemeManager.get().style(made);
            made.getRoot().applyCss();
            return made;
        });
        assertEquals(Color.TRANSPARENT, scene.getFill());
    }

    private static void start() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
    }

    private static <T> T run(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
