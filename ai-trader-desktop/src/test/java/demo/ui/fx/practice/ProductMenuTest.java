package demo.ui.fx.practice;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The menu with the products that fit: what does not fit in one line is written in two instead of being cut. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProductMenuTest {
    @Test void aLongHeadingTakesTwoLines() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        MenuItem brief = onFx(() -> ProductMenu.line("Steigt Demo SE auf 68,40 €", "practice-product-heading"));
        MenuItem heading = onFx(() -> ProductMenu.line("Steigt Demo Versicherung und Rückversicherung AG bis 14. Februar 2027 auf 1.068,40 €", "practice-product-heading"));
        Stage stage = onFx(() -> {
            Stage window = new Stage();
            window.setScene(new Scene(new Pane(), 600, 300));
            window.show();
            new ContextMenu(brief, heading).show(window, 0, 0);
            return window;
        });
        try {
            onFx(() -> {
                Label one = label(brief), two = label(heading);
                assertTrue(two.getHeight() >= 1.8 * one.getHeight(), two.getHeight() + " against " + one.getHeight());
                assertEquals(two.prefHeight(two.getWidth()), two.getHeight(), 1, "nothing is cut");
                return null;
            });
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }

    private static Label label(MenuItem item) {
        return List.copyOf(((CustomMenuItem) item).getContent().lookupAll(".label")).stream().map(Label.class::cast).findFirst().orElseThrow();
    }

    private static <T> T onFx(Callable<T> task) throws Exception {
        FutureTask<T> running = new FutureTask<>(task);
        Platform.runLater(running);
        return running.get(60, TimeUnit.SECONDS);
    }
}
