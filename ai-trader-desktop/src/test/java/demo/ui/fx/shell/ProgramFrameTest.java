package demo.ui.fx.shell;

import javafx.application.Platform;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window of the program is on the screen before the program is ready, and it stands where the user left it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ProgramFrameTest {
    @TempDir Path home;
    private Stage stage;

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            if (stage != null) stage.close();
            return null;
        });
    }

    private ProgramFrame open() throws Exception {
        return fx(() -> {
            stage = new Stage();
            return ProgramFrame.open(stage, home.resolve("window.json"));
        });
    }

    @Test void theProgramIsToBeSeenBeforeItsPartsAreBuilt() throws Exception {
        ProgramFrame frame = open();
        CompletableFuture<Color[]> seen = new CompletableFuture<>();
        // From here on the start keeps this thread busy; what is not on the screen now would come seconds later.
        fx(() -> {
            frame.whenPainted(() -> {
                Robot robot = new Robot();
                double middle = stage.getX() + stage.getWidth() / 2;
                seen.complete(new Color[]{robot.getPixelColor(middle, stage.getY() + 10), robot.getPixelColor(middle, stage.getY() + 120),
                        robot.getPixelColor(middle - 36, stage.getY() + (stage.getHeight() + 21) / 2 - 15)});
            });
            return null;
        });
        Color[] colours = seen.get(60, TimeUnit.SECONDS);
        assertNotEquals(colours[1], colours[0], "the title bar stands out from the desk");
        assertTrue(colours[2].getBrightness() < 0.5, "the dark icon of the program in the middle, not " + colours[2]);
    }

    @Test void itComesBackWhereTheUserLeftIt() throws Exception {
        ProgramFrame first = open();
        fx(() -> {
            first.fill(new StackPane());
            stage.setX(60);
            stage.setY(40);
            stage.setWidth(1100);
            stage.setHeight(700);
            return null;
        });
        await("where the user puts it", LEFT::equals);
        shut();

        ProgramFrame second = open();
        await("at the same place", LEFT::equals);
        fx(() -> {
            second.toggleMaximize();
            return null;
        });
        await("over the whole screen", place -> place.startsWith("0 0 "));
        shut();

        ProgramFrame third = open();
        await("still over the whole screen", place -> place.startsWith("0 0 "));
        fx(() -> {
            third.toggleMaximize();
            return null;
        });
        await("and back to the place from before", LEFT::equals);
    }

    private static final String LEFT = "60 40 1100 700";

    /** The system tells a moment later where a window really stands. */
    private void await(String what, Predicate<String> there) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        String place = place();
        for (int calm = 0; calm < 3; place = place()) {
            calm = there.test(place) ? calm + 1 : 0;
            if (System.currentTimeMillis() > deadline) throw new AssertionError(what + ", not at " + place);
            Thread.sleep(80);
        }
    }

    private String place() throws Exception {
        return fx(() -> Math.round(stage.getX()) + " " + Math.round(stage.getY()) + " " + Math.round(stage.getWidth()) + " " + Math.round(stage.getHeight()));
    }

    private void shut() throws Exception {
        fx(() -> {
            stage.close();
            return null;
        });
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
