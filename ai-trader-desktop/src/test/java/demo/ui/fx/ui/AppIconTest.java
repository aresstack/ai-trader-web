package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The program icon: every size is shipped as it claims to be, and every window gets it. */
class AppIconTest {
    @Test void everySizeIsShippedWithItsPixels() throws Exception {
        for (int size : AppIcon.SIZES) {
            try (InputStream in = AppIcon.class.getResourceAsStream(AppIcon.FOLDER + "app-icon-" + size + ".png")) {
                assertNotNull(in, "app-icon-" + size + ".png is missing");
                BufferedImage image = ImageIO.read(in);
                assertEquals(size, image.getWidth());
                assertEquals(size, image.getHeight());
                assertTrue(image.getColorModel().hasAlpha(), "rounded corners need transparency");
            }
        }
    }

    @Test void theWindowsIconFileHoldsEverySize() throws Exception {
        try (InputStream in = AppIcon.class.getResourceAsStream(AppIcon.FOLDER + "ai-trader.ico")) {
            assertNotNull(in, "ai-trader.ico is missing");
            byte[] bytes = in.readAllBytes();
            assertEquals(1, bytes[2], "an icon file");
            assertEquals(AppIcon.SIZES.length, bytes[4] & 0xFF, "one picture per size");
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    void windowsAndDialogsOpenedLaterCarryTheIcon() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        Stage[] stages = new Stage[2];
        Alert[] alerts = new Alert[1];
        fx(() -> {
            AppIcon.install();
            stages[0] = new Stage();
            stages[0].setScene(new Scene(new StackPane(new Label("x")), 200, 100));
            stages[0].show();
            // A dialog without an owner inherits nothing; it is the case the window list has to catch.
            alerts[0] = new Alert(Alert.AlertType.INFORMATION, "x");
            alerts[0].show();
            stages[1] = (Stage) alerts[0].getDialogPane().getScene().getWindow();
            return null;
        });
        try {
            for (Stage stage : stages) {
                int count = fx(() -> stage.getIcons().size());
                assertEquals(AppIcon.SIZES.length, count, "all sizes on the window");
            }
            assertEquals(16, fx(() -> stages[1].getIcons().get(0).getWidth()), 0.01);
            assertFalse(fx(() -> Window.getWindows().isEmpty()));
        } finally {
            fx(() -> {
                alerts[0].close();
                stages[0].close();
                return null;
            });
        }
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
