package demo.ui.fx.research.insight;

import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real dialog: a measurable refutation criterion is put together and saved as a line the review reads back. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HypothesisDialogTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

    @Test void aThresholdIsAddedAsACriterionTheReviewCanMeasure() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Hypothesis.Security share = new Hypothesis.Security("DE0000000001", "", "Demo Chip AG");
        Hypothesis current = new Hypothesis("h-1", 1, "Zölle treffen Chipwerte", "Neue Zölle belasten Halbleiterhersteller.",
                Hypothesis.Direction.FALLING, List.of("US", "CN"), List.of("Halbleiter"), List.of(share), "6 Monate",
                List.of("Zölle werden ausgesetzt"), Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, NOW);
        @SuppressWarnings("unchecked")
        Optional<Hypothesis>[] result = new Optional[1];
        // The dialog blocks in a nested event loop until it is closed; the test reaches it through later tasks.
        Platform.runLater(() -> result[0] = HypothesisDialog.ask(null, current, null, NOW));
        Window window = null;
        for (int attempt = 0; attempt < 50 && window == null; attempt++) {
            Thread.sleep(100);
            window = onFx(() -> Window.getWindows().stream().filter(Window::isShowing)
                    .filter(candidate -> candidate.getScene().getRoot().lookup("#hypothesis-threshold-add") != null).findFirst().orElse(null));
        }
        Window dialog = window;
        assertTrue(dialog != null, "the dialog is open");
        assertTrue(onFx(() -> node(dialog, "#hypothesis-threshold-add").isDisable()), "no security and no value yet");
        onFx(() -> {
            @SuppressWarnings("unchecked")
            ComboBox<Hypothesis.Security> security = (ComboBox<Hypothesis.Security>) node(dialog, "#hypothesis-threshold-security");
            security.setValue(share);
            ((TextField) node(dialog, "#hypothesis-threshold-value")).setText("40,5");
            return null;
        });
        assertFalse(onFx(() -> node(dialog, "#hypothesis-threshold-add").isDisable()));
        onFx(() -> {
            ((Button) node(dialog, "#hypothesis-threshold-add")).fire();
            return null;
        });
        assertEquals("Zölle werden ausgesetzt\nKurs von Demo Chip AG unter 40,5",
                onFx(() -> ((TextArea) node(dialog, "#hypothesis-refutation")).getText()));
        onFx(() -> {
            dialog.getScene().getRoot().applyCss();
            UiPreview.write(dialog.getScene().getRoot(), "hypothese-dark.png");
            ((Button) node(dialog, "#hypothesis-save")).fire();
            return null;
        });
        for (int attempt = 0; attempt < 50 && result[0] == null; attempt++) Thread.sleep(100);
        Hypothesis saved = result[0].orElseThrow();
        Threshold threshold = Threshold.parse(saved.refutation().get(1), saved.instruments()).orElseThrow();
        assertEquals(Threshold.Measure.PRICE, threshold.measure());
        assertFalse(threshold.above());
        assertEquals(0, threshold.value().compareTo(new java.math.BigDecimal("40.5")));
    }

    private static Node node(Window window, String id) {
        return window.getScene().getRoot().lookup(id);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
