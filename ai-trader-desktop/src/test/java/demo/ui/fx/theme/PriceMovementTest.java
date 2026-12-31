package demo.ui.fx.theme;

import demo.ui.fx.Theme;
import demo.ui.fx.settings.MemoryPreferences;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static demo.ui.fx.theme.PriceMovement.Colours.RED_AND_BLUE;
import static demo.ui.fx.theme.PriceMovement.Colours.RED_AND_GREEN;
import static org.junit.jupiter.api.Assertions.*;

/** How moving prices look is one choice for the whole program: in style sheets as well as in painted pictures. */
class PriceMovementTest {
    static {
        MemoryPreferences.use();
    }

    @Test void aPriceLightsUpAsTheUserWantsIt() {
        for (int direction : new int[] {1, -1}) {
            assertTrue(PriceMovement.Glow.EVERY_PRICE.lights(direction));
            assertTrue(PriceMovement.Glow.CHANGES.lights(direction));
            assertFalse(PriceMovement.Glow.NEVER.lights(direction));
        }
        assertTrue(PriceMovement.Glow.EVERY_PRICE.lights(0), "the same price once more");
        assertFalse(PriceMovement.Glow.CHANGES.lights(0));
        assertFalse(PriceMovement.Glow.NEVER.lights(0));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    void redAndBlueReachesEveryWindowAndABuyButtonStaysGreen() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        Label rising = new Label("+1 %"), falling = new Label("−1 %");
        rising.getStyleClass().add("price-up");
        falling.getStyleClass().add("price-down");
        ToggleButton buy = run(() -> new ToggleButton("Kauf"));
        buy.getStyleClass().add("buy");
        buy.setSelected(true);
        Stage stage = run(() -> {
            Stage made = new Stage();
            made.setScene(new Scene(new HBox(rising, falling, buy), 300, 60));
            ThemeManager.get().style(made.getScene());
            made.show();
            return made;
        });
        try {
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                choose(theme, RED_AND_GREEN);
                Paint green = run(rising::getTextFill), red = run(falling::getTextFill), button = run(() -> buy.getBackground().getFills().getLast().getFill());
                assertTrue(greener(green), theme + " " + green);
                assertEquals(Color.GREEN, PriceMovement.get().rising(Color.GREEN, theme.dark()), "a painter keeps his own green");
                choose(theme, RED_AND_BLUE);
                Paint blue = run(rising::getTextFill);
                assertTrue(((Color) blue).getBlue() > ((Color) blue).getGreen() && ((Color) blue).getBlue() > ((Color) blue).getRed(), theme + " " + blue);
                assertEquals(blue, PriceMovement.get().rising(Color.GREEN, theme.dark()), "the same blue in a painted picture");
                assertEquals(red, run(falling::getTextFill), "falling is red either way");
                assertEquals(button, run(() -> buy.getBackground().getFills().getLast().getFill()), "buying is no rising price");
            }
        } finally {
            choose(Theme.METAL, RED_AND_GREEN);
            run(() -> {
                stage.close();
                return null;
            });
        }
    }

    private static boolean greener(Paint paint) {
        return paint instanceof Color colour && colour.getGreen() > colour.getRed() && colour.getGreen() > colour.getBlue();
    }

    private static void choose(Theme theme, PriceMovement.Colours colours) throws Exception {
        run(() -> {
            ThemeManager.get().preview(theme);
            PriceMovement.get().select(colours);
            return null;
        });
        Thread.sleep(150);
    }

    private static <T> T run(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
