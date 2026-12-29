package demo.ui.fx.window;

import com.aresstack.aitrader.adapter.windows.IconPictures;
import com.aresstack.aitrader.adapter.windows.NativeWindowSupport;
import demo.ui.fx.ui.AppIcon;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The task bar icon does not rest on JavaFX alone: a window attached to the system gets it natively as well. */
class NativeWindowIconTest {
    @Test void everyShippedSizeIsHandedToTheSystem() {
        IconPictures pictures = AppIcon.pictures();
        assertFalse(pictures.isEmpty());
        for (int size : new int[] {16, 20, 24, 32, 48, 64, 128, 256}) {
            assertEquals(size, pictures.sizeFor(size), "a picture of exactly " + size + " pixels");
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    void anAttachedWindowGetsTheIconOnWindowAndClass() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        List<String> calls = new ArrayList<>();
        NativeWindowSupport fake = new NativeWindowSupport() {
            @Override public boolean available() { return true; }
            @Override public String unavailableReason() { return ""; }
            @Override public long findWindow(String title) { return 4711; }
            @Override public boolean makeStandardWindow(long hwnd) { calls.add("standard " + hwnd); return true; }
            @Override public boolean beginMove(long hwnd) { return false; }
            @Override public long style(long hwnd) { return 0; }
            @Override public int[] windowRect(long hwnd) { return new int[0]; }
            @Override public int[] clientRect(long hwnd) { return new int[0]; }
            @Override public IconState applyIcon(long hwnd, IconPictures pictures) {
                calls.add("icon " + hwnd + " " + pictures.sizeFor(16) + " " + pictures.sizeFor(32));
                return new IconState(true, true, true);
            }
        };
        Stage[] stage = new Stage[1];
        try {
            long hwnd = fx(() -> {
                NativeWindows.use(fake);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(new StackPane(new Label("x")), 200, 100));
                stage[0].show();
                return NativeWindows.attach(stage[0]);
            });
            assertEquals(4711, hwnd);
            assertEquals(List.of("standard 4711", "icon 4711 16 32"), calls);
        } finally {
            fx(() -> {
                NativeWindows.use(null);
                if (stage[0] != null) stage[0].close();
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
