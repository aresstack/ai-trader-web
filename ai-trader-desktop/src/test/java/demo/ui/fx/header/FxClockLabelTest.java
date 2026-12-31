package demo.ui.fx.header;

import demo.ui.fx.sound.SoundSwitch;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Tooltip;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.scene.transform.Transform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The clock rings at the half hours, and a click on it turns the application's sounds off and on. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FxClockLabelTest {
    @Test void ringsAtHalfHoursUntilAClickSilencesIt() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Preferences store = Preferences.userRoot().node("aitrader-test-clock-" + System.nanoTime());
        try {
            AtomicInteger strokes = new AtomicInteger();
            onFx(() -> {
                SoundSwitch sound = new SoundSwitch(store);
                FxClockLabel clock = new FxClockLabel(strokes::incrementAndGet, sound);
                Stage stage = new Stage();
                stage.setScene(new Scene(new StackPane(clock)));
                stage.show();
                Tooltip tooltip = new Tooltip();
                LocalDateTime day = LocalDateTime.of(2026, 12, 28, 17, 0, 0);
                strokes.set(0);

                clock.tick(day.withMinute(29).withSecond(59), tooltip);
                assertEquals(0, strokes.get());
                clock.tick(day.withMinute(30), tooltip);
                clock.tick(day.withMinute(30).withSecond(1), tooltip);
                assertEquals(1, strokes.get());
                assertTrue(tooltip.getText().contains("17:30:01"), tooltip.getText());
                snapshot(clock, "clock-ringing");

                click(clock);
                assertFalse(sound.on());
                clock.tick(day.withHour(18), tooltip);
                assertEquals(1, strokes.get());
                assertTrue(tooltip.getText().contains("Töne aus"), tooltip.getText());
                snapshot(clock, "clock-muted");

                click(clock);
                assertTrue(sound.on());
                assertEquals(2, strokes.get(), "switching the sounds on is answered with one stroke");
                clock.tick(day.withHour(18).withSecond(5), tooltip);
                assertEquals(2, strokes.get(), "no late stroke for a half hour that passed in silence");
                clock.tick(day.withHour(18).withMinute(30), tooltip);
                assertEquals(3, strokes.get());
                return null;
            });
        } finally {
            store.removeNode();
        }
    }

    private static void click(FxClockLabel clock) {
        Event.fireEvent(clock, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, true, false, true, null));
    }

    private static void snapshot(FxClockLabel clock, String name) throws Exception {
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setTransform(Transform.scale(4, 4));
        File directory = new File("build/ui-preview");
        directory.mkdirs();
        parameters.setFill(javafx.scene.paint.Color.TRANSPARENT);
        WritableImage image = clock.snapshot(parameters, null);
        int width = (int) image.getWidth(), height = (int) image.getHeight();
        BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) copy.setRGB(x, y, image.getPixelReader().getArgb(x, y));
        }
        ImageIO.write(copy, "png", new File(directory, name + ".png"));
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
