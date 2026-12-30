package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import demo.ui.fx.UiPreview;
import demo.ui.fx.ui.SearchableChoice;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real dialog: a hypothesis is stated with names only, and what would refute it is kept in a form the program measures. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HypothesisDialogTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");
    private static final Hypothesis.Security CHIP = new Hypothesis.Security("DE0000000001", "", "Demo Chip AG");
    private static final Instrument SOFT = new Instrument("DEMO-S", "Demo Soft AG", "Xetra", "EUR", "DE0000000002", "DEMO02", BigDecimal.ONE, List.of());

    private final InMemoryInsightStore store = new InMemoryInsightStore();
    private final Insights insights = new Insights(AnalysisCatalog.standard(), store, store, store, store, new Closes(), InsightModel.none(), Clock.fixed(NOW, ZoneOffset.UTC), "");

    /** Only the prices are asked for in the dialog. */
    private static final class Closes implements Evidence {
        @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
            return Optional.of(new Prices("broker-daily", "Xetra", "EUR", List.of(new Bar(LocalDate.of(2026, 12, 23), new BigDecimal("48.10"), BigDecimal.TEN),
                    new Bar(LocalDate.of(2026, 12, 24), new BigDecimal("47.35"), BigDecimal.TEN))));
        }

        @Override public Headlines headlines(Instant since) {
            return new Headlines("news", List.<NewsHeadline>of(), "");
        }

        @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
            return Optional.empty();
        }
    }

    @BeforeAll static void start() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test of the same process has started it.
        }
    }

    @Test void whatWouldRefuteItIsPutTogetherInWordsAndKeptInAFormTheProgramMeasures() throws Exception {
        Hypothesis current = new Hypothesis("h-1", 3, "Zölle treffen Chipwerte", "Neue Zölle belasten Halbleiterhersteller.", Hypothesis.Direction.FALLING, List.of("US", "CN"),
                List.of("Halbleiter"), List.of(CHIP), "6 Monate", List.of("Die Zölle werden ausgesetzt"), Hypothesis.State.OPEN, Hypothesis.Origin.MACHINE_SUGGESTED, NOW);
        Shown shown = open(current, null);
        assertEquals(List.of("Demo Chip AG"), shown.names("hypothesis-securities"));
        assertEquals(List.of("USA", "China"), shown.names("hypothesis-chosen-countries"), "countries stand there by their names");
        assertTrue(shown.disabled("hypothesis-threshold-add"), "a criterion needs a number");
        MenuButton movement = shown.node("hypothesis-threshold-measure", MenuButton.class);
        assertEquals("steigt um mehr als", onFx(movement::getText), "falling prices are refuted by rising ones");
        onFx(() -> {
            movement.getItems().get(3).fire();
            return null;
        });
        TextField value = shown.node("hypothesis-threshold-value", TextField.class);
        assertEquals("47,35", onFx(value::getPromptText), "the last close stands there, so nobody has to look it up");
        onFx(() -> {
            value.setText("40,5");
            return null;
        });
        assertFalse(shown.disabled("hypothesis-threshold-add"));
        shown.press("hypothesis-threshold-add");
        assertEquals(List.of("Die Zölle werden ausgesetzt", "Demo Chip AG schließt unter 40,50 €"), shown.lines());
        // Typed in and not added: saving takes it along instead of losing it.
        onFx(() -> {
            shown.node("hypothesis-refutation", TextField.class).setText("Der Umsatz in China wächst wieder");
            UiPreview.write(shown.window.getScene().getRoot(), "hypothese-aendern");
            return null;
        });
        shown.press("hypothesis-save");
        Hypothesis saved = shown.result();
        assertEquals(3, saved.refutation().size());
        assertEquals("Der Umsatz in China wächst wieder", saved.refutation().get(2));
        Threshold threshold = Threshold.parse(saved.refutation().get(1), saved.instruments()).orElseThrow();
        assertEquals(Threshold.Measure.PRICE, threshold.measure());
        assertFalse(threshold.above());
        assertEquals(0, threshold.value().compareTo(new BigDecimal("40.5")));
        assertEquals("h-1", saved.id(), "a new wording of the same hypothesis");
        assertEquals(Hypothesis.Origin.MANUAL, saved.origin(), "what the user has reworded is theirs");
    }

    @Test void aNewOneIsStatedWithNamesOnly() throws Exception {
        Shown shown = open(null, SOFT);
        assertTrue(shown.disabled("hypothesis-save"), "nothing is supposed yet");
        onFx(() -> {
            shown.node("hypothesis-name", TextField.class).setText("Künstliche Intelligenz hilft Softwarehäusern");
            shown.node("hypothesis-reason", TextArea.class).setText("Sie sparen beim Entwickeln.");
            shown.node("hypothesis-direction", MenuButton.class).getItems().get(1).fire();
            return null;
        });
        assertFalse(shown.disabled("hypothesis-save"));
        assertTrue(shown.disabled("hypothesis-threshold-value"), "without a security there is nothing to measure");
        assertEquals("Demo Soft AG", onFx(() -> shown.node("hypothesis-take", Button.class).getText()));
        shown.press("hypothesis-take");
        assertEquals(List.of("Demo Soft AG"), shown.names("hypothesis-securities"));
        assertFalse(onFx(() -> shown.node("hypothesis-take", Button.class).isVisible()), "what is chosen is not offered again");
        assertEquals("fällt um mehr als", onFx(() -> shown.node("hypothesis-threshold-measure", MenuButton.class).getText()), "rising prices are refuted by falling ones");
        // A country is found by a part of its name.
        onFx(() -> {
            SearchableChoice country = shown.node("hypothesis-countries", SearchableChoice.class);
            country.open();
            country.textField().setText("deutsch");
            country.textField().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            shown.node("hypothesis-threshold-value", TextField.class).setText("12");
            shown.node("hypothesis-threshold-value", TextField.class).fireEvent(new javafx.event.ActionEvent());
            return null;
        });
        assertEquals(List.of("Deutschland"), shown.names("hypothesis-chosen-countries"));
        assertEquals(List.of("Demo Soft AG fällt um mehr als 12 %"), shown.lines());
        onFx(() -> {
            shown.window.getScene().getRoot().applyCss();
            UiPreview.write(shown.window.getScene().getRoot(), "hypothese-neu");
            return null;
        });
        shown.press("hypothesis-save");
        Hypothesis saved = shown.result();
        assertEquals("", saved.id());
        assertEquals(Hypothesis.Direction.RISING, saved.direction());
        assertEquals(List.of("DE"), saved.countries());
        assertEquals(List.of(new Hypothesis.Security("DE0000000002", "DEMO-S", "Demo Soft AG")), saved.instruments());
        Threshold threshold = Threshold.parse(saved.refutation().getFirst(), saved.instruments()).orElseThrow();
        assertTrue(threshold.metBy(-12.5));
        assertFalse(threshold.metBy(-11));
    }

    // ── The open dialog ─────────────────────────────────────────

    private final class Shown {
        private final Optional<Hypothesis>[] answer;
        private final Window window;

        Shown(Optional<Hypothesis>[] answer, Window window) {
            this.answer = answer;
            this.window = window;
        }

        <T> T node(String id, Class<T> type) {
            return type.cast(window.getScene().getRoot().lookup("#" + id));
        }

        boolean disabled(String id) throws Exception {
            return onFx(() -> node(id, Node.class).isDisable());
        }

        void press(String id) throws Exception {
            onFx(() -> {
                node(id, Button.class).fire();
                return null;
            });
        }

        List<String> names(String id) throws Exception {
            return onFx(() -> node(id, Node.class).lookupAll(".chosen").stream().map(chip -> ((Label) chip.lookup(".label")).getText()).toList());
        }

        List<String> lines() throws Exception {
            return onFx(() -> window.getScene().getRoot().lookup(".chosen-lines").lookupAll(".chosen").stream().map(line -> ((Label) line.lookup(".label")).getText()).toList());
        }

        Hypothesis result() throws Exception {
            for (int attempt = 0; attempt < 50 && answer[0] == null; attempt++) Thread.sleep(100);
            return answer[0].orElseThrow();
        }
    }

    /** The dialog blocks in a nested event loop until it is closed; the test reaches it through later tasks. */
    private Shown open(Hypothesis current, Instrument focus) throws Exception {
        DesktopContext context = new DesktopContext(null, null, null, null, null, null, null, Runnable::run);
        @SuppressWarnings("unchecked")
        Optional<Hypothesis>[] answer = new Optional[1];
        Platform.runLater(() -> answer[0] = HypothesisDialog.ask(null, insights, context, current, focus));
        for (int attempt = 0; attempt < 50; attempt++) {
            Thread.sleep(100);
            Window window = onFx(() -> Window.getWindows().stream().filter(Window::isShowing).filter(candidate -> candidate.getScene().getRoot().lookup("#hypothesis-save") != null).findFirst().orElse(null));
            if (window != null) return new Shown(answer, window);
        }
        throw new AssertionError("the dialog did not open");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
