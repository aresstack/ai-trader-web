package demo.ui.fx.theme;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rules of the stylesheets are found faster, and they are the same ones. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class RuleIndexTest {
    private static final String RULES = """
            .plain { -fx-opacity: 0.5; }
            .plain.strong { -fx-opacity: 0.25; }
            .around .strong { -fx-opacity: 0.75; }
            """;

    @Test void theSameRulesApply() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        FutureTask<Void> looked = new FutureTask<>(() -> {
            Pane root = new Pane();
            Scene scene = new Scene(root);
            scene.getStylesheets().add("data:text/css;base64," + Base64.getEncoder().encodeToString(RULES.getBytes(StandardCharsets.UTF_8)));
            root.applyCss();
            assertTrue(RuleIndex.unwrap() >= 3, "JavaFX keeps its rules in another way now; see whether RuleIndex is still needed");
            assertEquals(0, RuleIndex.unwrap(), "nothing is left to do");
            // Combinations JavaFX has not met before, so it looks for their rules.
            Region plain = region("plain", "first"), both = region("strong", "second", "plain"), strong = region("strong", "third"), within = region("strong", "fourth");
            Pane around = new Pane(within);
            around.getStyleClass().add("around");
            root.getChildren().addAll(plain, both, strong, around);
            root.applyCss();
            assertEquals(0.5, plain.getOpacity());
            assertEquals(0.25, both.getOpacity());
            assertEquals(1, strong.getOpacity());
            assertEquals(0.75, within.getOpacity());
            return null;
        });
        Platform.runLater(looked);
        looked.get(20, TimeUnit.SECONDS);
    }

    @Test void theSheetsOfTheProgramStayReady() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        FutureTask<Void> looked = new FutureTask<>(() -> {
            Scene scene = new Scene(new Pane());
            ThemeManager.get().style(scene);
            assertEquals(0, RuleIndex.unwrap(), "the program's sheets are read and quick before the first control is styled");
            scene.getRoot().applyCss();
            // Other contents for the window: JavaFX would forget the sheets with the old ones and read them anew.
            scene.setRoot(new Pane());
            scene.getRoot().applyCss();
            assertEquals(0, RuleIndex.unwrap());
            return null;
        });
        Platform.runLater(looked);
        looked.get(20, TimeUnit.SECONDS);
    }

    private static Region region(String... classes) {
        Region region = new Region();
        region.getStyleClass().addAll(classes);
        return region;
    }
}
