package demo.ui.fx.shortcut;

import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.shortcut.KeyChord;
import com.aresstack.aitrader.application.shortcut.Shortcuts;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.workspace.JsonShortcutStore;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ShortcutBindingTest {
    @Test void settingsRebindAtOnceShowConflictsAndSurviveRestart(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("shortcuts.json");
        FutureTask<Void> verification = new FutureTask<>(() -> {
            Shortcuts shortcuts = new Shortcuts(DeskShortcuts.catalog(), new JsonShortcutStore(file));
            FxShortcuts fx = new FxShortcuts(shortcuts);
            AtomicInteger searches = new AtomicInteger();
            AtomicInteger resets = new AtomicInteger();
            fx.on(DeskShortcuts.SEARCH, searches::incrementAndGet).on(DeskShortcuts.CHART_RESET, resets::incrementAndGet);
            Scene scene = new Scene(new StackPane(), 200, 100);
            fx.install(scene);
            KeyCombination ctrlK = new KeyCodeCombination(KeyCode.K, KeyCombination.CONTROL_DOWN);
            assertNotNull(scene.getAccelerators().get(ctrlK), "Strg+K stays the default search");
            scene.getAccelerators().get(ctrlK).run();
            assertEquals(1, searches.get());
            assertEquals("Instrument suchen (Strg+K)", fx.tooltip(DeskShortcuts.SEARCH, "Instrument suchen").getText());
            MenuItem item = fx.decorate(new MenuItem("Chart"), DeskShortcuts.view(PanelKind.CHART));
            assertEquals(new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN),
                    item.getAccelerator());

            ShortcutSettingsPane pane = new ShortcutSettingsPane(shortcuts);
            TextField resetField = pane.field(DeskShortcuts.CHART_RESET);
            assertEquals("Strg+0", resetField.getText());
            // Recording Ctrl+K for the chart reset collides with the search: shown, not saved.
            resetField.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.K, false, true, false, false));
            assertEquals("Strg+K", resetField.getText());
            assertTrue(resetField.getStyleClass().contains("shortcut-conflict"));
            assertTrue(pane.field(DeskShortcuts.SEARCH).getStyleClass().contains("shortcut-conflict"));
            assertFalse(pane.problems().isEmpty());
            assertThrows(IllegalArgumentException.class, pane::commit);
            assertEquals(KeyChord.ctrl("0"), shortcuts.binding(DeskShortcuts.CHART_RESET).orElseThrow());

            // Visual review of the conflict state in both themes.
            for (demo.ui.fx.Theme theme : demo.ui.fx.Theme.values()) {
                Scene preview = new Scene(pane, 640, 520);
                theme.apply(preview);
                pane.applyCss();
                pane.layout();
                demo.ui.fx.UiPreview.write(pane, "shortcut-settings-" + theme.name().toLowerCase() + ".png");
                preview.setRoot(new StackPane());
            }

            // A plain letter would fire while typing and is refused as well.
            resetField.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.R, false, false, false, false));
            assertFalse(pane.problems().isEmpty());

            resetField.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.R, false, true, true, false));
            assertEquals("Strg+Alt+R", resetField.getText());
            assertTrue(pane.problems().isEmpty());
            pane.commit();

            KeyCombination ctrlAltR = new KeyCodeCombination(KeyCode.R, KeyCombination.CONTROL_DOWN, KeyCombination.ALT_DOWN);
            assertNotNull(scene.getAccelerators().get(ctrlAltR), "new binding usable at once");
            assertNull(scene.getAccelerators().get(new KeyCodeCombination(KeyCode.DIGIT0, KeyCombination.CONTROL_DOWN)),
                    "old binding released");
            scene.getAccelerators().get(ctrlAltR).run();
            assertEquals(1, resets.get());

            // Shift+Tab moves the focus backwards and leaves the binding alone.
            resetField.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, true, false, false, false));
            assertEquals("Strg+Alt+R", resetField.getText());

            // Delete removes a binding; reset restores every default.
            pane.field(DeskShortcuts.SEARCH_ALTERNATIVE).fireEvent(
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DELETE, false, false, false, false));
            assertEquals("", pane.field(DeskShortcuts.SEARCH_ALTERNATIVE).getText());
            pane.commit();
            assertTrue(shortcuts.binding(DeskShortcuts.SEARCH_ALTERNATIVE).isEmpty());

            Shortcuts restarted = new Shortcuts(DeskShortcuts.catalog(), new JsonShortcutStore(file));
            assertEquals(KeyChord.parse("Ctrl+Alt+R"), restarted.binding(DeskShortcuts.CHART_RESET).orElseThrow());
            assertTrue(restarted.binding(DeskShortcuts.SEARCH_ALTERNATIVE).isEmpty());

            ShortcutSettingsPane reopened = new ShortcutSettingsPane(restarted);
            reopened.lookup("#shortcut-reset-all").fireEvent(new javafx.event.ActionEvent());
            assertEquals("Strg+0", reopened.field(DeskShortcuts.CHART_RESET).getText());
            reopened.commit();
            assertEquals(restarted.defaults(), restarted.bindings());
            fx.close();
            return null;
        });
        Platform.startup(() -> Platform.runLater(verification));
        try {
            verification.get(15, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
    }
}
