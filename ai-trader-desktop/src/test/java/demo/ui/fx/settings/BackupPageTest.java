package demo.ui.fx.settings;

import com.aresstack.aitrader.application.backup.BackupState;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.setup.BackupDesk;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The page "Sicherung" as it is used: a copy at a click, another folder, a file for another computer. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class BackupPageTest {
    static {
        MemoryPreferences.use();
    }

    @TempDir Path directory;
    private Path home;
    private SettingsFixture stores;
    private Dialog<Void> dialog;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void aUsedProgram() throws Exception {
        MemoryPreferences.forget();
        home = Files.createDirectories(directory.resolve("home"));
        Files.writeString(home.resolve("watchlists.xml"), "<watchlists/>");
        stores = onFx(() -> new SettingsFixture(home));
        open();
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            dialog.close();
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        stores.backups.close();
    }

    private void open() throws Exception {
        dialog = onFx(() -> {
            Dialog<Void> built = new SettingsWindow(stores.pages()::create).build(null, "backup", new Rectangle2D(0, 0, 1920, 1040));
            built.show();
            return built;
        });
        await("the page shows what there is", () -> !text("backup-folder").isEmpty());
    }

    @Test void aCopyIsMadeAtAClickAndOfferedAtOnce() throws Exception {
        assertEquals(home.resolve("backup").toString(), text("backup-folder"));
        assertEquals("noch keine", text("backup-last"));
        assertTrue(onFx(() -> find("backup-look").isDisable()), "nothing to look at yet");
        press("backup-now");
        await("the copy is there", () -> text("backup-last").startsWith("heute "));
        assertTrue(onFx(() -> !find("backup-look").isDisable()));
        ComboBox<BackupState> states = onFx(() -> control("backup-states"));
        assertEquals(1, states.getItems().size());
        assertEquals(BackupState.Reason.ASKED, states.getValue().reason());
        assertTrue(Files.isRegularFile(states.getValue().file()));
        for (Theme theme : Theme.values()) {
            onFx(() -> {
                ThemeManager.get().preview(theme);
                UiPreview.write(dialog.getDialogPane(), "backup-page-" + theme.name().toLowerCase() + ".png");
                return null;
            });
        }
    }

    @Test void theStateJustMadeIsTheOneOffered() throws Exception {
        ComboBox<BackupState> states = onFx(() -> control("backup-states"));
        press("backup-now");
        await("the first copy is there", () -> states.getItems().size() == 1);
        await("another one can be made", () -> !find("backup-now").isDisable());
        BackupState first = onFx(states::getValue);
        press("backup-now");
        await("the second copy is there", () -> states.getItems().size() == 2);
        BackupState second = onFx(states::getValue);
        assertNotEquals(first, second);
        assertEquals(states.getItems().getFirst(), second);
        // An older one that was picked by hand stays.
        await("another one can be made", () -> !find("backup-now").isDisable());
        onFx(() -> {
            states.setValue(first);
            return null;
        });
        press("backup-now");
        await("the third copy is there", () -> states.getItems().size() == 3);
        assertEquals(first, onFx(states::getValue));
    }

    @Test void theDailyCopyIsSwitchedAtOnce() throws Exception {
        CheckBox daily = onFx(() -> control("backup-daily"));
        assertTrue(daily.isSelected(), "safe without having to ask for it");
        onFx(() -> {
            daily.fire();
            return null;
        });
        await("it is stored", () -> !stores.backups.backups().settings().daily());
        await("the page can be used again", () -> !daily.isDisable());
        assertFalse(daily.isSelected());
    }

    @Test void anotherFolderTakesTheCopiesAlongAndAMissingOneIsNamed() throws Exception {
        press("backup-now");
        await("the copy is there", () -> text("backup-last").startsWith("heute "));
        Path stick = Files.createDirectories(directory.resolve("Stick"));
        onFx(() -> {
            page().moveTo(stick);
            return null;
        });
        await("the folder has changed", () -> text("backup-folder").equals(stick.toString()) && text("backup-last").startsWith("heute "));
        try (var files = Files.list(stick)) {
            assertEquals(1, files.count());
        }
        // The stick is pulled out.
        try (var files = Files.list(stick)) {
            for (Path file : files.toList()) Files.delete(file);
        }
        Files.delete(stick);
        press("backup-now");
        await("the reason is shown", () -> text("backup-last").contains("nicht erreichbar"));
        assertTrue(onFx(() -> find("backup-last").getStyleClass().contains("settings-problem")));
        assertTrue(onFx(() -> !find("backup-change").isDisable()), "another folder can be chosen");
    }

    @Test void everythingGoesIntoOneFileForAnotherComputer() throws Exception {
        Path target = directory.resolve("Umzug.zip");
        onFx(() -> {
            page().takeAlong(target);
            return null;
        });
        await("the file is there", () -> text("backup-taken").startsWith("Liegt bereit"));
        assertEquals(1, BackupDesk.open(home, false).backups().read(target).contents()
                .get(com.aresstack.aitrader.application.backup.BackupPart.WATCHLISTS).files());
    }

    @Test void aFileThatIsNoCopyIsRefusedInPlainWords() throws Exception {
        Path other = Files.writeString(directory.resolve("Urlaub.zip"), "text");
        onFx(() -> {
            page().read(other);
            return null;
        });
        await("the reason is shown", () -> text("backup-file-message").contains("keine Sicherung aus diesem Programm"));
    }

    // ── Helpers ───────────────────────────────────────────────

    private BackupPage page() {
        return (BackupPage) ((SettingsNav) dialog.getDialogPane().lookup("#settings-nav")).getSelectionModel().getSelectedItem();
    }

    private Node find(String id) {
        return dialog.getDialogPane().lookup("#" + id);
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T control(String id) {
        return (T) find(id);
    }

    private String text(String id) {
        return ((Labeled) find(id)).getText();
    }

    private void press(String id) throws Exception {
        onFx(() -> {
            ((Button) find(id)).fire();
            return null;
        });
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
