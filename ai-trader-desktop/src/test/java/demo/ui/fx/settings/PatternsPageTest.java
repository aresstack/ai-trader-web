package demo.ui.fx.settings;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.research.evidence.StrictnessChoice;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How strictly patterns are recognised: one choice, single tolerances behind it, and the way back. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PatternsPageTest {
    static {
        MemoryPreferences.use();
    }

    @TempDir Path directory;
    private Dialog<Void> dialog;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void open() throws Exception {
        MemoryPreferences.forget();
        dialog = onFx(() -> {
            Dialog<Void> built = new SettingsWindow(new SettingsFixture(directory).pages()::create)
                    .build(null, "patterns", new Rectangle2D(0, 0, 1920, 1040));
            built.show();
            return built;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (dialog.isShowing()) dialog.close();
            ThemeManager.get().preview(Theme.METAL);
            PatternRules.use(PatternSettings.defaults());
            return null;
        });
    }

    @Test void oneChoiceSetsEveryToleranceAndAChangedOneIsListedWithItsWayBack() throws Exception {
        StrictnessChoice strictness = find("pattern-strictness");
        Spinner<Integer> doji = find("pattern-doji-body");
        CheckBox quiet = find("pattern-quiet-shapes");
        onFx(() -> {
            assertEquals("Normal", strictness.getValue().label());
            assertEquals(List.of("Locker", "Normal", "Streng"), strictness.getItems().stream().map(StrictnessChoice.Degree::label).toList());
            assertNotNull(find("pattern-own-none"));

            pick(strictness, "Streng");
            assertEquals(6, doji.getValue());
            assertEquals(PatternSettings.defaults(), PatternRules.inForce(), "nothing holds before it is saved");

            doji.getValueFactory().setValue(12);
            assertEquals("Eigene", strictness.getValue().label());
            assertNull(find("pattern-own-none"));
            assertEquals(List.of("Doji: Körper bis 12 statt 6 % der durchschnittlichen Spanne"), own());
            quiet.fire();
            assertEquals(List.of("Doji: Körper bis 12 statt 6 % der durchschnittlichen Spanne", "Häufige Kerzen nur am Ende einer Bewegung: aus"), own());

            this.<Button>find("pattern-back-doji-body").fire();
            assertEquals(6, doji.getValue());
            assertEquals(List.of("Häufige Kerzen nur am Ende einer Bewegung: aus"), own());
            UiPreview.write(dialog.getDialogPane(), "settings-patterns-own.png");
            this.<Button>find("pattern-back-quiet-shapes").fire();
            assertEquals("Streng", strictness.getValue().label());
            assertEquals(3, strictness.getItems().size(), "without values of one's own there is no such entry");
            assertNotNull(find("pattern-own-none"));

            pick(strictness, "Locker");
            quiet.fire();
            save();
            return null;
        });
        assertEquals(PatternSettings.of(PatternStrictness.LOOSE).with(PatternTolerance.QUIET_SHAPES, 1), PatternRules.inForce());
    }

    /** What is not touched keeps its exact value, whatever the field shows of it. */
    @Test void savingWithoutAChangeChangesNothing() throws Exception {
        int[] told = {0};
        Runnable end = PatternRules.observe(() -> told[0]++);
        onFx(() -> {
            save();
            return null;
        });
        end.run();
        assertEquals(0, told[0]);
        assertEquals(PatternSettings.defaults(), PatternRules.inForce());
    }

    /** The same drop-down in the chart's pattern list: it follows the settings and holds at once. */
    @Test void theDropDownOfAWindowFollowsAndChangesWhatHolds() throws Exception {
        Stage stage = onFx(Stage::new);
        StrictnessChoice choice = onFx(() -> {
            StrictnessChoice live = StrictnessChoice.live();
            stage.setScene(new Scene(new StackPane(live), 300, 100));
            stage.show();
            return live;
        });
        onFx(() -> {
            pick(choice, "Streng");
            return null;
        });
        assertEquals(PatternSettings.of(PatternStrictness.STRICT), PatternRules.inForce());
        onFx(() -> {
            PatternRules.use(PatternSettings.defaults().with(PatternTolerance.LEAST_GAP, 0.4));
            return null;
        });
        onFx(() -> null);
        assertEquals("Eigene", choice.getValue().label());

        // Closed windows are not told any more, and show what holds when they come back.
        onFx(() -> {
            stage.hide();
            PatternRules.use(PatternSettings.of(PatternStrictness.LOOSE));
            return null;
        });
        onFx(() -> null);
        assertEquals("Eigene", choice.getValue().label());
        onFx(() -> {
            stage.show();
            return null;
        });
        assertEquals("Locker", choice.getValue().label());
        onFx(() -> {
            stage.close();
            return null;
        });
    }

    private List<String> own() {
        return dialog.getDialogPane().lookupAll(".button").stream().filter(node -> node.getId() != null && node.getId().startsWith("pattern-back-"))
                .map(node -> ((Label) node.getParent().getChildrenUnmodifiable().get(0)).getText()).toList();
    }

    private static void pick(StrictnessChoice choice, String label) {
        choice.setValue(choice.getItems().stream().filter(degree -> degree.label().equals(label)).findFirst().orElseThrow());
    }

    private void save() {
        dialog.getDialogPane().lookupAll(".button").stream().map(Button.class::cast).filter(button -> "Speichern".equals(button.getText()))
                .findFirst().orElseThrow().fire();
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T find(String id) {
        return (T) dialog.getDialogPane().lookup("#" + id);
    }

    private static <T> T onFx(Callable<T> task) throws Exception {
        FutureTask<T> future = new FutureTask<>(task);
        Platform.runLater(future);
        return future.get(20, TimeUnit.SECONDS);
    }
}
