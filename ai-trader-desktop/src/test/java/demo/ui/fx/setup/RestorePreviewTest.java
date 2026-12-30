package demo.ui.fx.setup;

import com.aresstack.aitrader.application.backup.BackupPart;
import com.aresstack.aitrader.application.backup.BackupState;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** Bringing back a state as the user does it: look, untick, "Zurückholen", and the program starts with the old data. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class RestorePreviewTest {
    @TempDir Path folder;
    private Path home;
    private BackupDesk desk;
    private Dialog<ButtonType> dialog;
    private final AtomicInteger launched = new AtomicInteger();
    private final AtomicInteger ended = new AtomicInteger();

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void aUsedProgram() throws Exception {
        home = folder.resolve("home");
        write("watchlists.xml", "<watchlists/>");
        write("drawings.json", "{\"charts\":{\"a\":[{},{}]}}");
        write("shortcuts.json", "{}");
        // As in the demo mode, which leaves the settings outside of the data folder alone.
        desk = BackupDesk.open(home, true);
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (dialog != null) dialog.close();
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        desk.close();
    }

    @Test void whatIsTickedComesBackAtTheNextStart() throws Exception {
        BackupState state = desk.backups().save(BackupState.Reason.ASKED);
        write("drawings.json", "{\"charts\":{\"a\":[{}]}}");
        write("watchlists.xml", "<watchlists>later</watchlists>");
        write("research/alerts/alerts.json", "[]");
        open(state, launched::incrementAndGet);
        assertTrue(choice(BackupPart.DRAWINGS).isSelected());
        assertTrue(choice(BackupPart.WATCHLISTS).isSelected());
        assertTrue(choice(BackupPart.SETTINGS).isDisable(), "nothing would change");
        assertTrue(choice(BackupPart.ALERTS).isDisable(), "there were none then");
        assertFalse(choice(BackupPart.ALERTS).isSelected());
        assertNull(choice(BackupPart.JOURNAL), "there is none and there was none");
        for (Theme theme : Theme.values()) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                UiPreview.write(dialog.getDialogPane(), "restore-preview-" + theme.name().toLowerCase() + ".png");
                return null;
            });
        }
        onFx(() -> {
            choice(BackupPart.WATCHLISTS).fire();
            bring().fire();
            return null;
        });
        await("the program starts again", () -> ended.get() == 1);
        assertEquals(1, launched.get());
        assertFalse(dialog.isShowing());
        assertEquals("{\"charts\":{\"a\":[{}]}}", Files.readString(home.resolve("drawings.json")), "not before the next start");

        desk.close();
        desk = BackupDesk.open(home, true);
        assertTrue(desk.backups().restored().orElseThrow().worked());
        assertEquals("{\"charts\":{\"a\":[{},{}]}}", Files.readString(home.resolve("drawings.json")));
        assertEquals("<watchlists>later</watchlists>", Files.readString(home.resolve("watchlists.xml")));
        assertEquals(2, desk.backups().states().size(), "the state from right before is kept as well");
    }

    @Test void nothingIsOfferedWhenNothingWouldChange() throws Exception {
        BackupState state = desk.backups().save(BackupState.Reason.ASKED);
        open(state, launched::incrementAndGet);
        assertTrue(onFx(() -> bring().isDisable()));
        assertEquals("Es ist alles wie in diesem Stand.", message());
    }

    @Test void withoutARestartTheUserIsAskedForIt() throws Exception {
        BackupState state = desk.backups().save(BackupState.Reason.ASKED);
        write("drawings.json", "{\"charts\":{}}");
        open(state, () -> {
            throw new IOException("no java");
        });
        onFx(() -> {
            bring().fire();
            return null;
        });
        await("the user is told", () -> message().contains("starten Sie es neu"));
        assertEquals(0, ended.get());
        assertTrue(onFx(() -> bring().isDisable()), "once is enough");
    }

    @Test void aStateThatIsGoneIsSaid() throws Exception {
        BackupState state = desk.backups().save(BackupState.Reason.ASKED);
        write("drawings.json", "{\"charts\":{}}");
        open(state, launched::incrementAndGet);
        Files.delete(state.file());
        onFx(() -> {
            bring().fire();
            return null;
        });
        await("the reason is shown", () -> message().contains("nicht mehr"));
        assertEquals(0, launched.get());
        assertFalse(onFx(() -> bring().isDisable()), "it can be tried again");
    }

    private void open(BackupState state, RestorePreview.Again again) throws Exception {
        dialog = onFx(() -> {
            Dialog<ButtonType> built = RestorePreview.build(null, desk, state, again, ended::incrementAndGet);
            built.show();
            return built;
        });
        await("the comparison is there", () -> !message().startsWith("Wird verglichen"));
    }

    private void write(String path, String text) throws IOException {
        Path file = home.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private CheckBox choice(BackupPart part) {
        return (CheckBox) find("restore-" + part.name().toLowerCase());
    }

    private Button bring() {
        return (Button) find("restore-bring");
    }

    private String message() {
        return ((Label) find("restore-message")).getText();
    }

    private Node find(String id) {
        return dialog.getDialogPane().lookup("#" + id);
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            if (onFx(condition)) return;
            Thread.sleep(50);
        }
        fail(what);
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }
}
